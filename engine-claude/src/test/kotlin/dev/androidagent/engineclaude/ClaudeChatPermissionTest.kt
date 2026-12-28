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

    @Test fun `an idle process of another level ends at once when the level changes`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.assertFull()
        first.finishTurn(id, 1)

        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        // Ended before any turn: nothing is left running with FULL.
        assertFalse(first.isAlive)
        assertEquals(1, computer.started.size)
    }

    @Test fun `a level change kills an idle process that ignores a closed stdin at once, and holds up no other chat`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.assertFull()
        // A CLI that does not exit when its stdin closes: only a kill ends it.
        first.ignoreClosedStdin = true
        first.finishTurn(id, 1)

        var aliveWhenOpened = true
        val change = async(Dispatchers.Default) {
            timed {
                engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
                aliveWhenOpened = first.isAlive
            }
        }
        // Another chat opens while the level changes; it must not wait for the old process.
        Thread.sleep(50)
        val other = async(Dispatchers.Default) { timed { engine.openSession(chat(fullAccess = true, id = "b"), workspace, null, "opus", emptyList()) } }
        val changeMs = change.await()
        val otherMs = other.await()

        assertFalse("the process of the old level is dead when openSession returns", aliveWhenOpened)
        assertTrue("it was killed, not asked to exit", first.forced)
        assertTrue("the level change took $changeMs ms", changeMs < 1_000)
        assertTrue("the other chat waited $otherMs ms", otherMs < 1_000)
        // No cycle of the old level can start: the CLI's own wake-up finds no process.
        runCatching {
            first.send("""{"type":"system","subtype":"task_notification","task_id":"b1","status":"completed","summary":"done"}""")
            first.send("""{"type":"system","subtype":"init"}""")
        }
        Thread.sleep(200)
        assertTrue(events.filterIsInstance<EngineEvent.TurnStarted>().none { it.wake != null })
        assertEquals(1, computer.started.size)

        // The next turn starts claude again with the chat's level.
        engine.startTurn(id, "next", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.last().assertAsk()
    }

    private inline fun timed(block: () -> Unit): Long {
        val start = System.nanoTime()
        block()
        return (System.nanoTime() - start) / 1_000_000
    }

    @Test fun `a background task that finishes after the change reaches no FULL process`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.assertFull()
        first.finishTurn(id, 1)

        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        // The CLI would now start a cycle of its own; the FULL process is gone, so none starts.
        runCatching {
            first.send("""{"type":"system","subtype":"task_notification","task_id":"b1","status":"completed","summary":"done"}""")
            first.send("""{"type":"system","subtype":"init"}""")
        }
        Thread.sleep(200)
        assertFalse(first.isAlive)
        assertTrue(events.filterIsInstance<EngineEvent.TurnStarted>().none { it.wake != null })
        assertEquals(1, computer.started.size)

        // The next turn starts claude again, with the chat's level.
        engine.startTurn(id, "next", emptyList())
        assertEquals(2, computer.started.size)
        assertEquals(id, computer.started.last().after("--resume"))
        computer.started.last().assertAsk()
    }

    @Test fun `a turn that ends after a level change ends its process before any next turn`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.assertFull()

        // Changed during the turn: the turn goes on with FULL...
        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        assertTrue(first.isAlive)
        // ...and its end ends the process, with no startTurn.
        first.finishTurn(id, 1)
        awaitDead(first)
        assertEquals(1, computer.started.size)

        engine.startTurn(id, "next", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.last().assertAsk()
    }

    @Test fun `a cycle the CLI starts by itself and that ends with a stale level leaves no process`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val id = engine.openSession(chat(fullAccess = true), workspace, null, "opus", emptyList())
        engine.startTurn(id, "hello", emptyList())
        val first = computer.started.single()
        first.assertFull()
        first.finishTurn(id, 1)

        // A background task finishes while the chat is still FULL: the CLI starts a cycle by itself.
        first.send("""{"type":"system","subtype":"task_notification","task_id":"b1","status":"completed","summary":"done"}""")
        first.send("""{"type":"system","subtype":"init"}""")
        first.send("""{"type":"system","subtype":"status","status":"requesting"}""")
        val woken = awaitEvent<EngineEvent.TurnStarted>(count = 2)
        assertEquals("done", woken.wake)

        // Changed during that cycle: it finishes as it is, then its process ends.
        engine.openSession(chat(fullAccess = false), workspace, id, "opus", emptyList())
        assertTrue(first.isAlive)
        first.finishTurn(id, 2)
        awaitDead(first)
        assertEquals(1, computer.started.size)
    }

    private fun awaitDead(process: FakeClaude) {
        val deadline = System.currentTimeMillis() + 5_000
        while (process.isAlive && System.currentTimeMillis() < deadline) Thread.sleep(10)
        assertFalse("the process of the old level is still alive", process.isAlive)
    }

    @Test fun `two chats at different levels each run with their own`() = runBlocking {
        val computer = LevelComputer()
        val engine = engine(computer)
        val asked = engine.openSession(chat(fullAccess = false, id = "a"), workspace, null, "opus", emptyList())
        val freed = engine.openSession(chat(fullAccess = true, id = "b"), workspace, null, "opus", emptyList())
        engine.startTurn(asked, "hello", emptyList())
        engine.startTurn(freed, "hello", emptyList())
        assertEquals(2, computer.started.size)
        computer.started.single { it.after("--session-id") == asked }.assertAsk()
        computer.started.single { it.after("--session-id") == freed }.assertFull()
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
