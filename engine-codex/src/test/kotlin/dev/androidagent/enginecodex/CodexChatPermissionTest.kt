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

package dev.androidagent.enginecodex

import dev.androidagent.core.ChatContext
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimeStatus
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * With `EngineProfile.permissionPerChat`, a chat's level (ASK or FULL) is the
 * sandbox and approval policy Codex gets at thread start, resume and every
 * turn start. Values and field names as the pinned app-server 0.153.4 takes
 * them: `sandbox` (SandboxMode) on a thread, `sandboxPolicy` (SandboxPolicy) on a turn.
 */
class CodexChatPermissionTest {
    // A path with a space and Hebrew letters, as this user's folders have.
    private val work = File("שולחן העבודה/project")
    private val desktop = EngineProfile("desktop rules", permissionPerChat = true)

    private fun ask(chat: String = "a") = ChatContext(chat, EngineKind.CODEX, fullAccess = false)
    private fun full(chat: String = "a") = ChatContext(chat, EngineKind.CODEX, fullAccess = true)

    @Test fun `ASK opens with workspace-write and on-request`() = withWire(desktop) { wire ->
        val opened = wire.engine.openSession(ask(), work, null, null, emptyList())
        wire.assertThread("thread/start", "workspace-write", "on-request")
        assertEquals(opened, wire.engine.openSession(ask(), work, opened, null, emptyList()))
        wire.assertThread("thread/resume", "workspace-write", "on-request")
    }

    @Test fun `FULL opens with danger-full-access and on-request`() = withWire(desktop) { wire ->
        val opened = wire.engine.openSession(full(), work, null, null, emptyList())
        wire.assertThread("thread/start", "danger-full-access", "on-request")
        wire.engine.openSession(full(), work, opened, null, emptyList())
        wire.assertThread("thread/resume", "danger-full-access", "on-request")
    }

