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

import dev.androidagent.node.ChatState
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stopping a run, and a stop the engine did not confirm. Spec: "Stop"; contract: `StopChat`, `CheckStop`, `ForceStop`, `StopAll`. */
abstract class StopConformance : NodeConformance() {
    /**
     * A chat whose stop the engine did not confirm, with [queued] behind the run. The stop holds
     * the queued turns from the moment it is accepted.
     */
    private suspend fun NodeHarness.unconfirmed(vararg queued: String): String {
        stopConfirms = false
        val chatId = newChat()
        start(chatId)
        for (text in queued) queue(chatId, text)
        accepted(StopChat(id(), chatId))
        if (queued.isNotEmpty()) assertHeldByStop(this, chat(chatId), *queued)
        quiet()
        return chatId
    }

    /** Spec, "Stop": stopping a chat first holds its queued turns. The chat's queue is held with STOPPED, every item held, here and in `NodeState.queue`. */
    private fun assertHeldByStop(h: NodeHarness, chat: ChatState, vararg texts: String) {
        assertTrue("The stop holds the queue of ${chat.chatId}", chat.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, chat.queueHoldReason)
        assertEquals(texts.toList(), chat.queued.map { it.text })
        assertTrue(chat.queued.all { it.held })
        for (text in texts) assertNull("$text has not started", chat.user(text))
        val listed = h.node.state.value.queue.filter { it.chatId == chat.chatId }
        if (listed.isNotEmpty()) assertTrue(listed.all { it.held })
    }

    @Test
    fun `a confirmed stop - STOPPING, then STOPPED with stopConfirmed true and result STOPPED`() = nodeTest { h ->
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

        // With a queued turn the stop holds it from the moment it is accepted, while it stops and after.
        val withQueue = h.newChat()
        h.start(withQueue)
        h.queue(withQueue, "Later")
        val seenQueued = record(h, withQueue)
        h.accepted(StopChat(id(), withQueue))
        assertHeldByStop(h, h.chat(withQueue), "Later")
        h.quiet()
        val stopping = seenQueued.filter { it.run.stage == RunStage.STOPPING }
        assertTrue("The chat with a queued turn was seen stopping", stopping.isNotEmpty())
        for (state in stopping) {
            assertHeldByStop(h, state, "Later")
            // A held queue is declared before STOPPING, so it is what the chat shows.
            assertEquals(ChatStatus.QUEUE_HELD, state.status())
        }
        val held = h.chat(withQueue)
        assertEquals(RunResult.STOPPED, held.run.result)
        assertEquals(true, held.run.stopConfirmed)
        assertHeldByStop(h, held, "Later")
        assertEquals(ChatStatus.QUEUE_HELD, held.status())
    }

    @Test
    fun `stop on an idle chat is accepted and changes nothing`() = nodeTest { h ->
        val chatId = h.newChat()
        h.accepted(Submit(id(), chatId, "Hello"))
        h.quiet()
        val before = h.chat(chatId)
        val listBefore = h.node.state.value.chats

        h.accepted(StopChat(id(), chatId))
        h.quiet()
        assertEquals(before, h.chat(chatId))
        assertEquals(listBefore, h.node.state.value.chats)
    }

    @Test
    fun `an unconfirmed stop - STOP_UNCONFIRMED, stage STOPPING, stopConfirmed false, no STEER offered, the queue does not start`() = nodeTest { h ->
        val chatId = h.unconfirmed("Waiting turn")
        val chat = h.chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, chat.status())
        assertEquals(RunStage.STOPPING, chat.run.stage)
        assertEquals(false, chat.run.stopConfirmed)
        assertFalse(Delivery.STEER in chat.composer.choices)
        assertTrue(chat.summary!!.needsYou)
        assertHeldByStop(h, chat, "Waiting turn")

        // A turn queued while the stop is unconfirmed joins the hold.
        h.queue(chatId, "Queued later")
        assertHeldByStop(h, h.chat(chatId), "Waiting turn", "Queued later")

