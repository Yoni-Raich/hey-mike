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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `trySteer`: a steer that says whether the engine took it. */
@OptIn(ExperimentalCoroutinesApi::class)
class TrySteerTest {

    @Test fun `a steer the engine takes appends one user message and says true`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        assertTrue(rig.coordinator.trySteer("Also check the logs"))
        assertEquals(listOf("thread" to "Also check the logs"), rig.engine.steers)
        val message = rig.store.steerMessages().single()
        assertEquals("user", message.role)
        assertEquals("one", message.sessionId)
        assertEquals(listOf("one" to message.id), rig.steered)
        rig.close()
    }

    @Test fun `no run says false`() = runTest {
        val rig = Rig(this)
        assertFalse(rig.coordinator.trySteer("Hello"))
        assertFalse(rig.runs.trySteer("one", "Hello"))
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `a run that is starting says false`() = runTest {
        val rig = Rig(this)
        val open = CompletableDeferred<Unit>()
        rig.engine.openGate = open
        rig.engine.startGate = CompletableDeferred()
        rig.coordinator.send("one", "Work")
        runCurrent()
        assertEquals(RunPhase.STARTING, rig.coordinator.state.value.phase)
        assertFalse(rig.coordinator.trySteer("More"))
        open.complete(Unit)
        runCurrent()
        // turn/start was sent and has not answered: there is no turn to steer yet.
        assertEquals(RunPhase.THINKING, rig.coordinator.state.value.phase)
        assertFalse(rig.coordinator.trySteer("More"))
        assertTrue(rig.engine.steers.isEmpty())
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `a run that is stopping says false`() = runTest {
        val rig = Rig(this, keep = true)
        rig.engine.interruptHangs = true
        rig.startRun()
        rig.coordinator.stop()
        runCurrent()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertFalse(rig.coordinator.trySteer("More"))
        // And once the stop is left unconfirmed.
        advanceUntilIdle()
        assertEquals(false, rig.coordinator.state.value.stopConfirmed)
        assertFalse(rig.coordinator.trySteer("More"))
        assertTrue(rig.engine.steers.isEmpty())
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `an engine whose steer throws says false and writes nothing`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.engine.steerFails = true
        assertFalse(rig.coordinator.trySteer("More"))
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `an engine whose steer never returns says false at the bound`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val gate = CompletableDeferred<Unit>()
        rig.engine.steerGate = gate
        val answer = async { rig.coordinator.trySteer("More") }
        advanceTimeBy(AgentCoordinator.TRY_STEER_BOUND_MS - 1)
        assertFalse(answer.isCompleted)
        advanceTimeBy(2)
        assertTrue(answer.isCompleted)
        assertFalse(answer.await())
        // The engine takes it late: still nothing in the chat, as the answer said.
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("thread" to "More"), rig.engine.steers)
        rig.assertNothingWritten()
        rig.close()
    }

    // ---- races ---------------------------------------------------------------------

    @Test fun `a stop during the steer says false`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.engine.steerGate = CompletableDeferred()
        val answer = async { rig.coordinator.trySteer("More") }
        runCurrent()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertFalse(answer.await())
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `the turn's end during the steer says false`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val gate = CompletableDeferred<Unit>()
        rig.engine.steerGate = gate
        val answer = async { rig.coordinator.trySteer("More") }
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        gate.complete(Unit)
        advanceUntilIdle()
        assertFalse(answer.await())
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `two steers at once both land, each once`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val gate = CompletableDeferred<Unit>()
        rig.engine.steerGate = gate
        val first = async { rig.coordinator.trySteer("First") }
        val second = async { rig.coordinator.trySteer("Second") }
        runCurrent()
        // Both are in flight in the engine at once.
        assertEquals(2, rig.engine.steersInFlight)
        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(first.await())
        assertTrue(second.await())
        assertEquals(setOf("First", "Second"), rig.store.steerMessages().map { it.text }.toSet())
        assertEquals(rig.store.steerMessages().map { it.id }.toSet(), rig.steered.map { it.second }.toSet())
        assertEquals(2, rig.steered.size)
        rig.close()
    }

    @Test fun `a caller that gives up leaves nothing written`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val gate = CompletableDeferred<Unit>()
        rig.engine.steerGate = gate
        val answer = async { rig.coordinator.trySteer("More") }
        runCurrent()
        answer.cancel()
        gate.complete(Unit)
        advanceUntilIdle()
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `a cancelled scope says false`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.scope.cancel()
        val before = testScheduler.currentTime
        assertFalse(rig.coordinator.trySteer("More"))
        // Answered at once, not by the bound.
        assertEquals(before, testScheduler.currentTime)
        rig.assertNothingWritten()
    }

    // ---- fix round 1 ---------------------------------------------------------------

    @Test fun `an onSteered that never returns does not hold trySteer`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.onSteeredAlso = { CompletableDeferred<Unit>().await() }
        val before = testScheduler.currentTime
        assertTrue(rig.coordinator.trySteer("More"))
        assertEquals(before, testScheduler.currentTime)
        assertEquals("More", rig.store.steerMessages().single().text)
        rig.close()
    }

    @Test fun `a trace that throws does not turn a true into a false`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.store.traceFails = CancellationException("Trace gone")
        assertTrue(rig.coordinator.trySteer("More"))
        assertEquals("More", rig.store.steerMessages().single().text)
        assertEquals(1, rig.steered.size)
        rig.close()
    }

    @Test fun `a failing onSteered does not undo the steer and is traced`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.onSteeredAlso = { error("Meta store gone") }
        assertTrue(rig.coordinator.trySteer("More"))
        advanceUntilIdle()
        val id = rig.store.steerMessages().single().id
        val failed = rig.store.traces.single { it["type"]?.jsonPrimitive?.content == "steer_report_failed" }
        assertEquals(id, failed["messageId"]!!.jsonPrimitive.content)
        // The phone's steer too.
        rig.coordinator.steer("Again")
        advanceUntilIdle()
        assertEquals(2, rig.store.traces.count { it["type"]?.jsonPrimitive?.content == "steer_report_failed" })
        assertEquals(2, rig.store.steerMessages().size)
        rig.close()
    }

    @Test fun `a steer the engine took waits past the bound for its write`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val write = CompletableDeferred<Unit>()
        rig.store.appendGate = write
        val answer = async { rig.coordinator.trySteer("More") }
        advanceTimeBy(AgentCoordinator.TRY_STEER_BOUND_MS + 1)
        // The engine took it before the bound: the answer waits for the write, not false.
        assertFalse(answer.isCompleted)
        write.complete(Unit)
        advanceUntilIdle()
        assertTrue(answer.await())
        assertEquals("More", rig.store.steerMessages().single().text)
        assertEquals(1, rig.steered.size)
        rig.close()
    }

    @Test fun `an append that fails says false and reports nothing`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.store.appendFails = true
        assertFalse(rig.coordinator.trySteer("More"))
        assertEquals(listOf("thread" to "More"), rig.engine.steers)
        rig.assertNothingWritten()
        rig.close()
    }

    @Test fun `a stop after the engine took the steer still writes it`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        val write = CompletableDeferred<Unit>()
        rig.store.appendGate = write
        val answer = async { rig.coordinator.trySteer("More") }
        runCurrent()
        assertEquals(listOf("thread" to "More"), rig.engine.steers)
        rig.coordinator.stop()
        runCurrent()
        write.complete(Unit)
        advanceUntilIdle()
        assertTrue(answer.await())
        assertEquals("More", rig.store.steerMessages().single().text)
        assertEquals(1, rig.steered.size)
        assertFalse(rig.coordinator.state.value.active)
        rig.close()
    }

    @Test fun `the phone's steer also reports what it appended`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.steer("More")
        advanceUntilIdle()
        assertEquals(listOf("one" to rig.store.steerMessages().single().id), rig.steered)
        rig.close()
    }

    // ---- AgentRuns and the queue ---------------------------------------------------

    @Test fun `AgentRuns trySteer reaches the right chat among two`() = runTest {
        val rig = Rig(this)
        rig.engine.threadPerChat = true
        runCurrent()
        rig.runs.send("one", "Work")
        runCurrent()
        rig.runs.send("two", "Other work")
        runCurrent()
        assertTrue(rig.runs.trySteer("two", "For two"))
        assertEquals(listOf("thread-two" to "For two"), rig.engine.steers)
        assertEquals("two", rig.store.steerMessages().single().sessionId)
        assertEquals("two", rig.steered.single().first)
        assertFalse(rig.runs.trySteer("three", "Nobody"))
        rig.close()
    }

    @Test fun `a coordinator that runs another chat says false`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        // As when AgentRuns found the slot just before it was reused for "one".
        assertFalse(rig.coordinator.trySteer("two", "For two"))
        assertTrue(rig.engine.steers.isEmpty())
        rig.assertNothingWritten()
        assertTrue(rig.coordinator.trySteer("one", "For one"))
        rig.close()
    }

    @Test fun `a steer the engine refuses through sendNow keeps the turn queued`() = runTest {
        val rig = Rig(this)
        val queue = SessionRunQueue(rig.scope, rig.runs, rig.store)
        rig.startRunThroughRuns()
        val turn = QueuedTurn(sessionId = "one", prompt = "Then this")
        queue.enqueue(turn)
        runCurrent()
        assertEquals(listOf(turn.id), queue.turns.value.map { it.id })
        rig.engine.steerFails = true
        assertEquals(SessionRunQueue.SentNow.CANNOT_NOW, queue.sendNow(turn.id))
        assertEquals(listOf(turn.id), queue.turns.value.map { it.id })
        rig.assertNothingWritten()
        // Taken: it leaves the queue and shows once.
        rig.engine.steerFails = false
        assertEquals(SessionRunQueue.SentNow.STEERED, queue.sendNow(turn.id))
        assertTrue(queue.turns.value.isEmpty())
        assertEquals(listOf("Then this"), rig.store.steerMessages().map { it.text })
        rig.close()
    }

    @Test fun `a steer that times out through sendNow keeps the turn queued`() = runTest {
        val rig = Rig(this)
        val queue = SessionRunQueue(rig.scope, rig.runs, rig.store)
        rig.startRunThroughRuns()
        val turn = QueuedTurn(sessionId = "one", prompt = "Then this")
        queue.enqueue(turn)
        runCurrent()
        rig.engine.steerGate = CompletableDeferred()
        val sent = async { queue.sendNow(turn.id) }
        advanceTimeBy(AgentCoordinator.TRY_STEER_BOUND_MS + 1)
        assertEquals(SessionRunQueue.SentNow.CANNOT_NOW, sent.await())
        assertEquals(listOf(turn.id), queue.turns.value.map { it.id })
        rig.assertNothingWritten()
        rig.close()
    }

    // ---- rig and fakes -------------------------------------------------------------

    private class Rig(private val test: TestScope, private val keep: Boolean = false) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val store = FakeStore()
        val steered = mutableListOf<Pair<String, String>>()
        /** Runs in the node's handler after the report is recorded. */
        var onSteeredAlso: suspend () -> Unit = {}
        private fun coordinator(share: PhoneShare) = AgentCoordinator(
            scope, engine, store, FakeTools(), FakeOverlay(), share = share,
            keepUnconfirmedStop = keep,
            onSteered = { chat, id -> steered += chat to id; onSteeredAlso() },
        )
        /** A coordinator of its own, for the tests of one run. */
        val coordinator = coordinator(PhoneShare())
        /** Runs of several chats, each in its own coordinator. */
        val runs = AgentRuns(scope, engine) { share -> coordinator(share) }

        /** A run of chat "one" on thread "thread", turn "turn", thinking. */
        fun startRun() {
            coordinator.send("one", "Work")
            test.runCurrent()
        }

        fun startRunThroughRuns() {
            test.runCurrent()
            runs.send("one", "Work")
            test.runCurrent()
        }

        /** No steered message, no system line, no report. */
        fun assertNothingWritten() {
            assertTrue(store.steerMessages().isEmpty())
            assertNull(store.messages.firstOrNull { it.role == "system" })
            assertTrue(steered.isEmpty())
        }

        fun close() = scope.cancel()
    }

    private class FakeEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        var steerFails = false
        /** Every steer waits for this when set. */
        var steerGate: CompletableDeferred<Unit>? = null
        var startGate: CompletableDeferred<Unit>? = null
        var openGate: CompletableDeferred<Unit>? = null
        var interruptHangs = false
        /** Each chat gets a thread of its own, "thread-<chat id>"; else every chat is on "thread". */
        var threadPerChat = false
        /** Steers the engine took: thread and text. */
        val steers = mutableListOf<Pair<String, String>>()
        suspend fun emit(value: EngineEvent) = stream.emit(value)
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            openGate?.await()
            return if (threadPerChat) "thread-" + workspace.name.removePrefix("session-") else "thread"
        }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            startGate?.await()
            return "turn"
        }
        var steersInFlight = 0
        override suspend fun steer(threadId: String, turnId: String, prompt: String) {
            steersInFlight++
            steerGate?.await()
            check(!steerFails) { "Could not steer" }
            steers += threadId to prompt
        }
        override suspend fun interrupt(threadId: String, turnId: String) {
            if (interruptHangs) CompletableDeferred<Unit>().await()
        }
        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
        override suspend fun endProcess(threadId: String) = Unit
    }

    private class FakeStore : SessionStore {
        override val sessions = MutableStateFlow(listOf(ChatSession("one", "One", 0, 0), ChatSession("two", "Two", 0, 0)))
        val messages = mutableListOf<ChatMessage>()
        val traces = mutableListOf<JsonObject>()
        /** The append of a steered message waits for this when set. */
        var appendGate: CompletableDeferred<Unit>? = null
        /** The append of a steered message fails. */
        var appendFails = false
        /** Every trace write throws this when set. */
        var traceFails: Throwable? = null
        /** User messages other than each run's own first prompt. */
        fun steerMessages() = messages.filter { isSteer(it) }
        private fun isSteer(message: ChatMessage) = message.role == "user" && message.text !in setOf("Work", "Other work")
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(messages.filter { it.sessionId == sessionId })
        override suspend fun append(message: ChatMessage) {
            if (isSteer(message)) {
                appendGate?.await()
                check(!appendFails) { "Disk full" }
            }
            messages += message
        }
        override suspend fun appendTrace(sessionId: String, entry: JsonObject) {
            traceFails?.let { throw it }
            traces += entry
        }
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
