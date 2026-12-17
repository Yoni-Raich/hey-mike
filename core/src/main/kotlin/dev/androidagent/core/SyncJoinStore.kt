/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncJoin.Desktop
import dev.androidagent.core.SyncJoin.Phone
import dev.androidagent.core.SyncJoin.State
import dev.androidagent.core.SyncJoin.Step
import dev.androidagent.core.SyncJoin.Write
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * One profile per database. The coordinator serializes admissions for its one library.
 * Only verified peer events reach the reducer. Private keys stay with the adapter.
 */
abstract class SyncJoinStore {
    companion object {
        // Keep closed rows and both unique keys. A replay must not open a new attempt.
        val schema = listOf(
            """CREATE TABLE IF NOT EXISTS sync_join_v2(
               invitation TEXT PRIMARY KEY NOT NULL, join_id TEXT UNIQUE, journal TEXT NOT NULL)""",
            """CREATE TABLE IF NOT EXISTS sync_join_roster_v2(
               id INTEGER PRIMARY KEY CHECK(id=1), roster TEXT NOT NULL)""",
            """INSERT OR IGNORE INTO sync_join_roster_v2(id,roster)
               SELECT 1,'{"version":1}' WHERE NOT EXISTS(SELECT 1 FROM sync_join_v2)""",
        )
    }

    protected interface Sql {
        fun column(sql: String, vararg args: String): List<String>
        fun execute(sql: String, vararg args: String)
    }

    /** The block runs on one connection under the store lock. Return only after commit. */
    protected abstract suspend fun <T> atomic(block: Sql.() -> T): T

    @Serializable
    data class Roster(val version: Long, val reservedBy: String? = null) {
        init { require(version > 0) }
    }

    @Serializable
    data class Entry(
        val state: State,
        val signed: JoinIdentity.Signed,
        val challenge: String,
        val ticketHash: String? = null,
        val revision: Long = 1,
        val lastWrite: Write = Write.NONE,
        val noticePending: Boolean = false,
    ) {
        init {
            require(revision > 0)
            require(state.invitationId == signed.proposal.invitation)
            require(state.binding == null || state.binding == signed.proposal.binding())
            require((ticketHash != null) == (state is Desktop && state.phase == SyncJoin.DesktopPhase.OFFERED))
        }
    }

    /** Send only while [entry] is still current, using the verified connection for this attempt. */
    data class Result(val entry: Entry, val send: SyncJoin.Message?)

    sealed interface Event {
        data object Consent : Event
        data object Close : Event
        data object Reconnect : Event
        class NoticeDelivered(val proof: String) : Event
        data class Expire(val nowMs: Long) : Event
        class Response(val reply: SyncJoin.Reply, val proof: String) : Event
        // No generated toString containing the ticket. The adapter supplies the local time.
        class Incoming(val request: SyncJoin.Request, val proof: String, val nowMs: Long, val ticket: String? = null) : Event
    }

    suspend fun roster(): Roster = atomic { readRoster() }
    suspend fun read(invitation: String): Entry? = atomic { find(invitation) }

    /** expected must come from local consent, the pinned exchange and the trusted roster. */
    suspend fun scan(expected: JoinIdentity.Proposal, signed: JoinIdentity.Signed): Entry {
        require(signed.verify(expected)) { "Invalid join proof" }
        return create(Entry(Phone(expected.binding()), signed, JoinIdentity.fresh()))
    }

    /** Register the locally issued invitation after both proofs, before accepting PREPARE. */
    suspend fun offer(expected: JoinIdentity.Proposal, signed: JoinIdentity.Signed, expiresAtMs: Long, ticket: String): Entry {
        require(signed.verify(expected)) { "Invalid join proof" }
        return create(Entry(Desktop(expected.invitation, expiresAtMs), signed, JoinIdentity.fresh(),
            JoinIdentity.ticketHash(ticket)))
    }

    private suspend fun create(entry: Entry) = atomic {
        execute("INSERT INTO sync_join_v2(invitation,join_id,journal) VALUES(?,?,?)",
            entry.state.invitationId, entry.signed.proposal.join, Json.encodeToString(entry))
        entry
    }

    /**
     * Call once when taking ownership after process start, before accepting callbacks.
     * Keep closed notices until acknowledged. Never put a ticket or an old reply in an outbox.
     */
    suspend fun recover(): List<Result> = atomic {
        val roster = readRoster()
        column("SELECT journal FROM sync_join_v2 ORDER BY invitation").mapNotNull { json ->
            val entry = Json.decodeFromString<Entry>(json)
            check(entry.signed.verify(entry.signed.proposal)) { "Invalid saved join proof" }
            val step = when (val state = entry.state) {
                is Phone -> if (state.phase in pending && !roster.owns(state)) {
                    // Another PC was removed. The old proposal can no longer authorize admission.
                    Step(state.copy(needsRepair = true, awaitingStatus = false))
                } else state.resume()
                is Desktop -> state.resume(restarted = true)
            }
            if (step.next == entry.state && !entry.noticePending && (entry.state as? Phone)?.needsRepair != true)
                null
            else save(entry, step, rotate = entry.noticePending)
        }
    }

