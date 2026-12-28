/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.JoinIdentity.Member
import dev.androidagent.core.SyncCbor.Bytes
import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Items
import dev.androidagent.core.SyncCbor.None
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Record
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.bytes
import java.security.PrivateKey

/** A well-formed record that this device must not accept. Never carries the content. */
class SyncRefused(val why: Why, message: String, cause: Throwable? = null) : IllegalStateException(message, cause) {
    /** [GAP] asks for what is missing. [VERSION] waits for an update of this device. The others stop automatic retries and need a repair. */
    enum class Why { PROOF, RULE, FORK, GAP, VERSION, DAMAGED }
}

/**
 * A signed record as it is saved and sent. [proof] is the signature of the COSE Sign1 envelope
 * whose payload is exactly [body]. The rest of that envelope follows from the key and the body.
 */
class SyncSealed(val body: ByteArray, val proof: ByteArray) {
    val digest: String get() = JoinIdentity.digest(body)

    /** [key] is the public key this device trusts for the author, never one from the record. */
    fun by(key: String) = JoinIdentity.valid { JoinIdentity.Sign1(key, body).matches(proof) }

    companion object {
        fun of(body: ByteArray, key: String, handle: PrivateKey) = SyncSealed(body, JoinIdentity.Sign1(key, body).signature(handle))
    }
}

/** What binds the changes of one replica, in order, to their contents. */
object SyncPrefix {
    fun start(library: String, origin: String): String = JoinIdentity.digest(SyncCbor.encode(
        SyncCbor.list(Text("mike-sync/2/prefix"), SyncCbor.id(library), SyncCbor.id(origin))))

    fun next(before: String, seq: Long, payloadDigest: String): String = JoinIdentity.digest(SyncCbor.encode(
        SyncCbor.list(digest(before), Num(seq), digest(payloadDigest))))

    internal fun digest(value: String) = Bytes(JoinIdentity.decode(value, 32))
}

/**
 * One version of the library's member list. The phone signs each version, and each names the
 * one before it, so a device that was away can check every step it missed.
 *
 * IDs are compared as their canonical text, which is the order of their unsigned bytes.
 */
