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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A stop the engine does not confirm, with `keepUnconfirmedStop`: it stays, is checked again, or is forced. */
@OptIn(ExperimentalCoroutinesApi::class)
class UnconfirmedStopTest {

    @Test fun `without the switch an unconfirmed stop ends as today`() = runTest {
        val rig = Rig(this, keep = false)
        rig.engine.closeFails = true
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(false, state.stopConfirmed)
        assertEquals("Stopped locally; computer interruption could not be confirmed", state.status)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        rig.close()
    }

    @Test fun `with the switch an unconfirmed stop stays stopping`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        val runId = rig.coordinator.state.value.runId
        rig.runs.stop("one")
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.STOPPING, state.phase)
        assertEquals(false, state.stopConfirmed)
        assertFalse(state.stopped)
        assertEquals("Stop not confirmed", state.status)
        assertEquals(runId, state.runId)
        assertEquals("one", state.sessionId)
        assertEquals(RunPhase.STOPPING, rig.runs.phaseOf("one"))
        assertFalse(rig.coordinator.canStart())
        assertFalse(rig.runs.start(QueuedTurn(sessionId = "one", prompt = "next")))
        // The engine is not closed under it: that is forceStop's to do.
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun `a confirmed stop ends as today with the switch on`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptAnswers += true
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(true, state.stopConfirmed)
        assertTrue(state.stopped)
        assertEquals("Stopped", state.status)
        assertEquals(RunOutcome.STOPPED, state.outcome)
        assertTrue(rig.coordinator.canStart())
        rig.close()
    }

    @Test fun `the turn's own end confirms the stop`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertTrue(state.stopped)
        assertEquals(true, state.stopConfirmed)
        assertEquals(RunOutcome.STOPPED, state.outcome)
        assertTrue(rig.coordinator.canStart())
        rig.close()
    }

    @Test fun `checkStop interrupts again and confirms`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptAnswers += listOf(false, true)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertTrue(rig.coordinator.checkStop())
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(true, state.stopConfirmed)
        assertEquals(2, rig.engine.interrupts)
        rig.close()
    }

    @Test fun `checkStop that is not confirmed changes nothing`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val before = rig.coordinator.state.value
        assertFalse(rig.coordinator.checkStop())
        assertEquals(before, rig.coordinator.state.value)
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertEquals(2, rig.engine.interrupts)
        rig.close()
    }

    @Test fun `forceStop ends the process and the run is unknown`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        val freed = mutableListOf<Any?>()
        val watch = rig.scope.launch { rig.runs.freed.collect { freed += it } }
        runCurrent()
        freed.clear()
        assertTrue(rig.runs.forceStop("one"))
        advanceUntilIdle()
        assertEquals(listOf("thread"), rig.engine.ended)
        assertFalse(rig.engine.closed)
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertTrue(state.stopped)
        assertEquals(false, state.stopConfirmed)
        assertEquals("Stopped; what the last step did is not known", state.status)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertEquals(RunOutcome.UNKNOWN, rig.runs.outcomeOf("one")?.outcome)
        assertEquals(listOf<Any?>(true), freed)
        assertNull(rig.runs.phaseOf("one"))
        watch.cancel()
        rig.close()
    }

    @Test fun `no tool call is accepted during an unconfirmed stop`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.ToolCall("call-1", "tap", buildJsonObject {}, "thread", "turn"))
        advanceUntilIdle()
        assertEquals(0, rig.tools.executions)
        val answer = rig.engine.answers.single()
        assertFalse(answer.success)
        assertEquals("Run stopped. No device action was performed.", answer.text)
        assertEquals(RunPhase.STOPPING, rig.runs.phaseOf("one"))
        rig.close()
    }

    @Test fun `checkStop and forceStop on a chat with no unconfirmed stop are false`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        // "one" runs and was never stopped; "two" does not run at all.
        assertFalse(rig.runs.checkStop("one"))
        assertFalse(rig.runs.forceStop("one"))
        assertFalse(rig.runs.checkStop("two"))
        assertFalse(rig.runs.forceStop("two"))
        assertEquals(0, rig.engine.interrupts)
        assertTrue(rig.engine.ended.isEmpty())
        assertEquals(RunPhase.THINKING, rig.runs.phaseOf("one"))
        rig.close()
    }

    // ---- races ---------------------------------------------------------------------

    @Test fun `a second stop during an unconfirmed stop checks again`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptAnswers += listOf(false, true)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertEquals(2, rig.engine.interrupts)
        assertEquals(RunPhase.IDLE, rig.coordinator.state.value.phase)
        assertEquals(true, rig.coordinator.state.value.stopConfirmed)
        rig.close()
    }

    @Test fun `the turn's end seen while the stop still waits confirms it`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptHangs = true
        rig.startRun()
        rig.coordinator.stop()
        runCurrent()
        // The interrupt has not answered; the turn ends anyway, then the grace runs out.
        rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(true, state.stopConfirmed)
        rig.close()
    }

    @Test fun `a turn end caused by forceStop does not confirm`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        // As Claude does: ending the process ends its turn as interrupted, and
        // that event is handled while forceStop still waits for endProcess.
        rig.engine.onEndProcess = { rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn")) }
        val ended = CompletableDeferred<Unit>()
        rig.engine.endGate = ended
        rig.scope.launch { rig.coordinator.forceStop() }
        runCurrent()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        ended.complete(Unit)
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertEquals("Stopped; what the last step did is not known", state.status)
        rig.close()
    }

    @Test fun `forceStop during checkStop wins over a late confirmation`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val answer = CompletableDeferred<Unit>()
        rig.engine.interruptGate = answer
        // The engine answers, but only after the run has ended another way.
        rig.engine.interruptAnswers += true
        val ended = CompletableDeferred<Unit>()
        rig.engine.endGate = ended
        val check = rig.scope.async { rig.coordinator.checkStop() }
        runCurrent()
        rig.scope.launch { rig.coordinator.forceStop() }
        runCurrent()
        // The interrupt answers while forceStop still waits for endProcess.
        answer.complete(Unit)
        runCurrent()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        // checkStop answered then: the run had not ended yet, the force had it.
        assertTrue(check.isCompleted)
        assertFalse(check.await())
        ended.complete(Unit)
        advanceUntilIdle()
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        assertEquals(listOf("thread"), rig.engine.ended)
        rig.close()
    }

    @Test fun `the turn's end during checkStop ends the run once`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val answer = CompletableDeferred<Unit>()
        rig.engine.interruptGate = answer
        // The engine answers, but only after the run has ended another way.
        rig.engine.interruptAnswers += true
        val check = rig.scope.async { rig.coordinator.checkStop() }
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn"))
        runCurrent()
        val ended = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, ended.phase)
        answer.complete(Unit)
        advanceUntilIdle()
        assertTrue(check.await())
        assertEquals(ended, rig.coordinator.state.value)
        assertEquals(1, rig.overlay.finished.size)
        rig.close()
    }

    @Test fun `forceStop after the turn's own end does nothing`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        rig.coordinator.forceStop()
        advanceUntilIdle()
        assertTrue(rig.engine.ended.isEmpty())
        assertEquals(RunOutcome.STOPPED, rig.coordinator.state.value.outcome)
        rig.close()
    }

    @Test fun `a turn that starts after the stop can be checked`() = runTest {
        val rig = Rig(this)
        rig.engine.startGate = CompletableDeferred()
        rig.coordinator.send("one", "Work")
        runCurrent()
        // turn/start was sent and has not answered: there is no turn to interrupt.
        rig.coordinator.stop()
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertEquals(0, rig.engine.interrupts)
        // The turn's id arrives: the coordinator interrupts it by itself, once.
        rig.engine.interruptAnswers += true
        rig.engine.emit(EngineEvent.TurnStarted("thread", "late-turn"))
        advanceUntilIdle()
        assertEquals(listOf("late-turn"), rig.engine.interruptedTurns)
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(true, state.stopConfirmed)
        rig.close()
    }

    @Test fun `a late turn id is checked by itself only once`() = runTest {
        val rig = Rig(this)
        rig.engine.startGate = CompletableDeferred()
        rig.coordinator.send("one", "Work")
        runCurrent()
        rig.coordinator.stop()
        advanceUntilIdle()
        // That interrupt is not answered; a second TurnStarted asks nothing more.
        rig.engine.emit(EngineEvent.TurnStarted("thread", "late-turn"))
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.TurnStarted("thread", "other-turn"))
        advanceUntilIdle()
        assertEquals(listOf("late-turn"), rig.engine.interruptedTurns)
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        rig.close()
    }

    // ---- fix round 1 ---------------------------------------------------------------

    // Ruling (c) of task 3: a failure that names no thread and no turn does not
    // say the turn stopped, so it ends the stop as not confirmed.
    @Test fun `a threadless failure ends an unconfirmed stop as not confirmed`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.Failure("Codex stopped"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertTrue(state.stopped)
        assertEquals(false, state.stopConfirmed)
        assertEquals("Stopped; what the last step did is not known", state.status)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertTrue(rig.engine.ended.isEmpty())
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun `an uncertain threadless failure ends an unconfirmed stop as unknown`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.Failure("The connection to Codex was lost", uncertain = true))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertTrue(state.stopped)
        assertEquals(false, state.stopConfirmed)
        assertEquals("Stopped; what the last step did is not known", state.status)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertNull(rig.runs.phaseOf("one"))
        // Ended like a force, without one.
        assertTrue(rig.engine.ended.isEmpty())
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun `an uncertain failure of the thread ends the stop as unknown`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.Failure("Lost", threadId = "thread", uncertain = true))
        advanceUntilIdle()
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        assertEquals("Stopped; what the last step did is not known", rig.coordinator.state.value.status)
        rig.close()
    }

    @Test fun `an uncertain failure while the stop still waits ends it as unknown`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptHangs = true
        rig.startRun()
        rig.coordinator.stop()
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("The connection to Codex was lost", uncertain = true))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertEquals("Stopped; what the last step did is not known", state.status)
        rig.close()
    }

    @Test fun `an interrupt that throws an error still leaves a stop that can end`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptError = true
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertEquals("Stop not confirmed", rig.coordinator.state.value.status)
        rig.coordinator.forceStop()
        advanceUntilIdle()
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        rig.close()
    }

    @Test fun `forceStop ends the run when endProcess never returns`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        rig.engine.endGate = CompletableDeferred()
        assertTrue(rig.runs.forceStop("one"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertNull(rig.runs.phaseOf("one"))
        assertTrue(rig.coordinator.canStart())
        rig.close()
    }

    @Test fun `two forceStops at once end the process once`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        val ended = CompletableDeferred<Unit>()
        rig.engine.endGate = ended
        rig.scope.launch { rig.coordinator.forceStop() }
        runCurrent()
        rig.scope.launch { rig.coordinator.forceStop() }
        runCurrent()
        ended.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("thread"), rig.engine.ended)
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        assertEquals(1, rig.overlay.finished.size)
        rig.close()
    }

    @Test fun `checkStop and forceStop during the stop's own wait do nothing`() = runTest {
        val rig = RunsRig(this)
        rig.engine.interruptHangs = true
        rig.startRun()
        rig.runs.stop("one")
        runCurrent()
        assertEquals("Stopping", rig.coordinator.state.value.status)
        assertFalse(rig.runs.checkStop("one"))
        assertFalse(rig.runs.forceStop("one"))
        assertFalse(rig.coordinator.checkStop())
        rig.coordinator.forceStop()
        runCurrent()
        assertEquals(1, rig.engine.interrupts)
        assertTrue(rig.engine.ended.isEmpty())
        advanceUntilIdle()
        assertEquals("Stop not confirmed", rig.coordinator.state.value.status)
        rig.close()
    }

    @Test fun `the turn's end reaches the stuck chat among two`() = runTest {
        val rig = RunsRig(this)
        rig.engine.threadPerChat = true
        runCurrent()
        // "two" takes the first slot, so an event nobody owns would go there, not to "one".
        rig.runs.send("two", "Other work")
        runCurrent()
        rig.runs.send("one", "Work")
        runCurrent()
        val one = rig.runs.slots.single { it.state.value.sessionId == "one" }
        assertTrue(rig.runs.slots.first() !== one)
        rig.runs.stop("one")
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.runs.phaseOf("one"))
        // "two"'s events leave "one" alone.
        rig.engine.emit(EngineEvent.TextDelta("busy", "thread-two", "turn"))
        advanceUntilIdle()
        assertEquals(RunPhase.STOPPING, rig.runs.phaseOf("one"))
        // "one"'s own end ends it, and "two" goes on.
        rig.engine.emit(EngineEvent.TurnFinished("interrupted", threadId = "thread-one", turnId = "turn"))
        advanceUntilIdle()
        assertNull(rig.runs.phaseOf("one"))
        assertEquals(true, one.state.value.stopConfirmed)
        assertEquals(RunPhase.THINKING, rig.runs.phaseOf("two"))
        // And "two"'s end leaves "one"'s result as it was.
        val result = one.state.value
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn"))
        advanceUntilIdle()
        assertNull(rig.runs.phaseOf("two"))
        assertEquals(result, one.state.value)
        rig.close()
    }

    @Test fun `a stop before any thread is opened is confirmed`() = runTest {
        val rig = Rig(this)
        rig.engine.openGate = CompletableDeferred()
        rig.engine.startGate = CompletableDeferred()
        rig.coordinator.send("one", "Work")
        runCurrent()
        rig.coordinator.stop()
        advanceUntilIdle()
        // No thread was opened, so no turn could start: that stop is confirmed.
        assertEquals(RunPhase.IDLE, rig.coordinator.state.value.phase)
        assertEquals(true, rig.coordinator.state.value.stopConfirmed)
        rig.close()
    }

    // ---- task 3: a bounded force, and failures that name no thread ------------------

    @Test fun `a sign-in failure during the stop's own wait ends it as not confirmed`() = runTest {
        val rig = Rig(this)
        rig.engine.interruptHangs = true
        rig.startRun()
        rig.coordinator.stop()
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("Sign-in failed"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(false, state.stopConfirmed)
        assertEquals("Stopped; what the last step did is not known", state.status)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertTrue(rig.engine.ended.isEmpty())
        rig.close()
    }

    @Test fun `a certain failure of the stop's own thread still confirms it`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.engine.emit(EngineEvent.Failure("Turn failed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(true, state.stopConfirmed)
        assertEquals(RunOutcome.STOPPED, state.outcome)
        rig.close()
    }

    @Test fun `a slow endProcess is cancelled when the force stops waiting`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        rig.engine.endSlowMs = 10_000
        assertTrue(rig.runs.forceStop("one"))
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        advanceUntilIdle()
        assertEquals(listOf("thread"), rig.engine.ended)
        assertTrue(rig.engine.endCancelled)
        // It never lands after the run has ended, where a new turn may be.
        assertTrue(rig.engine.endedLate.isEmpty())
        rig.close()
    }

    @Test fun `forceStop on a cancelled scope still ends the process`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.scope.cancel()
        rig.coordinator.forceStop()
        advanceUntilIdle()
        assertEquals(listOf("thread"), rig.engine.ended)
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
    }

    @Test fun `on a cancelled scope a slow endProcess is still cancelled after the wait`() = runTest {
        val rig = Rig(this)
        rig.startRun()
        rig.coordinator.stop()
        advanceUntilIdle()
        rig.scope.cancel()
        rig.engine.endSlowMs = 10_000
        rig.coordinator.forceStop()
        assertEquals(RunOutcome.UNKNOWN, rig.coordinator.state.value.outcome)
        advanceUntilIdle()
        assertEquals(listOf("thread"), rig.engine.ended)
        assertTrue(rig.engine.endCancelled)
        assertTrue(rig.engine.endedLate.isEmpty())
    }

    @Test fun `a failure during a force is noted and only the force ends the run`() = runTest {
        val rig = RunsRig(this)
        rig.startRun()
        rig.runs.stop("one")
        advanceUntilIdle()
        val ended = CompletableDeferred<Unit>()
        rig.engine.endGate = ended
        rig.scope.launch { rig.runs.forceStop("one") }
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("The connection to Codex was lost", uncertain = true))
        runCurrent()
        // The process is still being ended: the run and its slot stay.
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertEquals(RunPhase.STOPPING, rig.runs.phaseOf("one"))
        assertFalse(rig.coordinator.canStart())
        ended.complete(Unit)
        advanceUntilIdle()
        val state = rig.coordinator.state.value
        assertEquals(RunPhase.IDLE, state.phase)
        assertEquals(RunOutcome.UNKNOWN, state.outcome)
        assertEquals("Stopped; what the last step did is not known", state.status)
        assertEquals(1, rig.overlay.finished.size)
        rig.close()
    }

    // ---- rigs and fakes, after AgentCoordinatorTest's ------------------------------

    private class Rig(test: TestScope, keep: Boolean = true) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val store = FakeStore()
        val overlay = FakeOverlay()
        val tools = FakeTools()
        val coordinator = AgentCoordinator(scope, engine, store, tools, overlay, keepUnconfirmedStop = keep)
        val testScope = test

        /** A run of chat "one" on thread "thread", turn "turn", thinking. */
        fun startRun() {
            coordinator.send("one", "Work")
            testScope.runCurrent()
        }

        fun close() = scope.cancel()
    }

    private class RunsRig(test: TestScope) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val store = FakeStore()
        val overlay = FakeOverlay()
        val tools = FakeTools()
        val runs = AgentRuns(scope, engine) { share ->
            AgentCoordinator(scope, engine, store, tools, overlay, share = share, keepUnconfirmedStop = true)
        }
        val coordinator: AgentCoordinator get() = runs.slots.first()
        val testScope = test

        fun startRun() {
            testScope.runCurrent()
            runs.send("one", "Work")
            testScope.runCurrent()
        }

        fun close() = scope.cancel()
    }

    private class FakeEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        /** What each interrupt does in turn: true answers, false fails. Empty: fails. */
        val interruptAnswers = ArrayDeque<Boolean>()
        /** Every interrupt waits for this when set. */
        var interruptGate: CompletableDeferred<Unit>? = null
        var interruptHangs = false
        /** Every interrupt throws an Error, not an Exception. */
        var interruptError = false
        /** Each chat gets a thread of its own, "thread-<chat id>"; else every chat is on "thread". */
        var threadPerChat = false
        var interrupts = 0
        val interruptedTurns = mutableListOf<String>()
        var openGate: CompletableDeferred<Unit>? = null
        var startGate: CompletableDeferred<Unit>? = null
        var closed = false
        var closeFails = false
        val ended = mutableListOf<String>()
        var onEndProcess: (suspend () -> Unit)? = null
        /** endProcess waits for this when set. */
        var endGate: CompletableDeferred<Unit>? = null
        val answers = mutableListOf<ToolResult>()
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
        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit
        override suspend fun interrupt(threadId: String, turnId: String) {
            interrupts++
            interruptedTurns += turnId
            interruptGate?.await()
            if (interruptError) throw AssertionError("Engine broke")
            if (interruptHangs) CompletableDeferred<Unit>().await()
            check(interruptAnswers.removeFirstOrNull() == true) { "No answer to the interrupt" }
        }
        override suspend fun answerTool(requestId: String, result: ToolResult) { answers += result }
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() {
            check(!closeFails) { "Could not close" }
            closed = true
        }
        override suspend fun endProcess(threadId: String) {
            ended += threadId
            onEndProcess?.invoke()
            try {
                endGate?.await()
                if (endSlowMs > 0) {
                    delay(endSlowMs)
                    endedLate += threadId
                }
            } catch (cancelled: CancellationException) {
                endCancelled = true
                throw cancelled
            }
        }
        /** endProcess takes this long, then lands in [endedLate]. */
        var endSlowMs = 0L
        val endedLate = mutableListOf<String>()
        var endCancelled = false
    }

    private class FakeStore : SessionStore {
        override suspend fun loadQueuedTurns() = emptyList<QueuedTurn>()
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) = Unit
        override val sessions = MutableStateFlow(listOf(ChatSession("one", "One", 0, 0), ChatSession("two", "Two", 0, 0)))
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
        var revoked = true
        var executions = 0
        override fun beginRun(runId: String, workspace: File) { revoked = false }
        override fun revoke() { revoked = true }
        override fun needsControl(name: String) = name == "tap"
        override fun hidesOverlayDuringCapture(name: String) = false
        override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
            executions++
            return ToolResult("Done")
        }
        override suspend fun cancel() = Unit
    }

    private class FakeOverlay : ControlOverlay {
        val finished = mutableListOf<OverlayState>()
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
        override fun finish(state: OverlayState) { finished += state }
    }
}
