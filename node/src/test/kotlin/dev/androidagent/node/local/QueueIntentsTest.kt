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


package dev.androidagent.node.local

import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.EditQueued
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** `CancelQueued`, `EditQueued`, `SendQueuedNow` and `ResumeQueue` (task 11). */
@OptIn(ExperimentalCoroutinesApi::class)
class QueueIntentsTest : RunNodeTest() {
    /** A chat that ran, was stopped and holds [texts]. */
    private suspend fun LocalNodeHarness.held(chatId: String, vararg texts: String): String {
        running(EngineKind.CODEX, chatId)
        for (text in texts) queue(chatId, text)
        accepted(StopChat(id(), chatId))
        quiet()
        assertEquals(QueueHoldReason.STOPPED, chat(chatId).queueHoldReason)
        return chatId
    }

    @Test
    fun `edit, cancel, send-now and resume each with an unknown item or chat give NOT_FOUND`() = runTest {
        val h = harness()
        val chatId = h.held("mine", "Waiting")
        val other = h.held("other", "Other's turn")
        val othersItem = h.chat(other).queued.single().id
        for (itemId in listOf("no-such-item", othersItem)) {
            assertEquals(RefusalCode.NOT_FOUND, h.refusal(EditQueued(id(), chatId, itemId, "New text")))
            assertEquals(RefusalCode.NOT_FOUND, h.refusal(CancelQueued(id(), chatId, itemId)))
            assertEquals(RefusalCode.NOT_FOUND, h.refusal(SendQueuedNow(id(), chatId, itemId)))
        }
        val item = h.chat(chatId).queued.single().id
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(EditQueued(id(), "no-such-chat", item, "New text")))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(CancelQueued(id(), "no-such-chat", item)))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(SendQueuedNow(id(), "no-such-chat", item)))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(ResumeQueue(id(), "no-such-chat")))
        h.quiet()
        // Nothing changed.
        assertEquals(listOf("Waiting"), h.chat(chatId).queued.map { it.text })
        assertEquals(listOf("Other's turn"), h.chat(other).queued.map { it.text })
        assertTrue(h.chat(chatId).queueHeld)
    }

    @Test
    fun `send-now on a held idle chat starts that turn and frees the others`() = runTest {
        val h = harness()
        val chatId = h.held("held", "One", "Two", "Three")
        val two = h.chat(chatId).queued.single { it.text == "Two" }
        h.script(chatId, slow())
        h.accepted(SendQueuedNow(id(), chatId, two.id))
        val sent = h.chat(chatId)
        assertFalse(sent.queueHeld)
        assertNull(sent.queueHoldReason)
        assertTrue(sent.queued.none { it.held })
        h.advance(1_000)
        assertEquals("Two", h.chat(chatId).userTexts().last())

        h.quiet()
        val after = h.chat(chatId)
        assertEquals(listOf("Go", "Two", "One", "Three"), after.userTexts())
        assertTrue(after.queued.isEmpty())
        assertEquals(ChatStatus.DONE, after.summary!!.status)
    }

    @Test
    fun `send-now of a turn with a file during a run is CONFLICT and the turn stays`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "with-file")
        val notes = File(temp.newFolder("הקבצים שלי"), "notes one.txt").apply { writeText("Buy milk") }
        h.accepted(StageFiles(id(), chatId, listOf(notes.absolutePath)))
        assertEquals(DeliveryForce.ATTACHMENTS, h.chat(chatId).composer.forced)
        val item = h.queue(chatId, "Read the notes")
        assertEquals(listOf("notes one.txt"), item.attachments.map { it.name })

        assertEquals(RefusalCode.CONFLICT, h.refusal(SendQueuedNow(id(), chatId, item.id)))
        val after = h.chat(chatId)
        assertEquals(listOf(item.id), after.queued.map { it.id })
        assertNull(after.user("Read the notes"))
        assertTrue(h.codex.steers.isEmpty())
        // It runs when the run ends, with its file.
        h.quiet()
        val ran = h.chat(chatId)
        assertEquals(listOf("notes one.txt"), ran.user("Read the notes")!!.attachments.map { it.name })
    }

    @Test
    fun `send-now of a turn queued for another model is CONFLICT, of one for the running model it steers`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "models")
        val same = h.queue(chatId, "Same model")
        h.platform.sessions.setModelChoice(chatId, "codex-small", null)
        val other = h.queue(chatId, "Other model")
        assertEquals("codex-small", other.model)

        assertEquals(RefusalCode.CONFLICT, h.refusal(SendQueuedNow(id(), chatId, other.id)))
        assertTrue(h.chat(chatId).queued.any { it.id == other.id })
        h.accepted(SendQueuedNow(id(), chatId, same.id))
        val steered = h.chat(chatId)
        assertTrue(steered.user("Same model")!!.steered)
        assertEquals(listOf(other.id), steered.queued.map { it.id })
        assertEquals(listOf("Same model"), h.codex.steers.map { it.second })
    }

    @Test
    fun `send-now into a run that waits for an approval is CONFLICT`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "waits", run = ScriptedRun.build { thinking(30_000); approval("Run the tests", "gradle test"); reply("Done") })
        // Queued before the card comes: while it waits, typed text answers the card instead.
        val item = h.queue(chatId, "Meanwhile")
        h.quiet()
        assertTrue(h.chat(chatId).run.approval != null)
        assertEquals(RefusalCode.CONFLICT, h.refusal(SendQueuedNow(id(), chatId, item.id)))
        assertTrue(h.chat(chatId).queued.any { it.id == item.id })
        assertTrue(h.codex.steers.isEmpty())
    }

    @Test
    fun `edit keeps the turn and its place, blank text is INVALID, and resume on a free chat changes nothing`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "edit")
        val first = h.queue(chatId, "First")
        val second = h.queue(chatId, "Second")
        h.accepted(EditQueued(id(), chatId, first.id, "First, edited"))
        assertEquals(RefusalCode.INVALID, h.refusal(EditQueued(id(), chatId, second.id, "   ")))
        val edited = h.chat(chatId).queued
        assertEquals(listOf(first.id, second.id), edited.map { it.id })
        assertEquals(listOf("First, edited", "Second"), edited.map { it.text })
        assertEquals(edited, h.node.state.value.queue.filter { it.chatId == chatId })

        h.accepted(ResumeQueue(id(), chatId))
        h.quiet()
        assertEquals(listOf("Go", "First, edited", "Second"), h.chat(chatId).userTexts())
    }

    @Test
    fun `NodeState queue lists the turns of all chats in start order with held as the chat's hold`() = runTest {
        val h = harness()
        val held = h.held("held-chat", "Held one", "Held two")
        val running = h.running(EngineKind.CLAUDE, "running-chat")
        h.queue(running, "Free one")
        // An idle chat offers SEND only; a turn joins its held queue as one the queue keeps would.
        h.node.core.queue.enqueue(QueuedTurn(sessionId = held, prompt = "Held three"))
        // Not quiet: the running chat's turn must not end yet.
        h.advance(0)
        h.node.settled()

        val queue = h.node.state.value.queue
        assertEquals(listOf("Held one", "Held two", "Free one", "Held three"), queue.map { it.text })
        assertEquals(listOf(held, held, running, held), queue.map { it.chatId })
        assertEquals(listOf(true, true, false, true), queue.map { it.held })
        for (chatId in listOf(held, running)) {
            val chat = h.chat(chatId)
            assertEquals(chat.queued, queue.filter { it.chatId == chatId })
            assertTrue(chat.queued.all { it.held == chat.queueHeld })
        }
    }

    @Test
    fun `cancel of the last held turn ends the hold`() = runTest {
        val h = harness()
        val chatId = h.held("cancel-last", "Only one")
        h.accepted(CancelQueued(id(), chatId, h.chat(chatId).queued.single().id))
        val after = h.chat(chatId)
        assertTrue(after.queued.isEmpty())
        assertFalse(after.queueHeld)
        assertEquals(ChatStatus.STOPPED, after.summary!!.status)
        // With no hold left, a turn queued now starts.
        h.accepted(Submit(id(), chatId, "Again", Delivery.SEND))
        h.quiet()
        assertEquals(listOf("Go", "Again"), h.chat(chatId).userTexts())
    }
}