    @Test fun `the turn start carries the same values`() = withWire(desktop) { wire ->
        val asked = wire.engine.openSession(ask("a"), work, null, null, emptyList())
        wire.engine.startTurn(asked, "Hello", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")

        val freed = wire.engine.openSession(full("b"), work, "thread-b", null, emptyList())
        wire.engine.startTurn(freed, "Hello", emptyList())
        wire.assertTurn(dangerFullAccess, "on-request")
    }

    @Test fun `a level change applies to the next turn of the same thread`() = withWire(desktop) { wire ->
        val thread = wire.engine.openSession(ask(), work, null, null, emptyList())
        wire.engine.startTurn(thread, "First", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")

        assertEquals(thread, wire.engine.openSession(full(), work, thread, null, emptyList()))
        wire.assertThread("thread/resume", "danger-full-access", "on-request")
        wire.engine.startTurn(thread, "Second", emptyList())
        wire.assertTurn(dangerFullAccess, "on-request")

        // And back: ASK again is ASK again, never FULL left over.
        wire.engine.openSession(ask(), work, thread, null, emptyList())
        wire.assertThread("thread/resume", "workspace-write", "on-request")
        wire.engine.startTurn(thread, "Third", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")
    }

    @Test fun `with the switch off the profile's values are sent`() = withWire(EngineProfile("phone rules")) { wire ->
        for (chat in listOf(ask(), full())) {
            val thread = wire.engine.openSession(chat, work, null, null, emptyList())
            wire.assertThread("thread/start", "danger-full-access", "never")
            wire.engine.openSession(chat, work, thread, null, emptyList())
            wire.assertThread("thread/resume", "danger-full-access", "never")
            wire.engine.startTurn(thread, "Hello", emptyList())
            val turn = wire.last("turn/start")
            assertFalse(turn.containsKey("approvalPolicy"))
            assertFalse(turn.containsKey("sandboxPolicy"))
        }
    }

    @Test fun `a thread never opened for a chat gets the profile's values`() = withWire(desktop) { wire ->
        val thread = wire.engine.openSession(work, null, null, emptyList())
        wire.assertThread("thread/start", "danger-full-access", "never")
        wire.engine.startTurn(thread, "Hello", emptyList())
        // Nothing overridden: the turn keeps what the thread was opened with.
        val turn = wire.last("turn/start")
        assertFalse(turn.containsKey("approvalPolicy"))
        assertFalse(turn.containsKey("sandboxPolicy"))
    }

    @Test fun `a reopen without a chat keeps the thread's level`() = withWire(desktop) { wire ->
        val thread = wire.engine.openSession(ask(), work, null, null, emptyList())
        wire.engine.openSession(work, thread, null, emptyList())
        wire.assertThread("thread/resume", "workspace-write", "on-request")
        wire.engine.startTurn(thread, "Hello", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")
    }

    @Test fun `a thread that cannot resume and starts fresh keeps the chat's level`() = withWire(desktop, resumes = false) { wire ->
        val failed = quietStderr {
            val thread = wire.engine.openSession(ask(), work, "lost-thread", null, emptyList())
            assertEquals("new-thread", thread)
            wire.assertThread("thread/start", "workspace-write", "on-request")
            wire.engine.startTurn(thread, "Hello", emptyList())
            wire.assertTurn(workspaceWrite, "on-request")
        }
        // The engine says why it started fresh; kept out of the test's output.
        assertTrue(failed.contains("Failed to resume thread"))
    }

    @Test fun `the second resume attempt carries the level too`() = withWire(desktop, toolsRejected = true) { wire ->
        quietStderr {
            val thread = wire.engine.openSession(ask(), work, "saved", null, emptyList())
            assertEquals("saved", thread)
        }
        val resumes = wire.requests.filter { it.first == "thread/resume" }.map { it.second }
        assertEquals(2, resumes.size)
        assertTrue(resumes[0].containsKey("dynamicTools"))
        assertFalse(resumes[1].containsKey("dynamicTools"))
        for (params in resumes) {
            assertEquals(JsonPrimitive("workspace-write"), params["sandbox"])
            assertEquals(JsonPrimitive("on-request"), params["approvalPolicy"])
        }
        assertTrue(wire.requests.none { it.first == "thread/start" })
    }

    @Test fun `a copy of a chat's thread gets the chat's level`() = withWire(desktop) { wire ->
        val thread = wire.engine.openSession(ask(), work, null, null, emptyList())
        val copy = wire.engine.forkThreadAt("D:\\work", thread)
        assertEquals("fork-1", copy)
        wire.assertThread("thread/fork", "workspace-write", "on-request")
        wire.engine.startTurn(copy, "Hello", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")

        // A thread no chat opened is copied with the profile's values.
        wire.engine.forkThreadAt("D:\\work", "unknown")
        wire.assertThread("thread/fork", "danger-full-access", "never")
    }

    // ---- a chat that goes on from an earlier turn ----

    private val asked = "asked-turn"

    @Test fun `a fork holds the thread up to the turn and gets the chat's level and model`() = withWire(desktop) { wire ->
        val fork = wire.engine.forkSession(ask(), work, "old", asked, "gpt-5.6", emptyList())
        assertEquals("fork-1", fork)
        val params = wire.last("thread/fork")
        assertEquals(JsonPrimitive("old"), params["threadId"])
        assertEquals(JsonPrimitive(asked), params["lastTurnId"])
        assertEquals(JsonPrimitive(true), params["excludeTurns"])
        assertEquals(JsonPrimitive("gpt-5.6"), params["model"])
        wire.assertThread("thread/fork", "workspace-write", "on-request")
        assertTrue("a server known to do it is not checked", wire.requests.none { it.first == "thread/read" })
        wire.engine.startTurn(fork!!, "Hello", emptyList())
        wire.assertTurn(workspaceWrite, "on-request")
        assertEquals("the turn is the point", "turn-1", wire.engine.turnPoint(fork, "turn-1"))
    }

    @Test fun `a thread or turn Codex does not have is no fork, any other failure is told`() = withWire(desktop) { wire ->
        for (words in listOf("turn not found: x", "no rollout found for thread id x", "session x is archived. Run codex unarchive x", "lastTurnId 'x' identifies an in-progress turn")) {
            wire.forkError = words
            assertEquals(words, null, wire.engine.forkSession(ask(), work, "old", asked, null, emptyList()))
        }
        wire.forkError = "disk is full"
        val failure = runCatching { wire.engine.forkSession(ask(), work, "old", asked, null, emptyList()) }.exceptionOrNull()
        assertTrue("$failure", failure!!.message!!.contains("disk is full"))
    }

    @Test fun `an older server that copied the whole thread is not trusted`() = withWire(desktop) { wire ->
        wire.userAgent = "codex/0.153.4 (Windows)"
        wire.copiedTurn = "a-later-turn"
        assertEquals(null, wire.engine.forkSession(ask(), work, "old", asked, null, emptyList()))
        wire.copiedTurn = asked
        assertEquals("fork-1", wire.engine.forkSession(ask(), work, "old", asked, null, emptyList()))
    }

    @Test fun `only versions known to copy up to a turn are trusted`() {
        assertTrue(CodexEngine.forksAtTurn("hey_mike/0.177.3 (Android 16; aarch64)"))
        assertTrue(CodexEngine.forksAtTurn("codex/1.0.0"))
        assertFalse(CodexEngine.forksAtTurn("codex/0.176.9"))
        assertFalse(CodexEngine.forksAtTurn(""))
    }

    // ---- askReadOnly: the desktop's switch; off by default, so the phone and :remote send what they sent ----

    private val readOnlyAsk = EngineProfile("desktop rules", permissionPerChat = true, askReadOnly = true)

    @Test fun `the read-only switch is off by default`() {
        assertFalse(EngineProfile("phone rules").askReadOnly)
        assertFalse(desktop.askReadOnly)
    }

    @Test fun `with the read-only switch ASK opens read-only and on-request`() = withWire(readOnlyAsk) { wire ->
        val opened = wire.engine.openSession(ask(), work, null, null, emptyList())
        wire.assertThread("thread/start", "read-only", "on-request")
        wire.engine.openSession(ask(), work, opened, null, emptyList())
        wire.assertThread("thread/resume", "read-only", "on-request")
        wire.engine.startTurn(opened, "Hello", emptyList())
        wire.assertTurn(readOnly, "on-request")
        wire.engine.forkThreadAt("D:\\work", opened)
        wire.assertThread("thread/fork", "read-only", "on-request")
    }

    @Test fun `with the read-only switch FULL is unchanged, and a level change goes both ways`() = withWire(readOnlyAsk) { wire ->
        val thread = wire.engine.openSession(full(), work, null, null, emptyList())
        wire.assertThread("thread/start", "danger-full-access", "on-request")
        wire.engine.startTurn(thread, "First", emptyList())
        wire.assertTurn(dangerFullAccess, "on-request")

        wire.engine.openSession(ask(), work, thread, null, emptyList())
        wire.assertThread("thread/resume", "read-only", "on-request")
        wire.engine.startTurn(thread, "Second", emptyList())
        wire.assertTurn(readOnly, "on-request")
    }

    @Test fun `the turn's read-only policy has the app-server's shape`() {
        assertEquals(readOnly, ChatAccess.sandboxPolicy(fullAccess = false, askReadOnly = true))
        assertEquals(workspaceWrite, ChatAccess.sandboxPolicy(fullAccess = false))
        assertEquals(dangerFullAccess, ChatAccess.sandboxPolicy(fullAccess = true, askReadOnly = true))
        assertEquals("read-only", ChatAccess.sandboxMode(fullAccess = false, askReadOnly = true))
        assertEquals("danger-full-access", ChatAccess.sandboxMode(fullAccess = true, askReadOnly = true))
    }

    private val readOnly = Json.parseToJsonElement("""{"type":"readOnly","networkAccess":false}""")

    /** Runs [block] with stderr captured, and returns what was written there. */
    private suspend fun quietStderr(block: suspend () -> Unit): String {
        val captured = java.io.ByteArrayOutputStream()
        val before = System.err
        System.setErr(java.io.PrintStream(captured, true, "UTF-8"))
        try { block() } finally { System.setErr(before) }
        return captured.toString("UTF-8")
    }

    // ---- wire ----------------------------------------------------------------------

    private val workspaceWrite = Json.parseToJsonElement(
        """{"type":"workspaceWrite","writableRoots":[],"networkAccess":false,"excludeTmpdirEnvVar":false,"excludeSlashTmp":false}""",
    )
    private val dangerFullAccess = Json.parseToJsonElement("""{"type":"dangerFullAccess"}""")

    private fun withWire(
        profile: EngineProfile,
        resumes: Boolean = true,
        toolsRejected: Boolean = false,
        test: suspend (Wire) -> Unit,
    ) = runBlocking {
        val wire = Wire(profile, resumes, toolsRejected)
        try { test(wire) } finally { wire.close() }
    }

    /** An app-server on pipes that records every request and answers the few this test needs. */
    private class Wire(profile: EngineProfile, resumes: Boolean, toolsRejected: Boolean) {
        private val serverIn = PipedInputStream()
        private val clientOut = PipedOutputStream(serverIn)
        private val clientIn = PipedInputStream()
        private val serverOut = PipedOutputStream(clientIn)
        private val writer = serverOut.bufferedWriter()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        private var turns = 0
        @Volatile var userAgent = "codex/0.177.3 (test)"
        @Volatile var forkError: String? = null
        /** The last turn of the copy, as `thread/read` tells it. */
        @Volatile var copiedTurn = ""
        private val process = object : Process() {
            @Volatile private var alive = true
            override fun isAlive() = alive
            override fun getOutputStream() = clientOut
            override fun getInputStream() = clientIn
            override fun getErrorStream() = ByteArray(0).inputStream()
            override fun waitFor() = 0
            override fun exitValue() = 0
            override fun destroy() { alive = false; runCatching { serverOut.close() } }
        }
        private val host = object : RuntimeHost {
            override val status = MutableStateFlow(RuntimeStatus())
            override val homeDirectory = File("home")
            override suspend fun prepare() = Unit
            override suspend fun startAppServer() = process
            override suspend fun stop() { process.destroy() }
        }
        val engine = CodexEngine(host, profile, diagnosticSink = {})
        init {
            scope.launch {
                val reader = serverIn.bufferedReader()
                while (isActive) {
                    val line = reader.readLine() ?: break
                    val request = Json.parseToJsonElement(line).jsonObject
                    val id = request["id"] ?: continue
                    val method = request["method"]?.jsonPrimitive?.content.orEmpty()
                    val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())
                    requests += method to params
                    val response = when (method) {
                        "thread/start" -> """{"id":$id,"result":{"thread":{"id":"new-thread"}}}"""
                        "thread/resume" -> if (resumes && !(toolsRejected && params.containsKey("dynamicTools"))) {
                            """{"id":$id,"result":{"thread":{"id":${params["threadId"]}}}}"""
                        } else {
                            """{"id":$id,"error":{"code":-32600,"message":"no rollout found"}}"""
                        }
                        "initialize" -> """{"id":$id,"result":{"userAgent":"$userAgent"}}"""
                        "thread/fork" -> forkError?.let { """{"id":$id,"error":{"code":-32600,"message":"$it"}}""" }
                            ?: """{"id":$id,"result":{"thread":{"id":"fork-1"}}}"""
                        "thread/read" -> """{"id":$id,"result":{"thread":{"id":"fork-1","turns":[{"id":"first"},{"id":"$copiedTurn"}]}}}"""
                        "turn/start" -> """{"id":$id,"result":{"turn":{"id":"turn-${++turns}"}}}"""
                        "model/list" -> """{"id":$id,"result":{"data":[]}}"""
                        else -> """{"id":$id,"result":{}}"""
                    }
                    synchronized(writer) { writer.write(response); writer.newLine(); writer.flush() }
                }
            }
        }

        fun last(method: String): JsonObject = requests.last { it.first == method }.second

        fun assertThread(method: String, sandbox: String, approval: String) {
            val params = last(method)
            assertEquals(JsonPrimitive(sandbox), params["sandbox"])
            assertEquals(JsonPrimitive(approval), params["approvalPolicy"])
        }

        fun assertTurn(sandboxPolicy: kotlinx.serialization.json.JsonElement, approval: String) {
            val params = last("turn/start")
            assertEquals(sandboxPolicy, params["sandboxPolicy"])
            assertEquals(JsonPrimitive(approval), params["approvalPolicy"])
            // The level never replaces the thread's own name for it.
            assertFalse(params.containsKey("sandbox"))
        }

        suspend fun close() {
            engine.close()
            scope.cancel()
            listOf(serverIn, clientIn, serverOut, clientOut).forEach { runCatching { it.close() } }
        }
    }
}
