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

package dev.androidagent.node.conformance

import dev.androidagent.core.ChatContext
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FakeAgentEngineTest {
    @get:Rule val temp = TemporaryFolder()

    /** A chat folder whose name has a space and Hebrew letters. */
    private val folder: File by lazy { temp.newFolder("צ'אט ראשון") }

    /** An engine on the test's [workScope], and every event it sends, in order. */
    private fun TestScope.engine(kind: EngineKind = EngineKind.CODEX): Pair<FakeAgentEngine, List<EngineEvent>> {
        val engine = FakeAgentEngine(kind, workScope())
        val events = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.events.collect { events += it } }
        return engine to events
    }

    private inline fun <reified T : EngineEvent> List<EngineEvent>.only(): List<T> = filterIsInstance<T>()

    private fun EngineEvent.threadOf(): String? = when (this) {
        is EngineEvent.TurnStarted -> threadId
        is EngineEvent.TextDelta -> threadId
        is EngineEvent.MessageCompleted -> threadId
        is EngineEvent.TurnFinished -> threadId
        is EngineEvent.Approval -> threadId
        is EngineEvent.ToolCall -> threadId
        is EngineEvent.Failure -> threadId
        is EngineEvent.Activity -> threadId
        is EngineEvent.ItemActivity -> threadId
        else -> null
    }

    private fun EngineEvent.turnOf(): String? = when (this) {
        is EngineEvent.TurnStarted -> turnId
        is EngineEvent.TextDelta -> turnId
        is EngineEvent.MessageCompleted -> turnId
        is EngineEvent.TurnFinished -> turnId
        is EngineEvent.Approval -> turnId
        is EngineEvent.ToolCall -> turnId
        is EngineEvent.Failure -> turnId
        is EngineEvent.Activity -> turnId
        is EngineEvent.ItemActivity -> turnId
        else -> null
    }

    @Test
    fun `a scripted reply arrives as TurnStarted, deltas, MessageCompleted, TurnFinished, in that order, with one thread and turn id`() = runTest {
        val (engine, events) = engine()
        engine.script("t1", ScriptedRun.build { reply("Hello there, world", chunks = 3) })
        val thread = engine.openSession(folder, "t1", "codex-large", emptyList())
        val turn = engine.startTurn(thread, "hi", emptyList(), "high")
        advanceUntilIdle()

        assertEquals("t1", thread)
        assertEquals(
            listOf("TurnStarted", "TextDelta", "TextDelta", "TextDelta", "MessageCompleted", "TurnFinished"),
            events.map { it::class.simpleName },
        )
        assertEquals(setOf("t1"), events.map { it.threadOf() }.toSet())
        assertEquals(setOf(turn), events.map { it.turnOf() }.toSet())
        val deltas = events.only<EngineEvent.TextDelta>()
        val completed = events.only<EngineEvent.MessageCompleted>().single()
        assertEquals("Hello there, world", deltas.joinToString("") { it.text })
        assertEquals("Hello there, world", completed.text)
        assertEquals(setOf(completed.itemId), deltas.map { it.itemId }.toSet())
        assertEquals("completed", events.only<EngineEvent.TurnFinished>().single().status)
        val recorded = engine.turns.single()
        assertEquals(FakeAgentEngine.Turn("t1", turn, "hi", emptyList(), "codex-large", "high", planMode = false, skill = null), recorded)
    }

    @Test
    fun `with no script a turn replies ok`() = runTest {
        val (engine, events) = engine(EngineKind.CLAUDE)
        val thread = engine.openSession(folder, null, null, emptyList())
        engine.startTurn(thread, "anything")
        advanceUntilIdle()
        assertEquals("ok", events.only<EngineEvent.MessageCompleted>().single().text)
        assertEquals("completed", events.only<EngineEvent.TurnFinished>().single().status)
    }

    @Test
    fun `a script for no thread plays the next turn of any thread, after the thread's own`() = runTest {
        val (engine, events) = engine()
        engine.script(null, ScriptedRun.build { reply("for anyone") })
        engine.script("mine", ScriptedRun.build { reply("for mine") })
        engine.startTurn(engine.openSession(folder, "mine", null, emptyList()), "one")
        engine.startTurn(engine.openSession(folder, "other", null, emptyList()), "two")
        engine.startTurn("other", "three")
        advanceUntilIdle()
        assertEquals(listOf("for mine", "for anyone", "ok"), events.only<EngineEvent.MessageCompleted>().map { it.text })
    }

    @Test
    fun `an approval step waits until answerApproval and then goes on`() = runTest {
        val (engine, events) = engine()
        engine.script("t", ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") })
        engine.startTurn(engine.openSession(folder, "t", null, emptyList()), "test it")
        advanceUntilIdle()

        val approval = events.last() as EngineEvent.Approval
        assertEquals("gradle test", (approval.details["command"] as JsonPrimitive).content)
        assertEquals("Run the tests", (approval.details["reason"] as JsonPrimitive).content)
        assertTrue(events.only<EngineEvent.TurnFinished>().isEmpty())
        advanceTimeBy(60_000)
        assertTrue(events.last() is EngineEvent.Approval)

        engine.answerApproval(approval.requestId, allow = true)
        advanceUntilIdle()
        assertEquals("All green", events.only<EngineEvent.MessageCompleted>().single().text)
        assertEquals("completed", (events.last() as EngineEvent.TurnFinished).status)
        assertEquals(listOf(approval.requestId to true), engine.approvalAnswers)
    }

    @Test
    fun `a Claude engine asks in Claude's form, a Codex engine in Codex's`() = runTest {
        val (claude, claudeEvents) = engine(EngineKind.CLAUDE)
        claude.script("t", ScriptedRun.build { approval("Run the tests", "gradle test"); approval("Fix the file", null) })
        claude.startTurn(claude.openSession(folder, "t", null, emptyList()), "test it")
        advanceUntilIdle()
        val command = claudeEvents.last() as EngineEvent.Approval
        assertEquals("claude/can_use_tool", command.method)
        assertEquals("command", (command.details["kind"] as JsonPrimitive).content)
        assertEquals("gradle test", (command.details["command"] as JsonPrimitive).content)
        assertEquals("Run the tests", (command.details["reason"] as JsonPrimitive).content)
        assertEquals(folder.path, (command.details["cwd"] as JsonPrimitive).content)
        claude.answerApproval(command.requestId, allow = true)
        advanceUntilIdle()
        val file = claudeEvents.last() as EngineEvent.Approval
        assertEquals("file", (file.details["kind"] as JsonPrimitive).content)
        assertNull(file.details["command"])

        val (codex, codexEvents) = engine(EngineKind.CODEX)
        codex.script("t", ScriptedRun.build { approval("Fix the file", null) })
        codex.startTurn(codex.openSession(folder, "t", null, emptyList()), "fix")
        advanceUntilIdle()
        assertEquals("item/fileChange/requestApproval", (codexEvents.last() as EngineEvent.Approval).method)
    }

    @Test
    fun `a denied approval ends the turn`() = runTest {
        val (engine, events) = engine()
        engine.script("t", ScriptedRun.build { approval("Delete", "rm -r build"); reply("Never") })
        engine.startTurn(engine.openSession(folder, "t", null, emptyList()), "clean")
        advanceUntilIdle()
        engine.answerApproval((events.last() as EngineEvent.Approval).requestId, allow = false)
        advanceUntilIdle()
        assertTrue(events.only<EngineEvent.MessageCompleted>().isEmpty())
        assertEquals("completed", (events.last() as EngineEvent.TurnFinished).status)
    }

    @Test
    fun `a question step waits until answerTool`() = runTest {
        val (engine, events) = engine()
        engine.script("t", ScriptedRun.build { question("Which month?", listOf("May", "June")); reply("June it is") })
        engine.startTurn(engine.openSession(folder, "t", null, emptyList()), "plan")
        advanceUntilIdle()

        val call = events.last() as EngineEvent.ToolCall
        assertEquals("ask_user", call.name)
        assertEquals("Which month?", (call.arguments["question"] as JsonPrimitive).content)
        assertEquals(listOf("May", "June"), (call.arguments["options"] as JsonArray).map { (it as JsonPrimitive).content })
        advanceTimeBy(60_000)
        assertTrue(events.last() is EngineEvent.ToolCall)

        engine.answerTool(call.requestId, ToolResult("June"))
        advanceUntilIdle()
        assertEquals("June it is", events.only<EngineEvent.MessageCompleted>().single().text)
        assertEquals("completed", (events.last() as EngineEvent.TurnFinished).status)
        assertEquals(listOf(call.requestId to ToolResult("June")), engine.toolAnswers)
    }

    @Test
    fun `interrupt ends the turn when it confirms and leaves it open when it does not`() = runTest {
        val (confirming, confirmed) = engine()
        confirming.script("a", ScriptedRun.build { thinking(10_000); reply("Never") })
        val first = confirming.startTurn(confirming.openSession(folder, "a", null, emptyList()), "long")
        advanceTimeBy(100)
        confirming.interrupt("a", first)
        advanceUntilIdle()
        assertEquals("interrupted", (confirmed.last() as EngineEvent.TurnFinished).status)
        assertEquals(first, (confirmed.last() as EngineEvent.TurnFinished).turnId)
        assertTrue(confirmed.only<EngineEvent.MessageCompleted>().isEmpty())
        assertEquals(listOf("a"), confirming.interrupts)

        val (stuck, events) = engine()
        stuck.confirmsInterrupt = false
        stuck.script("b", ScriptedRun.build { thinking(10_000); reply("Never") })
        val second = stuck.startTurn(stuck.openSession(folder, "b", null, emptyList()), "long")
        advanceTimeBy(100)
        stuck.interrupt("b", second)
        advanceUntilIdle()
        assertTrue(events.only<EngineEvent.TurnFinished>().isEmpty())
        assertTrue(events.only<EngineEvent.MessageCompleted>().isEmpty())
        assertEquals(listOf("b"), stuck.interrupts)
        // Asked again once the engine answers, the stop is confirmed.
        stuck.confirmsInterrupt = true
        stuck.interrupt("b", second)
        advanceUntilIdle()
        assertEquals("interrupted", (events.last() as EngineEvent.TurnFinished).status)
        assertEquals(listOf("b", "b"), stuck.interrupts)
    }

    @Test
    fun `endProcess ends every open turn of that thread with a Failure marked uncertain`() = runTest {
        val (engine, events) = engine(EngineKind.CLAUDE)
        engine.confirmsInterrupt = false
        engine.script("a", ScriptedRun.build { thinking(10_000); reply("A never") })
        engine.script("b", ScriptedRun.build { thinking(10_000); reply("B finishes") })
        val a = engine.startTurn(engine.openSession(folder, "a", null, emptyList()), "one")
        val b = engine.startTurn(engine.openSession(folder, "b", null, emptyList()), "two")
        advanceTimeBy(100)
        engine.interrupt("a", a)
        engine.endProcess("a")
        advanceUntilIdle()

        val failure = events.only<EngineEvent.Failure>().single()
        assertEquals("a", failure.threadId)
        assertEquals(a, failure.turnId)
        assertTrue(failure.uncertain)
        assertTrue(events.none { it is EngineEvent.TurnFinished && it.threadId == "a" })
        assertEquals("B finishes", events.only<EngineEvent.MessageCompleted>().single().text)
        assertEquals(b, events.only<EngineEvent.TurnFinished>().single().turnId)
        assertEquals(listOf("a"), engine.ended)
    }

    @Test
    fun `a steer during a turn is recorded and refused when canSteer is false`() = runTest {
        val (engine, _) = engine()
        engine.script("t", ScriptedRun.build { thinking(10_000); reply("Done") })
        val turn = engine.startTurn(engine.openSession(folder, "t", null, emptyList()), "go")
        advanceTimeBy(100)
        engine.steer("t", turn, "and also this")
        assertEquals(listOf("t" to "and also this"), engine.steers)

        engine.canSteer = false
        try {
            engine.steer("t", turn, "refused")
            fail("A steer must be refused when the engine cannot steer")
        } catch (_: UnsupportedOperationException) {
        }
        assertEquals(listOf("t" to "and also this"), engine.steers)
    }

    @Test
    fun `a steer with no running turn is refused`() = runTest {
        val (engine, _) = engine()
        val turn = engine.startTurn(engine.openSession(folder, "t", null, emptyList()), "short")
        advanceUntilIdle()
        try {
            engine.steer("t", turn, "late")
            fail("A steer into a finished turn must be refused")
        } catch (_: IllegalStateException) {
        }
        assertTrue(engine.steers.isEmpty())
    }

    @Test
    fun `signedIn false gives account() signedIn false and an AccountChanged`() = runTest {
        val (engine, events) = engine()
        assertTrue(engine.account().signedIn)
        engine.signedIn = false
        assertFalse(engine.account().signedIn)
        assertFalse(events.only<EngineEvent.AccountChanged>().single().status.signedIn)

        assertTrue(engine.login().signedIn)
        engine.logout()
        assertFalse(engine.account().signedIn)
        assertEquals(1, engine.logins)
        assertEquals(1, engine.logouts)
        assertEquals(listOf(false, true, false), events.only<EngineEvent.AccountChanged>().map { it.status.signedIn })
    }

    @Test
    fun `openSession returns the given thread id or a new one, and records the call`() = runTest {
        val (engine, _) = engine()
        val tool = ToolDefinition("ask_user", "Ask the user", buildJsonObject { })
        assertEquals("given", engine.openSession(folder, "given", "codex-large", listOf(tool)))
        val first = engine.openSession(folder, null, null, emptyList())
        val second = engine.openSession(folder, null, null, emptyList())
        assertTrue(first.isNotBlank())
        assertNotEquals(first, second)
        assertEquals(
            listOf(
                FakeAgentEngine.Opened(folder, "given", "codex-large", listOf("ask_user"), answered = "given"),
                FakeAgentEngine.Opened(folder, null, null, emptyList(), answered = first),
                FakeAgentEngine.Opened(folder, null, null, emptyList(), answered = second),
            ),
            engine.opened,
        )
    }

    @Test
    fun `openSession for a chat records the chat it was opened for, with its level`() = runTest {
        val (engine, _) = engine(EngineKind.CLAUDE)
        val full = ChatContext("chat-1", EngineKind.CLAUDE, fullAccess = true)
        val ask = ChatContext("chat-2", EngineKind.CLAUDE, fullAccess = false)
        val first = engine.openSession(full, folder, null, "claude-large", emptyList())
        engine.openSession(ask, folder, first, null, emptyList())
        assertEquals(
            listOf(
                FakeAgentEngine.Opened(folder, null, "claude-large", emptyList(), answered = first, chat = full),
                FakeAgentEngine.Opened(folder, first, null, emptyList(), answered = first, chat = ask),
            ),
            engine.opened,
        )
        assertEquals(listOf(true, false), engine.opened.map { it.chat!!.fullAccess })
    }

    @Test
    fun `a failing step sends a Failure and a limit step a TurnFinished with the reset in seconds`() = runTest {
        val (engine, events) = engine()
        engine.script("f", ScriptedRun.build { thinking(10); fail("The model crashed") })
        engine.script("l", ScriptedRun.build { limitReached(resetsAt = 7_200_000) })
        engine.startTurn(engine.openSession(folder, "f", null, emptyList()), "one")
        engine.startTurn(engine.openSession(folder, "l", null, emptyList()), "two")
        advanceUntilIdle()

        val failure = events.only<EngineEvent.Failure>().single()
        assertEquals("The model crashed", failure.message)
        assertFalse(failure.uncertain)
        assertTrue(events.none { it is EngineEvent.TurnFinished && it.threadId == "f" })
        val limited = events.only<EngineEvent.TurnFinished>().single()
        assertEquals("l", limited.threadId)
        assertEquals(7_200L, limited.limitReached!!.resetsAt)
        assertEquals(EngineKind.CODEX, limited.limitReached!!.engine)
    }

    @Test
    fun `plan mode, the skill and the effort of a turn are recorded`() = runTest {
        val (engine, _) = engine()
        val thread = engine.openSession(folder, null, "codex-small", emptyList())
        engine.startTurn(
            thread, "plan it", emptyList(), "low", null,
            DeviceCapabilities(), planModel = "codex-large",
        )
        advanceUntilIdle()
        val turn = engine.turns.single()
        assertTrue(turn.planMode)
        assertEquals("codex-large", turn.model)
        assertEquals("low", turn.effort)
        assertNull(turn.skill)
    }

    @Test
    fun `emit sends what a script cannot say`() = runTest {
        val (engine, events) = engine()
        engine.emit(EngineEvent.SkillsChanged)
        engine.emit(EngineEvent.UsageChanged(threadId = null, usage = null))
        assertEquals(listOf(EngineEvent.SkillsChanged, EngineEvent.UsageChanged(threadId = null)), events)
        assertTrue(engine.models.isNotEmpty())
        assertEquals(engine.models.map { it.id }, engine.models())
        assertTrue(engine.models.all { it.engine == EngineKind.CODEX })
    }
}
