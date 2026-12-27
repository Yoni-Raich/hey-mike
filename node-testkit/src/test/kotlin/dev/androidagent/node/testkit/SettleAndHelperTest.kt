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

import dev.androidagent.node.CancelQueued
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Compact
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.IntentResult
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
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

/** Settles that belong to one chat, automatic replies, and a helper's need on its parent. */
class SettleAndHelperTest {
    private val watched = mutableListOf<List<String>>()

    @After
    fun everyStateWasConsistent() {
        assertEquals(emptyList<String>(), watched.flatten())
    }

    private fun ScriptedNode.watched(): ScriptedNode = also { watched += it.watchViolations() }

    private fun ScriptedNode.answering(): ScriptedNode = apply { autoReply = { _, text -> ScriptedRun.build { thinking(100); reply("Re: $text") } } }

    @Test
    fun aParentKeepsItsHelpersNeedThroughAStopAndASubmit() = runTest {
        val node = SampleNodes.live(this).watched()
        val parent = "chat-helpers"
        fun assertHelperNeed(stage: RunStage) {
            val chat = node.state.value.chats.single { it.id == parent }
            assertEquals(ChatStatus.NEEDS_ANSWER, chat.status)
            assertTrue(chat.fromHelper)
            assertEquals("Do you make calls abroad?", chat.statusDetail)
            assertTrue(chat.needsYou)
            assertEquals(stage, node.chatValue(parent).run.stage)
        }
        assertHelperNeed(RunStage.THINKING)
        node.perform(StopChat("i1", parent))
        assertHelperNeed(RunStage.STOPPING)
        advanceTimeBy(1_501)
        assertHelperNeed(RunStage.IDLE)
        assertEquals(RunResult.STOPPED, node.chatValue(parent).run.result)
        assertTrue(node.perform(Submit("i2", parent, "Go on")) is IntentResult.Accepted)
        runCurrent()
        assertHelperNeed(RunStage.THINKING)
        advanceUntilIdle()
        assertHelperNeed(RunStage.IDLE)
        assertEquals(RunResult.COMPLETED, node.chatValue(parent).run.result)
    }

    @Test
    fun anEndedHelperIsAskedForAgainAsANewOne() = runTest {
        val node = SampleNodes.live(this).watched()
        val parent = "chat-helpers"
        assertEquals(RefusalCode.CONFLICT, (node.perform(RepeatHelper("r1", parent, "helper-a")) as IntentResult.Refused).code)
        assertEquals(RefusalCode.NOT_FOUND, (node.perform(RepeatHelper("r2", parent, "helper-x")) as IntentResult.Refused).code)
        node.setChat(parent) { chat ->
            chat.copy(helpers = chat.helpers.map { if (it.id == "helper-a") it.copy(status = HelperStatus.FAILED, active = false, repeatable = true) else it })
        }
        assertTrue(node.perform(RepeatHelper("r3", parent, "helper-a")) is IntentResult.Accepted)
        val helpers = node.state.value.helpers
        assertEquals(listOf(HelperStatus.FAILED, HelperStatus.WAITING_FOR_USER, HelperStatus.STARTING), helpers.map { it.status })
        assertEquals(helpers.first().task, helpers.last().task)
    }

