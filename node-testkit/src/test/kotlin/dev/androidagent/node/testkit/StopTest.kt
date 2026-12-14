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

import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckStop
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.ForceStop
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StopTest {
    private val watched = mutableListOf<List<String>>()

    @After
    fun everyStateWasConsistent() {
        assertEquals(emptyList<String>(), watched.flatten())
    }

    /** A node with the chat "c" running with no script. */
    private fun TestScope.node(withScope: Boolean = false, settleMillis: Long = 0): ScriptedNode =
        ScriptedNode(clock = { testScheduler.currentTime }, scope = if (withScope) this else null, settleMillis = settleMillis).also {
            watched += it.watchViolations()
            it.setLive("c")
        }

    private fun assertStopping(chat: ChatState) {
        assertEquals(ChatStatus.STOPPING, chat.summary!!.status)
        assertEquals(RunStage.STOPPING, chat.run.stage)
        assertFalse(chat.composer.canStop)
        assertFalse(Delivery.STEER in chat.composer.choices)
        assertEquals(setOf(Delivery.QUEUE), chat.composer.choices)
        assertEquals(DeliveryForce.STOPPING, chat.composer.forced)
    }

    @Test
    fun aStopWithAPlayingScriptFinishesAfterTheSettleTime() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, settleMillis = 300).also { watched += it.watchViolations() }
        val play = launch { node.play("c", ScriptedRun.build { thinking(1000); reply("Never") }) }
        advanceTimeBy(100)
        assertTrue(node.perform(StopChat("i1", "c")) is IntentResult.Accepted)
        assertStopping(node.c("c"))
        advanceTimeBy(299)
        assertStopping(node.c("c"))
        assertFalse(play.isCompleted)
        advanceTimeBy(2)
        assertEquals(ChatStatus.STOPPED, node.c("c").summary!!.status)
        assertTrue(play.isCompleted)
    }

    @Test
    fun aStopWithAScopeFinishesAfterTheSettleTime() = runTest {
        val node = node(withScope = true, settleMillis = 300)
        node.perform(StopChat("i1", "c"))
        assertStopping(node.c("c"))
        advanceTimeBy(299)
        assertStopping(node.c("c"))
        advanceTimeBy(2)
        val chat = node.c("c")
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        assertEquals(RunResult.STOPPED, chat.run.result)
    }

    @Test
    fun aStopWithNeitherWaitsForSettle() = runTest {
        val node = node()
        node.perform(StopChat("i1", "c"))
        advanceUntilIdle()
        assertStopping(node.c("c"))
        node.settle("c")
        assertEquals(ChatStatus.STOPPED, node.c("c").summary!!.status)
    }

    @Test
    fun settleDoesNothingWhenNothingWaits() = runTest {
        val node = node()
        val before = node.c("c")
        node.settle("c")
        node.settle("no-such-chat")
        assertEquals(before, node.c("c"))
    }

    @Test
    fun newToolWorkDoesNotStartWhileStopping() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, settleMillis = 1_000).also { watched += it.watchViolations() }
        val play = launch { node.play("c", ScriptedRun.build { step("First", 100); step("Second", 100); reply("Never") }) }
        advanceTimeBy(50)
        node.perform(StopChat("i1", "c"))
        advanceTimeBy(500)
        assertEquals(listOf("First"), node.c("c").messages.filter { it.role == MessageRole.TOOL }.map { it.text })
        play.join()
        assertTrue(node.c("c").messages.none { it.text == "Second" || it.text == "Never" })
    }

    @Test
    fun aStopThatFinishesHoldsTheQueue() = runTest {
        val node = node()
        node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "one"), QueuedItem("q2", "c", "two"))) }
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        val chat = node.c("c")
        assertEquals(ChatStatus.QUEUE_HELD, chat.summary!!.status)
        assertTrue(chat.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, chat.queueHoldReason)
        assertTrue(chat.queued.all { it.held })
        assertEquals(RunResult.STOPPED, chat.run.result)
        assertEquals(true, chat.run.stopConfirmed)
    }

    @Test
    fun aStopThatIsNotConfirmedLeavesStopUnconfirmed() = runTest {
        val node = node()
        node.stopConfirms = false
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        val chat = node.c("c")
        assertEquals(ChatStatus.STOP_UNCONFIRMED, chat.summary!!.status)
        assertEquals(RunStage.STOPPING, chat.run.stage)
        assertEquals(false, chat.run.stopConfirmed)
        assertNull(chat.run.result)
        assertTrue(chat.summary!!.needsYou)
    }

    @Test
    fun checkStopEndsAnUnconfirmedStopOnceItConfirms() = runTest {
        val node = node()
        node.stopConfirms = false
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        assertTrue(node.perform(CheckStop("i2", "c")) is IntentResult.Accepted)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, node.c("c").summary!!.status)
        node.stopConfirms = true
        assertTrue(node.perform(CheckStop("i3", "c")) is IntentResult.Accepted)
        val chat = node.c("c")
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        assertEquals(RunResult.STOPPED, chat.run.result)
    }

    @Test
    fun checkStopOutsideStopUnconfirmedIsConflict() = runTest {
        val node = node()
        assertEquals(RefusalCode.CONFLICT, node.perform(CheckStop("i1", "c")).code())
        node.perform(StopChat("i2", "c"))
        assertEquals(RefusalCode.CONFLICT, node.perform(CheckStop("i3", "c")).code())
    }

    @Test
    fun forceStopEndsAStoppingRunAsUncertain() = runTest {
        for (confirms in listOf(true, false)) {
            val node = node()
            node.stopConfirms = false
            node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "one"))) }
            node.perform(StopChat("i1", "c"))
            node.settle("c")
            node.stopConfirms = confirms
            assertTrue(node.perform(ForceStop("i2", "c")) is IntentResult.Accepted)
            val chat = node.c("c")
            assertEquals(RunResult.UNCERTAIN, chat.run.result)
            assertFalse(chat.run.active)
            assertTrue(chat.queueHeld)
            assertEquals(ChatStatus.QUEUE_HELD, chat.summary!!.status)
            node.settle("c")
            assertEquals(chat, node.c("c"))
        }
    }

    @Test
    fun forceStopWithoutAStopIsConflict() = runTest {
        val node = node()
        assertEquals(RefusalCode.CONFLICT, node.perform(ForceStop("i1", "c")).code())
        assertEquals(ChatStatus.WORKING, node.c("c").summary!!.status)
    }

    @Test
    fun forceEndsAnUnconfirmedStopBeforeTheScriptsTimeIsUp() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, settleMillis = 1_000).also { watched += it.watchViolations() }
        node.stopConfirms = false
        val play = launch { node.play("c", ScriptedRun.build { thinking(5_000); reply("Never") }) }
        runCurrent()
        node.perform(StopChat("i1", "c"))
        advanceTimeBy(1_001)
        node.perform(ForceStop("i2", "c"))
        play.join()
        assertEquals(RunResult.UNCERTAIN, node.c("c").run.result)
        assertTrue(testScheduler.currentTime < 5_000)
    }

    @Test
    fun stopOnAChatWithNoLiveRunChangesNothing() = runTest {
        val node = node()
        node.setChat("idle") { it.copy(queued = listOf(QueuedItem("q1", "idle", "later"))) }
        val before = node.c("idle")
        assertTrue(node.perform(StopChat("i1", "idle")) is IntentResult.Accepted)
        assertEquals(before, node.c("idle"))
    }

    @Test
    fun stopAllStopsEveryLiveRunOnly() = runTest {
        val node = node()
        node.setLive("d")
        node.setChat("idle") { it }
        val idle = node.c("idle")
        node.perform(StopAll("i1"))
        assertStopping(node.c("c"))
        assertStopping(node.c("d"))
        assertEquals(idle, node.c("idle"))
    }

    /** "c" running with a held queue of one item: `QUEUE_HELD` shows, and hides the run's own status. */
    private fun TestScope.heldNode(withScope: Boolean = false, settleMillis: Long = 0): ScriptedNode = node(withScope, settleMillis).also {
        it.setChat("c") { chat ->
            val held = chat.copy(queued = listOf(QueuedItem("q1", "c", "later", held = true)), queueHeld = true, queueHoldReason = QueueHoldReason.STOPPED)
            it.withStatus(held, ChatStatus.WORKING)
        }
    }

    private fun assertStoppedWithHeldQueue(chat: ChatState, result: RunResult = RunResult.STOPPED) {
        assertEquals(RunStage.IDLE, chat.run.stage)
        assertEquals(result, chat.run.result)
        assertEquals(ChatStatus.QUEUE_HELD, chat.summary!!.status)
        assertEquals("later", chat.queued.single().text)
    }

    /** The reviewer's proof: a run started from a held queue, then stopped, stayed STOPPING for ever. */
    @Test
    fun aStopEndsInTheLiveSampleChatWhoseQueueIsHeld() = runTest {
        val node = SampleNodes.live(this).also { watched += it.watchViolations() }
        assertTrue(node.perform(SendQueuedNow("i1", "chat-queue-held", "chat-queue-held-q1")) is IntentResult.Accepted)
        runCurrent()
        node.perform(StopChat("i2", "chat-queue-held"))
        advanceTimeBy(60_000)
        val chat = node.c("chat-queue-held")
        assertEquals(RunStage.IDLE, chat.run.stage)
        assertEquals(RunResult.STOPPED, chat.run.result)
        assertEquals(ChatStatus.QUEUE_HELD, chat.summary!!.status)
        assertEquals(listOf("chat-queue-held-q2"), chat.queued.map { it.id })
    }

    @Test
    fun aStopEndsInAChatWhoseQueueIsHeldWithAScope() = runTest {
        val node = heldNode(withScope = true, settleMillis = 300)
        node.perform(StopChat("i1", "c"))
        assertEquals(RunStage.STOPPING, node.c("c").run.stage)
        advanceTimeBy(301)
        assertStoppedWithHeldQueue(node.c("c"))
    }

    @Test
    fun aStopEndsInAChatWhoseQueueIsHeldWithSettle() = runTest {
        val node = heldNode()
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        assertStoppedWithHeldQueue(node.c("c"))
    }

    @Test
    fun aStopEndsInAChatWhoseQueueIsHeldThroughPlay() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, settleMillis = 300).also { watched += it.watchViolations() }
        node.setChat("c") { node.held(it.copy(queued = listOf(QueuedItem("q1", "c", "later")))) }
        val play = launch { node.play("c", ScriptedRun.build { thinking(5_000); reply("Never") }) }
        advanceTimeBy(100)
        assertEquals(ChatStatus.QUEUE_HELD, node.c("c").summary!!.status)
        node.perform(StopChat("i1", "c"))
        play.join()
        assertStoppedWithHeldQueue(node.c("c"))
        assertTrue(testScheduler.currentTime < 1_000)
    }

    @Test
    fun forceStopAndCheckStopWorkInAChatWhoseQueueIsHeld() = runTest {
        val forced = heldNode()
        forced.stopConfirms = false
        forced.perform(StopChat("i1", "c"))
        assertEquals(RefusalCode.CONFLICT, forced.perform(CheckStop("i2", "c")).code())
        forced.settle("c")
        assertTrue(forced.perform(ForceStop("i3", "c")) is IntentResult.Accepted)
        assertStoppedWithHeldQueue(forced.c("c"), RunResult.UNCERTAIN)

        val checked = heldNode()
        checked.stopConfirms = false
        checked.perform(StopChat("i1", "c"))
        checked.settle("c")
        val unconfirmed = checked.c("c")
        assertEquals(ChatStatus.STOP_UNCONFIRMED, unconfirmed.summary!!.status)
        assertEquals(false, unconfirmed.run.stopConfirmed)
        checked.stopConfirms = true
        assertTrue(checked.perform(CheckStop("i2", "c")) is IntentResult.Accepted)
        assertStoppedWithHeldQueue(checked.c("c"))
    }

    @Test
    fun resumeQueueClearsTheHoldAndItsReason() = runTest {
        val node = node()
        node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "one"))) }
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        node.perform(ResumeQueue("i2", "c"))
        val chat = node.c("c")
        assertFalse(chat.queueHeld)
        assertNull(chat.queueHoldReason)
        assertFalse(chat.queued.single().held)
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
    }
}
