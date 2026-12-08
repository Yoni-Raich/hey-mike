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

package dev.androidagent.engineclaude

import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A Claude chat on a computer starts `claude` with the chat's own level:
 * ASK is `--permission-mode acceptEdits` and the ask tool, FULL is
 * `bypassPermissions` and no ask. A level change reaches an idle process
 * by starting it again with `--resume`; a running turn keeps its level.
 */
class ClaudeChatPermissionTest {
    private val home = Files.createTempDirectory("claude-permission").toFile()
    // A path with a space and Hebrew letters, as this user's folders have.
    private val workspace = File(Files.createTempDirectory("claude-ws").toFile(), "שולחן העבודה").apply { mkdirs() }
    private val host = FakeHost(home)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events = CopyOnWriteArrayList<EngineEvent>()
    private val engines = mutableListOf<ClaudeCodeEngine>()

    /** A computer that starts `claude` from the arguments it is given, as the real ones do. */
    private open inner class PlainComputer : ClaudeComputer {
        override val instructions = "You are Mike."
        override val permissionMode = "acceptEdits"
        override val askUser = true
        override val notReady = "Claude Code is not here."
        val started = CopyOnWriteArrayList<FakeClaude>()

        override suspend fun startChat(
            chatId: String,
            cwd: String,
            files: Map<String, String>,
            env: Map<String, String>,
            args: (paths: Map<String, String>) -> List<String>,
        ): Process {
            val process = FakeClaude(args(files.keys.associateWith { "C:\\Users\\me\\.hey-mike\\claude\\$it" }), File("."), env)
            host.script(process)
            started += process
            return process
        }
    }

    /** A computer that gives each chat its own level; its own defaults are neither level's. */
    private inner class LevelComputer : PlainComputer() {
        override val permissionMode = "default"
        override val askUser = false
        override fun permissionMode(fullAccess: Boolean) = if (fullAccess) "bypassPermissions" else "acceptEdits"
        override fun askUser(fullAccess: Boolean) = !fullAccess
    }

