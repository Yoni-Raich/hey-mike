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


package dev.androidagent.node.local

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ToolDefinition
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.workScope
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class NodeEngineRouterTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var codex: FakeAgentEngine
    private lateinit var claude: FakeAgentEngine

    private fun TestScope.router(sessions: List<ChatSession> = emptyList(), kinds: Set<EngineKind> = setOf(EngineKind.CODEX, EngineKind.CLAUDE)): NodeEngineRouter {
        val work = workScope()
        codex = FakeAgentEngine(EngineKind.CODEX, work)
        claude = FakeAgentEngine(EngineKind.CLAUDE, work)
        val engines = mapOf(EngineKind.CODEX to codex, EngineKind.CLAUDE to claude).filterKeys { it in kinds }
        return NodeEngineRouter(engines) { sessions }
    }

    /** A chat's folder as the desktop store makes it: `<root>/chats/<id>/workspace`, or a project folder. */
    private fun folder(vararg names: String): File = names.fold(temp.root) { dir, name -> File(dir, name) }.apply { mkdirs() }

    private fun long() = ScriptedRun.build { thinking(60_000); reply("done") }

    @Test
    fun `a recording goes to the engine of the chat and only one that says it hears`() = runTest {
        val work = workScope()
        class Ears(kind: EngineKind, inner: FakeAgentEngine = FakeAgentEngine(kind, work)) : AgentEngine by inner {
            val heard = mutableListOf<File?>()
            override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?) = model == "ears"
            override suspend fun startTurn(
                threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: dev.androidagent.core.AgentSkill?,
                capabilities: dev.androidagent.core.DeviceCapabilities, planModel: String?, recording: File?,
            ): String { heard += recording; return "turn" }
        }
        val codex = Ears(EngineKind.CODEX)
        val claude = FakeAgentEngine(EngineKind.CLAUDE, work)
        val router = NodeEngineRouter(mapOf(EngineKind.CODEX to codex, EngineKind.CLAUDE to claude)) { emptyList() }
        val note = File(folder("c1"), "note.m4a")
        assertTrue(router.hears(EngineKind.CODEX, folder("c1"), null, "ears", note))
        assertTrue(!router.hears(EngineKind.CODEX, folder("c1"), null, "plain", note))
        assertTrue(!router.hears(EngineKind.CLAUDE, folder("c1"), null, "ears", note))
        val thread = router.openSession(ChatContext("c1", EngineKind.CODEX, fullAccess = false), folder("c1"), null, "ears", emptyList())
        router.startTurn(thread, "note", emptyList(), null, null, dev.androidagent.core.DeviceCapabilities(), null, note)
        assertEquals(listOf<File?>(note), codex.heard)
    }

    @Test
    fun `a fork, its points and its end go to the engine of the chat`() = runTest {
        val work = workScope()
        class Forks(val name: String, private val inner: FakeAgentEngine) : AgentEngine by inner {
            val calls = mutableListOf<String>()
            override suspend fun forkSession(chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>): String {
                calls += "fork $sourceThreadId at $point"
                return "$name-fork"
            }
            override suspend fun turnPoint(threadId: String, turnId: String) = "$name-point"
            override suspend fun retireThread(threadId: String) { calls += "retire $threadId" }
        }
        val codex = Forks("codex", FakeAgentEngine(EngineKind.CODEX, work))
        val claude = Forks("claude", FakeAgentEngine(EngineKind.CLAUDE, work))
        val checked = mutableListOf<String>()
        val router = NodeEngineRouter(mapOf(EngineKind.CODEX to codex, EngineKind.CLAUDE to claude), beforeOpen = { checked += it }) { emptyList() }
        val fork = router.forkSession(ChatContext("c1", EngineKind.CLAUDE, fullAccess = false), folder("c1"), "old", "p", null, emptyList())!!
        assertEquals("claude-fork", fork)
        assertEquals("claude-point", router.turnPoint(fork, "turn"))
        router.retireThread(fork)
        assertEquals(listOf("fork old at p", "retire claude-fork"), claude.calls)
        assertEquals(listOf("c1"), checked)
        assertTrue(codex.calls.isEmpty())
    }

    @Test
    fun `a thread opened for a Claude chat is started, steered, interrupted and ended on Claude only`() = runTest {
        val router = router()
        claude.script(null, long())
        val thread = router.openSession(ChatContext("c1", EngineKind.CLAUDE, fullAccess = false), folder("chats", "c1", "workspace"), null, null, emptyList())
        val turn = router.startTurn(thread, "Hello", emptyList(), null, null)
        testScheduler.runCurrent()
        router.steer(thread, turn, "And this")
        router.interrupt(thread, turn)
        router.endProcess(thread)
        assertEquals(listOf(thread), claude.opened.map { it.answered })
        assertEquals(listOf("Hello"), claude.turns.map { it.prompt })
        assertEquals(listOf(thread to "And this"), claude.steers)
        assertEquals(listOf(thread), claude.interrupts)
        assertEquals(listOf(thread), claude.ended)
        assertTrue(codex.opened.isEmpty() && codex.turns.isEmpty() && codex.steers.isEmpty() && codex.interrupts.isEmpty() && codex.ended.isEmpty())
    }

    @Test
    fun `a Codex chat in a folder named like any other still goes to Codex`() = runTest {
        val router = router()
        // A project folder, named like a Claude chat's own folder: the router never reads the name.
        val project = folder("chats", "claude-chat", "workspace")
        val thread = router.openSession(ChatContext("c2", EngineKind.CODEX, fullAccess = true), project, null, "codex-large", emptyList())
        router.startTurn(thread, "Build it", emptyList())
        assertEquals(listOf(ChatContext("c2", EngineKind.CODEX, true)), codex.opened.map { it.chat })
        assertEquals(listOf("Build it"), codex.turns.map { it.prompt })
        assertTrue(claude.opened.isEmpty() && claude.turns.isEmpty())
    }

    @Test
    fun `two chats in one folder on two engines each reach their own`() = runTest {
        val router = router()
        val project = folder("פרויקט משותף")
        val onCodex = router.openSession(ChatContext("a", EngineKind.CODEX, false), project, null, null, emptyList())
        val onClaude = router.openSession(ChatContext("b", EngineKind.CLAUDE, true), project, null, null, emptyList())
        router.startTurn(onCodex, "For Codex", emptyList())
        router.startTurn(onClaude, "For Claude", emptyList())
        assertEquals(listOf("For Codex"), codex.turns.map { it.prompt })
        assertEquals(listOf("For Claude"), claude.turns.map { it.prompt })
        assertEquals(listOf(ChatContext("a", EngineKind.CODEX, false)), codex.opened.map { it.chat })
        assertEquals(listOf(ChatContext("b", EngineKind.CLAUDE, true)), claude.opened.map { it.chat })
    }

    @Test
    fun `a thread not opened since start-up is found through the chat that holds it, parked or not`() = runTest {
        val sessions = listOf(
            ChatSession("a", "A", 1, 1, engineThreadId = "thread-of-claude", engine = EngineKind.CLAUDE),
            ChatSession(
                "b", "B", 1, 1, engineThreadId = "thread-of-codex", engine = EngineKind.CODEX,
                parked = mapOf(EngineKind.CLAUDE to dev.androidagent.core.ParkedThread("parked-claude", 1)),
            ),
        )
        val router = router(sessions)
        router.startTurn("thread-of-claude", "one", emptyList())
        router.startTurn("thread-of-codex", "two", emptyList())
        router.startTurn("parked-claude", "three", emptyList())
        assertEquals(listOf("one", "three"), claude.turns.map { it.prompt })
        assertEquals(listOf("two"), codex.turns.map { it.prompt })
        try {
            router.startTurn("nobody's", "four", emptyList())
            fail("A thread no chat holds has no engine")
        } catch (e: IllegalStateException) {
            assertEquals("Mike does not know which engine runs this chat.", e.message)
        }
    }

    @Test
    fun `an approval of each engine with the same raw request id is answered on the engine that asked`() = runTest {
        val router = router()
        val seen = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { router.events.collect { seen += it } }
        codex.emit(EngineEvent.Approval("r1", "item/commandExecution/requestApproval", JsonObject(emptyMap()), "codex-thread", "t1"))
        claude.emit(EngineEvent.Approval("r1", "claude/can_use_tool", JsonObject(emptyMap()), "claude-thread", "t2"))
        assertEquals(setOf("codex|r1", "claude|r1"), seen.filterIsInstance<EngineEvent.Approval>().map { it.requestId }.toSet())

        router.answerApproval("codex|r1", true)
        router.answerApproval("claude|r1", false)
        assertEquals(listOf("r1" to true), codex.approvalAnswers)
        assertEquals(listOf("r1" to false), claude.approvalAnswers)

        // A tool call is tagged and answered the same way.
        claude.emit(EngineEvent.ToolCall("r1", "ask_user", JsonObject(emptyMap()), "claude-thread", "t2"))
        assertEquals("claude|r1", seen.filterIsInstance<EngineEvent.ToolCall>().single().requestId)
        router.answerTool("claude|r1", dev.androidagent.core.ToolResult("yes"))
        assertEquals(listOf("r1"), claude.toolAnswers.map { it.first })
        assertTrue(codex.toolAnswers.isEmpty())
    }

    @Test
    fun `events of both arrive`() = runTest {
        val router = router()
        val seen = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { router.events.collect { seen += it } }
        codex.emit(EngineEvent.Activity("Codex works", "x", "1"))
        claude.emit(EngineEvent.Activity("Claude works", "y", "2"))
        assertEquals(setOf("Codex works", "Claude works"), seen.filterIsInstance<EngineEvent.Activity>().map { it.text }.toSet())
    }

    @Test
    fun `every engine's steps are marked to be kept in the chat`() = runTest {
        val router = router()
        val seen = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { router.events.collect { seen += it } }
        codex.emit(EngineEvent.ItemActivity("i1", "Command execution", "npm test", "streaming", "x", "1"))
        claude.emit(EngineEvent.ItemActivity("i2", "Read file", "a.txt", "complete", "y", "2"))
        val steps = seen.filterIsInstance<EngineEvent.ItemActivity>()
        assertEquals(setOf("i1", "i2"), steps.map { it.itemId }.toSet())
        assertTrue(steps.all { it.remote })
    }

    @Test
    fun `a failure with no thread reaches only the threads of its own engine`() = runTest {
        val router = router()
        val seen = mutableListOf<EngineEvent>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { router.events.collect { seen += it } }
        val onCodex = router.openSession(ChatContext("a", EngineKind.CODEX, false), folder("a"), null, null, emptyList())
        router.openSession(ChatContext("b", EngineKind.CLAUDE, false), folder("b"), null, null, emptyList())
        codex.emit(EngineEvent.Failure("The app-server stopped."))
        val failures = seen.filterIsInstance<EngineEvent.Failure>()
        assertEquals(listOf(onCodex), failures.map { it.threadId })
        assertTrue(failures.single().uncertain)
    }

    @Test
    fun `a kind with no engine fails with its sentence`() = runTest {
        val router = router(kinds = setOf(EngineKind.CODEX))
        for (call in listOf<suspend () -> Unit>(
            { router.openSession(ChatContext("c", EngineKind.CLAUDE, false), folder("c"), null, null, emptyList()) },
            { router.connect(EngineKind.CLAUDE) },
            { router.account(EngineKind.CLAUDE, folder("c")) },
        )) {
            try {
                call()
                fail("Claude has no engine here")
            } catch (e: IllegalStateException) {
                assertEquals("Claude is not available on this computer.", e.message)
            }
        }
        assertEquals(null, router.engineOf(EngineKind.CLAUDE))
        assertEquals(codex, router.engineOf(EngineKind.CODEX))
    }

    @Test
    fun `close closes both`() = runTest {
        val router = router()
        codex.script(null, long())
        claude.script(null, long())
        val a = router.openSession(ChatContext("a", EngineKind.CODEX, false), folder("a"), null, null, emptyList())
        val b = router.openSession(ChatContext("b", EngineKind.CLAUDE, false), folder("b"), null, null, emptyList())
        router.startTurn(a, "one", emptyList())
        router.startTurn(b, "two", emptyList())
        assertEquals(1, codex.openTurns.size)
        assertEquals(1, claude.openTurns.size)
        router.close()
        assertTrue(codex.openTurns.isEmpty())
        assertTrue(claude.openTurns.isEmpty())
    }
}
