/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncCbor.Bytes
import dev.androidagent.core.SyncCbor.Fields
import dev.androidagent.core.SyncCbor.Items
import dev.androidagent.core.SyncCbor.None
import dev.androidagent.core.SyncCbor.Num
import dev.androidagent.core.SyncCbor.Record
import dev.androidagent.core.SyncCbor.Text
import dev.androidagent.core.SyncCbor.Value
import dev.androidagent.core.SyncCbor.bytes
import dev.androidagent.core.SyncCbor.id
import dev.androidagent.core.SyncCbor.items
import dev.androidagent.core.SyncCbor.num
import dev.androidagent.core.SyncCbor.text
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * The bytes of `mike-sync/2`: a four-byte length, then one deterministic CBOR map. Nothing is
 * allocated for a frame before its length is known to be allowed. A frame that breaks a rule
 * throws [SyncFormatException] or [SyncRefused], and the connection must be closed.
 */
object SyncFrames {
    const val VERSION = 2L
    val AUTHENTICATED = SyncCbor.Limits(1 shl 20)
    /** Until both sides proved who they are. */
    val HANDSHAKE = SyncCbor.Limits(16 shl 10)
    const val MAX_CHANGES = 128
    const val MAX_IN_FLIGHT = 4
    const val MAX_BYTES_IN_FLIGHT = 2 shl 20

    fun write(out: OutputStream, frame: ByteArray, limits: SyncCbor.Limits) {
        if (frame.isEmpty() || frame.size > limits.bytes) throw SyncFormatException("Wrong size")
        for (shift in intArrayOf(24, 16, 8, 0)) out.write(frame.size ushr shift)
        out.write(frame)
        out.flush()
    }

    /** The next frame's bytes, or null when the peer closed between two frames. */
    fun read(input: InputStream, limits: SyncCbor.Limits): ByteArray? {
        var length = 0L
        for (i in 0 until 4) {
            val next = input.read()
            if (next < 0) { if (i == 0) return null else throw EOFException("Cut short") }
            length = (length shl 8) or next.toLong()
        }
        if (length == 0L || length > limits.bytes) throw SyncFormatException("Wrong size")
        val frame = ByteArray(length.toInt())
        var at = 0
        while (at < frame.size) {
            val count = input.read(frame, at, frame.size - at)
            if (count < 0) throw EOFException("Cut short")
            at += count
        }
        return frame
    }

    /** The last change of [origin] in a prefix without holes, and the digest of that prefix. */
    data class Position(val origin: String, val seq: Long, val prefix: String)
    data class Range(val origin: String, val first: Long, val last: Long)

    sealed interface Body { val type: String }
    /** [baseline] is null while both logs reach back to the first change. */
    data class Summary(val exchange: String, val baseline: String?, val applied: List<Position>, val state: String) : Body { override val type get() = "SUMMARY" }
    data class Want(val exchange: String, val ranges: List<Range>) : Body { override val type get() = "WANT" }
    data class Batch(val exchange: String, val batch: String, val changes: List<SyncSealed>) : Body { override val type get() = "BATCH" }
    data class Credit(val frame: Long) : Body { override val type get() = "CREDIT" }
    data class Applied(val exchange: String, val positions: List<Position>) : Body { override val type get() = "APPLIED" }
    data class NeedBase(val range: Range, val reason: String) : Body { override val type get() = "NEED_BASE" }
    data class Barrier(val exchange: String, val baseline: String?, val cut: List<Position>, val state: String) : Body { override val type get() = "BARRIER" }
    data class Match(val exchange: String, val baseline: String?, val cut: List<Position>, val state: String) : Body { override val type get() = "MATCH" }
    data class Changed(val positions: List<Position>) : Body { override val type get() = "CHANGED" }
    /** [code] is a short word. There is no free text, so nothing private can end up in it. */
    data class Error(val code: String, val about: String?, val retry: Retry) : Body { override val type get() = "ERROR" }
    enum class Retry { LATER, AFTER_REPAIR, NEVER }

    private fun word(value: String): String {
        if (value.length !in 1..32 || value.any { it !in 'a'..'z' && it != '_' }) throw SyncFormatException("Not a code")
        return value
    }

