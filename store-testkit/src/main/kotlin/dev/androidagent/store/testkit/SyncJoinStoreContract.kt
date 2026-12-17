/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.SyncJoin
import dev.androidagent.core.SyncJoin.Desktop
import dev.androidagent.core.SyncJoin.Phone
import dev.androidagent.core.SyncJoinStore
import dev.androidagent.core.SyncJoinStore.Entry
import dev.androidagent.core.SyncJoinStore.Event
import dev.androidagent.core.SyncJoinStore.Result
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/** Two independent SQLite stores per test. Drop a message after the sender commits. */
abstract class SyncJoinStoreContract {
    protected abstract fun open(name: String): SyncJoinStore
    protected abstract fun close(name: String)
    protected abstract fun execute(name: String, sql: String)

    @After fun release() {
        close("phone")
        close("pc")
    }

    private fun id() = UUID.randomUUID().toString()
    private fun key(version: Long = 1) = SyncJoin.Binding(id(), id(), "d".repeat(64), version)
    private suspend fun SyncJoinStore.advance(row: Entry, event: Event) = checkNotNull(apply(row, event))
    private fun incoming(request: SyncJoin.Request, now: Long = 10) =
        Event.Incoming(request, now, ticketVerified = request.command == SyncJoin.Command.PREPARE)

    @Test fun restartBothDatabasesAtEachDeliveryBoundary() = runBlocking {
        var phone = open("phone")
        var pc = open("pc")
        for (cut in 0..5) {
            val key = key(phone.roster().version)
            val id = key.invitationId
            var desktop = pc.offer(id, 100)
            var mobile = phone.advance(phone.scan(key), Event.Consent)
            var now = 10L
            suspend fun deliver(message: SyncJoin.Message): SyncJoin.Message? = when (message) {
                is SyncJoin.Request -> pc.advance(desktop, incoming(message, now)).also { desktop = it.entry }.send
                is SyncJoin.Reply -> phone.advance(mobile.entry, Event.Response(message)).also { mobile = it }.send
            }
            var msg = mobile.send
            repeat(cut) { msg = deliver(checkNotNull(msg)) }
            val lost = checkNotNull(msg)
            close("phone")
            close("pc")
            phone = open("phone")
            pc = open("pc")
            assertEquals(mobile.entry, phone.read(id))
            assertEquals(desktop, pc.read(id))
            val prior = mobile.entry
            val priorPc = desktop
            mobile = phone.recover().single { it.entry.state.invitationId == id }
            pc.recover()
            desktop = checkNotNull(pc.read(id))
            now = 200L
            assertEquals(SyncJoin.Request(key, SyncJoin.Command.STATUS), mobile.send)
            when (lost) {
                is SyncJoin.Request -> assertNull(pc.apply(priorPc, incoming(lost, now)))
                is SyncJoin.Reply -> assertNull(phone.apply(prior, Event.Response(lost)))
            }
            msg = mobile.send
            repeat(8) { msg = msg?.let { deliver(it) } }
            assertNull(msg)
            val p = phone.read(id)!!.state as Phone
            val w = pc.read(id)!!.state as Desktop
            if (cut == 0) {
                assertEquals(SyncJoin.PhonePhase.CLOSED, p.phase)
                assertEquals(SyncJoin.DesktopPhase.CLOSED, w.phase)
                assertEquals(1L, phone.roster().version)
            } else {
                assertEquals(SyncJoin.PhonePhase.ACTIVE, p.phase)
                assertEquals(SyncJoin.DesktopPhase.ACTIVE, w.phase)
                assertEquals(key, w.binding)
                assertEquals(key.rosterVersion + 1, phone.roster().version)
                val duplicate = pc.advance(desktop, incoming(SyncJoin.Request(key, SyncJoin.Command.ACTIVATE)))
                assertEquals(desktop, duplicate.entry)
                assertEquals(SyncJoin.Reply(key, SyncJoin.Receipt.ACTIVE), duplicate.send)
            }
            assertNull(phone.roster().reservedBy)
        }
    }

    @Test fun competingAdmissionsAndStaleConsent() = runBlocking {
        val store = open("phone")
        val scans = listOf(store.scan(key()), store.scan(key()))
        val results = scans.map { async { store.apply(it, Event.Consent) } }.awaitAll()
        val winner = results.filterNotNull().single().entry
        val loser = scans[results.indexOf(null)]
        assertEquals(winner.state.invitationId, store.roster().reservedBy)
        assertNull(store.apply(scans.first { it != loser }, Event.Consent))
        store.advance(winner, Event.Close)
        assertEquals(loser.state.invitationId, store.advance(loser, Event.Consent).entry.state.invitationId)
        assertEquals(loser.state.invitationId, store.roster().reservedBy)
    }

    @Test fun rollbackBetweenReservationAndJournalWrite() = runBlocking {
        val store = open("phone")
        val scan = store.scan(key())
        execute("phone", """CREATE TRIGGER fail_join BEFORE UPDATE ON sync_join_v2
            BEGIN SELECT RAISE(ABORT,'injected journal failure'); END""")
        val error = runCatching { store.apply(scan, Event.Consent) }.exceptionOrNull()
        assertTrue(error.toString(), error?.message?.contains("injected journal failure") == true)
        close("phone")
        val reopened = open("phone")
        assertEquals(SyncJoinStore.Roster(1), reopened.roster())
        assertEquals(scan, reopened.read(scan.state.invitationId))
        execute("phone", "DROP TRIGGER fail_join")
        assertTrue(reopened.advance(scan, Event.Consent).send is SyncJoin.Request)
    }

