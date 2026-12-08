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

import dev.androidagent.node.CancelQueued
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.EditQueued
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Queued turns and their holds. Spec: "Stop", "Queued turns"; contract: `QueuedItem`, `ChatState.queueHeld`. */
abstract class QueueConformance : NodeConformance() {
    @Test
    fun `QUEUE during a run waits and starts when the run ends`() = nodeTest { h ->
        val chatId = h.newChat()
        h.start(chatId, text = "First")
        val item = h.queue(chatId, "Second")
        assertFalse(item.held)
        assertEquals(listOf(item), h.node.state.value.queue.filter { it.chatId == chatId })
        assertEquals(1, h.listed(chatId)!!.queuedCount)
        assertNull(h.chat(chatId).user("Second"))

        h.quiet()
        val after = h.chat(chatId)
        assertTrue(after.queued.isEmpty())
        assertTrue(h.node.state.value.queue.none { it.chatId == chatId })
        assertEquals(listOf("First", "Second"), after.userTexts())
        assertEquals(ChatStatus.DONE, after.status())
    }

    @Test
    fun `EditQueued changes the text of a waiting turn - of a started one it is NOT_FOUND`() = nodeTest { h ->
        val chatId = h.newChat()
        h.start(chatId)
        val item = h.queue(chatId, "Write the summary")
        h.accepted(EditQueued(id(), chatId, item.id, "Write a short summary"))
        val edited = h.chat(chatId).queued.single()
        assertEquals(item.id, edited.id)
        assertEquals("Write a short summary", edited.text)
        assertEquals(item.model, edited.model)
        assertEquals(edited, h.node.state.value.queue.single { it.id == item.id })

        h.quiet()
        assertEquals("Write a short summary", h.chat(chatId).userTexts().last())
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(EditQueued(id(), chatId, item.id, "Too late")))
        assertTrue(h.chat(chatId).messages.none { it.text == "Too late" })
    }

    @Test
    fun `CancelQueued removes it`() = nodeTest { h ->
        val chatId = h.newChat()
        h.start(chatId)
        val item = h.queue(chatId, "Never mind")
        h.accepted(CancelQueued(id(), chatId, item.id))
        assertTrue(h.chat(chatId).queued.isEmpty())
        assertTrue(h.node.state.value.queue.none { it.id == item.id })
        assertEquals(0, h.listed(chatId)!!.queuedCount)
        h.quiet()
        assertNull(h.chat(chatId).user("Never mind"))
    }

    @Test
    fun `SendQueuedNow during a run that can take a steer steers it - on an idle chat it starts it`() = nodeTest { h ->
        val running = h.newChat()
        h.start(running)
        val item = h.queue(running, "Now please")
        assertTrue(Delivery.STEER in h.chat(running).composer.choices)
        h.accepted(SendQueuedNow(id(), running, item.id))
        val steered = h.chat(running)
        assertTrue(steered.queued.isEmpty())
        assertTrue(steered.user("Now please")!!.steered)
        h.quiet()

        val idle = h.heldChat("Held one")
        val held = h.chat(idle).queued.single()
        assertFalse(h.chat(idle).run.active)
        h.script(idle, ScriptedRun.build { reply("Started now") })
        h.accepted(SendQueuedNow(id(), idle, held.id))
        h.advance(0)
        val started = h.chat(idle)
        assertTrue(started.queued.isEmpty())
        assertFalse(started.user("Held one")!!.steered)
        h.quiet()
        val done = h.chat(idle)
        assertTrue(done.replied("Started now"))
        assertFalse(done.queueHeld)
        assertEquals(ChatStatus.DONE, done.status())
    }

    @Test
    fun `SendQueuedNow on a held idle chat starts that turn, ends the hold, and the rest runs after it`() = nodeTest { h ->
        // Plan ruling 9: a hold ends on ResumeQueue, on SendQueuedNow, or when the queue empties.
        val chatId = h.heldChat("One", "Two")
        val second = h.chat(chatId).queued.single { it.text == "Two" }
        h.script(chatId, slow())
        h.accepted(SendQueuedNow(id(), chatId, second.id))
        val sent = h.chat(chatId)
        assertFalse(sent.queueHeld)
        assertNull(sent.queueHoldReason)
        assertEquals(listOf("One"), sent.queued.map { it.text })
        assertTrue(sent.queued.none { it.held })
        assertTrue(h.node.state.value.queue.filter { it.chatId == chatId }.none { it.held })
        assertNotEquals(ChatStatus.QUEUE_HELD, sent.status())

        h.advance(1_000)
        val running = h.chat(chatId)
        assertTrue(running.run.active)
        assertEquals("Two", running.userTexts().last())
        assertNull(running.user("One"))
        assertEquals(listOf("One"), running.queued.map { it.text })

        h.quiet()
        val after = h.chat(chatId)
        assertEquals(listOf("Go", "Two", "One"), after.userTexts())
        assertTrue(after.queued.isEmpty())
        assertFalse(after.queueHeld)
        assertEquals(ChatStatus.DONE, after.status())
    }

    @Test
    fun `after a stop the chat's queue is held with STOPPED, shows QUEUE_HELD, and QueuedItem held equals queueHeld`() = nodeTest { h ->
        val chatId = h.heldChat("One", "Two")
        val chat = h.chat(chatId)
        assertTrue(chat.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, chat.queueHoldReason)
        assertEquals(ChatStatus.QUEUE_HELD, chat.status())
        assertTrue(chat.summary!!.needsYou)
        assertEquals(listOf("One", "Two"), chat.queued.map { it.text })
        assertTrue(chat.queued.all { it.held == chat.queueHeld })
        assertTrue(h.node.state.value.queue.filter { it.chatId == chatId }.all { it.held })
        assertNull(chat.user("One"))
    }

    @Test
    fun `a held chat that is idle still takes a SEND at once`() = nodeTest { h ->
        val chatId = h.heldChat("Waiting turn")
        assertEquals(Delivery.SEND, h.chat(chatId).composer.delivery)
        h.script(chatId, ScriptedRun.build { reply("Fresh answer") })
        h.accepted(Submit(id(), chatId, "Fresh question"))
        h.advance(0)
        assertTrue(h.chat(chatId).user("Fresh question") != null)

        h.quiet()
        val after = h.chat(chatId)
        assertTrue(after.replied("Fresh answer"))
        assertNull(after.user("Waiting turn"))
        assertEquals(listOf("Waiting turn"), after.queued.map { it.text })
        assertTrue(after.queueHeld)
        assertTrue(after.queued.single().held)
        assertEquals(ChatStatus.QUEUE_HELD, after.status())
    }

    @Test
    fun `ResumeQueue starts the first held turn`() = nodeTest { h ->
        val chatId = h.heldChat("One", "Two")
        h.script(chatId, slow())
        h.accepted(ResumeQueue(id(), chatId))
        h.advance(1_000)
        val resumed = h.chat(chatId)
        assertTrue(resumed.run.active)
        assertEquals("One", resumed.userTexts().last())
        assertEquals(listOf("Two"), resumed.queued.map { it.text })
        assertFalse(resumed.queueHeld)
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(listOf("Go", "One", "Two"), after.userTexts())
        assertTrue(after.queued.isEmpty())
        assertFalse(after.queueHeld)
        assertNull(after.queueHoldReason)
    }

    @Test
    fun `the hold ends when the queue empties`() = nodeTest { h ->
        val chatId = h.heldChat("Only one")
        val item = h.chat(chatId).queued.single()
        h.accepted(CancelQueued(id(), chatId, item.id))
        val after = h.chat(chatId)
        assertTrue(after.queued.isEmpty())
        assertFalse(after.queueHeld)
        assertNull(after.queueHoldReason)
        assertNotEquals(ChatStatus.QUEUE_HELD, after.status())
        assertFalse(after.summary!!.needsYou)
    }

    @Test
    fun `after a restart every chat with turns is held with RESTARTED`() = nodeTest { h ->
        val empty = h.newChat()
        h.accepted(Submit(id(), empty, "Hello"))
        h.quiet()
        val stopped = h.heldChat("After the stop")
        // Still running when the node closes, with a turn behind it.
        val running = h.newChat()
        h.start(running)
        h.queue(running, "After the run")
        assumeTrue("This node cannot restart", h.restart())

        for ((chatId, text) in listOf(stopped to "After the stop", running to "After the run")) {
            val chat = h.chat(chatId)
            assertEquals(listOf(text), chat.queued.map { it.text })
            assertTrue(chat.queueHeld)
            assertEquals(QueueHoldReason.RESTARTED, chat.queueHoldReason)
            assertTrue(chat.queued.all { it.held })
            assertEquals(ChatStatus.QUEUE_HELD, chat.status())
        }
        assertFalse(h.chat(empty).queueHeld)
        assertNull(h.chat(empty).queueHoldReason)
        h.quiet()
        assertNull(h.chat(stopped).user("After the stop"))
        assertNull(h.chat(running).user("After the run"))
    }
}
