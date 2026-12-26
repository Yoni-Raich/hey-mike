package dev.androidagent.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionAgentDeliveryTest {
    private fun update(text: String = "Progress", status: String = "running", allowed: (String) -> Boolean = { true }) =
        SessionAgentUpdate(SessionAgentTask("task", "request", "parent", "Read notes", "Original task", EngineKind.CODEX,
            sessionId = "child", createdAt = 0, runId = "run", status = status,
            result = if (status == "completed") text else null),
            listOf(SessionAgentOutput("message", "assistant", text, "complete")), true, listOf("parent"), allowed)

    @Test fun burstsAreBatchedInOrderAndAStartingParentKeepsItsResultUntilReady() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>()
        val changes = MutableStateFlow(0)
        val received = mutableListOf<List<SessionAgentUpdate>>()
        var ready = false
        SessionAgentDelivery(scope, events, changes, { true }, { _, batch, _ ->
            if (!ready) false else { received += batch; true }
        })
        runCurrent()
        repeat(70) { events.emit(update("Step $it")) }
        events.emit(update("Final", "completed"))
        advanceTimeBy(501); runCurrent()
        assertTrue(received.isEmpty())
        ready = true; changes.value++
        advanceTimeBy(501); runCurrent()
        assertEquals(1, received.size)
        assertEquals((0..69).map { "Step $it" } + "Final", received.single().map { it.outputs.single().text })
        advanceTimeBy(1_001); runCurrent()
        assertEquals(1, received.size)
        scope.cancel()
    }

    @Test fun stopWhilePendingDoesNotWakeAPausedParentAndAnUnknownDeliveryIsNotRetried() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>()
        val changes = MutableStateFlow(0)
        var allowed = true; var calls = 0; var failures = 0
        SessionAgentDelivery(scope, events, changes, { false }, { _, _, _ -> calls++; error("Reply lost") },
            failed = { _, _ -> failures++ })
        runCurrent()
        events.emit(update(allowed = { allowed }))
        allowed = false
        advanceTimeBy(501); runCurrent()
        assertEquals(0, calls)
        events.emit(update("New authorized task"))
        advanceTimeBy(501); runCurrent()
        assertEquals(1, calls); assertEquals(1, failures)
        changes.value++; advanceTimeBy(1_001); runCurrent()
        assertEquals(1, calls)
        scope.cancel()
    }

    @Test fun aFailureThatCannotBeToldDoesNotEndDeliveryToTheOtherChats() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>()
        val received = mutableListOf<String>()
        SessionAgentDelivery(scope, events, MutableStateFlow(0), { true },
            { parent, _, _ -> if (parent == "parent") error("Reply lost"); received += parent; true },
            failed = { _, _ -> error("The disk is full") })
        runCurrent()
        events.emit(update("Done", "completed")); events.emit(update("Other", "completed").copy(parents = listOf("other")))
        advanceTimeBy(501); runCurrent()
        events.emit(update("Later", "completed").copy(parents = listOf("other")))
        advanceTimeBy(1_001); runCurrent()
        assertEquals(listOf("other", "other"), received)
        scope.cancel()
    }

    @Test fun aParentThatWaitsForItsUserIsAskedLessAndLessOftenAndAtOnceAfterAChange() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>(); val changes = MutableStateFlow(0)
        var asked = 0; var ready = false
        SessionAgentDelivery(scope, events, changes, { true }, { _, _, _ -> asked++; ready })
        runCurrent()
        events.emit(update("Done", "completed"))
        advanceTimeBy(600_000); runCurrent()
        assertTrue("asked $asked times in ten minutes", asked in 10..40)
        ready = true; changes.value++
        advanceTimeBy(501); runCurrent()
        val delivered = asked
        advanceTimeBy(600_000); runCurrent()
        assertEquals(delivered, asked)
        scope.cancel()
    }

    @Test fun realtimeReceivesAllTextAsQuietContextAndRespectsStopBetweenPackets() = runTest {
        val long = "אבג🙂".repeat(6_000) + "TAIL_PRESERVED"
        val contexts = mutableListOf<Pair<String, String>>()
        val final = update(long, "completed")
        final.deliverVoiceContext({ guidance, quoted -> contexts += guidance to quoted }, { true })
        assertTrue(contexts.size > 1)
        assertTrue(contexts.all { it.first.contains("not a user message") && it.first.contains("approval") })
        assertTrue(contexts.last().second.contains("TAIL_PRESERVED"))
        assertEquals(final.quoted(), contexts.joinToString("") { it.second.substringAfter('\n') })
        assertTrue(contexts.all { !it.second.last().isHighSurrogate() })
        assertTrue(contexts.all { it.first.contains("quiet context only") })
        contexts.clear()
        var allowed = true
        final.deliverVoiceContext({ guidance, quoted -> contexts += guidance to quoted; allowed = false }, { allowed })
        assertEquals(1, contexts.size)
    }

    private fun piece(text: String, offset: Int, state: String = "streaming", status: String = "running", replace: Boolean = false) =
        update(status = status).copy(statusChanged = false,
            outputs = listOf(SessionAgentOutput("message", "assistant", text, state, offset, replace)))

    @Test fun aTypedParentReadsAFinishedMessageOnceNotEveryPieceOfIt() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>()
        val received = mutableListOf<List<SessionAgentUpdate>>()
        SessionAgentDelivery(scope, events, MutableStateFlow(0), { true }, { _, batch, _ -> received += batch; true },
            finishedOnly = { true })
        runCurrent()
        repeat(20) { events.emit(piece("ab", it * 2)); advanceTimeBy(600); runCurrent() }
        assertTrue(received.isEmpty())
        events.emit(piece("", 40, state = "complete"))
        advanceTimeBy(501); runCurrent()
        assertEquals(1, received.size)
        val said = SessionAgentUpdate.merged(received.single()).single().outputs.single()
        assertEquals("ab".repeat(20), said.text)
        assertEquals("complete", said.state)
        // A child that is stopped half way still hands over what it wrote.
        events.emit(piece("half", 0)); events.emit(update(status = "cancelled").copy(outputs = emptyList()))
        advanceTimeBy(501); runCurrent()
        assertEquals(listOf("half"), SessionAgentUpdate.merged(received.last()).single().outputs.map { it.text })
        scope.cancel()
    }

    @Test fun joiningPiecesKeepsQuestionsCorrectionsAndOtherChildrenApart() {
        val asked = update().let { it.copy(task = it.task.copy(status = "waiting_for_user", question = "Which?"), outputs = emptyList()) }
        val other = piece("x", 0).let { it.copy(task = it.task.copy(id = "second")) }
        // The words before a question stay with it; nothing after it is joined to it.
        val kept = SessionAgentUpdate.merged(listOf(piece("a", 0), asked, piece("b", 1), other, piece("c", 2)))
        assertEquals(listOf("task", "task", "second", "task"), kept.map { it.task.id })
        assertEquals(listOf("Which?", null, null, null), kept.map { it.task.question })
        assertEquals(listOf("a", "b", "x", "c"), kept.map { it.outputs.single().text })
        val unseen = SessionAgentUpdate.merged(listOf(piece("wrong", 0), piece("right", 0, replace = true))).single().outputs.single()
        assertEquals("right", unseen.text); assertFalse(unseen.replace)
        val seen = SessionAgentUpdate.merged(listOf(piece("wrong", 9), piece("right", 0, replace = true))).single().outputs.single()
        assertTrue(seen.replace)
    }

    @Test fun siblingResultsReachTheRightParentsWithoutRespondingToQueuedOnlyStatus() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val events = MutableSharedFlow<SessionAgentUpdate>(); val changes = MutableStateFlow(0)
        val recipients = mutableListOf<String>()
        SessionAgentDelivery(scope, events, changes, { false }, { id, _, _ -> recipients += id; true })
        runCurrent()
        val starting = update().copy(outputs = emptyList(), task = update().task.copy(status = "starting"))
        events.emit(starting); advanceTimeBy(501); runCurrent()
        assertTrue(recipients.isEmpty())
        events.emit(update("Done", "completed")); events.emit(update("Other", "completed").copy(parents = listOf("other")))
        advanceTimeBy(501); runCurrent()
        assertEquals(listOf("parent", "other"), recipients)
        scope.cancel()
    }
}