    /** Use the entry captured by the worker. A null result fences stale or competing work. */
    suspend fun apply(expected: Entry, event: Event): Result? {
        // Verify outside the write lock. The full entry comparison below fences concurrent use.
        val proposal = expected.signed.proposal
        if (!expected.signed.verify(proposal)) return null
        val verified = when (event) {
            is Event.NoticeDelivered -> JoinIdentity.verifyNotice(expected, event.proof)
            is Event.Response -> JoinIdentity.verifyMessage(event.reply, expected.challenge, proposal, event.proof)
            is Event.Incoming -> JoinIdentity.verifyMessage(event.request, expected.challenge, proposal, event.proof)
            else -> true
        }
        if (!verified) return null
        return atomic { advance(expected, event) }
    }

    private fun Sql.advance(expected: Entry, event: Event): Result? {
        val entry = find(expected.state.invitationId) ?: return null
        if (entry != expected) return null
        if (event is Event.NoticeDelivered) {
            if (!entry.noticePending) return null
            return update(entry.copy(revision = entry.revision + 1, noticePending = false, challenge = JoinIdentity.fresh()), null)
        }
        val step = when (val state = entry.state) {
            is Phone -> {
                val roster = readRoster()
                if (event != Event.Close && state.phase in pending && !roster.owns(state))
                    return null
                when (event) {
                    Event.Consent -> {
                        if (roster.reservedBy != null || roster.version != state.binding.rosterVersion)
                            return null
                        state.consent(state.epoch, roster.version)
                    }
                    is Event.Response -> state.receive(state.epoch, event.reply)
                    Event.Reconnect -> state.resume()
                    Event.Close -> state.close()
                    else -> return null
                }
            }
            is Desktop -> when (event) {
                is Event.Incoming -> {
                    val preparing = event.request.command == SyncJoin.Command.PREPARE &&
                        state.phase == SyncJoin.DesktopPhase.OFFERED
                    if (preparing && !JoinIdentity.matchesTicket(event.ticket, entry.ticketHash)) return null
                    state.receive(state.epoch, event.request, event.nowMs, preparing)
                }
                is Event.Expire -> state.expire(state.epoch, event.nowMs)
                Event.Reconnect -> state.resume(restarted = false)
                Event.Close -> state.close()
                else -> return null
            }
        }
        return save(entry, step, rotate = step.send != null)
    }

    private val pending = setOf(SyncJoin.PhonePhase.PREPARED, SyncJoin.PhonePhase.COMMITTED, SyncJoin.PhonePhase.ACTIVATING)

    private fun Roster.owns(state: Phone) =
        reservedBy == state.invitationId && version == state.binding.rosterVersion

    private fun Sql.find(id: String): Entry? =
        column("SELECT journal FROM sync_join_v2 WHERE invitation=?", id).singleOrNull()?.let {
            Json.decodeFromString<Entry>(it).also { row -> check(row.state.invitationId == id) }
        }

    private fun Sql.readRoster(): Roster =
        Json.decodeFromString(column("SELECT roster FROM sync_join_roster_v2 WHERE id=1").single())

    private fun Sql.save(before: Entry, step: Step<State>, rotate: Boolean = false): Result {
        if (before.state == step.next && !rotate) return Result(before, step.send)
        if (before.state is Phone) {
            val id = before.state.invitationId
            val roster = readRoster()
            val next = when (step.write) {
                Write.RESERVE_ROSTER -> roster.copy(reservedBy = id)
                Write.CANCEL_RESERVATION -> roster.copy(reservedBy = roster.reservedBy?.takeUnless { it == id })
                Write.ENABLE_HANDSHAKE, Write.REMOVE_MEMBER ->
                    Roster(roster.version + 1, roster.reservedBy?.takeUnless { it == id })
                else -> roster
            }
            if (next != roster) execute("UPDATE sync_join_roster_v2 SET roster=? WHERE id=1", Json.encodeToString(next))
        }
        val notice = before.noticePending || step.write == Write.LEAVE || step.write == Write.REMOVE_MEMBER ||
            step.write == Write.CANCEL_RESERVATION
        val write = if (step.write == Write.NONE) before.lastWrite else step.write
        val ticket = before.ticketHash.takeIf { (step.next as? Desktop)?.phase == SyncJoin.DesktopPhase.OFFERED }
        return update(before.copy(state = step.next, revision = before.revision + 1, challenge = JoinIdentity.fresh(),
            ticketHash = ticket, lastWrite = write, noticePending = notice), step.send)
    }

    private fun Sql.update(entry: Entry, message: SyncJoin.Message?): Result {
        execute("UPDATE sync_join_v2 SET journal=? WHERE invitation=?",
            Json.encodeToString(entry), entry.state.invitationId)
        return Result(entry, message)
    }
}
