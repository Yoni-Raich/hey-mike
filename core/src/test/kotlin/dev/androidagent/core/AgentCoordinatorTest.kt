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

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.*
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AgentCoordinatorTest {
    @Test fun assistantContextReachesTheEngineButTheChatKeepsTheOriginalQuestion() = runTest {
        val rig = Rig(this)
        val question = "  סכם את הפוסט\nבמשפט אחד  "
        val enriched = question + "\n\nQuoted screen data"
        rig.coordinator.send(QueuedTurn(sessionId = "one", prompt = enriched, displayPrompt = question))
        runCurrent()
        assertEquals(question, rig.store.messages.first { it.role == "user" }.text)
        assertEquals(enriched, rig.engine.prompts.single())
        rig.close()
    }
    @Test fun theChatKeepsARecordingAndTheEngineGetsOnlyItsWords() = runTest {
        val rig = Rig(this)
        val path = "/chat/voice-0f8fad5b-d9cb-469f-a165-70867728950e.m4a"
        rig.coordinator.send(QueuedTurn(sessionId = "one", prompt = "open Chrome", recording = path))
        runCurrent()
        assertEquals(listOf(path), rig.store.messages.first { it.role == "user" }.attachmentPaths)
        assertEquals("open Chrome", rig.engine.prompts.single())
        rig.close()
    }

    private val heardPath = "/chat/voice-0f8fad5b-d9cb-469f-a165-70867728950e.m4a"
    private fun spoken(chat: String = "one", model: String? = null, engine: EngineKind? = null) = QueuedTurn(
        sessionId = chat, prompt = VoiceNotes.NOTE, displayPrompt = "", recording = heardPath, sendRecording = true, model = model, engine = engine)

    @Test fun aModelThatHearsGetsTheRecordingItself() = runTest {
        val rig = Rig(this)
        rig.engine.hearing = setOf("ears")
        rig.coordinator.send(spoken(model = "ears"))
        runCurrent()
        assertEquals(File(heardPath), rig.engine.recordings.single())
        assertEquals(VoiceNotes.NOTE, rig.engine.prompts.single())
        rig.store.messages.single { it.role == "user" }.let {
            assertEquals("", it.text); assertEquals(listOf(heardPath), it.attachmentPaths)
        }
        assertTrue(rig.written.isEmpty())
        rig.close()
    }

    @Test fun aModelThatTurnsOutDeafGetsTheWordsInTheSameMessage() = runTest {
        val rig = Rig(this)
        rig.coordinator.send(spoken(model = "deaf"))
        runCurrent()
        assertEquals("open Chrome", rig.engine.prompts.single())
        assertEquals(listOf<File?>(null), rig.engine.recordings)
        assertEquals("open Chrome", rig.store.messages.single { it.role == "user" }.text)
        assertEquals(1, rig.written.size)
        rig.close()
    }

    @Test fun anotherModelOfTheSameThreadIsToldWhatItCannotHearOnce() = runTest {
        val rig = Rig(this)
        rig.engine.hearing = setOf("ears")
        suspend fun turn(turn: QueuedTurn) {
            rig.coordinator.send(turn); runCurrent()
            rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn")); advanceUntilIdle()
        }
        turn(spoken(model = "ears"))
        turn(QueuedTurn(sessionId = "one", prompt = "Still with ears", model = "ears"))
        assertEquals("nothing is written down while the model hears", 0, rig.written.size)
        turn(QueuedTurn(sessionId = "one", prompt = "Now you", model = "deaf"))
        assertTrue(rig.engine.prompts.last().let { "open Chrome" in it && it.endsWith("Now you") })
        turn(QueuedTurn(sessionId = "one", prompt = "Again", model = "deaf"))
        assertEquals("Again", rig.engine.prompts.last())
        assertEquals(1, rig.written.size)
        rig.close()
    }

    @Test fun anotherEngineGetsTheWordsInItsHistory() = runTest {
        val rig = Rig(this)
        rig.engine.hearing = setOf("ears")
        rig.engine.threads = mapOf(EngineKind.CODEX to "c", EngineKind.CLAUDE to "a")
        rig.coordinator.send(spoken(model = "ears")); runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "c", turnId = "turn")); advanceUntilIdle()
        rig.coordinator.send(QueuedTurn(sessionId = "one", prompt = "Go on", engine = EngineKind.CLAUDE)); runCurrent()
        val prompt = rig.engine.prompts.last()
        assertTrue(prompt, "open Chrome" in prompt && VoiceNotes.UNWRITTEN !in prompt && prompt.endsWith("Go on"))
        assertEquals("open Chrome", rig.store.messages.first { it.role == "user" }.text)
        rig.close()
    }

    @Test fun wordsThatCannotBeHadDoNotStopTheNextTurn() = runTest {
        val rig = Rig(this)
        rig.engine.hearing = setOf("ears")
        rig.coordinator.send(spoken(model = "ears")); runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn")); advanceUntilIdle()
        rig.words = null
        rig.coordinator.send(QueuedTurn(sessionId = "one", prompt = "Go on", model = "deaf")); runCurrent()
        assertEquals("Go on", rig.engine.prompts.last())
        rig.close()
    }

    @Test fun stopRevokesBeforeWaitingForEngineAndBlocksAnActionWaitingForOverlay() = runTest {
        val rig = Rig(this)
        rig.overlay.waitForShow = CompletableDeferred()
        rig.engine.waitForInterrupt = CompletableDeferred()
        rig.coordinator.send("one", "Open settings")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("1", "tap", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertEquals(0, rig.tools.executions)
        rig.coordinator.stop()
        assertTrue(rig.tools.revoked)
        assertEquals(RunPhase.STOPPING, rig.coordinator.state.value.phase)
        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.STOPPING })
        rig.overlay.waitForShow!!.complete(Unit)
        runCurrent()
        assertEquals(0, rig.tools.executions)
        advanceTimeBy(2_001)
        runCurrent()
        assertTrue(rig.engine.closed)
        assertFalse(rig.coordinator.state.value.active)
        assertEquals(OverlayPhase.DONE, rig.overlay.finished.last().phase)
        rig.close()
    }

    @Test fun lateEventsAfterStopCannotRunToolsOrAppendAssistantText() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.coordinator.stop()
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("late output"))
        rig.engine.emit(EngineEvent.ToolCall("late", "tap", buildJsonObject {}))
        runCurrent()
        assertEquals(0, rig.tools.executions)
        assertFalse(rig.store.messages.any { it.text.contains("late output") })
        assertTrue(rig.engine.answers.any { !it.success && it.text.contains("stopped") })
        rig.close()
    }

    @Test fun aRunStoppedBeforeItWroteAnythingSaysSoInTheChat() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.coordinator.stop()
        advanceUntilIdle()
        assertFalse(rig.coordinator.state.value.active)
        val last = rig.store.messages.last { it.sessionId == "one" }
        assertEquals(listOf("assistant", STOPPED_REPLY, "interrupted"), listOf(last.role, last.text, last.state))
        assertEquals(1, rig.store.messages.count { it.text == STOPPED_REPLY })
        rig.close()
    }

    @Test fun anotherSessionCannotTakeOverAnActiveDeviceRun() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "First")
        runCurrent()
        rig.coordinator.send("two", "Second")
        runCurrent()
        assertEquals("one", rig.coordinator.state.value.sessionId)
        assertEquals(1, rig.engine.turns)
        assertFalse(rig.store.messages.any { it.sessionId == "two" })
        rig.close()
    }

    @Test fun selectedReasoningEffortIsPassedToTheEngine() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Think carefully", reasoningEffort = "high")
        runCurrent()
        assertEquals("high", rig.engine.reasoningEffort)
        rig.close()
    }

    @Test fun explicitlyInvokedSkillIsPassedToTheEngine() = runTest {
        val rig = Rig(this)
        val skill = AgentSkill("device-automation", "Control Android", "/home/.agents/skills/device-automation/SKILL.md", "user")
        rig.coordinator.send("one", "\$device-automation Read the screen", skill = skill)
        runCurrent()
        assertEquals(skill, rig.engine.skill)
        rig.close()
    }

    @Test fun planModeAsksTheEngineForAPlanWithTheTurnsModel() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Clean up my inbox", model = "gpt-5.6-luna", planMode = true)
        runCurrent()
        assertEquals("gpt-5.6-luna", rig.engine.planModel)
        rig.close()
    }

    @Test fun aClaudeChatChecksTheClaudeSignInAndSaysClaude() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("claude", "Read my screen")
        assertEquals("Starting Claude", rig.coordinator.state.value.status)
        runCurrent()
        assertEquals(listOf(EngineKind.CLAUDE), rig.engine.connectedKinds)
        assertEquals(listOf(EngineKind.CLAUDE), rig.engine.accountKinds)
        assertEquals(1, rig.engine.turns)
        rig.close()
    }

    @Test fun aCodexChatStillChecksTheCodexSignIn() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read my screen")
        assertEquals("Starting Codex", rig.coordinator.state.value.status)
        runCurrent()
        assertEquals(listOf(EngineKind.CODEX), rig.engine.accountKinds)
        rig.close()
    }

    @Test fun aTurnForTheOtherEngineMovesTheChatAndCarriesWhatWasSaid() = runTest {
        val rig = Rig(this)
        rig.engine.threads = mapOf(EngineKind.CODEX to "codex-thread", EngineKind.CLAUDE to "claude-thread")
        rig.coordinator.send("one", "Open my alarms")
        runCurrent()
        rig.engine.emit(EngineEvent.MessageCompleted("Your alarms are open.", "codex-thread", "turn", "item", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "codex-thread", turnId = "turn"))
        advanceUntilIdle()
        assertEquals(listOf("Open my alarms"), rig.engine.prompts)

        rig.coordinator.send("one", "Now set one for 7", model = "sonnet", engineKind = EngineKind.CLAUDE)
        assertEquals("Starting Claude", rig.coordinator.state.value.status)
        runCurrent()

        val session = rig.store.getSession("one")!!
        assertEquals(EngineKind.CLAUDE, session.engine)
        assertEquals("claude-thread", session.engineThreadId)
        assertEquals("codex-thread", session.parked[EngineKind.CODEX]?.threadId)
        assertEquals(listOf(EngineKind.CODEX, EngineKind.CLAUDE), rig.engine.accountKinds)
        // Claude never saw the chat: it is told what was said, then the new message.
        val prompt = rig.engine.prompts.last()
        assertTrue(prompt.startsWith("[Earlier in this chat]"))
        assertTrue("User: Open my alarms\nMike: Your alarms are open.\n" in prompt)
        assertTrue(prompt.endsWith("[End of earlier messages]\n\nNow set one for 7"))
        // The chat shows only what the user typed.
        assertEquals(listOf("Open my alarms", "Now set one for 7"), rig.store.messages.filter { it.role == "user" }.map { it.text })
        assertNull(session.catchUpFrom)
        rig.close()
    }

    @Test fun anEngineThatTakesHistoryGetsItAsItsOwnTurnsAndThePromptAsTyped() = runTest {
        val rig = Rig(this)
        rig.engine.threads = mapOf(EngineKind.CLAUDE to "claude-thread", EngineKind.CODEX to "codex-thread")
        rig.engine.seedable = setOf("codex-thread")
        rig.coordinator.send("one", "Open my alarms", engineKind = EngineKind.CLAUDE)
        runCurrent()
        rig.engine.emit(EngineEvent.MessageCompleted("Your alarms are open.", "claude-thread", "turn", "item", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "claude-thread", turnId = "turn"))
        advanceUntilIdle()

        rig.coordinator.send("one", "Now set one for 7", engineKind = EngineKind.CODEX)
        runCurrent()
        assertEquals(
            listOf(HandoffTurn("user", "Open my alarms"), HandoffTurn("assistant", "Your alarms are open.")),
            rig.engine.seeded["codex-thread"],
        )
        assertEquals("Now set one for 7", rig.engine.prompts.last())
        assertNull(rig.store.getSession("one")!!.catchUpFrom)
        rig.close()
    }

    @Test fun anEngineThatIsUpToDateGetsThePromptAsTyped() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "First")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        rig.coordinator.send("one", "Second", engineKind = EngineKind.CODEX)
        runCurrent()
        assertEquals(listOf("First", "Second"), rig.engine.prompts)
        rig.close()
    }

    @Test fun aThreadTheEngineLostIsGivenTheChatAgain() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "First")
        runCurrent()
        rig.engine.emit(EngineEvent.MessageCompleted("Done.", "thread", "turn", "item", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        // The engine cannot resume the stored thread and hands back a new one.
        rig.engine.threads = mapOf(EngineKind.CODEX to "fresh-thread")
        rig.coordinator.send("one", "Second")
        runCurrent()
        assertTrue(rig.engine.prompts.last().startsWith("[Earlier in this chat]"))
        assertTrue("User: First\nMike: Done.\n" in rig.engine.prompts.last())
        rig.close()
    }

    @Test fun aSignedOutClaudeChatAsksForTheClaudeSignIn() = runTest {
        val rig = Rig(this)
        rig.engine.signedOut += EngineKind.CLAUDE
        rig.coordinator.send("claude", "Read my screen")
        runCurrent()
        assertEquals(0, rig.engine.turns)
        assertTrue(rig.store.messages.any { it.role == "system" && it.text == "Sign in to Claude in Settings first." })
        rig.close()
    }

    @Test fun aClaudeTurnThatFailsWithoutAReasonNamesClaude() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("claude", "Read my screen")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("failed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertTrue(rig.store.messages.any { it.role == "system" && it.text == "Claude could not finish" })
        // One row says it, marked as the run's failure, and nothing speaks for the engine.
        assertEquals(listOf(FAILED_RUN), rig.store.messages.filter { it.role == "system" }.map { it.state })
        assertFalse(rig.store.messages.any { it.role == "assistant" })
        rig.close()
    }

    @Test fun anOrdinaryTurnIsNotAPlan() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Clean up my inbox", model = "gpt-5.6-luna")
        runCurrent()
        assertNull(rig.engine.planModel)
        assertEquals(1, rig.engine.turns)
        rig.close()
    }

    @Test fun currentAdbStatusIsSnapshottedForEachNewTurn() = runTest {
        val rig = Rig(this)
        rig.adbStatus.value = AdbStatus(ConnectionPhase.CONNECTED, "Connected", 37123)
        rig.coordinator.send("one", "Read the screen")
        runCurrent()

        assertEquals(ConnectionPhase.CONNECTED, rig.engine.adbStatus?.phase)
        assertEquals(37123, rig.engine.adbStatus?.port)
        rig.close()
    }

    @Test fun screenControlsCoverEachActionButHideWhileThinkingWithoutGivingUpThePhone() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read and tap")
        runCurrent()
        assertEquals(0, rig.overlay.shown)
        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.THINKING })
        rig.engine.emit(EngineEvent.ToolCall("read", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertEquals(1, rig.overlay.shown)
        assertTrue(rig.overlay.captureWasAttached)
        assertFalse(rig.overlay.visible)
        assertFalse(rig.tools.revoked)
        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.CONTROLLING && it.detail == "read ui" })
        rig.engine.emit(EngineEvent.ToolCall("tap", "tap", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.CONTROLLING && it.detail == "tap" })
        assertEquals(listOf("read_ui", "tap"), rig.tools.names)
        assertTrue(rig.tools.controlWasVisible)
        assertEquals(2, rig.overlay.shown)
        assertFalse(rig.overlay.visible)
        assertFalse(rig.tools.revoked)
        rig.close()
    }

    @Test fun completedRunShowsDoneThenReleasesOverlay() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Finish this")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()

        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.STARTING })
        assertTrue(rig.overlay.states.any { it.phase == OverlayPhase.THINKING })
        assertEquals(OverlayPhase.DONE, rig.overlay.finished.last().phase)
        assertFalse(rig.overlay.visible)
        rig.close()
    }

    @Test fun aRunThatUsedThePhoneEndsWithWhereItsTimeWent() = runTest {
        // The run that felt slow is the one someone will ask about, so the
        // answer belongs in the transcript they are reading.
        val rig = Rig(this)
        rig.tools.workMs = 3_000
        rig.coordinator.send("one", "Open settings")
        runCurrent()
        advanceTimeBy(2_000)
        rig.engine.emit(EngineEvent.ToolCall("1", "tap", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        advanceTimeBy(3_001)
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()

        val summary = rig.store.messages.last { it.role == "system" }
        assertTrue(summary.text, summary.text.startsWith("Run summary:"))
        assertTrue(summary.text, summary.text.contains("1 call"))
        val metrics = rig.coordinator.metrics.value["one"]!!
        assertEquals(1, metrics.toolCalls)
        assertEquals(0L, metrics.approvalMs)
        // The three seconds on the phone are the phone's, and the two before
        // the tool call are outside the measured tool work.
        assertTrue("toolMs=${metrics.toolMs}", metrics.toolMs >= 3_000)
        assertTrue("thinkingMs=${metrics.thinkingMs}", metrics.thinkingMs >= 2_000)
        rig.close()
    }

    @Test fun aRunThatOnlyTalkedGetsNoSummaryLine() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "What time is it")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()

        assertTrue(rig.store.messages.none { it.text.startsWith("Run summary:") })
        rig.close()
    }

    @Test fun timingTraceSeparatesQueueDispatchAndResultDelivery() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read the test screen")
        runCurrent()
        advanceTimeBy(2_000)
        rig.tools.workMs = 1_000
        rig.engine.answerDelayMs = 300
        rig.overlay.waitForShow = CompletableDeferred()
        rig.engine.emit(EngineEvent.ToolCall("timed", "tap", buildJsonObject { put("private", "not-in-timings") }, "thread", "turn"))
        runCurrent()
        advanceTimeBy(600)
        rig.overlay.waitForShow!!.complete(Unit)
        runCurrent()
        advanceTimeBy(1_301)
        runCurrent()
        advanceTimeBy(700)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        val timing = rig.store.traces.single { it["type"]?.jsonPrimitive?.content == "tool_timing" }
        assertEquals("600", timing["queueMs"]!!.jsonPrimitive.content)
        assertEquals("1000", timing["dispatchMs"]!!.jsonPrimitive.content)
        assertEquals("300", timing["resultDeliveryMs"]!!.jsonPrimitive.content)
        assertFalse(timing.toString().contains("not-in-timings"))
        val total = rig.store.traces.single { it["type"]?.jsonPrimitive?.content == "run_timing" }
        assertEquals("1000", total["toolMs"]!!.jsonPrimitive.content)
        assertEquals("3601", total["outsideToolsMs"]!!.jsonPrimitive.content)
        rig.close()
    }

    @Test fun sessionTraceKeepsOrderedToolPayloadsResultsAndFollowingAssistantText() = runTest {
        val rig = Rig(this)
        val prompt = "Read the screen and explain what you found"
        val largeArgument = "argument-value-".repeat(500)
        val largeResult = "result-value-".repeat(500)
        val assistantText = "The screen shows the requested page. ".repeat(100)
        val arguments = buildJsonObject {
            put("package", "com.example.gym")
            put("payload", largeArgument)
        }
        rig.tools.nextResult = ToolResult(largeResult)

        rig.coordinator.send("one", prompt)
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("trace-request", "read_ui", arguments, "thread", "turn"))
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta(assistantText, "thread", "turn", "assistant-item"))
        rig.engine.emit(
            EngineEvent.MessageCompleted(
                assistantText, "thread", "turn", "assistant-item", phase = "final_answer",
            ),
        )
        runCurrent()

        val entries = rig.store.traces.filter { it["type"]?.jsonPrimitive?.content != "tool_timing" }
        assertEquals(listOf("user", "tool_call", "tool_result", "assistant"), entries.map {
            it["type"]!!.jsonPrimitive.content
        })
        assertTrue("trace timestamps are missing", entries.all { it["timestampMs"] != null })
        val user = entries[0]
        assertEquals(prompt, user["text"]!!.jsonPrimitive.content)

        val call = entries[1]
        assertEquals("trace-request", call["requestId"]!!.jsonPrimitive.content)
        assertEquals("read_ui", call["name"]!!.jsonPrimitive.content)
        assertEquals(arguments, call["arguments"]!!.jsonObject)
        assertEquals(largeArgument, call["arguments"]!!.jsonObject["payload"]!!.jsonPrimitive.content)

        val result = entries[2]
        assertEquals("trace-request", result["requestId"]!!.jsonPrimitive.content)
        assertEquals("read_ui", result["name"]!!.jsonPrimitive.content)
        assertEquals(largeResult, result["text"]!!.jsonPrimitive.content)

        val assistant = entries[3]
        assertEquals(assistantText, assistant["text"]!!.jsonPrimitive.content)
        assertEquals("final_answer", assistant["phase"]!!.jsonPrimitive.content)
        rig.close()
    }

    @Test fun stopPairsAnInFlightCallWithExplicitCancellationAndNeverAnswersSuccess() = runTest {
        val rig = Rig(this)
        rig.tools.workMs = 45_000
        rig.coordinator.send("one", "Wait")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("cancel-request", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        rig.coordinator.stop()
        runCurrent()
        val terminal = rig.store.traces.filter { it["requestId"]?.jsonPrimitive?.content == "cancel-request" }
        assertEquals(listOf("tool_call", "tool_cancelled"), terminal.map { it["type"]!!.jsonPrimitive.content })
        assertEquals("false", terminal.last()["success"]!!.jsonPrimitive.content)
        assertTrue(rig.engine.answers.isEmpty())
        assertTrue(rig.tools.revoked)
        rig.close()
    }

    @Test fun timeSpentWaitingForTheUserIsNotReportedAsTimeOnThePhone() = runTest {
        // A send approval happens inside the tool call that asks for it. Counted
        // as device time it would read as 20 seconds of a slow phone.
        val rig = Rig(this)
        rig.coordinator.send("one", "Send it")
        runCurrent()
        val approved = async {
            rig.coordinator.authorizeSend(
                SendRequest(packageName = "com.whatsapp", appLabel = "WhatsApp", recipient = "Amir", message = "on my way"),
            ) { ToolResult("sent") }
        }
        runCurrent()
        val request = rig.coordinator.state.value.approval!!.requestId
        advanceTimeBy(20_000)
        runCurrent()
        rig.coordinator.approve(request, true)
        runCurrent()
        assertTrue(approved.await().success)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()

        val metrics = rig.coordinator.metrics.value["one"]!!
        assertTrue("approvalMs=${metrics.approvalMs}", metrics.approvalMs >= 20_000)
        assertTrue("toolMs=${metrics.toolMs}", metrics.toolMs < 20_000)
        rig.close()
    }

    @Test fun overlayFailureReturnsToolErrorWithoutExecutingDeviceAction() = runTest {
        val rig = Rig(this)
        rig.overlay.fail = true
        rig.coordinator.send("one", "Tap")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("tap", "tap", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertEquals(0, rig.tools.executions)
        assertTrue(rig.engine.answers.any { !it.success })
        assertTrue(rig.coordinator.state.value.active)
        rig.close()
    }

    @Test fun realtimeVoiceTurnsCanUseGatewayAndVoiceStopRevokesLocally() = runTest {
        val rig = Rig(this)
        rig.coordinator.beginVoice("one", "voice-thread", rig.store.workspace("one"))
        runCurrent()
        rig.engine.emit(EngineEvent.TurnStarted("voice-thread", "voice-turn"))
        runCurrent()

        rig.engine.emit(EngineEvent.ToolCall("voice-tool", "read_ui", buildJsonObject {}, "voice-thread", "voice-turn"))
        runCurrent()
        assertEquals(1, rig.tools.executions)
        assertTrue(rig.engine.answers.single().success)

        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "voice-thread", turnId = "voice-turn"))
        runCurrent()
        assertTrue(rig.coordinator.state.value.active)
        assertEquals("Listening", rig.coordinator.state.value.status)

        rig.coordinator.endVoice()
        assertTrue(rig.tools.revoked)
        runCurrent()
        assertFalse(rig.coordinator.state.value.active)
        assertFalse(rig.engine.closed)
        rig.close()
    }

    @Test fun stopDuringApprovalKeepsPartialTextAndRejectsLateAnswers() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Prepare a message")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("Draft", "thread", "turn", "item"))
        runCurrent()
        var sent = false
        val result = async {
            rig.coordinator.authorizeSend(SendRequest("pkg", "App", "Pat", "Hello")) {
                sent = true
                ToolResult("sent")
            }
        }
        runCurrent()
        val request = requireNotNull(rig.coordinator.state.value.pendingApproval)
        rig.coordinator.stop()
        runCurrent()
        rig.coordinator.approve(request.requestId, true, ApprovalScope.APP)
        rig.engine.emit(EngineEvent.ToolCall("late", "tap", buildJsonObject {}, "thread", "turn"))
        advanceTimeBy(200)
        runCurrent()
        assertFalse(result.await().success)
        assertFalse(sent)
        assertEquals(0, rig.tools.executions)
        assertNull(rig.coordinator.state.value.pendingApproval)
        val message = rig.store.messages.single { it.role == "assistant" }
        assertEquals("Draft", message.text)
        assertEquals("interrupted", message.state)
        rig.close()
    }

    @Test fun correctedTextSurvivesAToolAndRepeatedCompletion() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("Draft", "thread", "turn", "before"))
        advanceTimeBy(100)
        runCurrent()
        val revised = EngineEvent.MessageCompleted("Checking", "thread", "turn", "before", "commentary")
        rig.engine.emit(revised)
        rig.engine.emit(revised)
        rig.engine.emit(EngineEvent.ToolCall("read", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("Partial", "thread", "turn", "after"))
        rig.engine.emit(EngineEvent.MessageCompleted("Ready", "thread", "turn", "after", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceTimeBy(200)
        runCurrent()
        assertEquals(1, rig.engine.answers.size)
        // Advancing the clock for a streaming write also produces a timing summary.
        assertEquals(listOf("user", "assistant", "tool", "assistant", "system"), rig.store.messages.map { it.role })
        assertEquals(RunSummary.line(rig.coordinator.metrics.value.getValue("one")), rig.store.messages.last().text)
        val replies = rig.store.messages.filter { it.role == "assistant" }
        assertEquals(listOf("Checking", "Ready"), replies.map { it.text })
        assertTrue(replies.all { it.state == "complete" })
        rig.close()
    }

    @Test fun assistantMessagesStayAfterTheirToolsAndFullFinalDoesNotDuplicateDeltas() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("I will read.", "thread", "turn", "commentary"))
        rig.engine.emit(EngineEvent.MessageCompleted("I will read.", "thread", "turn", "commentary", "commentary"))
        rig.engine.emit(EngineEvent.ToolCall("tool", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("The screen is ready.", "thread", "turn", "final"))
        rig.engine.emit(EngineEvent.MessageCompleted("The screen is ready.", "thread", "turn", "final", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertEquals(listOf("user", "assistant", "tool", "assistant"), rig.store.messages.map { it.role })
        assertEquals("The screen is ready.", rig.store.messages.last().text)
        assertEquals("complete", rig.store.messages.last().state)
        assertTrue(rig.coordinator.available.value)
        rig.close()
    }

    @Test fun whatTheAgentSaysAlsoReachesTheFloatingCard() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("I will read the screen.", "thread", "turn", "commentary"))
        rig.engine.emit(EngineEvent.MessageCompleted("I will read the screen.", "thread", "turn", "commentary", "commentary"))
        rig.engine.emit(EngineEvent.ToolCall("tool", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        // Said once, not again when the tool call flushes the same segment.
        assertEquals(listOf("I will read the screen."), rig.overlay.spoken)

        rig.engine.emit(EngineEvent.TextDelta("The screen is ready.", "thread", "turn", "final"))
        rig.engine.emit(EngineEvent.MessageCompleted("The screen is ready.", "thread", "turn", "final", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertEquals(listOf("I will read the screen.", "The screen is ready."), rig.overlay.spoken)
        rig.close()
    }

    @Test fun emptyFinalReportsMissingReplyWithoutClaimingSuccess() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Do it")
        runCurrent()
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertEquals("assistant", rig.store.messages.last().role)
        assertTrue(rig.store.messages.last().text.contains("without a final reply"))
        rig.close()
    }

    @Test fun queuedSessionsKeepExclusiveOwnershipAndCancelIndependently() = runTest {
        val rig = Rig(this)
        val queue = SessionRunQueue(rig.scope, rig.coordinator, rig.store)
        runCurrent()
        queue.submit(QueuedTurn(sessionId = "one", prompt = "First"))
        runCurrent()
        val cancelled = QueuedTurn(sessionId = "two", prompt = "Cancel me")
        queue.submit(cancelled)
        queue.submit(QueuedTurn(sessionId = "two", prompt = "Second"))
        queue.cancel(cancelled.id)
        assertEquals(1, rig.engine.turns)
        assertEquals(1, rig.store.queued.size)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertEquals(2, rig.engine.turns)
        assertEquals("two", rig.coordinator.state.value.sessionId)
        assertFalse(rig.store.messages.any { it.text == "Cancel me" })
        assertTrue(rig.store.queued.isEmpty())
        rig.close()
    }

    @Test fun restoredQueueAndLocalStopWaitForExplicitResume() = runTest {
        val rig = Rig(this)
        rig.store.queued = listOf(QueuedTurn(sessionId = "one", prompt = "Restored"))
        val queue = SessionRunQueue(rig.scope, rig.coordinator, rig.store)
        runCurrent()
        assertTrue(queue.paused.value)
        assertEquals(0, rig.engine.turns)
        queue.resume()
        runCurrent()
        queue.submit(QueuedTurn(sessionId = "two", prompt = "Later"))
        queue.pause()
        rig.coordinator.stop()
        runCurrent()
        assertEquals(1, rig.engine.turns)
        assertEquals(1, queue.turns.value.size)
        queue.resume()
        runCurrent()
        assertEquals(2, rig.engine.turns)
        rig.close()
    }

    @Test fun aMessageSentAfterAStopRunsWhileHeldWorkWaits() = runTest {
        val rig = Rig(this)
        val queue = SessionRunQueue(rig.scope, rig.coordinator, rig.store)
        runCurrent()
        queue.submit(QueuedTurn(sessionId = "one", prompt = "First"))
        runCurrent()
        queue.submit(QueuedTurn(sessionId = "two", prompt = "Held"))
        queue.pause()
        rig.coordinator.stop()
        runCurrent()
        assertEquals(1, rig.engine.turns)

        // Typed after the stop: it runs even though the queue is still paused.
        queue.submit(QueuedTurn(sessionId = "one", prompt = "Follow-up"))
        runCurrent()
        assertEquals(2, rig.engine.turns)
        assertEquals("one", rig.coordinator.state.value.sessionId)
        assertTrue(queue.paused.value)
        assertEquals(listOf("Held"), queue.turns.value.map { it.prompt })
        rig.close()
    }

    @Test fun theGatewayDecidesWhichToolsTakeTheOverlayOffTheCapturedSurface() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("1", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        // read_ui captures the screen, so the overlay steps aside and comes back.
        assertEquals(listOf(true, false), rig.overlay.captureHistory)
        assertFalse(rig.overlay.captureHidden)

        rig.overlay.captureHistory.clear()
        rig.engine.emit(EngineEvent.ToolCall("2", "tap", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        // tap captures nothing, so the card stays where it is.
        assertTrue(rig.overlay.captureHistory.isEmpty())
        rig.close()
    }

    @Test fun providerReadsStayInBackgroundButAnEditorTakesTheScreen() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Find a contact")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("read", "contacts", buildJsonObject { put("operation", "search") }, "thread", "turn"))
        runCurrent()
        assertEquals(listOf("contacts"), rig.tools.names)
        assertEquals(0, rig.overlay.shown)
        assertFalse(rig.overlay.visible)
        assertTrue(rig.tools.revoked) // A background call returns the phone lease.

        rig.engine.emit(EngineEvent.ToolCall("editor", "contacts", buildJsonObject { put("operation", "create_draft") }, "thread", "turn"))
        runCurrent()
        assertEquals(1, rig.overlay.shown)
        assertTrue(rig.tools.controlWasVisible)
        assertFalse(rig.tools.revoked) // Keep control across screen work.
        assertEquals(0, rig.overlay.sequenceEnds)
        rig.engine.emit(EngineEvent.ToolCall("again", "contacts", buildJsonObject { put("operation", "search") }, "thread", "turn"))
        runCurrent()
        assertEquals(1, rig.overlay.sequenceEnds)
        assertFalse(rig.tools.revoked)
        rig.close()
    }

    @Test fun captureFailureAndStopRestoreEvenASuspendingOverlay() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.tools.fail = true
        rig.engine.emit(EngineEvent.ToolCall("failure", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertFalse(rig.overlay.captureHidden)
        assertEquals(listOf(true, false), rig.overlay.captureHistory)

        rig.tools.fail = false
        rig.tools.workMs = 10_000
        rig.overlay.restoreMs = 10
        rig.engine.emit(EngineEvent.ToolCall("cancel", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertTrue(rig.overlay.captureHidden)
        rig.coordinator.stop()
        advanceUntilIdle()
        assertFalse(rig.overlay.captureHidden)
        assertFalse(rig.overlay.visible)
        assertTrue(rig.tools.revoked)
        rig.close()
    }

    @Test fun localIntentApprovalIsBoundToItsRequestAndDispatchesOnlyOnce() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Open the message")
        runCurrent()
        var dispatches = 0
        val result = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest(
                    action = "android.intent.action.VIEW",
                    uri = "mailto:test@example.com?subject=Hello",
                    packageName = "com.example.mail",
                    reason = "Open a prefilled message.",
                ),
            ) {
                dispatches++
                ToolResult("launched")
            }
        }
        runCurrent()

        val approval = checkNotNull(rig.coordinator.state.value.approval)
        assertEquals("open_intent", approval.method)
        assertEquals("mailto:test@example.com?subject=Hello", approval.details["uri"]!!.jsonPrimitive.content)
        rig.coordinator.approve("stale-id", true)
        runCurrent()
        assertFalse(result.isCompleted)

        rig.coordinator.approve(approval.requestId, true)
        runCurrent()
        assertTrue(result.await().success)
        assertEquals(1, dispatches)
        assertNull(rig.coordinator.state.value.approval)
        assertTrue(rig.engine.approvalAnswers.isEmpty())
        rig.coordinator.approve(approval.requestId, true)
        assertEquals(1, dispatches)
        rig.close()
    }

    @Test fun anEngineApprovalAcceptsOnlyOneAnswerWhileItsReplyIsInFlight() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Check the project")
        runCurrent()
        rig.engine.emit(EngineEvent.Approval("approval", "command", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        rig.engine.waitForApproval = CompletableDeferred()
        assertTrue(rig.coordinator.answerApprovalByReply("yes", record = false))
        // A second tap/reply can arrive before the engine acknowledges the first.
        assertFalse(rig.coordinator.answerApprovalByReply("no", record = false))
        rig.coordinator.approve("approval", false)
        runCurrent()
        rig.engine.waitForApproval!!.complete(Unit)
        runCurrent()
        assertEquals(listOf("approval" to true), rig.engine.approvalAnswers)
        assertNull(rig.coordinator.state.value.pendingApproval)
        rig.close()
    }

    @Test fun sayingYesOrNoAnswersTheWaitingApprovalInsteadOfSteering() = runTest {
        // The card can be out of sight (voice mode, another app in front), so
        // the user's own "כן" / "no" has to answer it.
        val rig = Rig(this)
        rig.coordinator.send("one", "Message my wife")
        runCurrent()
        var dispatches = 0
        val approved = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://wa.me/972500000000?text=hi", "com.whatsapp", "Send a message."),
            ) { dispatches++; ToolResult("launched") }
        }
        runCurrent()
        rig.coordinator.steer("כן")
        runCurrent()
        assertTrue(approved.await().success)
        assertEquals(1, dispatches)
        assertTrue("an answer is not an instruction to the agent", rig.engine.steers.isEmpty())

        val denied = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://wa.me/972500000000?text=hi", "com.whatsapp", "Send a message."),
            ) { dispatches++; ToolResult("launched") }
        }
        runCurrent()
        assertTrue(rig.coordinator.answerApprovalByReply("No", record = false))
        runCurrent()
        assertFalse(denied.await().success)
        assertEquals(1, dispatches)
        rig.close()
    }

    @Test fun aSendWaitsForTheUserAndAnAlwaysAnswerCoversOnlyWhatItNames() = runTest {
        val grants = InMemorySendGrantStore()
        val rig = Rig(this, grants)
        rig.coordinator.send("one", "Message my wife")
        runCurrent()
        val toWife = SendRequest("com.whatsapp", "WhatsApp", "My Wife", "hi")
        var sends = 0

        val first = async { rig.coordinator.authorizeSend(toWife) { sends++; ToolResult("sent") } }
        runCurrent()
        val approval = checkNotNull(rig.coordinator.state.value.approval)
        assertEquals("send_message", approval.method)
        assertEquals(0, sends)
        rig.coordinator.approve(approval.requestId, true, ApprovalScope.CONTACT)
        runCurrent()
        assertTrue(first.await().success)
        assertEquals(listOf(SendGrant("com.whatsapp", "WhatsApp", "My Wife")), grants.grants.value)

        // Remembered: the same contact goes straight through.
        assertTrue(rig.coordinator.authorizeSend(toWife.copy(message = "later")) { sends++; ToolResult("sent") }.success)
        assertEquals(2, sends)
        assertNull(rig.coordinator.state.value.approval)

        // Anyone else still asks, and a denial sends nothing.
        val other = async { rig.coordinator.authorizeSend(toWife.copy(recipient = "Boss")) { sends++; ToolResult("sent") } }
        runCurrent()
        rig.coordinator.approve(rig.coordinator.state.value.approval!!.requestId, false)
        runCurrent()
        assertFalse(other.await().success)
        assertEquals(2, sends)
        rig.close()
    }

    @Test fun fullAccessAnswersEveryApprovalWithoutACard() = runTest {
        val rig = Rig(this, fullAccess = true)
        rig.coordinator.send("one", "Message my wife")
        runCurrent()
        var sends = 0

        val sent = rig.coordinator.authorizeSend(SendRequest("com.whatsapp", "WhatsApp", "My Wife", "hi")) { sends++; ToolResult("sent") }
        assertTrue(sent.success)
        assertEquals(1, sends)
        val opened = rig.coordinator.authorizeLocalIntent(
            LocalIntentRequest(action = "android.intent.action.VIEW", uri = null, packageName = null, reason = "Open the map"),
        ) { ToolResult("opened") }
        assertTrue(opened.success)
        rig.engine.emit(EngineEvent.Approval("engine-1", "exec", buildJsonObject {}, threadId = "thread", turnId = "turn"))
        runCurrent()

        assertEquals(listOf("engine-1" to true), rig.engine.approvalAnswers)
        assertNull(rig.coordinator.state.value.approval)
        // Nothing was shown, so the app was never raised over the one in use.
        assertEquals(0, rig.foregroundRequests)
        rig.close()
    }

    @Test fun stopDuringAutoApprovalTracePreventsLocalDispatch() = runTest {
        val rig = Rig(this, fullAccess = true)
        rig.coordinator.send("one", "Open a page")
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        rig.store.approvalTraceGate = gate
        var dispatched = false
        val result = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", null, null, "Open page"),
            ) { dispatched = true; ToolResult("opened") }
        }
        runCurrent()
        rig.coordinator.stop()
        gate.complete(Unit)
        runCurrent()
        assertTrue(result.isCancelled)
        assertFalse(dispatched)
        rig.close()
    }

    @Test fun stopDuringAutoApprovalTraceDoesNotAnswerEngine() = runTest {
        val rig = Rig(this, fullAccess = true)
        rig.coordinator.send("one", "Run a command")
        runCurrent()
        val gate = CompletableDeferred<Unit>()
        rig.store.approvalTraceGate = gate
        rig.engine.emit(EngineEvent.Approval("engine-1", "exec", buildJsonObject {}, threadId = "thread", turnId = "turn"))
        runCurrent()
        rig.coordinator.stop()
        gate.complete(Unit)
        runCurrent()
        assertTrue(rig.engine.approvalAnswers.none { it == ("engine-1" to true) })
        rig.close()
    }

    @Test fun aSpokenYesNeverGrantsAStandingPermission() = runTest {
        val grants = InMemorySendGrantStore()
        val rig = Rig(this, grants)
        rig.coordinator.send("one", "Message my wife")
        runCurrent()
        val sent = async { rig.coordinator.authorizeSend(SendRequest("com.whatsapp", "WhatsApp", "My Wife", "hi")) { ToolResult("sent") } }
        runCurrent()
        assertTrue(rig.coordinator.answerApprovalByReply("כן", record = false))
        runCurrent()
        assertTrue(sent.await().success)
        assertTrue(grants.grants.value.isEmpty())
        rig.close()
    }

    @Test fun withNoApprovalWaitingAYesIsAnOrdinaryInstruction() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Open the message")
        runCurrent()
        assertFalse(rig.coordinator.answerApprovalByReply("yes"))
        rig.close()
    }

    @Test fun denyingOrStoppingALocalIntentNeverDispatchesIt() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Open the message")
        runCurrent()
        var dispatches = 0
        val denied = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.SENDTO", "mailto:test@example.com", null, "Send a message."),
            ) {
                dispatches++
                ToolResult("launched")
            }
        }
        runCurrent()
        rig.coordinator.approve(rig.coordinator.state.value.approval!!.requestId, false)
        runCurrent()
        assertFalse(denied.await().success)
        assertEquals(0, dispatches)

        val stopped = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://pay.example/?amount=10", null, "Start a payment."),
            ) {
                dispatches++
                ToolResult("launched")
            }
        }
        runCurrent()
        assertNotNull(rig.coordinator.state.value.approval)
        rig.coordinator.stop()
        runCurrent()
        assertFalse(stopped.await().success)
        assertEquals(0, dispatches)
        rig.close()
    }

    @Test fun aWaitingIntentApprovalRaisesTheAppAndSaysWhereToAnswerIt() = runTest {
        // The approval card lives only in the app, and device control means the
        // app is not in front. Without raising it the user sees a floating card
        // that says "waiting" and has nothing to tap, and the tool call looks
        // to the model like it never returned.
        val rig = Rig(this)
        rig.coordinator.send("one", "Message Amir")
        runCurrent()
        val result = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest(
                    "android.intent.action.VIEW",
                    "https://wa.me/972500000000?text=on%20my%20way",
                    "com.whatsapp",
                    "Open wa.me with a prefilled message (text).",
                ),
            ) { ToolResult("launched") }
        }
        runCurrent()

        assertEquals(1, rig.foregroundRequests)
        assertTrue(rig.overlay.states.last().label.contains("Approve in Hey Mike"))
        assertEquals("Waiting for your approval", rig.coordinator.state.value.status)

        rig.coordinator.approve(rig.coordinator.state.value.approval!!.requestId, true)
        runCurrent()
        assertTrue(result.await().success)
        rig.close()
    }

    @Test fun anUnansweredApprovalExpiresWithADifferentErrorThanADenial() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Message Amir")
        runCurrent()
        val expired = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://wa.me/1?text=hi", null, "Send."),
            ) { ToolResult("launched") }
        }
        runCurrent()
        advanceTimeBy(AgentCoordinator.LOCAL_APPROVAL_TIMEOUT_MS + 1_000)
        runCurrent()

        val text = expired.await().text
        // "denied or expired" told the model nothing it could act on. Nobody
        // answering is a different situation from the user saying no.
        assertTrue(text, text.contains("\"errorType\":\"approval_timeout\""))
        assertTrue(text, text.contains("Hey Mike app"))
        assertNull(rig.coordinator.state.value.approval)

        val denied = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://wa.me/1?text=hi", null, "Send."),
            ) { ToolResult("launched") }
        }
        runCurrent()
        rig.coordinator.approve(rig.coordinator.state.value.approval!!.requestId, false)
        runCurrent()
        assertTrue(denied.await().text.contains("\"errorType\":\"intent_denied\""))
        rig.close()
    }

    @Test fun aStoppedApprovalDoesNotStrandItsCardAndBlockTheNextOne() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Message Amir")
        runCurrent()
        val stopped = async {
            rig.coordinator.authorizeLocalIntent(
                LocalIntentRequest("android.intent.action.VIEW", "https://wa.me/1?text=hi", null, "Send."),
            ) { ToolResult("launched") }
        }
        runCurrent()
        assertNotNull(rig.coordinator.state.value.approval)

        rig.coordinator.stop()
        runCurrent()
        assertFalse(stopped.await().success)
        // A card left behind here refuses every later approval, local or
        // engine, because one is already showing.
        assertNull(rig.coordinator.state.value.approval)
        rig.close()
    }

    @Test fun aTopicNameIsSavedOnTheThreadWithoutTakingThePhone() = runTest {
        val rig = Rig(this)
        rig.store.sessions.value = rig.store.sessions.value.map {
            if (it.id == "one") it.copy(title = "New chat", titlePending = true) else it
        }
        rig.coordinator.send("one", "Fix the session names")
        runCurrent()
        assertEquals("Fix the session names", rig.store.getSession("one")!!.title)
        assertTrue(rig.tools.revoked)
        rig.engine.emit(EngineEvent.ToolCall("title", ChatTools.TITLE,
            buildJsonObject { put("title", "Smart session names") }, "thread", "turn"))
        runCurrent()
        assertEquals("Smart session names", rig.store.getSession("one")!!.title)
        assertFalse(rig.store.getSession("one")!!.titlePending)
        assertEquals("thread" to "Smart session names", rig.engine.names.last())
        assertTrue(rig.engine.answers.single().success)
        assertTrue(rig.tools.revoked)
        assertEquals(0, rig.tools.executions)
        rig.close()
    }

    @Test fun aQuestionWaitsForTheUsersChoiceWithoutTakingThePhone() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Book a table")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q", "ask_user", buildJsonObject {
            put("question", "Which evening?")
            put("options", kotlinx.serialization.json.buildJsonArray {
                add(kotlinx.serialization.json.JsonPrimitive("Friday")); add(kotlinx.serialization.json.JsonPrimitive("Saturday"))
            })
        }, "thread", "turn"))
        runCurrent()

        val question = rig.coordinator.state.value.question!!
        assertEquals("Which evening?", question.question)
        assertEquals(listOf("Friday", "Saturday"), question.options)
        assertEquals("Waiting for your answer", rig.coordinator.state.value.status)
        // The gateway was never armed: a question must not hold the phone.
        assertTrue(rig.tools.revoked)
        assertEquals(0, rig.tools.executions)
        assertTrue(rig.engine.answers.isEmpty())

        // "2" is how the notification lists the second option.
        assertTrue(rig.coordinator.answerQuestion(question.id, "2"))
        runCurrent()
        assertNull(rig.coordinator.state.value.question)
        val answer = rig.engine.answers.single()
        assertTrue(answer.success)
        assertEquals("Saturday", Json.parseToJsonElement(answer.text).jsonObject["answer"]!!.jsonPrimitive.content)
        // Asked and answered, in the chat's own words.
        assertEquals(listOf("assistant" to "Which evening?", "user" to "Saturday"), rig.store.messages.takeLast(2).map { it.role to it.text })
        rig.close()
    }

    @Test fun whatTheUserTypesWhileAQuestionWaitsIsItsAnswerNotASteer() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Rename the file")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q", "ask_user", buildJsonObject { put("question", "What name?") }, "thread", "turn"))
        runCurrent()
        rig.coordinator.steer("report-final.pdf")
        runCurrent()
        assertTrue(rig.engine.steers.isEmpty())
        assertTrue(rig.engine.answers.single().text.contains("report-final.pdf"))
        rig.close()
    }

    @Test fun aQuestionNobodyAnswersOrThatIsSkippedSaysWhich() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Plan")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q1", "ask_user", buildJsonObject { put("question", "Go on?") }, "thread", "turn"))
        runCurrent()
        val first = rig.coordinator.state.value.question!!.id
        assertFalse(rig.coordinator.answerQuestion("not-this-one", "yes"))
        assertFalse(rig.coordinator.answerQuestion(first, "   "))
        assertTrue(rig.coordinator.answerQuestion(first, null))
        runCurrent()
        assertTrue(rig.engine.answers.single().text.contains("skipped"))

        rig.engine.emit(EngineEvent.ToolCall("q2", "ask_user", buildJsonObject { put("question", "Still there?") }, "thread", "turn"))
        runCurrent()
        advanceTimeBy(ChatTools.ASK_TIMEOUT_MS + 1_000)
        runCurrent()
        assertNull(rig.coordinator.state.value.question)
        assertTrue(rig.engine.answers.last().text.contains("no_answer"))
        assertTrue(rig.coordinator.state.value.active)
        rig.close()
    }

    private fun loginPanel() = buildJsonObject {
        put("title", "Sign in to the shop")
        put("blocks", kotlinx.serialization.json.buildJsonArray {
            add(buildJsonObject { put("type", "field"); put("id", "email"); put("label", "Email"); put("kind", "email"); put("required", true) })
            add(buildJsonObject { put("type", "field"); put("id", "pw"); put("label", "Password"); put("kind", "secret") })
            add(buildJsonObject { put("type", "control"); put("control", "wireless_adb") })
        })
        put("buttons", kotlinx.serialization.json.buildJsonArray {
            add(buildJsonObject { put("id", "go"); put("label", "Sign in") })
            add(buildJsonObject { put("id", "no"); put("label", "Not now"); put("style", "cancel") })
        })
    }

    @Test fun aPanelReturnsItsValuesAndKeepsSecretsOutOfHistoryAndTrace() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Order my usual")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        assertEquals("Sign in to the shop", panel.title)
        assertTrue(rig.tools.revoked)
        assertEquals(0, rig.tools.executions)
        // A required field left empty is not a submission.
        assertFalse(rig.coordinator.answerPanel(panel.id, "go", mapOf("pw" to "hunter2")))
        assertFalse(rig.coordinator.answerPanel(panel.id, "nope", mapOf("email" to "a@b.c")))
        assertTrue(rig.coordinator.answerPanel(panel.id, "go", mapOf("email" to "a@b.c", "pw" to "hunter2", "extra" to "x")))
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        val result = Json.parseToJsonElement(rig.engine.answers.single().text).jsonObject
        assertEquals("go", result["button"]!!.jsonPrimitive.content)
        val values = result["values"]!!.jsonObject
        assertEquals("hunter2", values["pw"]!!.jsonPrimitive.content)
        assertNull(values["extra"])
        assertEquals(listOf("wireless_adb"), result["controls"]!!.let { it as kotlinx.serialization.json.JsonArray }.map { it.jsonPrimitive.content })
        assertFalse(rig.store.messages.any { it.text.contains("hunter2") })
        assertTrue(rig.store.messages.last().text.contains("Email: a@b.c"))
        assertFalse(rig.store.traces.any { it.toString().contains("hunter2") })
        rig.close()
    }

    @Test fun typingWhileAPanelWaitsSetsItAside() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Order")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        assertNotNull(rig.coordinator.state.value.panel)
        rig.coordinator.steer("use my other account")
        runCurrent()
        assertTrue(rig.engine.steers.isEmpty())
        assertNull(rig.coordinator.state.value.panel)
        val dismissed = Json.parseToJsonElement(rig.engine.answers.last().text).jsonObject
        assertEquals("dismissed", dismissed["errorType"]!!.jsonPrimitive.content)
        assertEquals("use my other account", dismissed["typed"]!!.jsonPrimitive.content)
        rig.close()
    }

    private fun torchPanel(tool: String = "system_controls") = buildJsonObject {
        put("title", "Remote")
        put("blocks", kotlinx.serialization.json.buildJsonArray {
            add(buildJsonObject {
                put("type", "action"); put("id", "torch"); put("label", "Flashlight"); put("tool", tool); put("icon", "flashlight")
                put("arguments", buildJsonObject { put("operation", "torch"); put("on", true) })
                put("off_arguments", buildJsonObject { put("operation", "torch"); put("on", false) })
            })
        })
    }

    private fun Rig.defineTools(vararg names: String) {
        tools.definitions = names.map { ToolDefinition(it, it, buildJsonObject { put("type", "object") }) }
    }

    private fun widgetPanel() = buildJsonObject {
        torchPanel().forEach { (key, value) -> put(key, value) }
        put("surface", "widget")
    }

    @Test fun aPanelThatOutlivesTheTurnWaitsForTheAppsOwnApprovalNotTheChat() = runTest {
        val rig = Rig(this, fullAccess = true, hostFor = { scope, store ->
            PanelHost(scope, InMemorySavedPanelVault(), store, invoke = { _, _ -> ToolResult("{}") }, io = StandardTestDispatcher(testScheduler))
        })
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "Put a torch on my home screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", widgetPanel(), "thread", "turn"))
        runCurrent()
        // Answered at once: nobody waits in the chat, and nothing is drawn there.
        val result = Json.parseToJsonElement(rig.engine.answers.single().text).jsonObject
        assertEquals("awaiting_approval", result["status"]!!.jsonPrimitive.content)
        // Honest about where it lives: nothing is saved before the user's OK.
        assertEquals("false", result["stored"]!!.jsonPrimitive.content)
        assertTrue(result["message"]!!.jsonPrimitive.content.contains("not saved until they approve it"))
        assertNull(rig.coordinator.state.value.panel)
        val saved = rig.host!!.panels.value.single()
        assertEquals(SavedPanel.Status.PENDING, saved.status)
        // A reply in the chat, a tool approval and full access cannot approve it.
        rig.coordinator.steer("yes, approve it")
        rig.coordinator.approve("p", true, ApprovalScope.ONCE)
        runCurrent()
        assertEquals(SavedPanel.Status.PENDING, rig.host.get(saved.id)!!.status)
        assertTrue(rig.tools.calls.isEmpty())
        rig.close()
    }

    @Test fun aPinnedPanelsTurnEndsReadyWhateverOrderTheEngineSettlesIn() = runTest {
        // The engine may settle the answered call after the turn ends, or not at all.
        for (order in listOf("resolved_after_turn", "never_resolved")) {
            val rig = Rig(this, fullAccess = true, hostFor = { scope, store ->
                PanelHost(scope, InMemorySavedPanelVault(), store, invoke = { _, _ -> ToolResult("{}") }, io = StandardTestDispatcher(testScheduler))
            })
            rig.defineTools("system_controls")
            rig.coordinator.send("one", "Pin a torch to my notifications")
            runCurrent()
            val pinned = buildJsonObject { torchPanel().forEach { (key, value) -> put(key, value) }; put("surface", "notification") }
            rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", pinned, "thread", "turn"))
            runCurrent()
            rig.engine.emit(EngineEvent.MessageCompleted("It waits for your approval.", "thread", "turn", "item", "final_answer"))
            rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
            if (order == "resolved_after_turn") rig.engine.emit(EngineEvent.ApprovalResolved("p", "thread", "turn"))
            advanceUntilIdle()
            val state = rig.coordinator.state.value
            assertEquals(order, RunPhase.IDLE, state.phase)
            assertEquals(order, "Ready", state.status)
            assertNull(order, state.approval)
            assertNull(order, state.panel)
            assertEquals(order, 1, rig.engine.answers.size)
            rig.close()
        }
    }

    @Test fun aPinnedPanelsTurnEndsReadyWithItsCallClosed() = runTest {
        // Seen on a phone: after a turn that pinned a notification panel the
        // chat kept "Working" and the call's row stayed open for over a minute.
        val rig = Rig(this, fullAccess = true, hostFor = { scope, store ->
            PanelHost(scope, InMemorySavedPanelVault(), store, invoke = { _, _ -> ToolResult("{}") }, io = StandardTestDispatcher(testScheduler))
        })
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "Pin a torch to my notifications")
        runCurrent()
        val pinned = buildJsonObject { torchPanel().forEach { (key, value) -> put(key, value) }; put("surface", "notification") }
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", pinned, "thread", "turn"))
        runCurrent()
        assertEquals(1, rig.engine.answers.size)
        // The engine settles the answered call; that must not reopen or cancel anything.
        rig.engine.emit(EngineEvent.ApprovalResolved("p", "thread", "turn"))
        rig.engine.emit(EngineEvent.MessageCompleted("It waits for your approval.", "thread", "turn", "item", "final_answer"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        advanceUntilIdle()
        assertEquals(RunPhase.IDLE, rig.coordinator.state.value.phase)
        assertEquals("Ready", rig.coordinator.state.value.status)
        assertNull(rig.coordinator.state.value.panel)
        assertEquals(1, rig.engine.answers.size)
        val trace = rig.store.traces.filter { it["requestId"]?.jsonPrimitive?.content == "p" }.map { it["type"]!!.jsonPrimitive.content }
        assertFalse(trace.toString(), "tool_cancelled" in trace)
        assertEquals(trace.toString(), "tool_call", trace.first())
        assertTrue(trace.toString(), trace.size >= 2)
        // The chat is free: the next turn's call is answered at once.
        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertEquals("Done", rig.engine.answers.last().text)
        rig.close()
    }

    @Test fun withoutAHostAPanelThatOutlivesTheTurnIsRefused() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "Put a torch on my home screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", widgetPanel(), "thread", "turn"))
        runCurrent()
        val answer = rig.engine.answers.single()
        assertTrue(answer.text, answer.text.contains("unsupported"))
        assertNull(rig.coordinator.state.value.panel)
        rig.close()
    }

    @Test fun aPanelActionRunsItsToolAtOnceAndThePanelStaysOpen() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "Give me a torch switch")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", torchPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        assertEquals(false, rig.coordinator.state.value.panelActions["torch"]!!.on)
        assertFalse(rig.coordinator.runPanelAction(panel.id, "nope", true))
        assertTrue(rig.coordinator.runPanelAction(panel.id, "torch", true))
        runCurrent()
        assertEquals("system_controls" to buildJsonObject { put("operation", "torch"); put("on", true) }, rig.tools.calls.single())
        // No answer yet: Mike is not involved, and the panel is still there.
        assertTrue(rig.engine.answers.isEmpty())
        assertEquals(panel.id, rig.coordinator.state.value.panel?.id)
        assertEquals(true, rig.coordinator.state.value.panelActions["torch"]!!.on)
        assertTrue(rig.coordinator.runPanelAction(panel.id, "torch", false))
        runCurrent()
        assertEquals(false, rig.tools.calls.last().second["on"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(false, rig.coordinator.state.value.panelActions["torch"]!!.on)
        // Closing tells Mike what the taps did, so he does not undo or repeat them.
        assertTrue(rig.coordinator.answerPanel(panel.id, null, emptyMap()))
        runCurrent()
        val result = Json.parseToJsonElement(rig.engine.answers.single().text).jsonObject
        assertEquals("closed", result["errorType"]!!.jsonPrimitive.content)
        val actions = result["actions"] as kotlinx.serialization.json.JsonArray
        assertEquals(listOf("true", "false"), actions.map { it.jsonObject["on"]!!.jsonPrimitive.content })
        assertFalse(rig.coordinator.runPanelAction(panel.id, "torch", true))
        rig.close()
    }

    @Test fun aFailedActionLeavesTheSwitchWhereItWas() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "torch")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", torchPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        rig.tools.nextResult = ToolResult("""{"ok":false,"errorType":"torch_failed","message":"The flash is busy"}""")
        assertTrue(rig.coordinator.runPanelAction(panel.id, "torch", true))
        runCurrent()
        val tile = rig.coordinator.state.value.panelActions["torch"]!!
        assertEquals(false, tile.on)
        assertEquals(false, tile.ok)
        assertEquals("The flash is busy", tile.message)
        rig.close()
    }

    @Test fun anActionIsRefusedWhileOneRunsAndAfterStop() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "torch")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", torchPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        rig.tools.workMs = 1_000
        assertTrue(rig.coordinator.runPanelAction(panel.id, "torch", true))
        runCurrent()
        assertTrue(rig.coordinator.state.value.panelActions["torch"]!!.running)
        assertFalse(rig.coordinator.runPanelAction(panel.id, "torch", false))
        advanceTimeBy(1_500)
        runCurrent()
        rig.coordinator.stop()
        runCurrent()
        assertFalse(rig.coordinator.runPanelAction(panel.id, "torch", false))
        assertEquals(1, rig.tools.calls.size)
        rig.close()
    }

    private fun volumePanel(tool: String = "system_controls") = buildJsonObject {
        put("title", "Volume")
        put("blocks", kotlinx.serialization.json.buildJsonArray {
            add(buildJsonObject {
                put("type", "slider"); put("id", "vol"); put("label", "Media"); put("tool", tool)
                put("min", 0); put("max", 100); put("step", 10); put("value", 30)
                put("arguments", buildJsonObject { put("operation", "volume"); put("stream", "media"); put("percent", "{value}") })
            })
        })
    }

    @Test fun aLiveSliderRunsItsCallWithAJsonNumberOnRelease() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls")
        rig.coordinator.send("one", "volume")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", volumePanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        assertEquals("30", rig.coordinator.state.value.panelActions["vol"]!!.value)
        assertFalse(rig.coordinator.runPanelSlider(panel.id, "nope", 50.0))
        assertFalse(rig.coordinator.runPanelSlider(panel.id, "vol", Double.NaN))
        assertTrue(rig.coordinator.runPanelSlider(panel.id, "vol", 57.0))
        runCurrent()
        assertEquals(
            "system_controls" to buildJsonObject { put("operation", "volume"); put("stream", "media"); put("percent", 60) },
            rig.tools.calls.single(),
        )
        assertEquals("60", rig.coordinator.state.value.panelActions["vol"]!!.value)
        assertTrue(rig.engine.answers.isEmpty())
        // A failed call leaves the applied value where it was.
        rig.tools.nextResult = ToolResult("""{"ok":false,"errorType":"volume_failed","message":"Stream is fixed"}""")
        assertTrue(rig.coordinator.runPanelSlider(panel.id, "vol", 90.0))
        runCurrent()
        val state = rig.coordinator.state.value.panelActions["vol"]!!
        assertEquals("60", state.value)
        assertEquals(false, state.ok)
        assertEquals("Stream is fixed", state.message)
        assertTrue(rig.coordinator.answerPanel(panel.id, "done", mapOf("vol" to "60")))
        runCurrent()
        val result = Json.parseToJsonElement(rig.engine.answers.single().text).jsonObject
        assertEquals("60", result["values"]!!.jsonObject["vol"]!!.jsonPrimitive.content)
        val actions = result["actions"] as kotlinx.serialization.json.JsonArray
        assertEquals(listOf("60", "90"), actions.map { it.jsonObject["value"]!!.jsonPrimitive.content })
        assertEquals(listOf(true, false), actions.map { it.jsonObject["ok"]!!.jsonPrimitive.content.toBoolean() })
        assertFalse(rig.coordinator.runPanelSlider(panel.id, "vol", 10.0))
        rig.close()
    }

    @Test fun aLiveSliderCannotBindAScreenTool() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls", "tap")
        rig.coordinator.send("one", "x")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", volumePanel("tap"), "thread", "turn"))
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        assertTrue(rig.engine.answers.last().text, rig.engine.answers.last().text.contains("bad_panel"))
        assertTrue(rig.tools.calls.isEmpty())
        rig.close()
    }

    @Test fun anActionCannotBindAScreenOrUnknownOrChatTool() = runTest {
        val rig = Rig(this)
        rig.defineTools("system_controls", "tap")
        rig.coordinator.send("one", "x")
        runCurrent()
        listOf("tap", "rm_rf", "ask_user").forEachIndexed { index, tool ->
            rig.engine.emit(EngineEvent.ToolCall("p$index", "show_ui", torchPanel(tool), "thread", "turn"))
            runCurrent()
            assertNull(rig.coordinator.state.value.panel)
            assertTrue(rig.engine.answers.last().text, rig.engine.answers.last().text.contains("bad_panel"))
        }
        assertTrue(rig.tools.calls.isEmpty())
        rig.close()
    }

    @Test fun aBadPanelIsRefusedWithAReason() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "x")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", buildJsonObject {
            put("title", "T")
            put("blocks", kotlinx.serialization.json.buildJsonArray { add(buildJsonObject { put("type", "control"); put("control", "root_shell") }) })
        }, "thread", "turn"))
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        assertTrue(rig.engine.answers.single().text.contains("bad_panel"))
        rig.close()
    }

    @Test fun aChatPanelLeftOpenWhenItsTurnEndsClosesAndDoesNotHoldTheNextTurnsCalls() = runTest {
        // Seen on a phone: the turn ended with a panel still waiting. The panel
        // kept the tool lock, so every later call in that chat went unanswered.
        val rig = Rig(this)
        rig.coordinator.send("one", "Sign in")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        assertNotNull(rig.coordinator.state.value.panel)
        rig.engine.emit(EngineEvent.TurnFinished("completed", threadId = "thread", turnId = "turn"))
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        // Nobody waits for that call now, so it is not answered.
        assertTrue(rig.engine.answers.isEmpty())
        // The form stays in the chat as a receipt, not as a second note.
        val receipt = rig.store.messages.single { it.role == "assistant" && it.text == "Sign in to the shop" }
        assertEquals(AgentPanels.EXPIRED, receipt.state)
        assertFalse(rig.store.messages.any { it.role == "system" && it.text.startsWith("The panel closed") })

        rig.coordinator.send("one", "Read the screen")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("r", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        assertEquals(listOf("Done"), rig.engine.answers.map { it.text })
        rig.close()
    }

    @Test fun aChatPanelTheEngineGaveUpOnClosesAndFreesTheCallsBehindIt() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Sign in")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        rig.engine.emit(EngineEvent.ToolCall("r", "read_ui", buildJsonObject {}, "thread", "turn"))
        runCurrent()
        // The second call waits behind the open panel.
        assertTrue(rig.engine.answers.isEmpty())

        // Another turn's settlement of the same id is not this call's.
        rig.engine.emit(EngineEvent.ApprovalResolved("p", "thread", "other-turn"))
        runCurrent()
        assertNotNull(rig.coordinator.state.value.panel)

        rig.engine.emit(EngineEvent.ApprovalResolved("p", "thread", "turn"))
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        assertFalse(rig.coordinator.answerPanel(panel.id, "go", mapOf("email" to "a@b.c", "pw" to "x")))
        // Only the call behind it is answered: the engine no longer reads the panel's.
        assertEquals(listOf("Done"), rig.engine.answers.map { it.text })
        assertEquals(AgentPanels.EXPIRED, rig.store.messages.single { it.text == "Sign in to the shop" }.state)
        val panelTrace = rig.store.traces.filter { it["requestId"]?.jsonPrimitive?.content == "p" }.map { it["type"]!!.jsonPrimitive.content }
        assertEquals(listOf("tool_call", "tool_cancelled", "tool_closed"), panelTrace)
        rig.close()
    }

    @Test fun aChatPanelNobodyUsesExpiresAsAReceiptThatCannotBeSent() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Sign in")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        val title = rig.store.messages.single { it.text == "Sign in to the shop" }
        assertEquals("complete", title.state)
        advanceTimeBy(ChatTools.ASK_TIMEOUT_MS + 1_000)
        runCurrent()
        assertNull(rig.coordinator.state.value.panel)
        assertTrue(rig.engine.answers.single().text.contains("no_answer"))
        assertEquals(AgentPanels.EXPIRED, rig.store.messages.single { it.id == title.id }.state)
        assertFalse(rig.coordinator.answerPanel(panel.id, "go", mapOf("email" to "a@b.c", "pw" to "x")))
        assertEquals(1, rig.engine.answers.size)
        assertEquals(listOf("Sign in"), rig.store.messages.filter { it.role == "user" }.map { it.text })
        rig.close()
    }

    @Test fun anAnsweredChatPanelIsNoReceipt() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Sign in")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("p", "show_ui", loginPanel(), "thread", "turn"))
        runCurrent()
        val panel = rig.coordinator.state.value.panel!!
        assertTrue(rig.coordinator.answerPanel(panel.id, "go", mapOf("email" to "a@b.c", "pw" to "x")))
        runCurrent()
        assertEquals("complete", rig.store.messages.single { it.text == "Sign in to the shop" }.state)
        rig.close()
    }

    @Test fun aQuestionTheEngineGaveUpOnClosesWithANote() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Plan")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q", "ask_user", buildJsonObject { put("question", "Go on?") }, "thread", "turn"))
        runCurrent()
        val id = rig.coordinator.state.value.question!!.id
        rig.engine.emit(EngineEvent.ApprovalResolved("q", "thread", "turn"))
        runCurrent()
        assertNull(rig.coordinator.state.value.question)
        assertFalse(rig.coordinator.answerQuestion(id, "yes"))
        assertTrue(rig.engine.answers.isEmpty())
        assertTrue(rig.store.messages.any { it.role == "system" && it.text.startsWith("The question closed: Mike stopped waiting for it") })
        rig.close()
    }

    @Test fun stoppingARunTakesItsQuestionDown() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Plan")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("q", "ask_user", buildJsonObject { put("question", "Go on?") }, "thread", "turn"))
        runCurrent()
        val id = rig.coordinator.state.value.question!!.id
        rig.coordinator.stop()
        assertNull(rig.coordinator.state.value.question)
        assertFalse(rig.coordinator.answerQuestion(id, "yes"))
        advanceTimeBy(5_000)
        runCurrent()
        assertTrue(rig.engine.answers.isEmpty())
        rig.close()
    }

    @Test fun showMediaPutsTheFilesInOneMessageAndLeavesOutWhatIsNotMedia() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Show me the clip")
        runCurrent()
        rig.engine.emit(EngineEvent.ToolCall("m", "show_media", buildJsonObject {
            put("files", kotlinx.serialization.json.buildJsonArray {
                listOf("Server:/clips/demo.mp4", "chat:shot.png", "notes.txt", "phone:gone.jpg").forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) }
            })
            put("caption", "Here it is")
        }, "thread", "turn"))
        runCurrent()

        // notes.txt is refused by its name, before anything is fetched.
        assertEquals(listOf("Server:/clips/demo.mp4", "chat:shot.png", "phone:gone.jpg"), rig.fetched)
        val message = rig.store.messages.last()
        assertEquals("assistant", message.role)
        assertEquals("Here it is", message.text)
        assertEquals(listOf("demo.mp4", "shot.png"), message.attachmentPaths.map(ChatTools::displayName))
        // The computer's file is held as a reference with its size; only the chat's own file is a path.
        assertEquals(RemoteMediaRef("Server", "/clips/demo.mp4", 2_048), RemoteMediaRef.parse(message.attachmentPaths[0]))
        assertNull(RemoteMediaRef.parse(message.attachmentPaths[1]))
        val result = Json.parseToJsonElement(rig.engine.answers.single().text).jsonObject
        assertEquals(2, result["shown"]!!.jsonArray.size)
        assertEquals(listOf("demo.mp4"), result["notCopied"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals(2, result["notShown"]!!.jsonArray.size)
        assertTrue(rig.tools.revoked)
        rig.close()
    }

    @Test fun showMediaWithTwoFoldersReadsInTheRunsFolderAndFetchesIntoThePrivateFolder() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val engine = FakeEngine()
        val inner = FakeStore()
        // A store whose private folders are not its working folders, as a chat in a project has them.
        val store = object : SessionStore by inner {
            override fun privateFolder(sessionId: String) = File("private-$sessionId")
        }
        val calls = mutableListOf<List<Any>>()
        val coordinator = AgentCoordinator(
            scope, engine, store, FakeTools(FakeOverlay()), FakeOverlay(),
            chatMedia = { _, _ -> error("The two-folder fetcher is used when it is given.") },
            chatMediaInto = { sessionId, address, source, target ->
                calls += listOf(sessionId, address, source, target)
                File(File(target, "media"), address.substringAfterLast(':')).path
            },
        )
        coordinator.send("one", "Show me")
        runCurrent()
        engine.emit(EngineEvent.ToolCall("m", "show_media", buildJsonObject {
            put("files", kotlinx.serialization.json.buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("phone:p.png")) })
            put("caption", "Here")
        }, "thread", "turn"))
        runCurrent()

        assertEquals(listOf(listOf<Any>("one", "phone:p.png", File("session-one"), File("private-one"))), calls)
        assertEquals(listOf(File(File("private-one", "media"), "p.png").path), inner.messages.last().attachmentPaths)
        scope.cancel()
    }

    @Test fun aFullDiskEndsTheRunWithItsReasonAndNeverStopsLaterRuns() = runTest {
        val rig = Rig(this)
        rig.coordinator.send("one", "Tap")
        runCurrent()
        rig.store.full = true
        rig.engine.emit(EngineEvent.ToolCall("t", "tap", buildJsonObject { }, "thread", "turn"))
        runCurrent()
        assertTrue("the engine still gets its answer", rig.engine.answers.single().success)
        rig.engine.emit(EngineEvent.TextDelta("Done with it", "thread", "turn"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", null, "thread", "turn"))
        advanceTimeBy(5_000); runCurrent()
        val end = rig.coordinator.outcomes.value.getValue("one")
        assertEquals(RunPhase.ERROR, end.phase)
        assertEquals("${AgentCoordinator.NOT_SAVED}: database or disk is full", end.status)
        assertEquals(dev.androidagent.problems.ProblemKind.STORAGE, dev.androidagent.problems.Problems.ofRun(end.status, "Codex").kind)
        assertTrue(rig.coordinator.canStart())

        // The turn that failed keeps the engine's reason, and still ends.
        rig.store.full = false
        rig.coordinator.send("one", "Again")
        runCurrent()
        rig.store.full = true
        rig.engine.emit(EngineEvent.TurnFinished("failed", "model overloaded", "thread", "turn"))
        runCurrent()
        assertEquals("model overloaded", rig.coordinator.outcomes.value.getValue("one").status)

        // A message that cannot be saved is not sent, and says why.
        val turns = rig.engine.prompts.size
        rig.coordinator.send("one", "Lost")
        runCurrent()
        assertEquals(turns, rig.engine.prompts.size)
        assertEquals("database or disk is full", rig.coordinator.outcomes.value.getValue("one").status)

        rig.store.full = false
        rig.coordinator.send("one", "Third")
        runCurrent()
        rig.engine.emit(EngineEvent.TextDelta("All good", "thread", "turn"))
        rig.engine.emit(EngineEvent.TurnFinished("completed", null, "thread", "turn"))
        advanceTimeBy(5_000); runCurrent()
        assertEquals(RunPhase.IDLE, rig.coordinator.outcomes.value.getValue("one").phase)
        assertTrue(rig.store.messages.any { it.text == "All good" && it.state == "complete" })
        rig.close()
    }

    @Test fun theToolsStatusLinesAreReadWhereTheHostSaysAndNotWhereTheRunStarts() = runTest {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val engine = FakeEngine()
        var inside = false
        val reads = object : CoroutineDispatcher() {
            override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) {
                inside = true
                try { block.run() } finally { inside = false }
            }
        }
        val places = mutableListOf<Boolean>()
        val coordinator = AgentCoordinator(
            scope, engine, FakeStore(), FakeTools(FakeOverlay()), FakeOverlay(),
            statusReads = reads,
        ) { places += inside; AdbStatus() }
        coordinator.send("one", "Go")
        runCurrent()
        assertEquals(1, engine.prompts.size)
        assertEquals(listOf(true), places)
        scope.cancel()
    }

    private class Rig(
        test: TestScope,
        grants: SendGrantStore = InMemorySendGrantStore(),
        fullAccess: Boolean = false,
        /** Builds the saved-panel host on the rig's own store, or none. */
        hostFor: ((CoroutineScope, SessionStore) -> PanelHost)? = null,
    ) {
        val scope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(test.testScheduler))
        val engine = FakeEngine()
        val store = FakeStore()
        val overlay = FakeOverlay()
        val tools = FakeTools(overlay)
        val host = hostFor?.invoke(scope, store)
        val adbStatus = MutableStateFlow(AdbStatus())
        var foregroundRequests = 0
        /** Addresses show_media asked for, in order. */
        val fetched = mutableListOf<String>()
        /** Recordings that were written down, and what is said in them. */
        val written = mutableListOf<File>()
        var words: String? = "open Chrome"
        val coordinator = AgentCoordinator(
            scope, engine, store, tools, overlay,
            sendGrants = grants,
            bringToForeground = { foregroundRequests++ },
            // The test's own clock, so a reported duration is exactly the time
            // the test advanced rather than how fast the machine ran.
            nowNanos = { test.testScheduler.currentTime * 1_000_000 },
            chatMedia = { address, workspace ->
                fetched += address
                require(!address.contains("gone")) { "No such file." }
                // A file on a computer is a reference, not a copy.
                if (address.startsWith("Server:")) RemoteMediaRef("Server", address.removePrefix("Server:"), 2_048).encode()
                else File(workspace, address.substringAfterLast(':').substringAfterLast('/')).path
            },
            fullAccess = { fullAccess },
            panelHost = host,
            voiceWords = VoiceWords { file, _ -> written += file; words },
        ) { adbStatus.value }
        fun close() { scope.cancel() }
    }

    private class FakeEngine : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        var turns = 0
        var reasoningEffort: String? = null
        var skill: AgentSkill? = null
        var adbStatus: AdbStatus? = null
        var planModel: String? = null
        var closed = false
        var waitForInterrupt: CompletableDeferred<Unit>? = null
        var waitForApproval: CompletableDeferred<Unit>? = null
        var answerDelayMs = 0L
        val answers = mutableListOf<ToolResult>()
        val names = mutableListOf<Pair<String, String>>()
        override suspend fun renameThread(threadId: String, title: String) { names += threadId to title }
        val approvalAnswers = mutableListOf<Pair<String, Boolean>>()
        val connectedKinds = mutableListOf<EngineKind>()
        val accountKinds = mutableListOf<EngineKind>()
        val signedOut = mutableSetOf<EngineKind>()
        /** The thread each engine opens; "thread" when not set. */
        var threads = emptyMap<EngineKind, String>()
        val prompts = mutableListOf<String>()
        /** Threads that take earlier turns as their own history, and what each was given. */
        var seedable = emptySet<String>()
        val seeded = mutableMapOf<String, List<HandoffTurn>>()
        private var kind = EngineKind.CODEX
        suspend fun emit(value: EngineEvent) = stream.emit(value)
        override suspend fun connect() = Unit
        override suspend fun connect(kind: EngineKind) { connectedKinds += kind; this.kind = kind }
        override suspend fun account() = AccountStatus(true, "Test")
        override suspend fun account(kind: EngineKind): AccountStatus {
            accountKinds += kind
            return AccountStatus(kind !in signedOut, "Test")
        }
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) = threads[kind] ?: "thread"
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String { turns++; prompts += prompt; recordings += heard; heard = null; return "turn" }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String {
            this.reasoningEffort = reasoningEffort
            return startTurn(threadId, prompt, images)
        }
        override suspend fun startTurn(
            threadId: String,
            prompt: String,
            images: List<File>,
            reasoningEffort: String?,
            skill: AgentSkill?,
        ): String {
            this.skill = skill
            return startTurn(threadId, prompt, images, reasoningEffort)
        }
        override suspend fun startTurn(
            threadId: String,
            prompt: String,
            images: List<File>,
            reasoningEffort: String?,
            skill: AgentSkill?,
            adbStatus: AdbStatus,
        ): String {
            this.adbStatus = adbStatus
            return startTurn(threadId, prompt, images, reasoningEffort, skill)
        }
        override suspend fun startTurn(
            threadId: String,
            prompt: String,
            images: List<File>,
            reasoningEffort: String?,
            skill: AgentSkill?,
            capabilities: DeviceCapabilities,
            planModel: String?,
        ): String {
            this.planModel = planModel
            return startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities)
        }
        /** Models that listen, and the recording each turn got. */
        var hearing = emptySet<String>()
        val recordings = mutableListOf<File?>()
        override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?) = model in hearing
        override suspend fun startTurn(
            threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
            capabilities: DeviceCapabilities, planModel: String?, recording: File?,
        ): String { heard = recording; return startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel) }
        private var heard: File? = null
        val steers = mutableListOf<String>()
        override suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean {
            if (threadId !in seedable) return false
            seeded[threadId] = turns
            return true
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { steers += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) { waitForInterrupt?.await() }
        override suspend fun answerTool(requestId: String, result: ToolResult) { delay(answerDelayMs); answers.add(result) }
        override suspend fun answerApproval(requestId: String, allow: Boolean) {
            waitForApproval?.await()
            approvalAnswers += requestId to allow
        }
        override suspend fun close() { closed = true }
    }
    private class FakeStore : SessionStore {
        var approvalTraceGate: CompletableDeferred<Unit>? = null
        var queued = emptyList<QueuedTurn>()
        override suspend fun loadQueuedTurns() = queued
        override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) { queued = turns }
        override val sessions = MutableStateFlow(
            listOf(ChatSession("one", "One", 0, 0), ChatSession("two", "Two", 0, 0), ChatSession("claude", "Claude", 0, 0, engine = EngineKind.CLAUDE)),
        )
        val messages = mutableListOf<ChatMessage>()
        val traces = mutableListOf<JsonObject>()
        override suspend fun createSession(engine: EngineKind) = sessions.value.first()
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(messages.filter { it.sessionId == sessionId })
        var full = false
        override suspend fun append(message: ChatMessage) { if (full) error("database or disk is full"); messages.add(message) }
        override suspend fun appendTrace(sessionId: String, entry: JsonObject) {
            if (entry["type"]?.jsonPrimitive?.content == "approval_auto_allowed") approvalTraceGate?.await()
            traces.add(entry)
        }
        override suspend fun updateMessage(id: String, text: String, state: String) { if (full) error("database or disk is full"); val i = messages.indexOfFirst { it.id == id }; if (i >= 0) messages[i] = messages[i].copy(text = text, state = state) }
        private fun change(sessionId: String, change: (ChatSession) -> ChatSession) {
            sessions.value = sessions.value.map { if (it.id == sessionId) change(it) else it }
        }
        override suspend fun setThread(sessionId: String, threadId: String) = change(sessionId) { it.copy(engineThreadId = threadId) }
        override suspend fun setEngine(sessionId: String, engine: EngineKind) =
            change(sessionId) { EngineSwitch.switch(it.copy(hasMessages = messages.any { m -> m.sessionId == sessionId }), engine, now = messages.size.toLong()) }
        override suspend fun markCaughtUp(sessionId: String) = change(sessionId) { it.copy(catchUpFrom = null) }
        override suspend fun rename(sessionId: String, title: String) = change(sessionId) { it.copy(title = title, titlePending = false) }
        override suspend fun setAutomaticTitle(sessionId: String, title: String, complete: Boolean): Boolean {
            if (getSession(sessionId)?.titlePending != true) return false
            change(sessionId) { it.copy(title = title, titlePending = !complete) }
            return true
        }
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File("session-$sessionId")
    }
    private class FakeTools(private val overlay: FakeOverlay) : DeviceToolGateway {
        override var definitions = emptyList<ToolDefinition>()
        val calls = mutableListOf<Pair<String, JsonObject>>()
        var revoked = true
        var executions = 0
        var controlWasVisible = false
        val names = mutableListOf<String>()
        override fun beginRun(runId: String, workspace: File) { revoked = false }
        override fun revoke() { revoked = true }
        override fun needsControl(name: String) = name == "tap"
        override fun needsControl(name: String, arguments: JsonObject) =
            needsControl(name) || name == "contacts" && arguments["operation"]?.jsonPrimitive?.content == "create_draft"
        override fun hidesOverlayDuringCapture(name: String) = name == "read_ui"
        /** How long a call takes on this fake phone, on the test's clock. */
        var workMs = 0L
        var nextResult = ToolResult("Done")
        var fail = false
        override suspend fun invoke(name: String, arguments: kotlinx.serialization.json.JsonObject): ToolResult {
            check(!revoked)
            if (needsControl(name, arguments)) controlWasVisible = overlay.visible
            executions++; names.add(name); calls.add(name to arguments)
            if (fail) error("Capture failed")
            if (workMs > 0) delay(workMs)
            return nextResult
        }
        override suspend fun cancel() = Unit
    }
    private class FakeOverlay : ControlOverlay {
        var sequenceEnds = 0
        override fun endScreenSequence() { sequenceEnds++ }
        var waitForShow: CompletableDeferred<Unit>? = null
        var shown = 0
        var visible = false
        var fail = false
        var captureHidden = false
        var captureWasAttached = false
        var restoreMs = 0L
        val captureHistory = mutableListOf<Boolean>()
        val states = mutableListOf<OverlayState>()
        val finished = mutableListOf<OverlayState>()
        val spoken = mutableListOf<String>()
        override suspend fun show(status: String) { if (fail) error("Overlay permission required"); waitForShow?.await(); shown++; visible = true }
        override fun update(status: String) = Unit
        override suspend fun showState(state: OverlayState) { states += state; show(state.label) }
        override fun updateState(state: OverlayState) { states += state; update(state.label) }
        override fun finish(state: OverlayState) { finished += state; updateState(state); hide() }
        override fun hide() { visible = false }
        override fun say(text: String) { spoken += text }
        override suspend fun setCaptureHidden(hidden: Boolean) {
            if (hidden) captureWasAttached = visible
            else if (restoreMs > 0) delay(restoreMs)
            captureHidden = hidden; captureHistory += hidden
        }
    }
}
