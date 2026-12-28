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

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import kotlin.time.Duration.Companion.seconds

class ScriptedRunTest {
    /** What was wrong in any state a script published, over the whole test. */
    private var violations: List<String> = emptyList()

    private fun TestScope.node(): ScriptedNode = ScriptedNode(clock = { testScheduler.currentTime }).also {
        it.setChat("c") { chat -> chat }
        violations = it.watchViolations()
    }

    private suspend fun ScriptedNode.c(): ChatState = c("c")

    @After
    fun everyPublishedStateWasConsistent() {
        assertEquals(emptyList<String>(), violations)
    }

    @Test
    fun aRunWalksThroughItsStatuses() = runTest {
        val node = node()
        val script = ScriptedRun.build { thinking(1000); step("Ran tests"); reply("Done") }
        val play = launch { node.play("c", script) }
        advanceTimeBy(500)
        val during = node.c()
        assertEquals(ChatStatus.WORKING, during.summary!!.status)
        assertTrue(during.summary!!.inProgress)
        assertTrue(during.composer.canStop)
        assertTrue(during.run.active)
        assertEquals(Delivery.STEER, during.composer.delivery)
        assertEquals(setOf(Delivery.STEER, Delivery.QUEUE), during.composer.choices)
        assertFalse(play.isCompleted)

        play.join()
        val end = node.c()
        assertEquals(ChatStatus.DONE, end.summary!!.status)
        assertTrue(end.summary!!.unread)
        assertFalse(end.summary!!.inProgress)
        assertEquals(listOf("Ran tests", "Done"), end.messages.map { it.text })
        assertEquals(MessageRole.ASSISTANT, end.messages.last().role)
        assertEquals(MessageState.COMPLETE, end.messages.last().state)
        assertEquals(RunResult.COMPLETED, end.run.result)
        assertFalse(end.run.active)
        assertFalse(end.composer.canStop)
        assertEquals(1000L, testScheduler.currentTime)
    }