    /** The reviewer's scenario: a compact's settle, done by hand, must not end a later stop early. */
    @Test
    fun aStaleSettleDoesNotEndALaterStop() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this, settleMillis = 200).watched()
        node.setChat("c") { it }
        node.perform(Compact("i1", "c"))
        advanceTimeBy(10)
        node.settle("c")
        assertNull(node.c("c").compactingSince)
        advanceTimeBy(40)
        node.setLive("c")
        node.perform(StopChat("i2", "c"))
        // The compact's settle would have come at 200.
        advanceTimeBy(200)
        assertEquals(RunStage.STOPPING, node.c("c").run.stage)
        advanceTimeBy(20)
        assertEquals(RunResult.STOPPED, node.c("c").run.result)
    }

    @Test
    fun removeChatCancelsItsSettle() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this, settleMillis = 200).watched()
        node.setChat("c") { it }
        node.perform(Compact("i1", "c"))
        node.removeChat("c")
        // A new chat with the same id, compacting by itself: no Compact, so no settle of its own.
        node.setChat("c") { it.copy(compactingSince = 5, composer = it.composer.blockedBy(ComposerBlock.COMPACTING)) }
        // The removed chat's settle would have come at 200.
        advanceTimeBy(300)
        assertNotNull(node.c("c").compactingSince)
        assertEquals(ComposerBlock.COMPACTING, node.c("c").composer.blocked)
    }

    /** A limit that was dismissed leaves the chat IDLE, however its status is worked out again later. */
    @Test
    fun aDismissedLimitStaysIdleWhenTheQueueIsHeldAndFreed() = runTest {
        for (free in listOf("cancel", "resume")) {
            val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
            node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "later"))) }
            node.play("c", ScriptedRun.build { limitReached(resetsAt = 10_000) })
            assertEquals(ChatStatus.LIMIT_REACHED, node.c("c").summary!!.status)
            node.perform(DismissLimit("i1", "c"))
            assertEquals(ChatStatus.IDLE, node.c("c").summary!!.status)
            node.perform(StopAll("i2"))
            assertEquals(free, ChatStatus.QUEUE_HELD, node.c("c").summary!!.status)
            if (free == "resume") node.perform(ResumeQueue("i3", "c")) else node.perform(CancelQueued("i3", "c", "q1"))
            assertEquals(free, ChatStatus.IDLE, node.c("c").summary!!.status)
        }
    }

    @Test
    fun aSubmitWithACancelledScopeStartsNothing() = runTest {
        val scope = CoroutineScope(Job())
        scope.cancel()
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = scope).watched().answering()
        node.setChat("c") { it }
        assertTrue(node.perform(Submit("i1", "c", "hello")) is IntentResult.Accepted)
        val chat = node.c("c")
        assertEquals(ChatStatus.IDLE, chat.summary!!.status)
        assertEquals(RunStage.IDLE, chat.run.stage)
        assertEquals(listOf("hello"), chat.messages.map { it.text })
        assertTrue(chat.composer.canSubmit)
    }

    @Test
    fun aSubmitWithNoAutoReplyStartsNothing() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this).watched()
        node.setChat("c") { it }
        node.perform(Submit("i1", "c", "hello"))
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(ChatStatus.IDLE, chat.summary!!.status)
        assertEquals(listOf("hello"), chat.messages.map { it.text })
    }

    @Test
    fun resumeQueueWithAutoReplySendsTheFirstItemOfAnIdleChat() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this).watched().answering()
        node.setChat("c") { node.held(it.copy(queued = listOf(QueuedItem("q1", "c", "one"), QueuedItem("q2", "c", "two")))) }
        assertEquals(ChatStatus.QUEUE_HELD, node.c("c").summary!!.status)
        assertTrue(node.perform(ResumeQueue("i1", "c")) is IntentResult.Accepted)
        val sent = node.c("c")
        assertFalse(sent.queueHeld)
        assertEquals(ChatStatus.STARTING, sent.summary!!.status)
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(listOf("one", "Re: one", "two", "Re: two"), chat.messages.map { it.text })
        assertEquals(ChatStatus.DONE, chat.summary!!.status)
    }

    @Test
    fun aStopWhileAScriptWaitsOnACardEndsTheRun() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, settleMillis = 300).watched()
        node.play("c", ScriptedRun.build { approval("Delete the old logs", command = "rm logs/*"); reply("Never") })
        assertNotNull(node.c("c").run.approval)
        node.perform(StopChat("i1", "c"))
        val stopping = node.c("c")
        assertNull(stopping.run.approval)
        assertEquals(ChatStatus.STOPPING, stopping.summary!!.status)
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(RunResult.STOPPED, chat.run.result)
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        assertTrue(chat.messages.none { it.text == "Never" })
    }

    @Test
    fun stopAllWithAPlayingScriptAndAScopeHoldsAnIdleChatsQueue() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this, settleMillis = 100).watched()
        node.setChat("idle") { it.copy(queued = listOf(QueuedItem("q1", "idle", "later"))) }
        val play = launch { node.play("a", ScriptedRun.build { thinking(5_000); reply("Never") }) }
        advanceTimeBy(10)
        node.perform(StopAll("i1"))
        assertEquals(ChatStatus.STOPPING, node.c("a").summary!!.status)
        val idle = node.c("idle")
        assertEquals(ChatStatus.QUEUE_HELD, idle.summary!!.status)
        assertEquals(QueueHoldReason.STOPPED, idle.queueHoldReason)
        play.join()
        assertEquals(RunResult.STOPPED, node.c("a").run.result)
        assertTrue(testScheduler.currentTime < 1_000)
        advanceUntilIdle()
        assertEquals("later", node.c("idle").queued.single().text)
    }

    @Test
    fun setChatFolderToNullOnAMissingFolderMakesAGeneralChat() = runTest {
        val node = SampleNodes.busy().watched()
        // The contract: at any time for a missing folder, and null makes it a general chat.
        assertTrue(node.perform(SetChatFolder("i1", "chat-folder-missing", null)) is IntentResult.Accepted)
        val chat = node.c("chat-folder-missing")
        assertNull(chat.summary!!.folder)
        assertNull(chat.composer.blocked)
        assertTrue(chat.composer.canSubmit)
        // Now the folder is neither missing nor before the first message.
        assertEquals(RefusalCode.CONFLICT, node.perform(SetChatFolder("i2", "chat-folder-missing", SampleChats.garden.path)).code())
    }

    @Test
    fun theLiveSampleFinishesTheStopItStartsWith() = runTest {
        val node = SampleNodes.live(this).watched()
        assertEquals(RunStage.STOPPING, node.c("chat-stopping").run.stage)
        advanceTimeBy(1_501)
        val chat = node.c("chat-stopping")
        assertEquals(RunResult.STOPPED, chat.run.result)
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        // The stop that was not confirmed stays so: only CheckStop or ForceStop ends it.
        assertEquals(ChatStatus.STOP_UNCONFIRMED, node.c("chat-stop-unconfirmed").summary!!.status)
    }

    private fun ScriptedNode.chatValue(chatId: String) = synchronized(lock) { current(chatId) }
}
