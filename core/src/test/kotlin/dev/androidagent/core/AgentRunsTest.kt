package dev.androidagent.core

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Several chats at once: each runs on its own, and the phone goes to one of them at a time. */
@OptIn(ExperimentalCoroutinesApi::class)
class AgentRunsTest {
    @Test fun sourceStopClosesTheDelegatedQuestionAndReplyRoute() = runTest {
        val rig = Rig(this); runCurrent()
        rig.runs.send("one", "Parent work")
        rig.runs.sendChild("two", "one", "Child work"); runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q", ChatTools.ASK,
            buildJsonObject { put("question", "Which file?") }, "thread-two", "turn-thread-two"))
        runCurrent()
        val question = rig.runs.sourceState("one").pendingQuestion!!
        assertEquals("Which file?", question.question)
        rig.runs.stop("one")
        val stopped = rig.runs.sourceState("one")
        assertEquals(RunPhase.STOPPING, stopped.phase)
        assertNull(stopped.question); assertNull(stopped.approval)
        assertFalse(rig.runs.answerQuestionByReply("A", "one"))
        assertFalse(rig.runs.answerQuestion(question.id, "A"))
        runCurrent(); rig.close()
    }

    @Test fun childMessageBeforeStartReplyIsRefusedWithoutReservingItsRetryKey() = runTest {
        val rig = Rig(this); runCurrent()
        rig.engine.startGates["thread-child1"] = CompletableDeferred()
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        val message = buildJsonObject { put("mode", "message"); put("sessionId", child); put("messageId", "m1"); put("message", "Also check the end") }
        assertFalse(rig.agents.invoke("one", message) { true }.success)
        assertTrue(rig.agents.tasks.value.single().messages.isEmpty())
        rig.engine.startGates.getValue("thread-$child").complete(Unit); runCurrent()
        assertTrue(rig.agents.invoke("one", message) { true }.success); runCurrent()
        assertEquals(listOf("Also check the end"), rig.engine.steered)
        rig.close()
    }
    @Test fun delegatedYesCannotAnswerAChildApprovalOrUserQuestion() = runTest {
        val rig = Rig(this); runCurrent()
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        rig.engine.emit(EngineEvent.Approval("approval", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-$child", "turn-thread-$child")); runCurrent()
        fun message(key: String) = buildJsonObject { put("mode", "message"); put("sessionId", child); put("messageId", key); put("message", "yes") }
        rig.agents.invoke("one", message("m1")) { true }; runCurrent()
        assertTrue(rig.engine.approvals.isEmpty())
        assertNotNull(rig.runs.stateOf(child)!!.approval)
        rig.runs.approve("approval", false); runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("question", ChatTools.ASK, buildJsonObject { put("question", "Which file?") }, "thread-$child", "turn-thread-$child")); runCurrent()
        rig.agents.invoke("one", message("m2")) { true }; runCurrent()
        assertNotNull(rig.runs.stateOf(child)!!.question)
        assertFalse("question" in rig.engine.answered)
        rig.close()
    }
    private fun request() = buildJsonObject {
        put("mode", "start"); put("requestId", "push-test"); put("title", "Read notes"); put("task", "Read the notes")
    }

    @Test fun completedChildWakesAnIdleParentWithItsSavedModelAndEveryProgressMessage() = runTest {
        val rig = Rig(this); rig.deliverChildren(); runCurrent()
        rig.store.sessions.value = rig.store.sessions.value.map { if (it.id == "one") it.copy(model = "parent-model", reasoningEffort = "high") else it }
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        rig.engine.emit(EngineEvent.MessageCompleted("Checking first", "thread-$child", "turn-thread-$child", "a", "commentary"))
        rig.engine.emit(EngineEvent.MessageCompleted("Checking second", "thread-$child", "turn-thread-$child", "b", "commentary"))
        rig.engine.emit(EngineEvent.MessageCompleted("Finished result", "thread-$child", "turn-thread-$child", "c", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$child", turnId = "turn-thread-$child"))
        runCurrent(); advanceTimeBy(501); runCurrent()
        assertEquals(1, rig.engine.started.count { it == "thread-one" })
        val prompt = rig.engine.prompts.last()
        assertTrue(prompt.contains("Checking first")); assertTrue(prompt.contains("Checking second")); assertTrue(prompt.contains("Finished result"))
        assertEquals("parent-model", rig.engine.openedModels.last()); assertEquals("high", rig.engine.efforts.last())
        assertFalse(rig.store.messages.any { it.sessionId == "one" && it.role == "user" })
        advanceTimeBy(1_001); runCurrent()
        assertEquals(1, rig.engine.started.count { it == "thread-one" })
        rig.close()
    }

    @Test fun activeParentGetsLiveTextBeforeChildCompletionWithoutAnotherTurnOrUserReply() = runTest {
        val rig = Rig(this); rig.deliverChildren()
        rig.runs.send("one", "Delegate work"); runCurrent()
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        rig.engine.emit(EngineEvent.TextDelta("Reading live", "thread-$child", "turn-thread-$child", "a"))
        advanceTimeBy(751); runCurrent()
        assertTrue(rig.engine.steered.single().contains("Reading live"))
        assertEquals(1, rig.engine.started.count { it == "thread-one" })
        assertEquals(listOf("Delegate work"), rig.store.messages.filter { it.sessionId == "one" && it.role == "user" }.map { it.text })
        assertTrue(rig.runs.stateOf(child)!!.active)
        rig.close()
    }

    @Test fun pendingChildResultSurvivesParentStartupAndNeverAnswersItsApproval() = runTest {
        val rig = Rig(this); rig.deliverChildren()
        val gate = CompletableDeferred<Unit>(); rig.engine.startGates["thread-one"] = gate
        rig.runs.send("one", "Long startup"); runCurrent()
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        rig.engine.emit(EngineEvent.MessageCompleted("yes", "thread-$child", "turn-thread-$child", "a", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$child", turnId = "turn-thread-$child"))
        runCurrent(); advanceTimeBy(501); runCurrent()
        assertTrue(rig.engine.steered.isEmpty())
        gate.complete(Unit); runCurrent()
        rig.engine.emit(EngineEvent.Approval("source", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-one", "turn-thread-one")); runCurrent()
        advanceTimeBy(501); runCurrent()
        assertTrue(rig.engine.approvals.isEmpty()); assertTrue(rig.engine.steered.isEmpty())
        assertEquals("source", rig.runs.stateOf("one")!!.approval!!.requestId)
        rig.runs.approve("source", false); runCurrent(); advanceTimeBy(501); runCurrent()
        assertEquals(listOf("source" to false), rig.engine.approvals)
        assertTrue(rig.engine.steered.single().contains("yes"))
        rig.close()
    }

    /** A call in chat "one" whose work the chat's own engine does. */
    private inner class Call(private val test: TestScope, val rig: Rig, opening: String? = null) {
        private val base = System.currentTimeMillis()
        private var lines = 0
        val updates = VoiceChildUpdates { test.testScheduler.currentTime }
        val notes = mutableListOf<String>()
        val work = VoiceWork("one", rig.scope, rig.store, rig.runs, updates, describe = { "Send the message" }, note = { notes += it },
            opening = opening, now = { base + test.testScheduler.currentTime })
        suspend fun say(text: String, role: String = "user", answered: Boolean = false) {
            val line = ChatMessage("line-${lines++}", "one", role, text, base + test.testScheduler.currentTime)
            rig.store.append(line); work.heard(line, answered)
        }
        fun ask(id: String, text: String) { work.delegated(id, text); test.runCurrent() }
        suspend fun answer(text: String, status: String = "completed") {
            rig.engine.emit(EngineEvent.MessageCompleted(text, "thread-one", "turn-thread-one", "item-$text", "final_answer"))
            rig.engine.emit(EngineEvent.TurnFinished(status, threadId = "thread-one", turnId = "turn-thread-one")); test.runCurrent()
        }
        /** What the voice would be given now, after a quiet moment. */
        fun spoken(): List<String> { test.advanceTimeBy(9_000); test.runCurrent()
            return updates.take("one", VoicePhase.LISTENING).map { VoiceChildUpdates.handoff(listOf(it)) }.also { if (it.isNotEmpty()) { updates.assistantStarted(); updates.assistantFinished() } } }
    }

    @Test fun aCallPassesARequestToTheChatsOwnAgentOnceAndSpeaksItsAnswerOnce() = runTest {
        val rig = Rig(this); val call = Call(this, rig, opening = "On the screen: Settings"); runCurrent()
        call.say("Turn the light off please"); call.say("One moment", "assistant")
        call.ask("h1", "turn off the light"); call.ask("h1", "turn off the light")
        assertEquals(listOf("thread-one"), rig.engine.started)
        val prompt = rig.engine.prompts.single()
        assertTrue(prompt, prompt.contains("User: Turn the light off please") && prompt.contains("Mike's voice: One moment") && prompt.contains("On the screen: Settings"))
        assertEquals("the words stand in the chat once", 1, rig.store.messages.count { it.role == "user" })
        call.answer("The light is off.")
        val spoken = call.spoken().single()
        assertTrue(spoken, spoken.contains("The light is off.") && spoken.contains("done"))
        assertTrue(call.spoken().isEmpty())
        call.say("Thanks, and the heater"); call.ask("h2", "turn off the heater")
        assertEquals(2, rig.engine.started.size)
        assertFalse("told once", rig.engine.prompts.last().contains("light off") || rig.engine.prompts.last().contains("Settings"))
        rig.close()
    }

    @Test fun aRequestDuringTheWorkJoinsItAndOneMadeWhileItStartsIsKept() = runTest {
        val rig = Rig(this); val gate = CompletableDeferred<Unit>(); rig.engine.startGates["thread-one"] = gate
        val call = Call(this, rig); runCurrent()
        call.say("Find a flight"); call.ask("h1", "find a flight")
        call.say("In the morning"); call.ask("h2", "a morning flight"); advanceTimeBy(1_000); runCurrent()
        assertTrue(rig.engine.steered.isEmpty())
        gate.complete(Unit); runCurrent(); advanceTimeBy(300); runCurrent()
        assertEquals(1, rig.engine.started.size)
        assertTrue(rig.engine.steered.single().contains("User: In the morning"))
        assertFalse(rig.engine.steered.single().contains("Find a flight"))
        rig.close()
    }

    @Test fun aRequestThatOutrunsTheTranscriptWaitsForTheUsersWords() = runTest {
        val rig = Rig(this); val call = Call(this, rig); runCurrent()
        call.ask("h1", "call mum"); assertTrue(rig.engine.started.isEmpty())
        advanceTimeBy(400); call.say("Call my mum at home"); runCurrent()
        assertTrue(rig.engine.prompts.single().contains("User: Call my mum at home"))
        call.answer("Calling."); call.ask("h2", "stop the call"); advanceTimeBy(1_600); runCurrent()
        assertTrue("no words came: the voice's request still goes", rig.engine.prompts.last().contains("stop the call"))
        rig.close()
    }

    @Test fun aSpokenAnswerSettlesTheApprovalAndIsNotSentAsWork() = runTest {
        val rig = Rig(this); val call = Call(this, rig); runCurrent()
        call.say("Send it"); call.ask("h1", "send it")
        rig.engine.emit(EngineEvent.Approval("ok", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-one", "turn-thread-one")); runCurrent()
        val asked = call.spoken().single()
        assertTrue(asked, asked.contains("Send the message") && asked.contains("yes or no"))
        call.ask("h2", "yes, send it")
        assertTrue(rig.runs.answerApprovalByReply("yes", record = false, sessionId = "one"))
        call.say("yes", answered = true); call.ask("h3", "the user said yes"); advanceTimeBy(2_000); runCurrent()
        assertEquals(listOf("ok" to true), rig.engine.approvals)
        assertTrue(rig.engine.steered.isEmpty()); assertEquals(1, rig.engine.started.size)
        rig.close()
    }

    @Test fun hangingUpLeavesTheWorkAndOwesTheRestWhileCancelDropsWhatWasAsked() = runTest {
        val rig = Rig(this); val call = Call(this, rig); runCurrent()
        call.say("Write the summary"); call.work.delegated("h1", "write the summary"); call.work.hangUp(); runCurrent()
        assertEquals("asked just before the end", 1, rig.engine.started.size)
        assertNotNull(rig.runs.stateOf("one"))
        assertNull(rig.store.getSession("one")!!.catchUpFrom)
        call.answer("Summary.")
        val next = Call(this, rig); runCurrent()
        next.say("Something else"); val at = rig.store.messages.last().createdAt
        next.work.delegated("h9", "something else"); next.work.cancel(); next.work.hangUp(); runCurrent(); advanceTimeBy(2_000); runCurrent()
        assertEquals(1, rig.engine.started.size)
        assertEquals(at - 1, rig.store.getSession("one")!!.catchUpFrom)
        rig.close()
    }

    @Test fun aCallTellsAnUnfinishedEarlierPartOnceAndReportsAFailure() = runTest {
        val rig = Rig(this)
        val base = System.currentTimeMillis()
        rig.store.append(ChatMessage("old", "one", "user", "Typed before the call", base - 5_000))
        rig.store.oweFrom("one", base - 6_000)
        val call = Call(this, rig); runCurrent()
        call.say("Go on with it"); call.ask("h1", "go on")
        val prompt = rig.engine.prompts.single()
        assertTrue(prompt.contains("Typed before the call"))
        assertEquals(prompt, 1, Regex("Go on with it").findAll(prompt).count())
        rig.engine.emit(EngineEvent.TurnFinished("failed", "No network", "thread-one", "turn-thread-one")); runCurrent()
        val spoken = call.spoken().single()
        assertTrue(spoken, spoken.contains("failed"))
        rig.close()
    }

    @Test fun progressIsKnownToTheVoiceButNotSpoken() = runTest {
        val rig = Rig(this); val call = Call(this, rig); runCurrent()
        call.say("Look it up"); call.ask("h1", "look it up")
        rig.engine.emit(EngineEvent.MessageCompleted("Opened the first page", "thread-one", "turn-thread-one", "a", "commentary")); runCurrent()
        assertTrue(call.spoken().isEmpty())
        assertTrue(call.notes.single().contains("Opened the first page"))
        call.answer("Found it."); assertTrue(call.spoken().single().contains("Found it."))
        assertEquals(1, call.notes.size)
        rig.close()
    }

    @Test fun stopBeforeQueuedCompletionDeliveryNeverRestartsTheParent() = runTest {
        val rig = Rig(this); rig.deliverChildren(); runCurrent()
        rig.agents.invoke("one", request()) { true }; runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        rig.engine.emit(EngineEvent.MessageCompleted("Finished", "thread-$child", "turn-thread-$child", "a", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$child", turnId = "turn-thread-$child")); runCurrent()
        rig.runs.stop("one"); runCurrent(); advanceTimeBy(1_001); runCurrent()
        assertFalse("thread-one" in rig.engine.started)
        rig.close()
    }
    @Test fun aTurnTheEngineStartsByItselfRunsVisiblyInItsChat() = runTest {
        val rig = Rig(this); runCurrent()
        rig.store.sessions.value = rig.store.sessions.value.map { if (it.id == "one") it.copy(engineThreadId = "claude-one") else it }
        rig.engine.emit(EngineEvent.TurnStarted("claude-one", "wake-1", wake = "Background command \"Wait for CI\" completed")); runCurrent()
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertEquals("Background command \"Wait for CI\" completed", rig.store.messages.single { it.sessionId == "one" && it.role == "note" }.text)
        rig.engine.emit(EngineEvent.ToolCall("read", "read_ui", buildJsonObject {}, "claude-one", "wake-1")); runCurrent()
        assertEquals(listOf("read"), rig.engine.answered)
        assertNotEquals(false, rig.engine.results["read"]?.success)
        rig.engine.emit(EngineEvent.TextDelta("CI passed", "claude-one", "wake-1", "a")); runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "claude-one", turnId = "wake-1")); runCurrent()
        advanceUntilIdle()
        assertNull(rig.runs.stateOf("one"))
        assertEquals(listOf("CI passed"), rig.store.assistant("one"))
        rig.close()
    }

    @Test fun stoppingATurnTheEngineStartedInterruptsIt() = runTest {
        val rig = Rig(this); runCurrent()
        rig.store.sessions.value = rig.store.sessions.value.map { if (it.id == "two") it.copy(engineThreadId = "claude-two") else it }
        rig.engine.emit(EngineEvent.TurnStarted("claude-two", "wake-2", wake = "A background task finished")); runCurrent()
        rig.runs.stop("two"); runCurrent()
        assertEquals(listOf("claude-two"), rig.engine.interrupted)
        rig.close()
    }

    @Test fun aTurnTheEngineStartsForNoChatIsStopped() = runTest {
        val rig = Rig(this); runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("gone", "wake-3", wake = "A background task finished")); runCurrent()
        assertEquals(listOf("gone"), rig.engine.interrupted)
        assertTrue(rig.runs.sessionStates.value.values.none { it.active })
        rig.close()
    }

    @Test fun aChatsBackgroundWorkIsNamedWhenItsTurnEnds() = runTest {
        val rig = Rig(this); runCurrent()
        rig.runs.send("three", "Watch CI"); runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-three", turnId = "turn-thread-three",
            backgroundTasks = listOf("Wait for CI"))); runCurrent()
        advanceUntilIdle()
        assertTrue(rig.store.messages.any { it.sessionId == "three" && it.role == "system" && it.text.contains("Wait for CI") })
        rig.close()
    }

    @Test fun voiceReturnsTheScreenAtTheEndOfItsDelegatedTurn() = runTest {
        val rig = Rig(this)
        rig.runs.beginVoice("one", "voice-thread", rig.store.workspace("one"))
        runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("voice-thread", "voice-turn"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("read", "read_ui", buildJsonObject {}, "voice-thread", "voice-turn"))
        runCurrent()
        rig.runs.send("two", "Child phone task")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("child-tap", "tap", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertEquals("Waiting for the phone", rig.runs.stateOf("two")!!.status)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "voice-thread", turnId = "voice-turn"))
        runCurrent()
        assertEquals(listOf("read", "child-tap"), rig.engine.answered)
        assertEquals("Listening", rig.runs.stateOf("one")!!.status)
        assertFalse(rig.overlay.visible)
        assertTrue(rig.runs.stateOf("one")!!.active)
        rig.close()
    }

    @Test fun voiceCanStartInspectSteerAndOpenAChildWhileAnotherChatOwnsTheScreen() = runTest {
        val rig = Rig(this)
        rig.runs.send("three", "Hold the screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("tap", "tap", buildJsonObject {}, "thread-three", "turn-thread-three"))
        runCurrent()
        rig.runs.beginVoice("one", "voice-thread", rig.store.workspace("one"))
        rig.engine.emit(EngineEvent.TurnStarted("voice-thread", "voice-turn"))
        runCurrent()
        val start = buildJsonObject {
            put("mode", "start"); put("requestId", "voice-task"); put("title", "Read notes"); put("task", "  Read notes\nexactly  ")
            put("engine", "codex"); put("model", "model-a"); put("reasoningEffort", "high"); put("project", "X")
        }
        rig.engine.emit(EngineEvent.ToolCall("start-child", SessionAgentTools.NAME, start, "voice-thread", "voice-turn"))
        runCurrent()
        val child = rig.agents.tasks.value.single().sessionId!!
        assertTrue(rig.engine.results.getValue("start-child").success)
        assertTrue(rig.engine.prompts.contains("  Read notes\nexactly  "))
        assertEquals("model-a", rig.engine.openedModels.last())
        assertEquals("high", rig.engine.efforts.last())
        assertEquals("one", rig.store.getSession(child)!!.parentSessionId)
        assertEquals(1, rig.tools.executions)
        rig.engine.emit(EngineEvent.ToolCall("update", SessionAgentTools.NAME, buildJsonObject {
            put("mode", "message"); put("sessionId", child); put("messageId", "m1"); put("message", "Also check the end")
        }, "voice-thread", "voice-turn"))
        runCurrent()
        assertEquals(listOf("Also check the end"), rig.engine.steered)
        rig.engine.emit(EngineEvent.MessageCompleted("Child result", "thread-$child", "turn-thread-$child", "answer", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$child", turnId = "turn-thread-$child"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("status", SessionAgentTools.NAME, buildJsonObject {
            put("mode", "status"); put("sessionId", child)
        }, "voice-thread", "voice-turn"))
        rig.engine.emit(EngineEvent.ToolCall("open", SessionAgentTools.NAME, buildJsonObject {
            put("mode", "open"); put("sessionId", child)
        }, "voice-thread", "voice-turn"))
        runCurrent()
        assertTrue(rig.engine.results.getValue("status").text.contains("Child result"))
        assertEquals(listOf(child), rig.opened)
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertEquals(1, rig.tools.executions)
        rig.close()
    }

    @Test fun stoppingARootInterruptsGrandchildrenAndKeepsAnotherRootRunning() = runTest {
        val rig = Rig(this)
        rig.store.sessions.value += ChatSession("four", "four", 0, 0)
        rig.runs.linkChild("two", "one")
        rig.runs.linkChild("three", "two")
        rig.runs.send("two", "Child")
        rig.runs.send("three", "Grandchild")
        rig.runs.send("four", "Other root")
        runCurrent()
        rig.runs.stop("one")
        runCurrent()
        assertEquals(setOf("thread-two", "thread-three"), rig.engine.interrupted.toSet())
        assertTrue(rig.runs.stateOf("four")!!.active)
        rig.close()
    }

    @Test fun protocolCancelAfterChildCompletionInterruptsGrandchildOnly() = runTest {
        val rig = Rig(this); runCurrent()
        fun start(key: String) = buildJsonObject {
            put("mode", "start"); put("requestId", key); put("title", key); put("task", "Do $key")
        }
        assertTrue(rig.agents.invoke("one", start("child")) { true }.success)
        val child = rig.agents.tasks.value.single().sessionId!!
        assertTrue(rig.agents.invoke(child, start("grandchild")) { true }.success)
        val grandchild = rig.agents.tasks.value.last().sessionId!!
        rig.runs.send("two", "Unrelated root"); runCurrent()
        rig.engine.emit(EngineEvent.MessageCompleted("Delegated", "thread-$child", "turn-thread-$child", "reply", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$child", turnId = "turn-thread-$child"))
        runCurrent()
        assertEquals("completed", rig.agents.tasks.value.first().status)
        assertTrue(rig.agents.invoke("one", buildJsonObject {
            put("mode", "cancel"); put("sessionId", child)
        }) { true }.success)
        runCurrent()
        assertEquals(listOf("thread-$grandchild"), rig.engine.interrupted)
        assertTrue(rig.runs.stateOf("two")!!.active)
        assertEquals("Delegated", rig.agents.tasks.value.first().result)
        assertEquals("cancelled", rig.agents.tasks.value.last().status)
        rig.close()
    }

    @Test fun sourceStopFencesAChildThatHasNotDispatchedYet() = runTest {
        var dispatchAllowed = true
        val stopped = mutableListOf<String?>()
        val rig = Rig(this, onStopSession = { id -> stopped += id; dispatchAllowed = false })
        rig.runs.stop("one")
        assertFalse(rig.runs.sendChild("two", "one", "Exact task", allowed = { dispatchAllowed }))
        runCurrent()
        assertEquals(listOf("one"), stopped)
        assertTrue(rig.engine.started.isEmpty())
        assertTrue(rig.runs.childrenOf("one").isEmpty())
        rig.close()
    }

    @Test fun repeatedChildDispatchDoesNotBecomeSteering() = runTest {
        val rig = Rig(this)
        assertTrue(rig.runs.sendChild("two", "one", "Exact task"))
        assertFalse(rig.runs.sendChild("two", "one", "Exact task"))
        runCurrent()
        assertEquals(listOf("thread-two"), rig.engine.started)
        assertTrue(rig.engine.steered.isEmpty())
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn-thread-two"))
        runCurrent()
        assertFalse(rig.runs.sendChild("two", "one", "Exact task"))
        runCurrent()
        assertEquals(listOf("thread-two"), rig.engine.started)
        rig.close()
    }

    @Test fun childLinksAreIdempotentSupportTreesAndRefuseReparentingOrCycles() = runTest {
        val rig = Rig(this)
        rig.runs.linkChild("two", "one")
        rig.runs.linkChild("two", "one")
        assertEquals(listOf("two"), rig.runs.childrenOf("one"))
        assertTrue(runCatching { rig.runs.linkChild("two", "three") }.exceptionOrNull() is IllegalArgumentException)
        rig.runs.linkChild("three", "two")
        assertEquals(listOf("one", "two", "three"), rig.runs.family("one"))
        assertEquals(listOf("two", "one"), rig.runs.ancestorsOf("three"))
        assertTrue(runCatching { rig.runs.linkChild("one", "three") }.exceptionOrNull() is IllegalArgumentException)
        rig.runs.unlinkChild("two")
        assertEquals(listOf("one"), rig.runs.family("one"))
        assertEquals(listOf("two", "three"), rig.runs.family("two"))
        assertEquals(listOf("two"), rig.runs.ancestorsOf("three"))
        rig.close()
    }

    @Test fun sourceStopInterruptsItsChildAndLeavesUnrelatedChatsRunning() = runTest {
        val rig = Rig(this)
        rig.runs.linkChild("two", "one")
        rig.runs.send("two", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        rig.runs.stop("one")
        runCurrent()
        assertEquals(listOf("thread-two"), rig.engine.interrupted)
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertFalse(rig.engine.closed)
        assertEquals("Stopped", rig.runs.outcomes.value["two"]!!.status)
        assertEquals(RunOutcome.STOPPED, rig.runs.outcomes.value["two"]!!.outcome)
        rig.close()
    }

    @Test fun userStopForAVoiceSourceStopsItsChildAndNotifiesPendingWorkWithoutStoppingAnotherChat() = runTest {
        val stopped = mutableListOf<String?>()
        val rig = Rig(this, onStopSession = { stopped += it })
        rig.runs.beginVoice("one", "voice-thread", rig.store.workspace("one"))
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        // No voice turn is active; the child owns the only turn to interrupt.
        rig.runs.stop("one")
        runCurrent()
        assertEquals(listOf("one"), stopped)
        assertEquals(listOf("thread-two"), rig.engine.interrupted)
        assertNull(rig.runs.stateOf("one"))
        assertNull(rig.runs.stateOf("two"))
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertEquals(true, rig.runs.outcomes.value["two"]!!.stopConfirmed)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun sourceStopInterruptsAStartedChildBeforeTheStartReplyArrives() = runTest {
        val rig = Rig(this)
        rig.engine.startGates["thread-two"] = CompletableDeferred()
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.ToolCall("early-tool", "tap", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertTrue(rig.engine.answered.isEmpty())
        rig.runs.stop("one")
        runCurrent()
        assertEquals(listOf("thread-two"), rig.engine.interrupted)
        assertEquals(true, rig.runs.outcomes.value["two"]!!.stopConfirmed)
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertEquals(0, rig.tools.executions)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun aStartReplyAfterStopInterruptsTheOriginalTurnWithoutChangingAReusedSlot() = runTest {
        val rig = Rig(this)
        val gate = CompletableDeferred<Unit>()
        rig.engine.startGates["thread-two"] = gate
        rig.engine.nonCancellableStarts += "thread-two"
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        rig.runs.stop("one")
        runCurrent()
        assertEquals(false, rig.runs.outcomes.value["two"]!!.stopConfirmed)
        assertTrue(rig.engine.interrupted.isEmpty())
        val newStart = CompletableDeferred<Unit>()
        rig.engine.startGates["thread-one"] = newStart
        rig.runs.send("one", "Use the stopped slot")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("thread-one", "turn-thread-one"))
        rig.engine.emit(EngineEvent.ToolCall("new-tool", "contacts", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        gate.complete(Unit)
        runCurrent()
        assertEquals(listOf("thread-two"), rig.engine.interrupted)
        newStart.complete(Unit)
        runCurrent()
        assertEquals(listOf("new-tool"), rig.engine.answered)
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun failedChildInterruptionDoesNotClaimConfirmedCancellationOrCloseAnotherChat() = runTest {
        val rig = Rig(this)
        rig.engine.failedInterrupts += "thread-two"
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        rig.runs.stop("one")
        runCurrent()
        assertEquals(false, rig.runs.outcomes.value["two"]!!.stopConfirmed)
        assertTrue(rig.runs.outcomes.value["two"]!!.status.contains("could not be confirmed"))
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun resolvedPluginApprovalClearsOnlyItsOwnCardAndCannotBeAnsweredLater() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Computer test")
        rig.runs.send("two", "Other test")
        runCurrent()
        for (id in listOf("one", "two")) {
            rig.engine.emit(EngineEvent.Approval(id, "mcpServer/elicitation/request", buildJsonObject {}, "thread-$id", "turn-thread-$id"))
        }
        runCurrent()
        rig.engine.emit(EngineEvent.ApprovalResolved("one", "thread-two", "turn-thread-two"))
        runCurrent()
        assertNotNull(rig.runs.stateOf("one")!!.approval)
        assertNotNull(rig.runs.stateOf("two")!!.approval)
        rig.engine.emit(EngineEvent.ApprovalResolved("one", "thread-one", "turn-thread-one"))
        runCurrent()
        assertNull(rig.runs.stateOf("one")!!.approval)
        assertNotNull(rig.runs.stateOf("two")!!.approval)
        assertFalse(rig.runs.answerApprovalByReply("yes", sessionId = "one"))
        assertTrue(rig.engine.approvals.isEmpty())
        rig.close()
    }

    @Test fun childApprovalCanBeAnsweredFromTheSourceWithoutAutoApproval() = runTest {
        val rig = Rig(this)
        rig.runs.linkChild("two", "one")
        rig.runs.send("two", "Computer task")
        runCurrent()
        rig.engine.emit(EngineEvent.Approval("request", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertTrue(rig.engine.approvals.isEmpty())
        assertFalse(rig.runs.answerApprovalByReply("yes", sessionId = "three"))
        assertTrue(rig.runs.answerApprovalByReply("no", sessionId = "one"))
        runCurrent()
        assertEquals(listOf("request" to false), rig.engine.approvals)
        rig.close()
    }

    @Test fun aSourceReplyAnswersItsOwnApprovalBeforeAnOlderChildSlot() = runTest {
        val rig = Rig(this)
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("one", "Source task")
        runCurrent()
        rig.engine.emit(EngineEvent.Approval("child", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.Approval("source", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertTrue(rig.runs.answerApprovalByReply("yes", sessionId = "one"))
        runCurrent()
        assertEquals(listOf("source" to true), rig.engine.approvals)
        assertEquals("child", rig.runs.stateOf("two")!!.approval!!.requestId)
        rig.close()
    }

    @Test fun firstChildQuestionKeepsAReplyFromAnsweringAnotherChildApproval() = runTest {
        val rig = Rig(this)
        // Link order differs from coordinator slot order.
        rig.runs.linkChild("three", "one")
        rig.runs.linkChild("two", "one")
        rig.runs.send("two", "Approval")
        rig.runs.send("three", "Question")
        runCurrent()
        rig.engine.emit(EngineEvent.Approval("child-approval", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.ToolCall("child-question", ChatTools.ASK,
            buildJsonObject { put("question", "Should I continue?") }, "thread-three", "turn-thread-three"))
        runCurrent()
        assertFalse(rig.runs.answerApprovalByReply("yes", sessionId = "one"))
        assertTrue(rig.runs.answerQuestionByReply("yes", sessionId = "one"))
        runCurrent()
        assertTrue(rig.engine.approvals.isEmpty())
        assertTrue("child-question" in rig.engine.answered)
        assertEquals("yes", rig.store.messages.last { it.sessionId == "three" && it.role == "user" }.text)
        rig.close()
    }

    @Test fun sourceQuestionKeepsAReplyFromAnsweringAChildApproval() = runTest {
        val rig = Rig(this)
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("one", "Source task")
        runCurrent()
        rig.engine.emit(EngineEvent.Approval("child-approval", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.ToolCall("source-question", ChatTools.ASK,
            buildJsonObject { put("question", "Should I continue?") }, "thread-one", "turn-thread-one"))
        runCurrent()
        assertFalse(rig.runs.answerApprovalByReply("no", sessionId = "one"))
        assertTrue(rig.runs.answerQuestionByReply("no", sessionId = "one"))
        runCurrent()
        assertTrue(rig.engine.approvals.isEmpty())
        assertTrue("source-question" in rig.engine.answered)
        rig.close()
    }

    @Test fun finishedOutcomeSurvivesSlotReuse() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-one", turnId = "turn-thread-one"))
        runCurrent()
        rig.runs.send("two", "Next")
        runCurrent()
        assertEquals(1, rig.runs.slots.size)
        assertEquals("Ready", rig.runs.outcomes.value["one"]!!.status)
        rig.close()
    }

    @Test fun newRunDoesNotExposeAnOldOutcomeFromAnotherCoordinator() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-one", turnId = "turn-thread-one"))
        runCurrent()
        rig.runs.send("two", "Use the old slot")
        rig.runs.send("one", "Next run in a new slot")
        runCurrent()
        assertEquals(2, rig.runs.slots.size)
        assertFalse(rig.runs.outcomes.value.containsKey("one"))
        rig.engine.emit(EngineEvent.Failure("Second run failed", "thread-one", "turn-thread-one"))
        runCurrent()
        assertEquals(RunPhase.ERROR, rig.runs.outcomes.value["one"]!!.phase)
        assertEquals("Second run failed", rig.runs.outcomes.value["one"]!!.status)
        rig.close()
    }

    @Test fun anOutcomeIsPublishedAfterTheFinalHistoryWriteCompletes() = runTest {
        val rig = Rig(this)
        rig.runs.sendChild("two", "one", "Computer task")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("Final result", "thread-two", "turn-thread-two", "answer"))
        runCurrent()
        val saved = CompletableDeferred<Unit>()
        rig.store.updateGate = saved
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn-thread-two"))
        runCurrent()
        assertFalse(rig.runs.outcomes.value.containsKey("two"))
        saved.complete(Unit)
        runCurrent()
        assertEquals("Final result", rig.store.assistant("two").single())
        assertEquals("Ready", rig.runs.outcomes.value["two"]!!.status)
        rig.close()
    }

    @Test fun reconnectingOneChatKeepsBothChatsRunningUntilTheirOwnCompletion() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        rig.runs.send("two", "Second")
        runCurrent()
        val otherStatus = rig.runs.stateOf("two")!!.status
        rig.engine.emit(EngineEvent.Activity("Reconnecting... 2/5", "thread-one", "turn-thread-one"))
        runCurrent()
        assertEquals("Reconnecting... 2/5", rig.runs.stateOf("one")!!.status)
        assertEquals(otherStatus, rig.runs.stateOf("two")!!.status)
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertTrue(rig.runs.stateOf("two")!!.active)
        assertTrue(rig.store.assistant("one").isEmpty())
        rig.engine.emit(EngineEvent.MessageCompleted("Recovered", "thread-one", "turn-thread-one", "a", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-one", turnId = "turn-thread-one"))
        runCurrent()
        assertEquals(listOf("Recovered"), rig.store.assistant("one"))
        assertTrue(rig.runs.stateOf("two")!!.active)
        rig.close()
    }

    @Test fun aTurnFailureLeavesTheOtherChatAndTheSharedEngineRunning() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        rig.runs.send("two", "Second")
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("Usage limit", "thread-one", "turn-thread-one"))
        runCurrent()
        assertFalse(rig.runs.slots.first { it.state.value.sessionId == "one" }.state.value.active)
        assertTrue(rig.runs.stateOf("two")!!.active)
        assertFalse(rig.engine.closed)
        assertTrue(rig.store.assistant("two").isEmpty())
        rig.engine.emit(EngineEvent.MessageCompleted("Still running", "thread-two", "turn-thread-two", "b", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn-thread-two"))
        runCurrent()
        assertEquals(listOf("Still running"), rig.store.assistant("two"))
        rig.close()
    }

    @Test fun uncertainComputerFailureRetainsUnknownOutcomeOnlyForItsChild() = runTest {
        val rig = Rig(this)
        rig.runs.sendChild("two", "one", "Computer task")
        rig.runs.send("three", "Unrelated task")
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("Computer disconnected", "thread-two", uncertain = true))
        runCurrent()
        assertTrue(rig.runs.outcomes.value["two"]!!.outcomeUnknown)
        assertEquals(RunPhase.ERROR, rig.runs.outcomes.value["two"]!!.phase)
        assertTrue(rig.runs.stateOf("three")!!.active)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun uncertainDisconnectEndsAChildWhoseStartReplyIsStillPending() = runTest {
        val rig = Rig(this)
        rig.engine.startGates["thread-two"] = CompletableDeferred()
        rig.runs.sendChild("two", "one", "Computer task")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.Failure("Computer disconnected", "thread-two", uncertain = true))
        runCurrent()
        // The start call is still blocked. A transport normally fails it too.
        assertEquals(RunPhase.ERROR, rig.runs.slots.first().state.value.phase)
        assertTrue(rig.runs.slots.first().state.value.outcomeUnknown)
        rig.engine.startGates.getValue("thread-two").complete(Unit)
        runCurrent()
        assertTrue(rig.runs.outcomes.value["two"]!!.outcomeUnknown)
        rig.close()
    }

    @Test fun lostStartReplyIsUnknownButAFailureBeforeOpeningTheThreadIsKnown() = runTest {
        val rig = Rig(this)
        rig.engine.failedStarts += "thread-two"
        rig.runs.sendChild("two", "one", "Computer task")
        runCurrent()
        assertTrue(rig.runs.outcomes.value["two"]!!.outcomeUnknown)
        rig.engine.failedOpens += "session-three"
        rig.runs.send("three", "Cannot open")
        runCurrent()
        assertFalse(rig.runs.outcomes.value["three"]!!.outcomeUnknown)
        rig.close()
    }

    @Test fun aSharedConnectionFailureStillEndsBothChats() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        rig.runs.send("two", "Second")
        runCurrent()
        rig.engine.emit(EngineEvent.Failure("Codex connection ended"))
        runCurrent()
        assertTrue(rig.runs.slots.none { it.state.value.active })
        // Each chat says why, once, in the row of its own failed run.
        listOf("one", "two").forEach { chat ->
            assertEquals(listOf("Codex connection ended"),
                rig.store.messages.filter { it.sessionId == chat && it.role == "system" && it.state == FAILED_RUN }.map { it.text })
            assertEquals(emptyList<String>(), rig.store.assistant(chat))
        }
        rig.close()
    }

    @Test fun aNewChatStartsWhileAnotherIsRunning() = runTest {
        val rig = Rig(this)
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "Long task"))
        runCurrent()
        rig.queue.submit(QueuedTurn(sessionId = "two", prompt = "Quick question"))
        runCurrent()

        assertEquals(listOf("thread-one", "thread-two"), rig.engine.started)
        assertTrue(rig.queue.turns.value.isEmpty())
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertTrue(rig.runs.stateOf("two")!!.active)

        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn-thread-two"))
        runCurrent()
        assertNull(rig.runs.stateOf("two"))
        assertTrue(rig.runs.stateOf("one")!!.active)
        rig.close()
    }

    @Test fun eachChatGetsOnlyItsOwnWords() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        rig.runs.send("two", "Second")
        runCurrent()
        rig.engine.emit(EngineEvent.MessageCompleted("For one", "thread-one", "turn-thread-one", "a", "final_answer"))
        rig.engine.emit(EngineEvent.MessageCompleted("For two", "thread-two", "turn-thread-two", "b", "final_answer"))
        runCurrent()
        assertEquals(listOf("For one"), rig.store.assistant("one"))
        assertEquals(listOf("For two"), rig.store.assistant("two"))
        rig.close()
    }

    @Test fun thePhoneGoesToOneChatAtATime() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Tap something")
        rig.runs.send("two", "Tap something else")
        runCurrent()

        rig.engine.emit(EngineEvent.ToolCall("r1", "tap", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r2", "tap", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()

        // One tapped; two waits for the phone and says so.
        assertEquals(listOf("r1"), rig.engine.answered)
        assertEquals("Waiting for the phone", rig.runs.stateOf("two")!!.status)

        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-one", turnId = "turn-thread-one"))
        runCurrent()
        assertEquals(listOf("r1", "r2"), rig.engine.answered)
        assertEquals(2, rig.tools.executions)
        rig.close()
    }

    @Test fun aChatThatOnlyThinksLeavesTheOtherChatsCardAlone() = runTest {
        val rig = Rig(this)
        val tap = CompletableDeferred<Unit>()
        rig.tools.actionGate = tap
        rig.runs.send("one", "Tap something")
        rig.runs.send("two", "Just answer")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r1", "tap", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertTrue(rig.overlay.visible)

        rig.engine.emit(EngineEvent.MessageCompleted("Answer", "thread-two", "turn-thread-two", "b", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-two", turnId = "turn-thread-two"))
        runCurrent()
        assertTrue(rig.overlay.visible)
        assertTrue(rig.overlay.finished.isEmpty())
        tap.complete(Unit)
        runCurrent()
        assertFalse(rig.overlay.visible)
        assertFalse(rig.tools.revoked)
        rig.close()
    }

    @Test fun stoppingOneChatLeavesTheOtherRunning() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        rig.runs.send("two", "Second")
        runCurrent()
        rig.runs.stop("one")
        runCurrent()
        assertNull(rig.runs.stateOf("one"))
        assertTrue(rig.runs.stateOf("two")!!.active)
        assertEquals(listOf("thread-one"), rig.engine.interrupted)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun aToolCallNoChatOwnsIsRefused() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "First")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("stray", "tap", buildJsonObject {}, "thread-gone", "turn-gone"))
        runCurrent()
        assertEquals(listOf("stray"), rig.engine.answered)
        assertEquals(0, rig.tools.executions)
        assertTrue(rig.runs.stateOf("one")!!.active)
        rig.close()
    }

    @Test fun chatsAreNotCapped() = runTest {
        val rig = Rig(this)
        val chats = (1..6).map { "c$it" }
        rig.store.sessions.value = chats.map { ChatSession(it, it, 0, 0) }
        chats.forEach { rig.queue.submit(QueuedTurn(sessionId = it, prompt = "Go $it")) }
        runCurrent()
        assertEquals(chats.map { "thread-$it" }, rig.engine.started)
        assertTrue(rig.queue.turns.value.isEmpty())
        assertEquals(6, rig.runs.slots.size)

        // A finished chat's coordinator is reused rather than another made.
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-c1", turnId = "turn-thread-c1"))
        runCurrent()
        rig.store.sessions.value = rig.store.sessions.value + ChatSession("c7", "c7", 0, 0)
        rig.queue.submit(QueuedTurn(sessionId = "c7", prompt = "Go c7"))
        runCurrent()
        assertEquals(6, rig.runs.slots.size)
        assertTrue(rig.runs.stateOf("c7")!!.active)
        rig.close()
    }

    @Test fun aCallThatLeavesTheScreenAloneDoesNotKeepThePhone() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Look up a contact")
        rig.runs.send("two", "Tap something")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r1", "contacts", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r2", "tap", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        // One is still thinking, but no longer holds the phone: two taps at once.
        assertEquals(listOf("r1", "r2"), rig.engine.answered)
        assertTrue(rig.runs.stateOf("one")!!.active)
        rig.close()
    }

    @Test fun aChatThatReadTheScreenKeepsThePhoneToItsEnd() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Read the screen")
        rig.runs.send("two", "Look up a contact")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r1", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r2", "contacts", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        // The handles one read are what its next tap uses, so two waits.
        assertEquals(listOf("r1"), rig.engine.answered)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-one", turnId = "turn-thread-one"))
        runCurrent()
        assertEquals(listOf("r1", "r2"), rig.engine.answered)
        rig.close()
    }

    @Test fun aSecondTurnForARunningChatWaitsForThatChat() = runTest {
        val rig = Rig(this)
        rig.store.queued = listOf(QueuedTurn(sessionId = "one", prompt = "A"), QueuedTurn(sessionId = "one", prompt = "B"))
        val queue = SessionRunQueue(rig.scope, rig.runs, rig.store)
        runCurrent()
        queue.resume()
        runCurrent()
        assertEquals(listOf("thread-one"), rig.engine.started)
        assertEquals(listOf("B"), queue.turns.value.map { it.prompt })
        rig.close()
    }

    private suspend fun Rig.finish(chat: String) {
        engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread-$chat", turnId = "turn-thread-$chat"))
    }

    @Test fun queuedTurnsWaitAsTheirOwnTurnsWhileSteeringReachesTheRunningOne() = runTest {
        val rig = Rig(this)
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "A", model = "model-a"))
        runCurrent()
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "B", model = "model-b", effort = "low"))
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "C", model = "model-c", effort = "high"))
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "D"))
        runCurrent()
        // Only D joins A; B and C wait, in order.
        assertEquals(listOf("D"), rig.engine.steered)
        assertEquals(listOf("A"), rig.engine.prompts)
        assertEquals(listOf("B", "C"), rig.queue.turns.value.map { it.prompt })

        rig.finish("one"); runCurrent()
        assertEquals(listOf("A", "B"), rig.engine.prompts)
        assertEquals(listOf("C"), rig.queue.turns.value.map { it.prompt })
        rig.finish("one"); runCurrent()
        assertEquals(listOf("A", "B", "C"), rig.engine.prompts)
        // Each turn ran on the model it was queued with.
        assertEquals(listOf("model-a", "model-b", "model-c"), rig.engine.openedModels)
        assertEquals(listOf(null, "low", "high"), rig.engine.efforts)
        assertEquals(listOf("D"), rig.engine.steered)
        assertTrue(rig.queue.turns.value.isEmpty())
        rig.close()
    }

    @Test fun aQueuedTurnForAnIdleChatStartsAtOnce() = runTest {
        val rig = Rig(this)
        rig.queue.enqueue(QueuedTurn(sessionId = "two", prompt = "Now"))
        runCurrent()
        assertEquals(listOf("Now"), rig.engine.prompts)
        assertTrue(rig.queue.turns.value.isEmpty())
        rig.close()
    }

    @Test fun stopHoldsWhatWasQueuedUntilResume() = runTest {
        val rig = Rig(this)
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "A"))
        runCurrent()
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "B"))
        // What the Stop button does: hold the queue, then stop the run.
        rig.queue.pause()
        rig.runs.stop("one")
        runCurrent()
        assertNull(rig.runs.stateOf("one"))
        assertEquals(listOf("A"), rig.engine.prompts)
        assertEquals(listOf("B"), rig.queue.turns.value.map { it.prompt })
        assertTrue(rig.queue.paused.value)

        rig.queue.resume(); runCurrent()
        assertEquals(listOf("A", "B"), rig.engine.prompts)
        rig.close()
    }

    @Test fun aStopPressedWhileATurnIsPreparedHoldsThatTurnToo() = runTest {
        val rig = Rig(this)
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "A"))
        runCurrent()
        val tapped = rig.queue.pauses
        rig.queue.pause()
        rig.runs.stop("one")
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "B"), seenPauses = tapped)
        runCurrent()
        assertEquals(listOf("A"), rig.engine.prompts)
        assertEquals(listOf("B"), rig.queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun anEarlierPauseDoesNotHoldATurnQueuedAfterIt() = runTest {
        val rig = Rig(this)
        // Stop pressed in some chat earlier; the queue stays paused until Resume.
        rig.queue.pause()
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "A"))
        runCurrent()
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "B"))
        rig.finish("one"); runCurrent()
        assertEquals(listOf("A", "B"), rig.engine.prompts)
        rig.close()
    }

    @Test fun aQueuedTurnWithAPictureIsKeptForItsOwnTurn() = runTest {
        val rig = Rig(this)
        rig.queue.submit(QueuedTurn(sessionId = "one", prompt = "A"))
        runCurrent()
        rig.queue.enqueue(QueuedTurn(sessionId = "one", prompt = "Look", imagePaths = listOf("shot.png")))
        runCurrent()
        assertTrue(rig.engine.steered.isEmpty())
        rig.finish("one"); runCurrent()
        assertEquals(listOf("A", "Look"), rig.engine.prompts)
        rig.close()
    }

    @Test fun startNeverSteersARunningChat() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "A")
        runCurrent()
        assertFalse(rig.runs.start(QueuedTurn(sessionId = "one", prompt = "B")))
        runCurrent()
        assertTrue(rig.engine.steered.isEmpty())
        assertEquals(listOf("A"), rig.engine.prompts)
        assertTrue(rig.runs.start(QueuedTurn(sessionId = "two", prompt = "C")))
        runCurrent()
        assertEquals(listOf("A", "C"), rig.engine.prompts)
        rig.close()
    }

    @Test fun independentBrowserRunsWhileAnotherChatOwnsTheScreen() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Browse")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("screen", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        val before = rig.tools.executions
        rig.engine.emit(EngineEvent.ToolCall("browser", "browser", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertEquals(listOf("screen", "browser"), rig.engine.answered)
        assertEquals(before, rig.tools.executions)
        assertEquals(1, rig.browserCalls)
        assertTrue(rig.tools.revoked.not())
        rig.runs.stop("two"); runCurrent()
        assertTrue(rig.runs.stateOf("one")!!.active)
        assertTrue(rig.tools.revoked.not())
        rig.close()
    }

    @Test fun aChatsOwnToolsRunBesideAnotherChatsScreen() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Copy a file")
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        rig.copyGates["session-two"] = gate
        rig.engine.emit(EngineEvent.ToolCall("copy", "copy_file", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        // While the copy of "two" is under way, "one" makes a call that hands the phone back, then takes the screen.
        rig.engine.emit(EngineEvent.ToolCall("c", "contacts", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertTrue(rig.tools.revoked)
        rig.engine.emit(EngineEvent.ToolCall("s", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        // Its own copy too, and then its run ends: none of it stops the copy of "two".
        rig.engine.emit(EngineEvent.ToolCall("own", "copy_file", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertEquals(listOf("c", "s", "own"), rig.engine.answered)
        rig.runs.stop("one"); runCurrent()
        gate.complete(Unit); runCurrent()
        assertTrue(rig.engine.results["copy"]!!.success)
        assertEquals("Copied in session-two", rig.engine.results["copy"]!!.text)
        assertEquals("Copied in session-one", rig.engine.results["own"]!!.text)
        rig.close()
    }

    @Test fun stoppingAChatInItsOwnToolLeavesTheScreenRunAlone() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Copy a file")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("s", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        val gate = CompletableDeferred<Unit>()
        rig.copyGates["session-two"] = gate
        rig.engine.emit(EngineEvent.ToolCall("copy", "copy_file", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        rig.runs.stop("two"); runCurrent()
        gate.complete(Unit); runCurrent()
        assertTrue(rig.copied.isEmpty())
        assertFalse(rig.tools.revoked)
        rig.engine.emit(EngineEvent.ToolCall("t", "tap", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertTrue(rig.engine.results["t"]!!.success)
        rig.close()
    }

    @Test fun aChatThatWaitsLongForTheScreenIsToldSo() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Read the screen")
        runCurrent()
        val hardAtWork = CompletableDeferred<Unit>()
        rig.tools.actionGate = hardAtWork
        rig.call("one", "s", "read_ui")
        rig.call("two", "late", "read_ui")
        runCurrent()
        assertEquals("Waiting for the phone", rig.runs.stateOf("two")!!.status)
        assertEquals("one", rig.runs.stateOf("two")!!.waitingFor)
        advanceTimeBy(AgentCoordinator.PHONE_WAIT_MS + 1); runCurrent()
        assertTrue(rig.engine.results["late"]!!.text.contains("phone_busy"))
        // The model can say which chat it is, not only that the phone is busy.
        assertTrue(rig.engine.results["late"]!!.text, rig.engine.results["late"]!!.text.contains("one"))
        assertNull(rig.runs.stateOf("two")!!.waitingFor)
        rig.tools.actionGate = null
        hardAtWork.complete(Unit); runCurrent()
        assertFalse(rig.engine.results["late"]!!.success)
        assertTrue(rig.runs.stateOf("two")!!.active)
        // The wait left nothing behind: the phone goes to "two" as soon as "one" ends.
        rig.finish("one"); runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("again", "read_ui", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertTrue(rig.engine.results["again"]!!.success)
        rig.close()
    }

    @Test fun aChatThatLeavesTheScreenAloneGivesItToAWaitingChat() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Read the screen")
        runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        rig.call("two", "wait", "read_ui"); runCurrent()
        advanceTimeBy(AgentCoordinator.SCREEN_IDLE_MS - 1_000); runCurrent()
        assertNull(rig.engine.results["wait"])
        advanceTimeBy(1_500); runCurrent()
        assertTrue(rig.engine.results["wait"]!!.success)
        assertTrue(rig.runs.stateOf("one")!!.active)
        // The first chat's tap was planned on the screen it read before: it must not land in the other chat's app.
        val before = rig.tools.executions
        rig.finish("two"); runCurrent()
        rig.call("one", "blind", "tap"); runCurrent()
        assertTrue(rig.engine.results["blind"]!!.text.contains("screen_changed"))
        assertEquals(before, rig.tools.executions)
        rig.call("one", "look", "read_ui"); runCurrent()
        rig.call("one", "tap", "tap"); runCurrent()
        assertTrue(rig.engine.results["look"]!!.success)
        assertTrue(rig.engine.results["tap"]!!.success)
        rig.close()
    }

    @Test fun aChatNobodyWaitsForKeepsItsScreen() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen"); runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        advanceTimeBy(10 * 60_000L); runCurrent()
        assertNotNull(rig.runs.lease.holder)
        assertFalse(rig.tools.revoked)
        rig.call("one", "tap", "tap"); runCurrent()
        assertTrue(rig.engine.results["tap"]!!.success)
        rig.close()
    }

    @Test fun theScreenIsNotGivenAwayDuringACallOrUnderAnApproval() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen, then copy")
        rig.runs.send("two", "Read the screen")
        runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        val copying = CompletableDeferred<Unit>()
        rig.copyGates["session-one"] = copying
        rig.call("one", "copy", "copy_file"); runCurrent()
        rig.call("two", "wait", "read_ui"); runCurrent()
        assertTrue(rig.runs.takeScreen("two"))
        advanceTimeBy(AgentCoordinator.SCREEN_IDLE_MS + 5_000); runCurrent()
        assertNull(rig.engine.results["wait"])
        rig.engine.emit(EngineEvent.Approval("ask", "item/commandExecution/requestApproval", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertNotNull(rig.runs.stateOf("one")!!.pendingApproval)
        copying.complete(Unit); runCurrent()
        // The hand-over never stopped the copy under way.
        assertTrue(rig.engine.results["copy"]!!.success)
        advanceTimeBy(5_000); runCurrent()
        assertNull(rig.engine.results["wait"])
        rig.runs.approve("ask", true); runCurrent()
        advanceTimeBy(1_000); runCurrent()
        assertTrue(rig.engine.results["wait"]!!.success)
        rig.close()
    }

    @Test fun theUserCanGiveTheScreenToTheWaitingChatAtOnce() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Read the screen")
        runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        assertFalse(rig.runs.takeScreen("two"))
        rig.call("two", "wait", "read_ui"); runCurrent()
        assertEquals("one", rig.runs.stateOf("two")!!.waitingFor)
        assertTrue(rig.runs.takeScreen("two"))
        advanceTimeBy(1_000); runCurrent()
        assertTrue(rig.engine.results["wait"]!!.success)
        assertNull(rig.runs.stateOf("two")!!.waitingFor)
        // Now the first chat waits for the second, by the same rule.
        rig.call("one", "back", "read_ui"); runCurrent()
        assertEquals("two", rig.runs.stateOf("one")!!.waitingFor)
        advanceTimeBy(AgentCoordinator.SCREEN_IDLE_MS + 1_000); runCurrent()
        assertTrue(rig.engine.results["back"]!!.success)
        rig.close()
    }

    @Test fun aBackgroundReadRunsBesideAnotherChatsScreenAndItsStop() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Where am I")
        runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        val fix = CompletableDeferred<Unit>()
        rig.locationGate = fix
        rig.call("two", "where", "system_controls", buildJsonObject { put("operation", "location") }); runCurrent()
        assertNull(rig.runs.stateOf("two")!!.waitingFor)
        rig.runs.stop("one"); runCurrent()
        fix.complete(Unit); runCurrent()
        assertEquals("Here", rig.engine.results["where"]!!.text)
        rig.close()
    }

    @Test fun anotherOperationOfTheSameToolStillWaitsForThePhone() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Torch on")
        runCurrent()
        rig.call("one", "s", "read_ui"); runCurrent()
        rig.call("two", "torch", "system_controls", buildJsonObject { put("operation", "torch") }); runCurrent()
        assertNull(rig.engine.results["torch"])
        assertEquals("one", rig.runs.stateOf("two")!!.waitingFor)
        rig.close()
    }

    @Test fun callsOfOneChatThatWaitTogetherForTheScreenAllRunOnceItIsFree() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Read the screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("s", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("first", "read_ui", buildJsonObject {}, "thread-two", "turn-thread-two"))
        rig.engine.emit(EngineEvent.ToolCall("second", "read_ui", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        assertNull(rig.engine.results["first"])
        rig.finish("one"); runCurrent()
        // The chat has the phone now, so its second call has nothing left to wait for.
        assertTrue(rig.engine.results["first"]!!.success)
        assertTrue(rig.engine.results["second"]?.success == true)
        rig.finish("two"); runCurrent()
        assertNull(rig.runs.lease.holder)
        rig.close()
    }

    @Test fun aChatAboutToUseTheScreenTellsTheBrowserToStepAside() = runTest {
        val rig = Rig(this)
        rig.runs.send("one", "Use the screen")
        rig.runs.send("two", "Browse")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("b", "browser", buildJsonObject {}, "thread-two", "turn-thread-two"))
        runCurrent()
        // A browser call leaves the screen alone, so nothing is moved for it.
        assertEquals(emptyList<String>(), rig.screenUses)
        rig.engine.emit(EngineEvent.ToolCall("c", "contacts", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        assertEquals(emptyList<String>(), rig.screenUses)
        rig.engine.emit(EngineEvent.ToolCall("s", "read_ui", buildJsonObject {}, "thread-one", "turn-thread-one"))
        runCurrent()
        // A shown page of any chat would cover what read_ui reads and tap presses.
        assertEquals(listOf("session-one"), rig.screenUses)
        assertEquals(listOf("b", "c", "s"), rig.engine.answered)
        rig.close()
    }

    private class Rig(test: TestScope, onStopSession: (String?) -> Unit = {}) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = Engine()
        val store = Store()
        val overlay = Overlay()
        val tools = Tools()
        lateinit var agents: SessionAgents
        var browserCalls = 0
        /** Workspaces whose run told the browser it is about to use the screen. */
        val screenUses = mutableListOf<String>()
        /** Holds the copy of the run with this workspace until completed. */
        val copyGates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val copied = mutableListOf<String>()
        /** As the real ones do, it keeps its run's folder and stop flag in itself. */
        private fun copyTool() = object : DeviceToolGateway {
            var armed = false
            var folder = ""
            override val definitions = listOf(ToolDefinition("copy_file", "test", buildJsonObject {}))
            override fun beginRun(runId: String, workspace: File) { armed = true; folder = workspace.name }
            override fun revoke() { armed = false }
            override fun needsControl(name: String) = false
            override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
                check(armed)
                copyGates[folder]?.await()
                check(armed) { "Run stopped" }
                copied += folder
                return ToolResult("Copied in $folder")
            }
            override suspend fun cancel() = Unit
        }
        private val sharedCopy = copyTool()
        var locationGate: CompletableDeferred<Unit>? = null
        private fun systemTool() = object : DeviceToolGateway {
            var armed = false
            override val definitions = listOf(ToolDefinition("system_controls", "test", buildJsonObject {}))
            override fun beginRun(runId: String, workspace: File) { armed = true }
            override fun revoke() { armed = false }
            override fun needsControl(name: String) = false
            override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
                check(armed)
                locationGate?.await()
                check(armed) { "Run stopped" }
                return ToolResult("Here")
            }
            override suspend fun cancel() = Unit
        }
        suspend fun call(chat: String, id: String, tool: String, arguments: JsonObject = buildJsonObject {}) =
            engine.emit(EngineEvent.ToolCall(id, tool, arguments, "thread-$chat", "turn-thread-$chat"))
        val runs = AgentRuns(scope, engine, onStopSession = { id -> agents.stop(id); onStopSession(id) }) { share ->
            val browser = object : DeviceToolGateway {
                var armed = false
                override val definitions = listOf(ToolDefinition("browser", "test", buildJsonObject {}))
                override fun beginRun(runId: String, workspace: File) { armed = true }
                override fun revoke() { armed = false }
                override fun revokeIndependentTools() = revoke()
                override suspend fun screenInUse(runId: String, workspace: File) { screenUses += workspace.name }
                override fun requiresDeviceLease(name: String) = false
                override fun needsControl(name: String) = false
                override suspend fun invoke(name: String, arguments: JsonObject): ToolResult { check(armed); browserCalls++; return ToolResult("Page") }
                override suspend fun cancel() = Unit
            }
            AgentCoordinator(scope, engine, store, CompositeDeviceToolGateway(listOf(
                LeaseFreeToolGateway(copyTool()),
                PartlyLeaseFreeToolGateway(systemTool()) { _, arguments -> arguments["operation"] == JsonPrimitive("location") },
                browser, sharedCopy, tools)), overlay, share = share, sessionAgents = { agents },
                nowNanos = { test.testScheduler.currentTime * 1_000_000 })
        }
        val opened = mutableListOf<String>()
        init { agents = SessionAgents(store, scope, { RunsSessionAgentRunner(runs) }, openChat = { opened += it }) }
        val queue = SessionRunQueue(scope, runs, store)
        fun deliverChildren() = SessionAgentDelivery(scope, agents.events, runs.sessionStates,
            { runs.stateOf(it) != null }, { id, updates, allowed ->
                store.getSession(id)?.let { runs.deliverAgentContext(it, SessionAgentUpdate.prompt(updates), allowed) } ?: true
            })
        fun close() { scope.cancel() }
    }

    private class Engine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        val started = mutableListOf<String>()
        val answered = mutableListOf<String>()
        val results = mutableMapOf<String, ToolResult>()
        val prompts = mutableListOf<String>()
        val openedModels = mutableListOf<String?>()
        val efforts = mutableListOf<String?>()
        val interrupted = mutableListOf<String>()
        val steered = mutableListOf<String>()
        val approvals = mutableListOf<Pair<String, Boolean>>()
        val startGates = mutableMapOf<String, CompletableDeferred<Unit>>()
        val nonCancellableStarts = mutableSetOf<String>()
        val failedInterrupts = mutableSetOf<String>()
        val failedStarts = mutableSetOf<String>()
        val failedOpens = mutableSetOf<String>()
        var closed = false
        suspend fun emit(value: EngineEvent) = stream.emit(value)
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            check(workspace.name !in failedOpens) { "Project could not be opened" }
            openedModels += model
            return "thread-" + workspace.name.removePrefix("session-")
        }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            started += threadId
            prompts += prompt
            check(threadId !in failedStarts) { "Computer disconnected before the start reply" }
            startGates[threadId]?.let { gate ->
                if (threadId in nonCancellableStarts) withContext(NonCancellable) { gate.await() }
                else gate.await()
            }
            return "turn-$threadId"
        }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String {
            efforts += reasoningEffort
            return startTurn(threadId, prompt, images)
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { steered += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) {
            interrupted += threadId
            check(threadId !in failedInterrupts) { "Computer connection ended" }
        }
        override suspend fun answerTool(requestId: String, result: ToolResult) { answered += requestId; results[requestId] = result }
        override suspend fun answerApproval(requestId: String, allow: Boolean) { approvals += requestId to allow }
        override suspend fun close() { closed = true }
    }

    private class Store : SessionStore {
        var queued = emptyList<QueuedTurn>()
        override suspend fun loadQueuedTurns() = queued
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) { queued = turns }
        override val sessions = MutableStateFlow(listOf("one", "two", "three").map { ChatSession(it, it, 0, 0) })
        val messages = mutableListOf<ChatMessage>()
        private val histories = mutableMapOf<String, MutableStateFlow<List<ChatMessage>>>()
        private fun publish(sessionId: String) { histories.getOrPut(sessionId) { MutableStateFlow(emptyList()) }.value = messages.filter { it.sessionId == sessionId } }
        var updateGate: CompletableDeferred<Unit>? = null
        fun assistant(sessionId: String) = messages.filter { it.sessionId == sessionId && it.role == "assistant" }.map { it.text }
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        private val tasks = mutableMapOf<String, SessionAgentTask>()
        override suspend fun loadAgentTasks() = tasks.values.toList()
        override suspend fun saveAgentTask(task: SessionAgentTask) { tasks[task.id] = task }
        override suspend fun createChildSession(parentSessionId: String, engine: EngineKind, title: String): ChatSession {
            val child = ChatSession("child${tasks.size}", title, 0, 0, engine = engine, parentSessionId = parentSessionId)
            sessions.value = sessions.value + child
            return child
        }
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = histories.getOrPut(sessionId) { MutableStateFlow(messages.filter { it.sessionId == sessionId }) }
        override suspend fun append(message: ChatMessage) { messages.add(message); publish(message.sessionId) }
        override suspend fun updateMessage(id: String, text: String, state: String) {
            updateGate?.await()
            val i = messages.indexOfFirst { it.id == id }
            if (i >= 0) { messages[i] = messages[i].copy(text = text, state = state); publish(messages[i].sessionId) }
        }
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        private fun change(id: String, change: (ChatSession) -> ChatSession) { sessions.value = sessions.value.map { if (it.id == id) change(it) else it } }
        override suspend fun markCaughtUp(sessionId: String) = change(sessionId) { it.copy(catchUpFrom = null) }
        override suspend fun oweFrom(sessionId: String, since: Long) = change(sessionId) { it.copy(catchUpFrom = minOf(since, it.catchUpFrom ?: since)) }
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }

    private class Tools : DeviceToolGateway {
        var actionGate: CompletableDeferred<Unit>? = null
        override val definitions = listOf("tap", "read_ui", "contacts").map { ToolDefinition(it, "test", buildJsonObject {}) }
        var revoked = true
        var executions = 0
        override fun beginRun(runId: String, workspace: File) { revoked = false }
        override fun revoke() { revoked = true }
        override fun needsControl(name: String) = name == "tap"
        override fun hidesOverlayDuringCapture(name: String) = name == "read_ui"
        override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
            check(!revoked)
            executions++
            actionGate?.await()
            return ToolResult("Done")
        }
        override suspend fun cancel() = Unit
    }

    private class Overlay : ControlOverlay {
        var visible = false
        val finished = mutableListOf<OverlayState>()
        override suspend fun show(status: String) { visible = true }
        override fun update(status: String) = Unit
        override fun hide() { visible = false }
        override fun finish(state: OverlayState) { finished += state; hide() }
    }
}