    private fun engine(computer: ClaudeComputer) =
        ClaudeCodeEngine(host, FakeToolServers(), interruptGraceMs = 3_000, computer = computer).also { engine ->
            engines += engine
            scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { events += it } }
        }

    @After fun tearDown() {
        runBlocking { engines.forEach { runCatching { withTimeout(10_000) { it.close() } } } }
        scope.cancel()
        home.deleteRecursively()
        workspace.parentFile.deleteRecursively()
    }

    private fun chat(fullAccess: Boolean, id: String = "a") = ChatContext(id, EngineKind.CLAUDE, fullAccess)

    private inline fun <reified T : EngineEvent> awaitEvent(count: Int = 1, timeoutMs: Long = 5_000): T {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            events.filterIsInstance<T>().drop(count - 1).firstOrNull()?.let { return it }
            Thread.sleep(10)
        }
        throw AssertionError("No ${T::class.simpleName} number $count in $events")
    }

    private fun FakeClaude.finishTurn(sessionId: String, count: Int) {
        send("""{"type":"result","subtype":"success","is_error":false,"result":"done","session_id":"$sessionId"}""")
        awaitEvent<EngineEvent.TurnFinished>(count)
    }

    private fun FakeClaude.asksForATool(requestId: String) =
        send("""{"type":"control_request","request_id":"$requestId","request":$CAN_USE_TOOL}""")

    private fun FakeClaude.assertAsk() {
        assertEquals("acceptEdits", after("--permission-mode"))
        assertEquals("stdio", after("--permission-prompt-tool"))
    }

    private fun FakeClaude.assertFull() {
        assertEquals("bypassPermissions", after("--permission-mode"))
        assertFalse("--permission-prompt-tool" in args)
    }

    @Test fun `ASK starts claude with acceptEdits and the ask tool`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = false), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val process = computer.started.single()
        process.assertAsk()
        // A tool that needs permission is asked of the user.
        process.asksForATool("perm-1")
        assertEquals(id, awaitEvent<EngineEvent.Approval>().threadId)
    }

    @Test fun `FULL starts it with bypassPermissions and no ask tool`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val process = computer.started.single()
        process.assertFull()
        // No card: the request is answered at once.
        process.asksForATool("perm-1")
        process.nextFrame { it.type() == "control_response" && it["response"]!!.jsonObject["request_id"]!!.jsonPrimitive.content == "perm-1" }
        assertTrue(events.none { it is EngineEvent.Approval })
    }

    @Test fun `an idle process is started again when the level changed`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = false), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.finishTurn(id, 1)

        assertEquals(id, engine.openSession(chat(fullAccess = true), workspace, id, "opus", emptyList()))
        engine.startTurn(id, "again", emptyList())
        assertFalse(first.isAlive)
        val second = computer.started.last()
        assertEquals(2, computer.started.size)
        assertEquals(id, second.after("--resume"))
        second.assertFull()

        // And back to ASK the same way.
        second.finishTurn(id, 2)
        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        engine.startTurn(id, "third", emptyList())
        val third = computer.started.last()
        assertEquals(3, computer.started.size)
        assertEquals(id, third.after("--resume"))
        third.assertAsk()
    }

    @Test fun `a level change during a turn applies to the next turn`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = false), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()

        engine.openSession(chat(fullAccess = true), workspace, id, "opus", emptyList())
        // The running turn keeps ASK: its process goes on, and still asks.
        assertTrue(first.isAlive)
        first.asksForATool("perm-1")
        assertEquals(id, awaitEvent<EngineEvent.Approval>().threadId)
        engine.answerApproval(awaitEvent<EngineEvent.Approval>().requestId, false)
        first.finishTurn(id, 1)

        engine.startTurn(id, "next", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.last().assertFull()
    }

    @Test fun `a process started again for another reason keeps the chat's level`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = false), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        computer.started.single().finishTurn(id, 1)

        // Another model restarts the process; the level stays ASK.
        engine.openSession(chat(fullAccess = false), workspace, id, "sonnet", emptyList())
        engine.startTurn(id, "again", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.last().assertAsk()
        computer.started.last().finishTurn(id, 2)

        // A reopen that does not name a chat keeps the level it had.
        engine.openSessionAt(workspace.absolutePath, id, "opus", emptyList())
        engine.startTurn(id, "third", emptyList())
        assertEquals(3, computer.started.size)
        computer.started.last().assertAsk()
        computer.started.last().finishTurn(id, 3)

        // A process that died is started again with the level too.
        computer.started.last().finish(1)
        engine.startTurn(id, "fourth", emptyList())
        assertEquals(4, computer.started.size)
        computer.started.last().assertAsk()
    }

    @Test fun `a compact that starts the process again uses the chat's level`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        computer.started.single().finishTurn(id, 1)

        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        val compact = async(Dispatchers.Default) { engine.compact(id) }
        val deadline = System.currentTimeMillis() + 5_000
        while (computer.started.size < 2 && System.currentTimeMillis() < deadline) Thread.sleep(10)
        val second = computer.started.last()
        assertEquals(2, computer.started.size)
        assertEquals(id, second.after("--resume"))
        second.assertAsk()
        second.nextFrame { it.type() == "user" }
        second.send("""{"type":"result","subtype":"success","is_error":false,"result":"","session_id":"$id"}""")
        withTimeout(5_000) { compact.await() }
        Unit
    }

    @Test fun `a chat reopened in another folder keeps its level`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = false), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        computer.started.single().finishTurn(id, 1)

        val moved = File(workspace.parentFile, "פרויקט אחר").apply { mkdirs() }
        engine.openSessionAt(moved.absolutePath, id, "opus", emptyList())
        engine.startTurn(id, "again", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.last().assertAsk()
    }

    @Test fun `a computer that overrides nothing behaves as before`() = runBlocking {
        val computer = PlainComputer()
        val engine = engine(computer)
        // Even a FULL chat gets the computer's own values.
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val process = computer.started.single()
        process.assertAsk()
        process.finishTurn(id, 1)
        // A level change starts nothing again.
        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        engine.startTurn(id, "again", emptyList())
        assertEquals(1, computer.started.size)
        assertTrue(process.isAlive)
    }

    private companion object {
        /** Recorded from Claude Code 2.1.286 with `--permission-prompt-tool stdio`. */
        const val CAN_USE_TOOL = """{"subtype":"can_use_tool","tool_name":"Bash","display_name":"Bash","input":{"command":"ls","description":"List files"},"description":"List files","decision_reason":"This command requires approval","tool_use_id":"toolu_01K58zCxeJWTfsuP6auAoYrQ"}"""
    }
}
