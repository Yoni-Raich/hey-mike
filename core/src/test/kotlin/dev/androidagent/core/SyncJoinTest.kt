/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncJoin.Binding
import dev.androidagent.core.SyncJoin.Command
import dev.androidagent.core.SyncJoin.Desktop
import dev.androidagent.core.SyncJoin.DesktopPhase
import dev.androidagent.core.SyncJoin.Message
import dev.androidagent.core.SyncJoin.Phone
import dev.androidagent.core.SyncJoin.PhonePhase
import dev.androidagent.core.SyncJoin.Receipt
import dev.androidagent.core.SyncJoin.Reply
import dev.androidagent.core.SyncJoin.Request
import dev.androidagent.core.SyncJoin.Step
import dev.androidagent.core.SyncJoin.Write
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SyncJoinTest {
    private val key = Binding("00000000-0000-0000-0000-000000000001",
        "00000000-0000-0000-0000-000000000002", "a".repeat(64), 7)
    private val offer = Desktop(key.invitationId, expiresAtMs = 180_000)
    private val prepare = Request(key, Command.PREPARE)

    // A saved journal survives a restart. Messages in flight do not. Record side effects separately.
    private class Journal<S>(var saved: S) {
        val writes = mutableListOf<Write>()
        fun commit(step: Step<S>): Message? {
            saved = step.next
            if (step.write != Write.NONE) writes.add(step.write)
            return step.send
        }
    }

    private inner class Pairing {
        val phone = Journal(Phone(key))
        val pc = Journal(offer)
        var now = 1L

        fun consent() = phone.commit(phone.saved.consent(phone.saved.epoch, key.rosterVersion))

        fun deliver(message: Message): Message? = when (message) {
            is Request -> pc.commit(pc.saved.receive(pc.saved.epoch, message, now,
                ticketVerified = message.command == Command.PREPARE && pc.saved.phase == DesktopPhase.OFFERED))
            is Reply -> phone.commit(phone.saved.receive(phone.saved.epoch, message))
        }

        fun reconnect(restartPhone: Boolean, restartPc: Boolean): Message? {
            if (restartPhone) phone.saved = Json.decodeFromString<Phone>(Json.encodeToString(phone.saved))
            if (restartPc) pc.saved = Json.decodeFromString<Desktop>(Json.encodeToString(pc.saved))
            now += 200_000 // past ticket expiry
            pc.commit(pc.saved.resume(restartPc))
            return phone.commit(phone.saved.resume())
        }

        fun finish(first: Message?) {
            var message = first
            repeat(12) { message = deliver(message ?: return) }
            fail("Join did not settle")
        }

        fun assertJoinedOnce() {
            assertEquals(PhonePhase.ACTIVE, phone.saved.phase)
            assertEquals(DesktopPhase.ACTIVE, pc.saved.phase)
            assertEquals(key, pc.saved.binding)
            assertEquals(listOf(Write.RESERVE_ROSTER, Write.COMMIT_PENDING, Write.RECORD_ACTIVATION,
                Write.ENABLE_HANDSHAKE), phone.writes)
            assertEquals(listOf(Write.CONSUME_TICKET, Write.COMMIT_PENDING, Write.ENABLE_HANDSHAKE), pc.writes)
        }
    }

    @Test fun normalJoinOnlyEnablesHandshakeAfterTheLastReceipt() = with(Pairing()) {
        var msg = consent()
        for (i in 0..5) {
            assertFalse(phone.writes.contains(Write.ENABLE_HANDSHAKE))
            if (i < 5) assertFalse(pc.writes.contains(Write.ENABLE_HANDSHAKE))
            msg = deliver(checkNotNull(msg))
        }
        assertNull(msg)
        assertJoinedOnce()
    }

    @Test fun loseEachMessageAndRestartEitherOrBothSides() {
        for (lost in 0..5) for (restart in 0..3) with(Pairing()) {
            var msg = consent()
            repeat(lost) { msg = deliver(checkNotNull(msg)) }
            val stale = checkNotNull(msg)
            val query = reconnect(restart and 1 != 0, restart and 2 != 0)
            assertEquals(Request(key, Command.STATUS), query)
            when (stale) {
                is Request -> assertEquals(Step(pc.saved), pc.saved.receive(0, stale, now, true))
                is Reply -> assertEquals(Step(phone.saved), phone.saved.receive(0, stale))
            }
            finish(query)
            if (lost == 0) {
                assertEquals(PhonePhase.CLOSED, phone.saved.phase)
                assertEquals(DesktopPhase.CLOSED, pc.saved.phase)
                assertEquals(listOf(Write.RESERVE_ROSTER, Write.CANCEL_RESERVATION), phone.writes)
                assertEquals(listOf(Write.INVALIDATE_TICKET), pc.writes)
                assertNull(deliver(prepare))
            } else assertJoinedOnce()
        }
    }

    @Test fun duplicatePacketsAndRepeatedLostStatusDoNotRepeatWrites() = with(Pairing()) {
        val firstReply = checkNotNull(deliver(checkNotNull(consent())))
        assertEquals(firstReply, deliver(prepare))
        val commit = checkNotNull(deliver(firstReply))
        assertNull(deliver(firstReply))
        val committed = checkNotNull(deliver(commit))
        assertEquals(committed, deliver(commit))
        val activate = checkNotNull(deliver(committed))
        assertNull(deliver(firstReply))
        assertNull(deliver(committed))
        val active = checkNotNull(deliver(activate))
        assertEquals(active, deliver(activate))
        val lostStatus = checkNotNull(deliver(checkNotNull(reconnect(true, false))))
        val next = reconnect(false, true)
        assertEquals(Step(phone.saved), phone.saved.receive(1, lostStatus as Reply))
        finish(next)
        assertNull(deliver(active))
        assertNull(reconnect(true, true))
        assertJoinedOnce()
    }

    @Test fun consentExpiryAndRestartProtectTheSingleUseTicket() {
        val checking = Phone(key)
        assertEquals(Step(checking), checking.consent(0, 8))
        assertEquals(Step(checking), checking.consent(1, 7))
        assertEquals(Step(offer), offer.receive(0, prepare, 1))
        assertEquals(Step(offer), offer.receive(0, Request(key, Command.COMMIT), 1, true))
        val expired = offer.expire(0, 180_000)
        assertEquals(Write.INVALIDATE_TICKET, expired.write)
        assertEquals(expired, offer.receive(0, prepare, 180_000, true))
        assertEquals(expired, offer.resume(restarted = true))
        val moved = offer.resume(restarted = false).next
        assertEquals(Step(moved), moved.expire(0, 180_000))
        val saved = offer.receive(0, prepare, 179_999, true).next
        assertEquals(Step(saved), saved.expire(0, 180_000))
        assertEquals(Step(saved), saved.receive(0, Request(key, Command.ACTIVATE), 1))
    }

    @Test fun repeatedStatusInSameSessionCannotResendOrLookLikeRollback() = with(Pairing()) {
        val prepared = checkNotNull(deliver(checkNotNull(consent())))
        val lostCommit = deliver(prepared)
        val status = checkNotNull(deliver(checkNotNull(reconnect(true, true))))
        assertNull(deliver(prepared))
        val retry = checkNotNull(deliver(status))
        assertEquals(lostCommit, retry)
        assertNull(deliver(status))
        val activate = checkNotNull(deliver(checkNotNull(deliver(retry))))
        assertNull(deliver(status))
        assertFalse(phone.saved.needsRepair)
        finish(activate)
        assertJoinedOnce()
    }

    @Test fun absentPreparationFencesEvenAnUnexpiredDelayedTicket() {
        val waiting = Phone(key).consent(0, 7).next.resume()
        val missing = offer.receive(0, waiting.send as Request, 5)
        assertEquals(Write.INVALIDATE_TICKET, missing.write)
        assertEquals(Step(missing.next), missing.next.receive(0, prepare, 6, true))
        val closed = waiting.next.receive(1, missing.send as Reply)
        assertEquals(Write.CANCEL_RESERVATION, closed.write)
        assertEquals(PhonePhase.CLOSED, closed.next.phase)
    }

    @Test fun delayedSuccessAfterPhoneCancellationNeverReopensAnAttempt() {
        for (cut in 0..6) with(Pairing()) {
            var msg = consent()
            repeat(cut) { msg = deliver(checkNotNull(msg)) }
            phone.commit(phone.saved.close())
            val closed = phone.saved
            assertEquals(if (cut < 2) Write.CANCEL_RESERVATION else Write.REMOVE_MEMBER, phone.writes.last())
            assertEquals(PhonePhase.CLOSED, closed.phase)
            for (receipt in Receipt.entries) assertEquals(Step(closed), closed.receive(0, Reply(key, receipt)))
            assertEquals(Step(closed), closed.resume())
            assertEquals(Step(closed), closed.close())
            assertEquals(Step(closed), closed.consent(0, 7))
        }
    }

    @Test fun pcLeavesAfterBindingAndReturnsOnlyTheClosedReceipt() = with(Pairing()) {
        val prepared = checkNotNull(deliver(checkNotNull(consent())))
        val commit = checkNotNull(deliver(prepared))
        pc.commit(pc.saved.close())
        assertEquals(Write.LEAVE, pc.writes.last())
        for (command in Command.entries) {
            assertEquals(Reply(key, Receipt.CLOSED, command == Command.STATUS), deliver(Request(key, command)))
        }
        finish(commit)
        assertEquals(Write.REMOVE_MEMBER, phone.writes.last())
        assertEquals(PhonePhase.CLOSED, phone.saved.phase)
        assertEquals(listOf(Write.CONSUME_TICKET, Write.LEAVE), pc.writes)
    }

    @Test fun differentProposalGetsNoReceiptAndCannotAdvanceEitherSide() {
        val pc = offer.receive(0, prepare, 1, true).next
        val phone = Phone(key).consent(0, 7).next
        val other = key.copy(joinId = "00000000-0000-0000-0000-000000000003")
        assertEquals(Step(phone), phone.receive(0, Reply(other, Receipt.PREPARED)))
        for (wrong in listOf(other, key.copy(proposalDigest = "b".repeat(64)),
            key.copy(rosterVersion = 8), key.copy(invitationId = other.joinId))) {
            for (command in Command.entries) assertEquals(Step(pc), pc.receive(0, Request(wrong, command), 2, true))
            if (wrong != other) assertTrue(phone.receive(0, Reply(wrong, Receipt.PREPARED)).next.needsRepair)
        }
    }

    @Test fun missingCommitOrImpossibleStatusBlocksUntilExplicitRemoval() {
        for ((phase, receipt) in listOf(
            PhonePhase.PREPARED to Receipt.COMMITTED, PhonePhase.COMMITTED to Receipt.ABSENT,
            PhonePhase.COMMITTED to Receipt.ACTIVE, PhonePhase.ACTIVATING to Receipt.PREPARED,
            PhonePhase.ACTIVATING to Receipt.ABSENT,
        )) {
            val waiting = Phone(key, phase).resume().next
            val step = waiting.receive(waiting.epoch, Reply(key, receipt, status = true))
            assertTrue(step.next.needsRepair)
            assertNull(step.send)
            val restored = Json.decodeFromString<Phone>(Json.encodeToString(step.next))
            assertEquals(Step(restored), restored.resume())
            assertEquals(Step(restored), restored.receive(restored.epoch, Reply(key, Receipt.ACTIVE)))
            assertEquals(Write.REMOVE_MEMBER, restored.close().write)
            assertEquals(PhonePhase.CLOSED, restored.close().next.phase)
        }
    }
}
