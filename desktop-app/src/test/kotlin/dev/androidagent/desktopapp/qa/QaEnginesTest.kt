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

package dev.androidagent.desktopapp.qa

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolResult
import dev.androidagent.node.testkit.ScriptedChat
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QaEnginesTest {
    private val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")

    private class Rig(val engine: QaEngines, val events: MutableList<EngineEvent>, val thread: String)

    private suspend fun TestScope.rig(
        kind: EngineKind = EngineKind.CODEX,
        signedIn: Boolean = true,
        now: () -> Long = { 1_000_000L },
    ): Rig {
        val engine = QaEngines(kind, backgroundScope, signedIn, now)
        val events = CopyOnWriteArrayList<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { engine.events.collect { events += it } }
        val thread = engine.openSession(File("."), null, null, emptyList())
        return Rig(engine, events, thread)
    }

    private suspend fun TestScope.turn(rig: Rig, prompt: String): String {
        val id = rig.engine.startTurn(rig.thread, prompt)
        runCurrent()
        return id
    }

    private fun Rig.messages(): List<String> = events.filterIsInstance<EngineEvent.MessageCompleted>().map { it.text }

    private fun Rig.finished(): List<EngineEvent.TurnFinished> = events.filterIsInstance<EngineEvent.TurnFinished>()

    @Test
    fun `qa approval asks to run the git tag and replies approved when allowed`() = runTest {
        val rig = rig()
        turn(rig, "qa:approval please")
        val approval = rig.events.filterIsInstance<EngineEvent.Approval>().single()
        assertEquals("git tag -a v9.9.9 -m \"QA\"", approval.details["command"]!!.jsonPrimitive.content)
        assertEquals(emptyList<String>(), rig.messages())
        rig.engine.answerApproval(approval.requestId, true)
        runCurrent()
        assertEquals(listOf("approved"), rig.messages())
        assertEquals("completed", rig.finished().single().status)
    }

    @Test
    fun `the shared chat plays its steps and its reply`() = runTest {
        val rig = rig()
        turn(rig, "Fix the age field\nqa:steps")
        advanceTimeBy(60_000)
        val steps = rig.events.filterIsInstance<EngineEvent.ItemActivity>()
        assertEquals(
            ScriptedChat.steps.flatMap { listOf(listOf(it.title, it.detail, "streaming"), listOf(it.title, it.detail, if (it.failed) "failed" else "completed")) },
            steps.map { listOf(it.title, it.detail, it.state) },
        )
        assertEquals(listOf(ScriptedChat.reply), rig.messages())
        assertEquals("completed", rig.finished().single().status)
    }

    @Test
    fun `qa approval replies denied when denied`() = runTest {
        val rig = rig()
        turn(rig, "qa:approval")
        val approval = rig.events.filterIsInstance<EngineEvent.Approval>().single()
        rig.engine.answerApproval(approval.requestId, false)
        runCurrent()
        assertEquals(listOf("denied"), rig.messages())
        assertEquals("completed", rig.finished().single().status)
    }

    @Test
    fun `qa approval in the Claude form asks the same command`() = runTest {
        val rig = rig(EngineKind.CLAUDE)
        turn(rig, "qa:approval")
        val approval = rig.events.filterIsInstance<EngineEvent.Approval>().single()
        assertEquals("claude/can_use_tool", approval.method)
        assertEquals("git tag -a v9.9.9 -m \"QA\"", approval.details["command"]!!.jsonPrimitive.content)
    }

    @Test
    fun `qa question asks which module should own the cache with three options and replies with the answer`() = runTest {
        val rig = rig()
        turn(rig, "qa:question")
        val call = rig.events.filterIsInstance<EngineEvent.ToolCall>().single()
        assertEquals("ask_user", call.name)
        assertEquals("Which module should own the cache?", call.arguments["question"]!!.jsonPrimitive.content)
        assertEquals(3, (call.arguments["options"] as JsonArray).size)
        rig.engine.answerTool(call.requestId, ToolResult("the store"))
        runCurrent()
        assertEquals(listOf("the store"), rig.messages())
        assertEquals("completed", rig.finished().single().status)
    }

    @Test
    fun `qa slow plays ten activity steps over 20 seconds then replies`() = runTest {
        val rig = rig()
        turn(rig, "qa:slow")
        advanceTimeBy(19_999)
        runCurrent()
        val steps = { state: String -> rig.events.filterIsInstance<EngineEvent.ItemActivity>().filter { it.state == state }.map { it.itemId } }
        assertEquals("ten steps started", 10, steps("streaming").distinct().size)
        assertEquals("the last one still runs", steps("streaming").dropLast(1), steps("completed"))
        assertEquals(emptyList<String>(), rig.messages())
        advanceTimeBy(1)
        runCurrent()
        assertEquals("every step that started has ended", steps("streaming"), steps("completed"))
        assertEquals(1, rig.messages().size)
        assertEquals("completed", rig.finished().single().status)
    }

    @Test
    fun `qa fail fails with QA failure`() = runTest {
        val rig = rig()
        turn(rig, "qa:fail")
        assertEquals("QA failure", rig.events.filterIsInstance<EngineEvent.Failure>().single().message)
    }

    @Test
    fun `qa limit ends with a usage limit that resets in 2 minutes`() = runTest {
        val rig = rig(now = { 5_000_000L })
        turn(rig, "qa:limit")
        val done = rig.finished().single()
        assertEquals("failed", done.status)
        assertEquals((5_000_000L + 120_000L) / 1000, done.limitReached!!.resetsAt)
    }

    @Test
    fun `qa stuck runs until stopped and never confirms the stop`() = runTest {
        val rig = rig()
        val id = turn(rig, "qa:stuck")
        advanceTimeBy(3_600_000)
        runCurrent()
        assertEquals(emptyList<EngineEvent.TurnFinished>(), rig.finished())
        // The interrupt gets no answer: a call that returned would count as a confirmed stop.
        assertNull(withTimeoutOrNull(60_000) { rig.engine.interrupt(rig.thread, id) })
        assertEquals(emptyList<EngineEvent.TurnFinished>(), rig.finished())
        rig.engine.endProcess(rig.thread)
        runCurrent()
        assertTrue(rig.events.filterIsInstance<EngineEvent.Failure>().single().uncertain)
    }

    @Test
    fun `qa long replies with about 3000 words and the rich parts`() = runTest {
        val rig = rig()
        turn(rig, "qa:long")
        advanceUntilIdle()
        val text = rig.messages().single()
        val words = text.split(Regex("\\s+")).size
        assertTrue("words: $words", words in 2_700..3_600)
        assertTrue(text.lines().any { it.startsWith("## ") })
        assertTrue(text.lines().any { it.startsWith("|") })
        assertTrue(text.contains("```"))
        assertTrue(text.any { it in '\u05D0'..'\u05EA' })
        assertTrue(text.contains("C:\\"))
    }

    @Test
    fun `any other prompt replies ok and its first 40 characters`() = runTest {
        val rig = rig()
        val prompt = "Please summarise the whole repository for me, in detail"
        turn(rig, prompt)
        assertEquals(listOf("ok: " + prompt.take(40)), rig.messages())
    }

    @Test
    fun `connect starts one child and close ends it`() = runTest {
        assumeTrue(windows)
        val engine = QaEngines(EngineKind.CODEX, backgroundScope, true)
        engine.connect()
        engine.connect()
        val pids = QaProcesses.running().map { it.pid() }
        assertEquals(1, pids.size)
        engine.close()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (ProcessHandle.of(pids[0]).map { it.isAlive }.orElse(false) && System.nanoTime() < deadline) Thread.sleep(50)
        assertFalse(ProcessHandle.of(pids[0]).map { it.isAlive }.orElse(false))
        assertEquals(emptyList<Long>(), QaProcesses.running().map { it.pid() })
    }

    @Test
    fun `signed out, then signed in 5 s after StartSignIn`() = runTest {
        val rig = rig(signedIn = false)
        assertFalse(rig.engine.account().signedIn)
        val status = rig.engine.login()
        assertFalse(status.signedIn)
        assertEquals("https://example.invalid/qa-sign-in", status.loginUrl)
        assertEquals("QA12-3456", status.userCode)
        advanceTimeBy(4_999)
        runCurrent()
        assertFalse(rig.engine.account().signedIn)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(rig.engine.account().signedIn)
        assertNotNull(rig.events.filterIsInstance<EngineEvent.AccountChanged>().lastOrNull { it.status.signedIn })
    }

    @Test
    fun `Claude reads signed out until the account is refreshed after the terminal`() = runTest {
        val rig = rig(EngineKind.CLAUDE, signedIn = false)
        assertFalse(rig.engine.account().signedIn)
        rig.engine.terminalSignInDone()
        advanceUntilIdle()
        assertTrue(rig.engine.account().signedIn)
    }

}
