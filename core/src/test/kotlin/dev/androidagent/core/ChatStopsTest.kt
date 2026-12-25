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
import org.junit.Assert.assertTrue
import org.junit.Test

/** A Stop holds the chat it was pressed in, and only that one. */
class ChatStopsTest {
    private fun turn(chat: String, text: String) = QueuedTurn(sessionId = chat, prompt = text)

    @Test fun stoppingOneChatLetsAnotherChatsQueuedTurnStart() = runTest {
        val rig = Rig(this)
        rig.send("A", "a1"); rig.send("B", "b1")
        rig.stops.enqueue(turn("A", "a2")); rig.stops.enqueue(turn("B", "b2"))
        rig.stops.stop("A")
        rig.end("A"); rig.end("B")
        assertEquals(listOf("a1", "b1", "b2"), rig.runs.started)
        assertEquals(mapOf("A" to QueueHold.STOPPED), rig.queue.holds.value)
        rig.close()
    }

    @Test fun afterAStopWithNothingQueuedTheNextMessageStarts() = runTest {
        val rig = Rig(this)
        rig.send("A", "a1")
        rig.stops.stop("A")
        rig.end("A")
        assertTrue(rig.queue.holds.value.isEmpty())
        rig.send("A", "a2")
        assertEquals(listOf("a1", "a2"), rig.runs.started)
        rig.close()
    }

    @Test fun aNewMessageRunsBesideTheHeldOnesAndResumeStartsThem() = runTest {
        val rig = Rig(this)
        rig.send("A", "a1")
        rig.stops.enqueue(turn("A", "held"))
        rig.stops.stop("A")
        rig.end("A")
        rig.send("A", "new")
        assertEquals(listOf("a1", "new"), rig.runs.started)
        rig.end("A")
        assertEquals("the held turn waits for the user", listOf("a1", "new"), rig.runs.started)
        rig.stops.resume("A"); advanceUntilIdle()
        assertEquals(listOf("a1", "new", "held"), rig.runs.started)
        rig.close()
    }

    @Test fun aStopPressedWhileATurnIsPreparedHoldsIt() = runTest {
        val rig = Rig(this)
        rig.send("A", "a1")
        val seen = rig.stops.stopsOf("A")
        rig.stops.stop("A")
        rig.end("A")
        rig.stops.enqueue(turn("A", "prepared"), seen); advanceUntilIdle()
        assertEquals(listOf("a1"), rig.runs.started)
        assertEquals(1, rig.queue.turns.value.size)
        // Another chat's Stop is not this chat's.
        val other = rig.stops.stopsOf("B")
        rig.stops.stop("A")
        rig.stops.enqueue(turn("B", "b1"), other); advanceUntilIdle()
        assertEquals(listOf("a1", "b1"), rig.runs.started)
        rig.close()
    }

    @Test fun afterARestartAMessageAndALimitContinuationRunWhileSavedTurnsWait() = runTest {
        val rig = Rig(this, saved = listOf(turn("A", "saved A"), turn("B", "saved B")))
        // Sent before the saved queue was read, as a woken app does.
        rig.stops.send(QueuedTurn(sessionId = "A", prompt = "continue", requiresLiveGuard = true, dispatchGuard = { true }))
        advanceUntilIdle()
        assertEquals(listOf("continue"), rig.runs.started)
        rig.stops.send(QueuedTurn(sessionId = "B", prompt = "revoked", requiresLiveGuard = true, dispatchGuard = { false }))
        rig.send("C", "c1")
        assertEquals(listOf("continue", "c1"), rig.runs.started)
        // Nothing is queued in C, so Resume there means the others.
        rig.stops.resume("C"); advanceUntilIdle()
        assertEquals(listOf("continue", "c1", "saved B"), rig.runs.started)
        rig.close()
    }

    @Test fun theHoldStaysWhileAChildIsStillStopping() = runTest {
        val rig = Rig(this)
        rig.runs.children["A"] = listOf("B")
        rig.send("A", "a1"); rig.send("B", "child")
        rig.stops.stop("A")
        rig.end("A")
        assertEquals(setOf("A"), rig.queue.holds.value.keys)
        rig.end("B")
        assertTrue(rig.queue.holds.value.isEmpty())
        rig.close()
    }

    @Test fun stopAllHoldsEveryRunningChatAndItsQueue() = runTest {
        val rig = Rig(this)
        rig.send("A", "a1"); rig.send("B", "b1")
        rig.stops.enqueue(turn("A", "a2")); rig.stops.enqueue(turn("B", "b2"))
        rig.stops.stopAll()
        rig.end("A"); rig.end("B")
        assertEquals(listOf("a1", "b1"), rig.runs.started)
        rig.stops.resume("C"); advanceUntilIdle()
        assertEquals(listOf("a1", "b1", "a2", "b2"), rig.runs.started)
        rig.close()
    }

    private inner class Rig(private val test: TestScope, saved: List<QueuedTurn> = emptyList()) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val runs = Runs()
        val queue = SessionRunQueue(scope, runs, Store(saved), holdPerChat = true)
        val stops = ChatStops(scope, queue, runs)
        suspend fun send(chat: String, text: String) { stops.send(turn(chat, text)); test.advanceUntilIdle() }
        suspend fun end(chat: String) { runs.phases.remove(chat); runs.freed.emit(Unit); test.advanceUntilIdle() }
        fun close() = scope.cancel()
    }

    private class Runs : StoppableRuns {
        override val freed = MutableSharedFlow<Unit>()
        val phases = linkedMapOf<String, RunPhase>()
        val children = mutableMapOf<String, List<String>>()
        val started = mutableListOf<String>()
        override fun canStart() = true
        override fun phaseOf(sessionId: String) = phases[sessionId]
        override fun family(sessionId: String) = listOf(sessionId) + children[sessionId].orEmpty()
        override fun ancestorsOf(sessionId: String) = children.filterValues { sessionId in it }.keys.toList()
        override fun runningChats() = phases.keys.toList()
        override fun stop(sessionId: String) = family(sessionId).forEach { if (it in phases) phases[it] = RunPhase.STOPPING }
        override fun stop() = phases.keys.toList().forEach { phases[it] = RunPhase.STOPPING }
        override fun steer(sessionId: String, prompt: String) = Unit
        override fun start(turn: QueuedTurn): Boolean {
            if (turn.sessionId in phases) return false
            started += turn.prompt
            phases[turn.sessionId] = RunPhase.THINKING
            return true
        }
        override fun send(
            sessionId: String, prompt: String, images: List<File>, model: String?, reasoningEffort: String?,
            skill: AgentSkill?, planMode: Boolean, engineKind: EngineKind?,
        ) = Unit
    }

    private class Store(private var queued: List<QueuedTurn>) : SessionStore {
        override suspend fun loadQueuedTurns() = queued
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) { queued = turns }
        override val sessions = MutableStateFlow(listOf("A", "B", "C").map { ChatSession(it, it, 0, 0) })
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