data class SyncRoster(
    val library: String,
    val version: Long,
    /** The digest of the version before this one. Null only in the first. */
    val before: String?,
    val rosterKey: String,
    /** The member that signs. It never leaves; a lost phone means a new library. */
    val phone: String,
    val scopeVersion: Long,
    val scopeDigest: String,
    val active: List<Member>,
    val retired: List<Retired> = emptyList(),
) {
    /** A replica that writes no more. History up to [last], with this [prefix], stays valid. */
    data class Retired(val member: Member, val last: Long, val prefix: String)

    init {
        require(version > 0 && scopeVersion > 0 && (before == null) == (version == 1L)) { "Invalid roster version" }
        require(active.any { it.member == phone }) { "The phone is not in the roster" }
        require(rising(active.map { it.member }) && rising(retired.map { it.member.replica })) { "Roster out of order" }
        require(distinct(active.map { it.device }) && distinct(active.map { it.key }) &&
            distinct(active.map { it.replica } + retired.map { it.member.replica })) { "Roster repeats an ID" }
        require(active.none { it.key == rosterKey }) { "The roster key signs only rosters" }
        require(retired.all { it.last >= 0 && (it.last > 0 || it.prefix == SyncPrefix.start(library, it.member.replica)) }) {
            "Invalid retirement"
        }
    }

    private val bytes: ByteArray by lazy {
        SyncCbor.encode(SyncCbor.list(Text(PURPOSE), Fields(mapOf(
            "libraryId" to SyncCbor.id(library),
            "rosterVersion" to Num(version),
            "before" to (before?.let(SyncPrefix::digest) ?: None),
            "rosterKey" to key(rosterKey),
            "phone" to SyncCbor.id(phone),
            "scopeVersion" to Num(scopeVersion),
            "scopeDigest" to SyncPrefix.digest(scopeDigest),
            "active" to Items(active.map { Fields(fields(it)) }),
            "retired" to Items(retired.map {
                Fields(fields(it.member) + mapOf("last" to Num(it.last), "prefix" to SyncPrefix.digest(it.prefix)))
            }),
        ))))
    }

    val digest: String by lazy { JoinIdentity.digest(bytes) }

    fun seal(key: PrivateKey) = SyncSealed.of(bytes, rosterKey, key)

    /** The version after this one, with [pc] in it. Its digest goes into the join proposal. */
    fun admit(pc: Member) = next(active + pc, retired)

    /** The version after this one, without [member]. [last] and [prefix] are what the phone had accepted. */
    fun retire(member: Member, last: Long, prefix: String) =
        next(active.filter { it.member != member.member }, retired + Retired(member, last, prefix))

    /** The version after this one, with a new generation of a member's database. */
    fun rotate(member: Member, replica: String, last: Long, prefix: String) =
        next(active.filter { it.member != member.member } + member.copy(replica = replica), retired + Retired(member, last, prefix))

    private fun next(active: List<Member>, retired: List<Retired>) = copy(version = version + 1, before = digest,
        active = active.sortedBy { it.member }, retired = retired.sortedBy { it.member.replica })

    /** True for the exact version both devices agreed on while joining. */
    fun admits(proposal: JoinIdentity.Proposal) = version == proposal.rosterVersion + 1 && digest == proposal.rosterDigest &&
        library == proposal.library && rosterKey == proposal.rosterKey && phone == proposal.phone.member &&
        scopeVersion == proposal.scopeVersion && scopeDigest == proposal.scopeDigest &&
        proposal.phone in active && proposal.pc in active

    /** The rules a valid signature does not prove. Throws when this cannot come right after [prior]. */
    fun checkAfter(prior: SyncRoster) {
        fun rule(holds: Boolean, message: String) { if (!holds) throw SyncRefused(SyncRefused.Why.RULE, message) }
        if (version != prior.version + 1) throw SyncRefused(SyncRefused.Why.GAP, "Roster version missing")
        if (before != prior.digest) throw SyncRefused(SyncRefused.Why.FORK, "Roster does not continue this one")
        rule(library == prior.library && rosterKey == prior.rosterKey && phone == prior.phone, "Roster changed its library")
        rule(scopeVersion == prior.scopeVersion && scopeDigest == prior.scopeDigest || scopeVersion > prior.scopeVersion,
            "Scope changed under its version")
        rule(retired.containsAll(prior.retired), "A retirement changed")
        val ended = (retired - prior.retired.toSet()).associateBy { it.member }
        val was = prior.active.associateBy { it.member }
        val known = was.keys + prior.retired.map { it.member.member }
        val replicas = prior.active.map { it.replica } + prior.retired.map { it.member.replica }
        for (old in prior.active) {
            val now = active.find { it.member == old.member }
            // Every replica that wrote is either still the member's own, or ended at a known place.
            rule(now == old || old in ended, "A member left without a last change")
            rule(now == null || now.device == old.device && now.key == old.key, "A member changed its identity")
        }
        for (now in active) if (now != was[now.member]) {
            rule(now.member in was || now.member !in known, "A removed member came back")
            rule(now.replica !in replicas, "An old replica came back")
        }
        // An admission that was cancelled before it took effect ends without ever writing.
        for (end in ended.values) rule(end.member in prior.active ||
            end.last == 0L && end.member.member !in known && end.member.replica !in replicas, "Unknown retirement")
    }

    companion object {
        /** Checks the signature first, against the library and key that the join proved. */
        fun open(sealed: SyncSealed, library: String, rosterKey: String): SyncRoster {
            if (!sealed.by(rosterKey)) throw SyncRefused(SyncRefused.Why.PROOF, "Invalid roster signature")
            val roster = try { decode(sealed.body) } catch (error: IllegalArgumentException) {
                throw SyncRefused(SyncRefused.Why.RULE, "Malformed roster", error)
            }
            if (roster.library != library || roster.rosterKey != rosterKey)
                throw SyncRefused(SyncRefused.Why.PROOF, "Roster of another library")
            return roster
        }

        private const val PURPOSE = "mike-sync/2/roster"
        private val memberFields = setOf("deviceId", "memberId", "replicaId", "key")
        private val names = setOf("libraryId", "rosterVersion", "before", "rosterKey", "phone", "scopeVersion",
            "scopeDigest", "active", "retired")

        private fun key(value: String) = Bytes(JoinIdentity.decode(value, KEY))
        private const val KEY = 91
        private fun fields(it: Member) = mapOf("deviceId" to SyncCbor.id(it.device), "memberId" to SyncCbor.id(it.member),
            "replicaId" to SyncCbor.id(it.replica), "key" to key(it.key))

        private fun rising(ids: List<String>) = ids.zipWithNext().all { (a, b) -> a < b }
        private fun distinct(ids: List<String>) = ids.toSet().size == ids.size

        private fun decode(body: ByteArray): SyncRoster {
            val outer = SyncCbor.decode(body, SyncCbor.LOCAL) as? Items
            if (outer?.values?.size != 2 || outer.values[0] != Text(PURPOSE)) throw SyncFormatException("Not a roster")
            fun digest(value: SyncCbor.Value) = JoinIdentity.encode(value.bytes(32))
            fun member(it: Record) = Member(it.id("deviceId"), it.id("memberId"), it.id("replicaId"),
                JoinIdentity.encode(it.bytes("key", KEY)))
            return Record(outer.values[1], names).run {
                SyncRoster(id("libraryId"), num("rosterVersion"), get("before").takeIf { it != None }?.let(::digest),
                    JoinIdentity.encode(bytes("rosterKey", KEY)), id("phone"), num("scopeVersion"), digest(get("scopeDigest")),
                    items("active").map { member(Record(it, memberFields)) },
                    items("retired").map {
                        val row = Record(it, memberFields + "last" + "prefix")
                        Retired(member(row), row.num("last"), digest(row["prefix"]))
                    })
            }
        }
    }
}