    @Test fun removalFencesAPendingJoinBeforeAndAfterRestart() = runBlocking {
        val store = open("phone")
        val first = key()
        var row = store.advance(store.scan(first), Event.Consent).entry
        for (receipt in listOf(SyncJoin.Receipt.PREPARED, SyncJoin.Receipt.COMMITTED, SyncJoin.Receipt.ACTIVE)) {
            row = store.advance(row, Event.Response(SyncJoin.Reply(first, receipt))).entry
        }
        val second = key(store.roster().version)
        val pending = store.advance(store.scan(second), Event.Consent).entry
        store.advance(row, Event.Close)
        assertNull(store.apply(pending, Event.Response(SyncJoin.Reply(second, SyncJoin.Receipt.PREPARED))))
        close("phone")
        val reopened = open("phone")
        val repair = reopened.recover().single { it.entry.state.invitationId == second.invitationId }
        assertTrue((repair.entry.state as Phone).needsRepair)
        assertNull(repair.send)
        assertNull(reopened.apply(pending, Event.Reconnect))
        reopened.advance(repair.entry, Event.Close)
        assertNull(reopened.roster().reservedBy)
    }

    @Test fun failedActivationDoesNotPublishANewRosterOrLoseTheReservation() = runBlocking {
        val store = open("phone")
        val key = key()
        var row = store.advance(store.scan(key), Event.Consent).entry
        for (receipt in listOf(SyncJoin.Receipt.PREPARED, SyncJoin.Receipt.COMMITTED)) {
            row = store.advance(row, Event.Response(SyncJoin.Reply(key, receipt))).entry
        }
        execute("phone", """CREATE TRIGGER fail_activation BEFORE UPDATE ON sync_join_v2
            BEGIN SELECT RAISE(ABORT,'injected activation failure'); END""")
        val reply = Event.Response(SyncJoin.Reply(key, SyncJoin.Receipt.ACTIVE))
        val error = runCatching { store.apply(row, reply) }.exceptionOrNull()
        assertTrue(error.toString(), error?.message?.contains("injected activation failure") == true)
        close("phone")
        val reopened = open("phone")
        assertEquals(SyncJoinStore.Roster(1, key.invitationId), reopened.roster())
        assertEquals(row, reopened.read(key.invitationId))
        execute("phone", "DROP TRIGGER fail_activation")
        val retry = reopened.recover().single()
        assertEquals(SyncJoin.Request(key, SyncJoin.Command.STATUS), retry.send)
        val active = reopened.advance(retry.entry, Event.Response(reply.reply.copy(status = true)))
        assertEquals(SyncJoin.Write.ENABLE_HANDSHAKE, active.entry.lastWrite)
        assertEquals(SyncJoinStore.Roster(2), reopened.roster())
        assertNull(reopened.apply(row, reply))
    }

    @Test fun closedAttemptAndPendingNoticeSurviveReopen() = runBlocking {
        val store = open("phone")
        val key = key()
        val prepared = store.advance(store.scan(key), Event.Consent)
        val committed = store.advance(prepared.entry, Event.Response(SyncJoin.Reply(key, SyncJoin.Receipt.PREPARED)))
        val closed = store.advance(committed.entry, Event.Close).entry
        assertEquals(SyncJoin.Write.REMOVE_MEMBER, closed.lastWrite)
        assertTrue(closed.noticePending)
        close("phone")
        val reopened = open("phone")
        assertEquals(Result(closed, null), reopened.recover().single())
        assertEquals(SyncJoinStore.Roster(2), reopened.roster())
        assertNull(reopened.apply(committed.entry, Event.Response(SyncJoin.Reply(key, SyncJoin.Receipt.COMMITTED))))
        assertTrue(runCatching { reopened.scan(key) }.isFailure)
        assertTrue(runCatching { reopened.scan(key.copy(invitationId = id())) }.isFailure)
        assertNull(reopened.apply(reopened.scan(key()), Event.Consent))
        assertFalse(reopened.advance(closed, Event.NoticeDelivered).entry.noticePending)
        assertNull(reopened.apply(closed, Event.NoticeDelivered))
        assertTrue(reopened.recover().none { it.entry.state.invitationId == key.invitationId })
    }

    @Test fun ticketBindingSurvivesExpiryAndRefusesAnotherJoin() = runBlocking {
        val store = open("pc")
        val key = key()
        val offered = store.offer(key.invitationId, 100)
        val request = SyncJoin.Request(key, SyncJoin.Command.PREPARE)
        val bound = store.advance(offered, incoming(request)).entry
        assertEquals(SyncJoin.Write.CONSUME_TICKET, bound.lastWrite)
        assertNull(store.apply(offered, Event.Expire(101)))
        close("pc")
        val reopened = open("pc")
        val recovered = reopened.recover().single().entry
        val other = request.copy(binding = key.copy(joinId = id()))
        assertEquals(Result(recovered, null), reopened.advance(recovered, incoming(other, 101)))
        val duplicate = reopened.advance(recovered, Event.Incoming(request, 101))
        assertEquals(recovered, duplicate.entry)
        assertEquals(SyncJoin.Reply(key, SyncJoin.Receipt.PREPARED), duplicate.send)
        assertTrue(runCatching { reopened.offer(key.invitationId, 200) }.isFailure)
    }
}