    @Test
    fun aRunStartsAsStartingAndOffersQueueOnly() = runTest {
        val node = node()
        val seen = mutableListOf<ChatState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.chat("c").toList(seen) }
        node.play("c", ScriptedRun.build { thinking(10); reply("Hi") })
        val first = seen.first { it.run.runId != null }
        assertEquals(RunStage.STARTING, first.run.stage)
        assertEquals(ChatStatus.STARTING, first.summary!!.status)
        assertEquals(setOf(Delivery.QUEUE), first.composer.choices)
        assertEquals(Delivery.QUEUE, first.composer.delivery)
        assertEquals(DeliveryForce.RUN_STARTING, first.composer.forced)
        assertTrue(first.composer.canStop)
        val next = seen[seen.indexOf(first) + 1]
        assertEquals(RunStage.THINKING, next.run.stage)
        assertEquals(ChatStatus.WORKING, next.summary!!.status)
        assertNull(next.composer.forced)
    }

    @Test
    fun anApprovalWaitsForItsAnswer() = runTest {
        val node = node()
        node.play("c", ScriptedRun.build { approval("Run the tests", "gradlew test"); reply("All green") })
        val waiting = node.c()
        assertEquals(ChatStatus.NEEDS_APPROVAL, waiting.summary!!.status)
        assertTrue(waiting.summary!!.needsYou)
        val card = waiting.run.approval!!
        assertEquals("gradlew test", card.command)
        assertEquals(ApprovalKind.COMMAND, card.kind)
        assertTrue(waiting.messages.isEmpty())

        val answer = node.perform(AnswerApproval("i1", "c", card.id, ApprovalChoice.ALLOW))
        assertTrue(answer is IntentResult.Accepted)
        assertNull(node.c().run.approval)
        advanceUntilIdle()
        val end = node.c()
        assertEquals("All green", end.messages.last().text)
        assertEquals(ChatStatus.DONE, end.summary!!.status)
    }

    @Test
    fun aDenyEndsTheRun() = runTest {
        val node = node()
        node.play("c", ScriptedRun.build { approval("Delete the cache", "rm -r cache"); reply("Deleted") })
        val card = node.c().run.approval!!
        node.perform(AnswerApproval("i1", "c", card.id, ApprovalChoice.DENY))
        advanceUntilIdle()
        val end = node.c()
        assertTrue(end.messages.none { it.text == "Deleted" })
        assertEquals(MessageRole.NOTE, end.messages.last().role)
        assertFalse(end.run.active)
        assertNull(end.run.approval)
        assertFalse(end.composer.canStop)
        assertEquals(ChatStatus.DONE, end.summary!!.status)
        assertEquals(RunResult.COMPLETED, end.run.result)
    }

    @Test
    fun aQuestionWaitsForItsAnswer() = runTest {
        val node = node()
        node.play("c", ScriptedRun.build { question("Which month?", listOf("May", "June")); reply("June it is") })
        val waiting = node.c()
        assertEquals(ChatStatus.NEEDS_ANSWER, waiting.summary!!.status)
        val question = waiting.run.question!!
        assertEquals(listOf("May", "June"), question.options)
        assertTrue(waiting.composer.answersRequest)
        node.perform(AnswerQuestion("i1", "c", question.id, "June"))
        assertFalse(node.c().composer.answersRequest)
        advanceUntilIdle()
        assertEquals("June it is", node.c().messages.last().text)
    }

    @Test
    fun stopEndsTheRunAsStopped() = runTest {
        val node = node()
        val play = launch { node.play("c", ScriptedRun.build { thinking(1000); reply("Never") }) }
        advanceTimeBy(500)
        node.perform(StopChat("i1", "c"))
        play.join()
        advanceUntilIdle()
        val end = node.c()
        assertEquals(RunResult.STOPPED, end.run.result)
        assertEquals(ChatStatus.STOPPED, end.summary!!.status)
        assertTrue(end.messages.none { it.text == "Never" })
        assertFalse(end.composer.canStop)
    }

    @Test
    fun aStopBeforeTheFirstStepEndsThePlay() = runTest(timeout = 10.seconds) {
        val node = node()
        val play = launch { node.play("c", ScriptedRun.build { reply("Never") }) }
        launch { node.perform(StopChat("i1", "c")) }
        advanceUntilIdle()
        assertTrue(play.isCompleted)
        val end = node.c()
        assertEquals(ChatStatus.STOPPED, end.summary!!.status)
        assertEquals(RunResult.STOPPED, end.run.result)
        assertTrue(end.messages.isEmpty())
        node.play("c", ScriptedRun.build { reply("Again") })
        assertEquals("Again", node.c().messages.last().text)
    }

    @Test
    fun aRemoveBeforeTheFirstStepEndsThePlay() = runTest(timeout = 10.seconds) {
        val node = node()
        val play = launch { node.play("c", ScriptedRun.build { reply("Never") }) }
        launch { node.removeChat("c") }
        advanceUntilIdle()
        assertTrue(play.isCompleted)
        assertTrue(node.c().gone)
    }

    @Test
    fun aDenyAtOnceEndsThePlay() = runTest(timeout = 10.seconds) {
        val node = node()
        val play = launch { node.play("c", ScriptedRun.build { approval("Wipe the disk", "format c:"); reply("Wiped") }) }
        runCurrent()
        val card = node.c().run.approval!!
        launch { node.perform(AnswerApproval("i1", "c", card.id, ApprovalChoice.DENY)) }
        advanceUntilIdle()
        assertTrue(play.isCompleted)
        val end = node.c()
        assertEquals(ChatStatus.DONE, end.summary!!.status)
        assertEquals(RunResult.COMPLETED, end.run.result)
        assertTrue(end.messages.none { it.text == "Wiped" })
        node.play("c", ScriptedRun.build { reply("Next") })
        assertEquals("Next", node.c().messages.last().text)
    }

    @Test
    fun aScriptThatThrowsFailsTheCaller() = runTest(timeout = 10.seconds) {
        val node = ScriptedNode(clock = { if (testScheduler.currentTime >= 10) error("clock broke") else testScheduler.currentTime })
        node.setChat("c") { it }
        val failure = runCatching { node.play("c", ScriptedRun.build { thinking(10); reply("x") }) }.exceptionOrNull()
        assertEquals("clock broke", failure?.message)
    }

    @Test
    fun aSubmitWhileRunningFollowsTheComposer() = runTest {
        val node = node()
        val play = launch { node.play("c", ScriptedRun.build { thinking(1000); reply("Done") }) }
        advanceTimeBy(500)
        val steer = node.perform(Submit("i1", "c", "faster")) as IntentResult.Accepted
        assertNull(steer.value)
        assertTrue(node.c().messages.single().steered)
        node.setChat("c") { it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE)) }
        assertTrue(node.perform(Submit("i2", "c", "then this")) is IntentResult.Accepted)
        assertEquals("then this", node.c().queued.single().text)
        assertEquals(1, node.c().summary!!.queuedCount)
        play.join()
    }

    @Test
    fun aStreamedReplyGrowsInPlace() = runTest {
        val node = node()
        val seen = mutableListOf<ChatState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { node.chat("c").toList(seen) }
        node.play("c", ScriptedRun.build { reply("abcdef", chunks = 3) })
        val replies = seen.flatMap { it.messages }.filter { it.role == MessageRole.ASSISTANT }
        assertEquals(1, replies.map { it.id }.toSet().size)
        assertEquals(
            listOf("ab" to MessageState.STREAMING, "abcd" to MessageState.STREAMING, "abcdef" to MessageState.COMPLETE),
            replies.map { it.text to it.state }.distinct(),
        )
    }

    @Test
    fun aFailureAndALimitSetTheirStatuses() = runTest {
        val node = node()
        node.setChat("d") { it }
        node.play("c", ScriptedRun.build { thinking(10); fail("The engine crashed") })
        node.play("d", ScriptedRun.build { limitReached(resetsAt = 5_000) })
        val failed = node.c()
        assertEquals(ChatStatus.FAILED, failed.summary!!.status)
        assertTrue(failed.summary!!.unread)
        assertTrue(failed.summary!!.needsYou)
        assertEquals("The engine crashed", failed.run.failure)
        assertEquals(RunResult.FAILED, failed.run.result)
        assertFalse(failed.run.active)
        val limited = node.c("d")
        assertEquals(ChatStatus.LIMIT_REACHED, limited.summary!!.status)
        assertEquals(5_000L, limited.summary!!.resumesAt)
        assertEquals(5_000L, limited.limit!!.stop!!.resetsAt)
        assertFalse(limited.run.active)
        assertNotNull(limited.limit)
    }
}