    private fun digest(value: Value) = JoinIdentity.encode(value.bytes(32))
    private fun optional(id: String?) = id?.let(SyncCbor::id) ?: None
    private fun optional(value: Value) = value.takeIf { it != None }?.id()
    private fun positions(list: List<Position>) =
        Items(ordered(list) { it.origin }.map { SyncCbor.list(SyncCbor.id(it.origin), Num(seq(it.seq)), SyncPrefix.digest(it.prefix)) })
    private fun positions(value: Value) = ordered(value.items().map {
        val row = tuple(it, 3)
        Position(row[0].id(), seq(row[1].num()), digest(row[2]))
    }) { it.origin }
    private fun range(it: Range) = check(it).let { SyncCbor.list(SyncCbor.id(it.origin), Num(seq(it.first)), Num(seq(it.last))) }
    private fun range(value: Value) = tuple(value, 3).let { check(Range(it[0].id(), seq(it[1].num()), seq(it[2].num()))) }
    private fun check(it: Range) = it.also { if (it.first > it.last) throw SyncFormatException("Empty range") }
    private fun seq(value: Long) = value.also { if (it < 1) throw SyncFormatException("Not a sequence number") }
    private fun tuple(value: Value, size: Int) = value.items().also { if (it.size != size) throw SyncFormatException("Wrong count") }
    /** One entry per origin, so a frame cannot say two things about one. */
    private fun <T> ordered(list: List<T>, key: (T) -> String) = list.also {
        if (it.zipWithNext().any { (a, b) -> key(a) >= key(b) }) throw SyncFormatException("Origins out of order")
    }

    internal fun encode(body: Body): Fields = Fields(when (body) {
        is Summary -> mapOf("exchangeId" to SyncCbor.id(body.exchange), "baselineId" to optional(body.baseline),
            "applied" to positions(body.applied), "state" to SyncPrefix.digest(body.state))
        is Want -> mapOf("exchangeId" to SyncCbor.id(body.exchange), "ranges" to Items(body.ranges.map(::range)))
        is Batch -> {
            if (body.changes.size !in 1..MAX_CHANGES) throw SyncFormatException("Wrong count")
            mapOf("exchangeId" to SyncCbor.id(body.exchange), "batchId" to SyncCbor.id(body.batch),
                "changes" to Items(body.changes.map { SyncCbor.list(Bytes(it.body), Bytes(it.proof)) }))
        }
        is Credit -> mapOf("frameNo" to Num(seq(body.frame)))
        is Applied -> mapOf("exchangeId" to SyncCbor.id(body.exchange), "positions" to positions(body.positions))
        is NeedBase -> mapOf("range" to range(body.range), "reason" to Text(word(body.reason)))
        is Barrier -> cut(body.exchange, body.baseline, body.cut, body.state)
        is Match -> cut(body.exchange, body.baseline, body.cut, body.state)
        is Changed -> mapOf("positions" to positions(body.positions))
        is Error -> mapOf("code" to Text(word(body.code)), "about" to optional(body.about), "retry" to Text(body.retry.name))
    })

    private fun cut(exchange: String, baseline: String?, cut: List<Position>, state: String) = mapOf(
        "exchangeId" to SyncCbor.id(exchange), "baselineId" to optional(baseline), "cut" to positions(cut), "state" to SyncPrefix.digest(state))

    internal fun decode(type: String, value: Value): Body {
        fun <T> cut(make: (String, String?, List<Position>, String) -> T) = Record(value, setOf("exchangeId", "baselineId", "cut", "state"))
            .run { make(id("exchangeId"), optional(get("baselineId")), positions(get("cut")), digest(get("state"))) }
        return when (type) {
            "SUMMARY" -> Record(value, setOf("exchangeId", "baselineId", "applied", "state"))
                .run { Summary(id("exchangeId"), optional(get("baselineId")), positions(get("applied")), digest(get("state"))) }
            "WANT" -> Record(value, setOf("exchangeId", "ranges")).run { Want(id("exchangeId"), items("ranges").map(::range)) }
            "BATCH" -> Record(value, setOf("exchangeId", "batchId", "changes")).run {
                val changes = items("changes")
                if (changes.size !in 1..MAX_CHANGES) throw SyncFormatException("Wrong count")
                Batch(id("exchangeId"), id("batchId"), changes.map {
                    val row = tuple(it, 2)
                    SyncSealed((row[0] as? Bytes)?.value ?: throw SyncFormatException("Not bytes"), row[1].bytes(64))
                })
            }
            "CREDIT" -> Record(value, setOf("frameNo")).run { Credit(seq(num("frameNo"))) }
            "APPLIED" -> Record(value, setOf("exchangeId", "positions")).run { Applied(id("exchangeId"), positions(get("positions"))) }
            "NEED_BASE" -> Record(value, setOf("range", "reason")).run { NeedBase(range(get("range")), word(text("reason"))) }
            "BARRIER" -> cut(::Barrier)
            "MATCH" -> cut(::Match)
            "CHANGED" -> Record(value, setOf("positions")).run { Changed(positions(get("positions"))) }
            "ERROR" -> Record(value, setOf("code", "about", "retry")).run {
                val retry = text("retry")
                Error(word(text("code")), optional(get("about")),
                    Retry.values().find { it.name == retry } ?: throw SyncFormatException("Unknown retry"))
            }
            else -> throw SyncFormatException("Unknown frame type")
        }
    }