        h.advance(60 * 60_000)
        h.quiet()
        val later = h.chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, later.status())
        assertHeldByStop(h, later, "Waiting turn", "Queued later")
        assertNull(later.user("Queued later"))
    }

    @Test
    fun `an unconfirmed stop with an empty queue holds a turn queued during it`() = nodeTest { h ->
        val chatId = h.unconfirmed()
        assertTrue(h.chat(chatId).queued.isEmpty())

        h.queue(chatId, "Queued during the stop")
        assertHeldByStop(h, h.chat(chatId), "Queued during the stop")

        h.advance(60 * 60_000)
        h.quiet()
        val later = h.chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, later.status())
        assertHeldByStop(h, later, "Queued during the stop")
    }

    @Test
    fun `CheckStop that is now confirmed ends it STOPPED`() = nodeTest { h ->
        val chatId = h.unconfirmed()
        h.stopConfirms = true
        h.accepted(CheckStop(id(), chatId))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(ChatStatus.STOPPED, after.status())
        assertEquals(RunResult.STOPPED, after.run.result)
        assertEquals(true, after.run.stopConfirmed)
        assertFalse(after.run.active)
    }

    @Test
    fun `ForceStop ends it with result UNCERTAIN`() = nodeTest { h ->
        val chatId = h.unconfirmed()
        h.accepted(ForceStop(id(), chatId))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(RunResult.UNCERTAIN, after.run.result)
        assertFalse(after.run.active)
        assertNotEquals(RunStage.STOPPING, after.run.stage)
        // `RunView.stopConfirmed`: false when a Stop could not be confirmed, and a force stop never was.
        assertEquals(false, after.run.stopConfirmed)
        assertEquals(ChatStatus.STOPPED, after.status())
    }

    @Test
    fun `CheckStop and ForceStop with no unconfirmed stop are CONFLICT`() = nodeTest { h ->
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

        // Spec, amendment 9: both are for a stop that could not be confirmed, not for one still inside its grace.
        val stopping = h.newChat()
        h.start(stopping)
        h.accepted(StopChat(id(), stopping))
        assertEquals(RunStage.STOPPING, h.chat(stopping).run.stage)
        assertNotEquals(false, h.chat(stopping).run.stopConfirmed)
        assertEquals(RefusalCode.CONFLICT, h.refusal(CheckStop(id(), stopping)))
        assertEquals(RefusalCode.CONFLICT, h.refusal(ForceStop(id(), stopping)))
        h.quiet()
        val stopped = h.chat(stopping)
        assertEquals(RunResult.STOPPED, stopped.run.result)
        assertEquals(true, stopped.run.stopConfirmed)
        assertEquals(ChatStatus.STOPPED, stopped.status())
    }

    @Test
    fun `StopAll stops every running chat and holds every queue`() = nodeTest { h ->
        val first = h.newChat()
        h.start(first)
        h.queue(first, "Later one")
        val second = h.newChat()
        h.start(second)
        h.queue(second, "Later two")
        val plain = h.newChat()
        h.start(plain)
        val idle = h.newChat()
        val idleBefore = h.chat(idle)

        h.accepted(StopAll(id()))
        h.quiet()
        for (chatId in listOf(first, second, plain)) {
            val chat = h.chat(chatId)
            assertFalse(chat.run.active)
            assertEquals(RunResult.STOPPED, chat.run.result)
            assertFalse(chat.replied("Finished"))
        }
        for ((chatId, text) in listOf(first to "Later one", second to "Later two")) {
            val held = h.chat(chatId)
            assertHeldByStop(h, held, text)
            assertEquals(ChatStatus.QUEUE_HELD, held.status())
        }
        assertFalse(h.chat(plain).queueHeld)
        assertNull(h.chat(plain).queueHoldReason)
        assertEquals(ChatStatus.STOPPED, h.chat(plain).status())
        assertEquals(idleBefore, h.chat(idle))
    }
}
