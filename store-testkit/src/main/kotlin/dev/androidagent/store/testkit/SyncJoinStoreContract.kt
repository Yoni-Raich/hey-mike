/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.JoinIdentity
import dev.androidagent.core.SyncJoin
import dev.androidagent.core.SyncJoin.Desktop
import dev.androidagent.core.SyncJoin.Phone
import dev.androidagent.core.SyncJoinStore
import dev.androidagent.core.SyncJoinStore.Entry
import dev.androidagent.core.SyncJoinStore.Event
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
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
    private val generator = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }
    private val mobileKey = generator.generateKeyPair()
    private val desktopKey = generator.generateKeyPair()
    private val rosterKey = generator.generateKeyPair()
    private val proposals = mutableMapOf<String, JoinIdentity.Signed>()
    private val ticket = JoinIdentity.fresh()

    private fun member(key: java.security.PublicKey) = JoinIdentity.Member(id(), id(), id(), JoinIdentity.publicKey(key))

    private fun key(version: Long = 1, joinId: String = id()): SyncJoin.Binding {
        val p = JoinIdentity.Proposal(id(), joinId, id(), id(), member(mobileKey.public), member(desktopKey.public),
            JoinIdentity.publicKey(rosterKey.public), version, JoinIdentity.fresh(), 1, JoinIdentity.fresh(),
            JoinIdentity.fresh(), JoinIdentity.fresh(), JoinIdentity.fresh())
        proposals[p.invitation] = JoinIdentity.Signed(p, p.sign(JoinIdentity.Role.PHONE, mobileKey.private),
            p.sign(JoinIdentity.Role.PC, desktopKey.private), p.sign(JoinIdentity.Role.ROSTER, rosterKey.private))
        return p.binding()
    }

    private suspend fun SyncJoinStore.scan(key: SyncJoin.Binding): Entry {
        val signed = proposals.getValue(key.invitationId)
        return scan(signed.proposal, signed)
    }

    private suspend fun SyncJoinStore.offer(id: String, expires: Long): Entry {
        val signed = proposals.getValue(id)
        return offer(signed.proposal, signed, expires, ticket)
    }

    private suspend fun SyncJoinStore.advance(row: Entry, event: Event) = checkNotNull(apply(row, event))
    private fun incoming(row: Entry, request: SyncJoin.Request, now: Long = 10) =
        Event.Incoming(request, JoinIdentity.signMessage(request, row.challenge, row.signed.proposal, mobileKey.private),
            now, if (row.ticketHash != null && request.command == SyncJoin.Command.PREPARE) ticket else null)

    private fun response(row: Entry, reply: SyncJoin.Reply) = Event.Response(reply,
        JoinIdentity.signMessage(reply, row.challenge, row.signed.proposal, desktopKey.private))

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
                is SyncJoin.Request -> pc.advance(desktop, incoming(desktop, message, now)).also { desktop = it.entry }.send
                is SyncJoin.Reply -> phone.advance(mobile.entry, response(mobile.entry, message)).also { mobile = it }.send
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
                is SyncJoin.Request -> assertNull(pc.apply(priorPc, incoming(priorPc, lost, now)))
                is SyncJoin.Reply -> assertNull(phone.apply(prior, response(prior, lost)))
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
                val duplicate = pc.advance(desktop, incoming(desktop, SyncJoin.Request(key, SyncJoin.Command.ACTIVATE)))
                assertEquals(desktop.state, duplicate.entry.state)
                assertNotEquals(desktop.challenge, duplicate.entry.challenge)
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
            row = store.advance(row, response(row, SyncJoin.Reply(first, receipt))).entry
        }
        val second = key(store.roster().version)
        val pending = store.advance(store.scan(second), Event.Consent).entry
        store.advance(row, Event.Close)
        assertNull(store.apply(pending, response(pending, SyncJoin.Reply(second, SyncJoin.Receipt.PREPARED))))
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
            row = store.advance(row, response(row, SyncJoin.Reply(key, receipt))).entry
        }
        execute("phone", """CREATE TRIGGER fail_activation BEFORE UPDATE ON sync_join_v2
            BEGIN SELECT RAISE(ABORT,'injected activation failure'); END""")
        val reply = response(row, SyncJoin.Reply(key, SyncJoin.Receipt.ACTIVE))
        val error = runCatching { store.apply(row, reply) }.exceptionOrNull()
        assertTrue(error.toString(), error?.message?.contains("injected activation failure") == true)
        close("phone")
        val reopened = open("phone")
        assertEquals(SyncJoinStore.Roster(1, key.invitationId), reopened.roster())
        assertEquals(row, reopened.read(key.invitationId))
        execute("phone", "DROP TRIGGER fail_activation")
        val retry = reopened.recover().single()
        assertEquals(SyncJoin.Request(key, SyncJoin.Command.STATUS), retry.send)
        val active = reopened.advance(retry.entry, response(retry.entry, reply.reply.copy(status = true)))
        assertEquals(SyncJoin.Write.ENABLE_HANDSHAKE, active.entry.lastWrite)
        assertEquals(SyncJoinStore.Roster(2), reopened.roster())
        assertNull(reopened.apply(row, reply))
    }

    @Test fun closedAttemptAndPendingNoticeSurviveReopen() = runBlocking {
        val store = open("phone")
        val key = key()
        val prepared = store.advance(store.scan(key), Event.Consent)
        val committed = store.advance(prepared.entry, response(prepared.entry, SyncJoin.Reply(key, SyncJoin.Receipt.PREPARED)))
        val closed = store.advance(committed.entry, Event.Close).entry
        assertEquals(SyncJoin.Write.REMOVE_MEMBER, closed.lastWrite)
        assertTrue(closed.noticePending)
        close("phone")
        val reopened = open("phone")
        val recovered = reopened.recover().single().entry
        assertEquals(closed.state, recovered.state)
        assertNotEquals(closed.challenge, recovered.challenge)
        assertEquals(SyncJoinStore.Roster(2), reopened.roster())
        assertNull(reopened.apply(committed.entry, response(committed.entry, SyncJoin.Reply(key, SyncJoin.Receipt.COMMITTED))))
        assertTrue(runCatching { reopened.scan(key) }.isFailure)
        assertTrue(runCatching { reopened.scan(key(joinId = key.joinId)) }.isFailure)
        assertNull(reopened.apply(reopened.scan(key()), Event.Consent))
        val notice = Event.NoticeDelivered(JoinIdentity.signNoticeReceipt(recovered, desktopKey.private))
        assertNull(reopened.apply(recovered, Event.NoticeDelivered(JoinIdentity.signNoticeReceipt(closed, desktopKey.private))))
        assertFalse(reopened.advance(recovered, notice).entry.noticePending)
        assertNull(reopened.apply(recovered, notice))
        assertTrue(reopened.recover().none { it.entry.state.invitationId == key.invitationId })
    }

    @Test fun damagedSavedSignatureBlocksConsentAndRecovery() = runBlocking {
        val store = open("phone")
        val row = store.scan(key())
        // Base64 test data, generated locally. Keep the JSON and the public keys intact.
        execute("phone", "UPDATE sync_join_v2 SET journal=replace(journal,'${row.signed.pc}','bad')")
        val damaged = checkNotNull(store.read(row.state.invitationId))
        assertEquals("bad", damaged.signed.pc)
        assertNull(store.apply(damaged, Event.Consent))
        close("phone")
        val reopened = open("phone")
        assertTrue(runCatching { reopened.recover() }.exceptionOrNull() is IllegalStateException)
        assertEquals(SyncJoinStore.Roster(1), reopened.roster())
        assertEquals(damaged, reopened.read(row.state.invitationId))
    }

    @Test fun onlyOneValidPrepareCanConsumeTheInvitation() = runBlocking {
        val store = open("pc")
        val key = key()
        val signed = proposals.getValue(key.invitationId)
        assertTrue(runCatching { store.offer(signed.proposal.copy(scopeVersion = 2), signed, 100, ticket) }.isFailure)
        assertNull(store.read(key.invitationId))
        val entry = store.offer(key.invitationId, 100)
        val msg = SyncJoin.Request(key, SyncJoin.Command.PREPARE)
        val good = incoming(entry, msg)
        assertNull(store.apply(entry, Event.Incoming(msg, good.proof, 5, JoinIdentity.fresh())))
        assertNull(store.apply(entry, Event.Incoming(msg, good.proof, 5)))
        val wrong = JoinIdentity.signMessage(msg, entry.challenge, signed.proposal, desktopKey.private)
        assertNull(store.apply(entry, Event.Incoming(msg, wrong, 5, ticket)))
        assertEquals(entry, store.read(key.invitationId))
        assertFalse(entry.toString().contains(ticket))
        val results = List(2) { async { store.apply(entry, good) } }.awaitAll()
        val winner = results.filterNotNull().single().entry
        assertEquals(winner, store.read(key.invitationId))
        assertNull(winner.ticketHash)
        assertNull(store.apply(winner, good))
    }

    @Test fun ticketBindingSurvivesExpiryAndRefusesAnotherJoin() = runBlocking {
        val store = open("pc")
        val key = key()
        val offered = store.offer(key.invitationId, 100)
        val request = SyncJoin.Request(key, SyncJoin.Command.PREPARE)
        val first = incoming(offered, request)
        val bound = store.advance(offered, first).entry
        assertNull(bound.ticketHash)
        assertNull(store.apply(bound, first))
        assertEquals(SyncJoin.Write.CONSUME_TICKET, bound.lastWrite)
        assertNull(store.apply(offered, Event.Expire(101)))
        close("pc")
        val reopened = open("pc")
        val recovered = reopened.recover().single().entry
        val other = request.copy(binding = key.copy(joinId = id()))
        assertNull(reopened.apply(recovered, Event.Incoming(other, first.proof, 101)))
        assertNull(reopened.apply(recovered, first))
        val duplicate = reopened.advance(recovered, incoming(recovered, request, 101))
        assertEquals(recovered.state, duplicate.entry.state)
        assertNotEquals(recovered.challenge, duplicate.entry.challenge)
        assertEquals(SyncJoin.Reply(key, SyncJoin.Receipt.PREPARED), duplicate.send)
        assertTrue(runCatching { reopened.offer(key.invitationId, 200) }.isFailure)
    }
}
