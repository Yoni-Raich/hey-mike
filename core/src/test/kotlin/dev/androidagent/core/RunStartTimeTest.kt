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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `RunState.startedAt`, and `onSteered`: what the node saves about a run. */
@OptIn(ExperimentalCoroutinesApi::class)
class RunStartTimeTest {

    @Test fun `a run carries its start time from STARTING to its end`() = runTest {
        // A run that completes.
        val rig = Rig(this)
        rig.startRun()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        rig.assertCarried(RunOutcome.COMPLETED)
        rig.close()

        // A stop the engine did not confirm, ended by a force.
        val stuck = Rig(this, keep = true)
        stuck.engine.interruptFails = true
        stuck.startRun()
        stuck.coordinator.stop()
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, stuck.coordinator.state.value.phase)
        assertEquals(1_000L, stuck.coordinator.state.value.startedAt)
        stuck.coordinator.forceStop()
        advanceUntilIdle()
        stuck.assertCarried(RunOutcome.UNKNOWN)
        assertTrue(stuck.seen.any { it.phase == RunPhase.STOPPING && it.stopConfirmed == false })
        stuck.close()
    }

    @Test fun `a run that fails or is stopped drops its start time at the end`() = runTest {
        val failing = Rig(this)
        failing.startRun()
        failing.engine.emit(EngineEvent.Failure("Broke", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        failing.assertCarried(RunOutcome.FAILED)
        failing.close()

        val stopped = Rig(this)
        stopped.startRun()
        stopped.coordinator.stop()
        advanceUntilIdle()
        stopped.assertCarried(RunOutcome.STOPPED)
        stopped.close()

        // An unconfirmed stop that the turn's own end confirms.
        val late = Rig(this, keep = true)
        late.engine.interruptFails = true
        late.startRun()
        late.coordinator.stop()
        advanceUntilIdle()
        late.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        late.assertCarried(RunOutcome.STOPPED)
        late.close()
    }

    @Test fun `an idle state has none`() = runTest {
        val rig = Rig(this)
        assertNull(rig.coordinator.state.value.startedAt)
        assertNull(RunState().startedAt)
        rig.close()
    }

    @Test fun `a steer reports the message it appended`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.steer("Also check the logs")
        advanceUntilIdle()
        val (chat, messageId) = rig.steered.single()
        assertEquals("one", chat)
        val message = rig.store.messages.single { it.id == messageId }
        assertEquals("user", message.role)
        assertEquals("Also check the logs", message.text)
        assertEquals(listOf("Also check the logs"), rig.engine.steers)
        rig.close()
    }

    @Test fun `a steer that is not appended reports nothing`() = runTest {
        val rig = Rig(this)
        rig.engine.steerFails = true
        rig.startRun()
        rig.coordinator.steer("Also check the logs")
        advanceUntilIdle()
        assertTrue(rig.steered.isEmpty())
        assertFalse(rig.store.messages.any { it.role == "user" && it.text == "Also check the logs" })
        rig.close()
    }

    // ---- rig and fakes -------------------------------------------------------------

    private class Rig(private val test: TestScope, keep: Boolean = false) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val store = FakeStore()
        val steered = mutableListOf<Pair<String, String>>()
        val coordinator = AgentCoordinator(
            scope, engine, store, FakeTools(), FakeOverlay(),
            now = { 1_000L },
            keepUnconfirmedStop = keep,
            onSteered = { chat, id -> steered += chat to id },
        )
        /** Every state the run went through, in order. */
        val seen = mutableListOf<RunState>()

        init {
            test.backgroundScope.launch(UnconfinedTestDispatcher(test.testScheduler)) { coordinator.state.collect { seen += it } }
        }

        /** A run of chat "one" on thread "thread", turn "turn", thinking. */
        fun startRun() {
            coordinator.send("one", "Work")
            test.runCurrent()
        }

        /** Every live state of the run had its start time; its end has none and ended as [outcome]. */
        fun assertCarried(outcome: RunOutcome) {
            val runId = coordinator.state.value.runId!!
            val run = seen.filter { it.runId == runId }
            val live = run.filter { it.active }
            assertTrue(live.any { it.phase == RunPhase.STARTING })
            assertTrue(live.any { it.phase == RunPhase.THINKING })
            live.forEach { assertEquals(it.toString(), 1_000L, it.startedAt) }
            val end = coordinator.state.value
            assertFalse(end.active)
            assertNull(end.startedAt)
            assertEquals(outcome, end.outcome)
            val kept = coordinator.outcomes.value["one"]
            assertNotNull(kept)
            assertNull(kept!!.startedAt)
        }

        fun close() = scope.cancel()
    }

    private class FakeEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        var interruptFails = false
        var steerFails = false
        val steers = mutableListOf<String>()
        suspend fun emit(value: EngineEvent) = stream.emit(value)
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) = "thread"
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>) = "turn"
        override suspend fun steer(threadId: String, turnId: String, prompt: String) {
            check(!steerFails) { "Could not steer" }
            steers += prompt
        }
        override suspend fun interrupt(threadId: String, turnId: String) { check(!interruptFails) { "No answer" } }
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
        override suspend fun endProcess(threadId: String) = Unit
    }

    private class FakeStore : SessionStore {
        override val sessions = MutableStateFlow(listOf(ChatSession("one", "One", 0, 0)))
        val messages = mutableListOf<ChatMessage>()
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(messages.filter { it.sessionId == sessionId })
        override suspend fun append(message: ChatMessage) { messages += message }
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) {
            sessions.value = sessions.value.map { if (it.id == sessionId) it.copy(engineThreadId = threadId) else it }
        }
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }

    private class FakeTools : DeviceToolGateway {
        override var definitions = emptyList<ToolDefinition>()
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String) = false
        override fun hidesOverlayDuringCapture(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject) = ToolResult("Done")
        override suspend fun cancel() = Unit
    }

    private class FakeOverlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
        override fun finish(state: OverlayState) = Unit
    }
}
