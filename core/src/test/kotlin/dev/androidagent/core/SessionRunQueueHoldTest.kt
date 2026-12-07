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

package dev.androidagent.core

import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Per-chat holds, editing a waiting turn and sending one now. */
class SessionRunQueueHoldTest {

    @Test fun aHeldChatWaitsAndAnotherRuns() = runTest {
        val rig = Rig(this)
        rig.runner.busy = true
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        rig.queue.enqueue(QueuedTurn(sessionId = "B", prompt = "b1"))
        rig.queue.hold("A", QueueHold.STOPPED)
        rig.runner.busy = false
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertEquals(listOf("b1"), rig.runner.started)
        assertEquals(listOf("a1"), rig.queue.turns.value.map { it.prompt })
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.close()
    }

    @Test fun releaseStartsTheHeldChat() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        rig.queue.release("A"); advanceUntilIdle()
        assertEquals(listOf("a1"), rig.runner.started)
        assertTrue(rig.queue.holds.value.isEmpty())
        rig.close()
    }

    @Test fun aHoldPlacedBeforeAnyTurnCatchesTheNextOne() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        advanceUntilIdle()
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        assertEquals(listOf("a1"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun releaseIfEmptyDropsAHoldWithNoTurnsAndKeepsOneWithTurns() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        assertTrue(rig.queue.releaseIfEmpty("A"))
        assertTrue(rig.queue.holds.value.isEmpty())

        rig.queue.hold("A", QueueHold.STOPPED)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        advanceUntilIdle()
        assertFalse(rig.queue.releaseIfEmpty("A"))
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        assertTrue(rig.runner.started.isEmpty())
        rig.close()
    }

    @Test fun theRunEndingNeverStartsAHeldChatsTurn() = runTest {
        val rig = Rig(this)
        rig.runner.running += "A"
        rig.queue.hold("A", QueueHold.STOPPED)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        advanceUntilIdle()
        rig.runner.running.clear()
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        assertEquals(listOf("a1"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun theHoldEndsWhenTheLastTurnIsCancelled() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a2"))
        advanceUntilIdle()
        val (first, second) = rig.queue.turns.value
        rig.queue.cancel(first.id)
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.queue.cancel(second.id)
        assertTrue(rig.queue.holds.value.isEmpty())
        rig.close()
    }

    @Test fun loadingASavedQueueHoldsEachChatWithTurns() = runTest {
        val rig = Rig(this, saved = savedTurns(), holdPerChat = true)
        advanceUntilIdle()
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertEquals(mapOf("A" to QueueHold.RESTARTED, "B" to QueueHold.RESTARTED), rig.queue.holds.value)
        assertFalse(rig.queue.paused.value)
        assertTrue(rig.runner.started.isEmpty())
        rig.close()
    }

    @Test fun loadingWithoutTheSwitchPausesAsBefore() = runTest {
        val rig = Rig(this, saved = savedTurns(), holdPerChat = false)
        advanceUntilIdle()
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertTrue(rig.queue.paused.value)
        assertTrue(rig.queue.holds.value.isEmpty())
        assertTrue(rig.runner.started.isEmpty())
        rig.close()
    }

    @Test fun holdAllHoldsEveryChatWithTurnsAndNoOther() = runTest {
        val rig = Rig(this)
        rig.runner.busy = true
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        rig.queue.enqueue(QueuedTurn(sessionId = "B", prompt = "b1"))
        rig.queue.holdAll(QueueHold.STOPPED)
        assertEquals(mapOf("A" to QueueHold.STOPPED, "B" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.runner.busy = false
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        rig.close()
    }

    @Test fun editChangesTheTextAndNothingElse() = runTest {
        val rig = Rig(this)
        rig.runner.running += "A"
        val skill = AgentSkill(name = "s", description = "d", path = "p", scope = "user")
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "first"))
        val turn = QueuedTurn(
            sessionId = "A", prompt = "old", model = "m", effort = "high", skill = skill, planMode = true,
            engine = EngineKind.CLAUDE, displayPrompt = "shown",
        )
        rig.queue.enqueue(turn)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "last"))
        advanceUntilIdle()
        assertTrue(rig.queue.edit(turn.id, "new"))
        assertEquals(turn.copy(prompt = "new", displayPrompt = null), rig.queue.turns.value[1])
        assertEquals(listOf("first", "new", "last"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun editOfAStartedTurnIsFalse() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        val turn = QueuedTurn(sessionId = "A", prompt = "a1")
        rig.queue.enqueue(turn)
        advanceUntilIdle()
        assertEquals(listOf("a1"), rig.runner.started)
        assertFalse(rig.queue.edit(turn.id, "changed"))
        assertEquals("a1", rig.runner.turns.single().prompt)
        rig.close()
    }

    @Test fun sendNowOnAnIdleChatStartsThatTurnFirst() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        val turns = listOf("1", "2", "3").map { QueuedTurn(sessionId = "A", prompt = it) }
        turns.forEach { rig.queue.enqueue(it) }
        advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        assertEquals(SessionRunQueue.SentNow.STARTED, rig.queue.sendNow(turns[2].id))
        advanceUntilIdle()
        assertEquals(listOf("3"), rig.runner.started)
        assertTrue(rig.queue.holds.value.isEmpty())
        assertEquals(listOf("1", "2"), rig.queue.turns.value.map { it.prompt })
        // A runs 3 now; 1 and 2 are no longer held and follow when it ends.
        rig.runner.running.clear()
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertEquals(listOf("3", "1"), rig.runner.started)
        rig.close()
    }

    @Test fun sendNowOnARunningChatSteers() = runTest {
        val rig = Rig(this)
        rig.runner.running += "A"
        val turn = QueuedTurn(sessionId = "A", prompt = "steer me")
        rig.queue.enqueue(turn)
        advanceUntilIdle()
        assertEquals(SessionRunQueue.SentNow.STEERED, rig.queue.sendNow(turn.id))
        assertEquals(listOf("steer me"), rig.runner.steered)
        assertTrue(rig.queue.turns.value.isEmpty())
        assertTrue(rig.runner.started.isEmpty())
        rig.close()
    }

    @Test fun sendNowCannotSteerATurnWithImagesOrWhileStartingOrStopping() = runTest {
        val rig = Rig(this)
        rig.runner.running += "A"
        val withImages = QueuedTurn(sessionId = "A", prompt = "look", imagePaths = listOf("/tmp/a.png"))
        val plain = QueuedTurn(sessionId = "A", prompt = "plain")
        rig.queue.enqueue(withImages)
        rig.queue.enqueue(plain)
        advanceUntilIdle()
        assertEquals(SessionRunQueue.SentNow.CANNOT_NOW, rig.queue.sendNow(withImages.id))
        rig.runner.phase = RunPhase.STARTING
        assertEquals(SessionRunQueue.SentNow.CANNOT_NOW, rig.queue.sendNow(plain.id))
        rig.runner.phase = RunPhase.STOPPING
        assertEquals(SessionRunQueue.SentNow.CANNOT_NOW, rig.queue.sendNow(plain.id))
        assertTrue(rig.runner.steered.isEmpty())
        assertEquals(listOf("look", "plain"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun sendNowOfAnUnknownIdIsGone() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        assertEquals(SessionRunQueue.SentNow.GONE, rig.queue.sendNow("nothing"))
        rig.close()
    }

    @Test fun aNewTurnForAHeldChatJoinsTheHold() = runTest {
        val rig = Rig(this)
        advanceUntilIdle()
        rig.queue.hold("A", QueueHold.STOPPED)
        rig.queue.enqueue(QueuedTurn(sessionId = "A", prompt = "a1"))
        rig.runner.freed.emit(Unit); advanceUntilIdle()
        assertTrue(rig.runner.started.isEmpty())
        assertEquals(listOf("a1"), rig.queue.turns.value.map { it.prompt })
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.close()
    }

    private fun savedTurns() = listOf(
        QueuedTurn(sessionId = "A", prompt = "a1"),
        QueuedTurn(sessionId = "B", prompt = "b1"),
        QueuedTurn(sessionId = "A", prompt = "a2"),
    )

    private class Rig(test: TestScope, saved: List<QueuedTurn> = emptyList(), holdPerChat: Boolean = true) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val runner = Runner()
        val store = Store(saved)
        val queue = if (holdPerChat) {
            SessionRunQueue(scope, runner, store, holdPerChat = true)
        } else {
            SessionRunQueue(scope, runner, store)
        }
        fun close() = scope.cancel()
    }

    /** Runs any number of chats at once; [busy] makes every run slot taken. */
    private class Runner : TurnRunner {
        override val freed = MutableSharedFlow<Unit>()
        val running = mutableSetOf<String>()
        var busy = false
        var phase = RunPhase.THINKING
        val started = mutableListOf<String>()
        val turns = mutableListOf<QueuedTurn>()
        val steered = mutableListOf<String>()
        override fun canStart() = !busy
        override fun phaseOf(sessionId: String): RunPhase? = if (sessionId in running) phase else null
        override fun steer(sessionId: String, prompt: String) { steered += prompt }
        override fun start(turn: QueuedTurn): Boolean {
            if (busy || turn.sessionId in running) return false
            started += turn.prompt
            turns += turn
            running += turn.sessionId
            return true
        }
        override fun send(
            sessionId: String, prompt: String, images: List<File>, model: String?, reasoningEffort: String?,
            skill: AgentSkill?, planMode: Boolean, engineKind: EngineKind?,
        ) { started += prompt }
    }

    private class Store(saved: List<QueuedTurn>) : SessionStore {
        private var queued = saved
        override suspend fun loadQueuedTurns() = queued
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) { queued = turns }
        override val sessions = MutableStateFlow(listOf(ChatSession("A", "A", 0, 0), ChatSession("B", "B", 0, 0)))
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(emptyList<ChatMessage>())
        override suspend fun append(message: ChatMessage) = Unit
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }
}