    /** What both sides agreed on before the first data frame. It stays fixed for the connection. */
    data class Context(
        val session: String, val library: String, val link: String, val scopeVersion: Long, val rosterVersion: Long,
        val mine: String, val peer: String, val limits: SyncCbor.Limits = AUTHENTICATED,
        val inFlight: Int = MAX_IN_FLIGHT, val bytesInFlight: Int = MAX_BYTES_IN_FLIGHT,
    )

    class Frame(val number: Long, val replyTo: Long?, val body: Body)

    /**
     * One agreed connection after both sides are ready: numbers the frames, refuses a frame of
     * another session or direction, and keeps data within what the peer has room for. A frame
     * without data always goes, so a receipt or an error is never stuck behind a batch.
     */
    class Session(private val context: Context) {
        private var sent = 0L
        private var received = 0L
        // Data frames without credit: ours at the peer, and the peer's here.
        private val out = HashMap<Long, Int>()
        private val held = HashMap<Long, Int>()

        /** The bytes to write next, or null when a data frame must wait for [Credit]. */
        @Synchronized fun send(body: Body, replyTo: Long? = null): ByteArray? {
            val number = sent + 1
            val frame = SyncCbor.encode(Fields(mapOf(
                "version" to Num(VERSION), "type" to Text(body.type), "frameNo" to Num(number),
                "body" to encode(body),
            ) + identity(context.mine, context.peer) + (replyTo?.let { mapOf("replyTo" to Num(it)) } ?: emptyMap())))
            if (frame.size > context.limits.bytes) throw SyncFormatException("Wrong size")
            if (body is Credit) held.remove(body.frame) ?: throw IllegalArgumentException("No such data frame")
            if (body is Batch && !out.reserve(number, frame.size)) return null
            sent = number
            return frame
        }

        @Synchronized fun receive(bytes: ByteArray): Frame {
            val value = SyncCbor.decode(bytes, context.limits)
            val names = identity(context.peer, context.mine)
            val reply = (value as? Fields)?.values?.containsKey("replyTo") == true
            val row = Record(value, names.keys + setOf("version", "type", "frameNo", "body") + (if (reply) setOf("replyTo") else emptySet()))
            if (row.num("version") != VERSION) throw SyncFormatException("Unsupported version")
            if (names.any { (name, expected) -> row[name] != expected }) throw SyncRefused(SyncRefused.Why.PROOF, "Frame of another session")
            val number = row.num("frameNo")
            if (number != received + 1) throw SyncRefused(SyncRefused.Why.GAP, "Unexpected frame number")
            val answers = if (reply) row.num("replyTo") else null
            if (answers != null && answers !in 1..sent) throw SyncFormatException("Reply to nothing")
            val body = decode(row.text("type"), row["body"])
            if (body is Batch && !held.reserve(number, bytes.size)) throw SyncRefused(SyncRefused.Why.RULE, "More data than agreed")
            if (body is Credit) {
                if (body.frame > sent) throw SyncFormatException("Credit for nothing")
                out.remove(body.frame) // A repeat frees nothing twice.
            }
            received = number
            return Frame(number, answers, body)
        }

        private fun HashMap<Long, Int>.reserve(number: Long, size: Int): Boolean {
            if (this.size >= context.inFlight || values.sum() + size > context.bytesInFlight) return false
            put(number, size)
            return true
        }

        private fun identity(from: String, to: String): Map<String, Value> = mapOf(
            "sessionId" to SyncCbor.id(context.session), "libraryId" to SyncCbor.id(context.library),
            "scopeVersion" to Num(context.scopeVersion), "rosterVersion" to Num(context.rosterVersion),
            "linkId" to SyncCbor.id(context.link), "fromReplica" to SyncCbor.id(from), "toReplica" to SyncCbor.id(to))
    }
}
