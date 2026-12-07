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

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CommandView
import dev.androidagent.node.Delivery
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SkillView
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubmitTest {
    private val watched = mutableListOf<List<String>>()

    @After
    fun everyStateWasConsistent() {
        assertEquals(emptyList<String>(), watched.flatten())
    }

    private fun TestScope.node(withScope: Boolean = false): ScriptedNode =
        ScriptedNode(clock = { testScheduler.currentTime }, scope = if (withScope) this else null).also {
            watched += it.watchViolations()
            it.setChat("c") { chat -> chat }
        }

    private fun ScriptedNode.answering(): ScriptedNode = apply { autoReply = { _, text -> ScriptedRun.build { thinking(100); reply("Re: $text") } } }

    @Test
    fun submitAnswersAWaitingQuestion() = runTest {
        val node = node()
        node.play("c", ScriptedRun.build { question("Which month?"); reply("May it is") })
        assertTrue(node.c("c").composer.answersRequest)
        assertTrue(node.perform(Submit("i1", "c", "May")) is IntentResult.Accepted)
        val answered = node.c("c")
        assertNull(answered.run.question)
        assertFalse(answered.composer.answersRequest)
        assertTrue(answered.messages.none { it.role == MessageRole.USER })
        advanceUntilIdle()
        assertEquals("May it is", node.c("c").messages.last().text)
    }

    @Test
    fun steerAppendsASteeredMessage() = runTest {
        val node = node()
        node.setLive("c")
        assertTrue(node.perform(Submit("i1", "c", "faster", delivery = Delivery.STEER)) is IntentResult.Accepted)
        val message = node.c("c").messages.single()
        assertEquals(MessageRole.USER, message.role)
        assertTrue(message.steered)
    }

    @Test
    fun aListedCommandAddsNoMessageAndCompactCompacts() = runTest {
        val node = node()
        node.setChat("c") { it.copy(commands = listOf(CommandView("compact", "Compact", builtIn = true), CommandView("review", "Review"))) }
        assertTrue(node.perform(Submit("i1", "c", "/review now")) is IntentResult.Accepted)
        val reviewed = node.c("c")
        assertTrue(reviewed.messages.isEmpty())
        assertNull(reviewed.compactingSince)
        assertTrue(node.perform(Submit("i2", "c", "/compact")) is IntentResult.Accepted)
        val compacting = node.c("c")
        assertTrue(compacting.messages.isEmpty())
        assertNotNull(compacting.compactingSince)
    }

    @Test
    fun aSlashTextThatIsNotListedIsAMessage() = runTest {
        val node = node()
        node.setChat("c") { it.copy(commands = listOf(CommandView("compact", "Compact", builtIn = true))) }
        node.perform(Submit("i1", "c", "/etc/hosts is the file"))
        assertEquals("/etc/hosts is the file", node.c("c").messages.single().text)
        assertNull(node.c("c").compactingSince)
    }

    @Test
    fun aSkillTheChatDoesNotHaveIsInvalid() = runTest {
        val node = node()
        node.setChat("c") { it.copy(skills = listOf(SkillView(name = "notes", label = "Notes", summary = "Write notes"))) }
        assertEquals(RefusalCode.INVALID, node.perform(Submit("i1", "c", "hi", skill = "nope")).code())
        assertTrue(node.c("c").messages.isEmpty())
        assertTrue(node.perform(Submit("i2", "c", "hi", skill = "notes")) is IntentResult.Accepted)
    }

    @Test
    fun submitIsAcceptedWithNoValue() = runTest {
        val node = node()
        assertNull((node.perform(Submit("i1", "c", "hi")) as IntentResult.Accepted).value)
        node.setLive("c")
        assertNull((node.perform(Submit("i2", "c", "later", delivery = Delivery.QUEUE)) as IntentResult.Accepted).value)
    }

    @Test
    fun autoReplyPlaysAScriptForASend() = runTest {
        val node = node(withScope = true).answering()
        node.perform(Submit("i1", "c", "hello"))
        assertEquals(ChatStatus.STARTING, node.c("c").summary!!.status)
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(ChatStatus.DONE, chat.summary!!.status)
        assertEquals(listOf("hello", "Re: hello"), chat.messages.map { it.text })
    }

    @Test
    fun autoReplySendsTheFirstQueuedItemWhenARunCompletes() = runTest {
        val node = node(withScope = true).answering()
        node.perform(Submit("i1", "c", "one"))
        runCurrent()
        node.perform(Submit("i2", "c", "two", delivery = Delivery.QUEUE))
        node.perform(Submit("i3", "c", "three", delivery = Delivery.QUEUE))
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(listOf("one", "Re: one", "two", "Re: two", "three", "Re: three"), chat.messages.map { it.text })
        assertTrue(chat.queued.isEmpty())
        assertEquals(ChatStatus.DONE, chat.summary!!.status)
    }

    @Test
    fun aHeldQueueIsNotSentWhenARunCompletes() = runTest {
        val node = node(withScope = true).answering()
        node.setChat("c") {
            val held = it.copy(queued = listOf(QueuedItem("q1", "c", "held", held = true)), queueHeld = true, queueHoldReason = QueueHoldReason.STOPPED)
            node.withStatus(held, ChatStatus.STOPPED)
        }
        node.perform(Submit("i1", "c", "now"))
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals("held", chat.queued.single().text)
        assertEquals(ChatStatus.QUEUE_HELD, chat.summary!!.status)
        assertEquals(RunResult.COMPLETED, chat.run.result)
    }

    @Test
    fun nothingRunsByItselfWithoutAScope() = runTest {
        val node = node().answering()
        node.perform(Submit("i1", "c", "hello"))
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(listOf("hello"), chat.messages.map { it.text })
        assertEquals(ChatStatus.IDLE, chat.summary!!.status)
        assertFalse(chat.run.active)
    }

    @Test
    fun sendQueuedNowSteersIntoALiveRun() = runTest {
        val node = node()
        node.setLive("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "also this"))) }
        assertTrue(node.perform(SendQueuedNow("i1", "c", "q1")) is IntentResult.Accepted)
        val chat = node.c("c")
        assertTrue(chat.queued.isEmpty())
        assertTrue(chat.messages.single().steered)
        assertEquals(ChatStatus.WORKING, chat.summary!!.status)
    }

    @Test
    fun sendQueuedNowSendsInAnIdleChat() = runTest {
        val node = node(withScope = true).answering()
        node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "go"))) }
        assertTrue(node.perform(SendQueuedNow("i1", "c", "q1")) is IntentResult.Accepted)
        val sent = node.c("c")
        assertTrue(sent.queued.isEmpty())
        assertFalse(sent.messages.single().steered)
        assertEquals(ChatStatus.STARTING, sent.summary!!.status)
        advanceUntilIdle()
        assertEquals("Re: go", node.c("c").messages.last().text)
    }

    @Test
    fun sendQueuedNowIsConflictWhenTheRunCannotTakeIt() = runTest {
        val node = node()
        node.setLive("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "wait"))) }
        node.perform(StopChat("i0", "c"))
        assertEquals(RefusalCode.CONFLICT, node.perform(SendQueuedNow("i1", "c", "q1")).code())
        assertEquals(1, node.c("c").queued.size)
        assertEquals(RefusalCode.NOT_FOUND, node.perform(SendQueuedNow("i2", "c", "nope")).code())
    }
}
