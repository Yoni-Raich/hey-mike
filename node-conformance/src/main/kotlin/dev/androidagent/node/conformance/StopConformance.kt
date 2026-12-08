/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.node.conformance

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckStop
import dev.androidagent.node.Delivery
import dev.androidagent.node.ForceStop
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stopping a run, and a stop the engine did not confirm. Spec: "Stop"; contract: `StopChat`, `CheckStop`, `ForceStop`, `StopAll`. */
abstract class StopConformance : NodeConformance() {
    /** A chat whose stop the engine did not confirm, with [queued] behind the run. */
    private suspend fun NodeHarness.unconfirmed(vararg queued: String): String {
        stopConfirms = false
        val chatId = newChat()
        start(chatId)
        for (text in queued) queue(chatId, text)
        accepted(StopChat(id(), chatId))
        quiet()
        return chatId
    }

    @Test
    fun `a confirmed stop - STOPPING, then STOPPED with stopConfirmed true and result STOPPED`() = runTest {
        val h = open()
        val chatId = h.newChat()
        h.start(chatId)
        val seen = record(h, chatId)
        h.accepted(StopChat(id(), chatId))
        h.quiet()

        assertTrue("The chat was seen STOPPING", seen.any { it.status() == ChatStatus.STOPPING && it.run.stage == RunStage.STOPPING })
        val after = h.chat(chatId)
        assertEquals(ChatStatus.STOPPED, after.status())
        assertEquals(true, after.run.stopConfirmed)
        assertEquals(RunResult.STOPPED, after.run.result)
        assertFalse(after.run.active)
        assertFalse(after.composer.canStop)
        assertFalse(after.replied("Finished"))
        h.quietAndConsistent()
    }

    @Test
    fun `stop on an idle chat is accepted and changes nothing`() = runTest {
        val h = open()
        val chatId = h.newChat()
        h.accepted(Submit(id(), chatId, "Hello"))
        h.quiet()
        val before = h.chat(chatId)
        val listBefore = h.node.state.value.chats

        h.accepted(StopChat(id(), chatId))
        h.quiet()
        assertEquals(before, h.chat(chatId))
        assertEquals(listBefore, h.node.state.value.chats)
        h.quietAndConsistent()
    }

    @Test
    fun `an unconfirmed stop - STOP_UNCONFIRMED, stage STOPPING, stopConfirmed false, no STEER offered, the queue does not start`() = runTest {
        val h = open()
        val chatId = h.unconfirmed("Waiting turn")
        val chat = h.chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, chat.status())
        assertEquals(RunStage.STOPPING, chat.run.stage)
        assertEquals(false, chat.run.stopConfirmed)
        assertFalse(Delivery.STEER in chat.composer.choices)
        assertTrue(chat.summary!!.needsYou)
        assertEquals(listOf("Waiting turn"), chat.queued.map { it.text })

        h.advance(60 * 60_000)
        h.quiet()
        val later = h.chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, later.status())
        assertEquals(listOf("Waiting turn"), later.queued.map { it.text })
        assertNull(later.user("Waiting turn"))
        h.quietAndConsistent()
    }

    @Test
    fun `CheckStop that is now confirmed ends it STOPPED`() = runTest {
        val h = open()
        val chatId = h.unconfirmed()
        h.stopConfirms = true
        h.accepted(CheckStop(id(), chatId))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(ChatStatus.STOPPED, after.status())
        assertEquals(RunResult.STOPPED, after.run.result)
        assertEquals(true, after.run.stopConfirmed)
        assertFalse(after.run.active)
        h.quietAndConsistent()
    }

    @Test
    fun `ForceStop ends it with result UNCERTAIN`() = runTest {
        val h = open()
        val chatId = h.unconfirmed()
        h.accepted(ForceStop(id(), chatId))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(RunResult.UNCERTAIN, after.run.result)
        assertFalse(after.run.active)
        assertNotEquals(RunStage.STOPPING, after.run.stage)
        assertNotEquals(ChatStatus.STOP_UNCONFIRMED, after.status())
        h.quietAndConsistent()
    }

    @Test
    fun `CheckStop and ForceStop with no unconfirmed stop are CONFLICT`() = runTest {
        val h = open()
        val chatId = h.newChat()
        assertEquals(RefusalCode.CONFLICT, h.refusal(CheckStop(id(), chatId)))
        assertEquals(RefusalCode.CONFLICT, h.refusal(ForceStop(id(), chatId)))

        h.start(chatId)
        assertEquals(RefusalCode.CONFLICT, h.refusal(CheckStop(id(), chatId)))
        assertEquals(RefusalCode.CONFLICT, h.refusal(ForceStop(id(), chatId)))
        h.quiet()
        val after = h.chat(chatId)
        assertTrue(after.replied("Finished"))
        assertEquals(RunResult.COMPLETED, after.run.result)
        h.quietAndConsistent()
    }

    @Test
    fun `StopAll stops every running chat and holds every queue`() = runTest {
        val h = open()
        val withQueue = h.newChat()
        h.start(withQueue)
        h.queue(withQueue, "Later")
        val plain = h.newChat()
        h.start(plain)
        val idle = h.newChat()
        val idleBefore = h.chat(idle)

        h.accepted(StopAll(id()))
        h.quiet()
        for (chatId in listOf(withQueue, plain)) {
            val chat = h.chat(chatId)
            assertFalse(chat.run.active)
            assertEquals(RunResult.STOPPED, chat.run.result)
            assertFalse(chat.replied("Finished"))
        }
        val held = h.chat(withQueue)
        assertTrue(held.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, held.queueHoldReason)
        assertTrue(held.queued.single().held)
        assertNull(held.user("Later"))
        assertEquals(ChatStatus.QUEUE_HELD, held.status())
        assertFalse(h.chat(plain).queueHeld)
        assertEquals(ChatStatus.STOPPED, h.chat(plain).status())
        assertEquals(idleBefore, h.chat(idle))
        h.quietAndConsistent()
    }
}
