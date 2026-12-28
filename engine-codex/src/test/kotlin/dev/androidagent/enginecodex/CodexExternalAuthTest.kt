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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

/**
 * A Codex chat server that takes Mike's token from outside (`EngineProfile.externalAuthOnly`,
 * the desktop's chat engine): after every start of its app-server, no thread or turn request may
 * reach that process before it has been given the token. Without the switch the engine forgets
 * the token it gave when the app-server starts again, so the next `ensureExternalAuth` gives it
 * again.
 */
class CodexExternalAuthTest {
    private val work = File("שולחן העבודה/project")
    private val chat = ChatContext("a", EngineKind.CODEX, fullAccess = false)
    private val tokens = ExternalChatgptTokens("access-1", "account-1", "plus")

    @Test fun `after a restart the new app-server gets the token before any thread or turn request`() = withServers(
        EngineProfile("desktop rules", permissionPerChat = true, externalAuthOnly = true),
    ) { servers ->
        servers.engine.ensureExternalAuth(tokens) { tokens }

        // The app-server ends between the supply and the call: the call starts a new one.
        servers.endCurrent()
        val thread = servers.engine.openSession(chat, work, null, null, emptyList())
        servers.engine.startTurn(thread, "Hello", emptyList())

        assertEquals(2, servers.started)
        assertEquals(listOf("initialize", "account/login/start"), servers.methods(0))
        assertEquals(listOf("initialize", "account/login/start", "thread/start", "turn/start"), servers.methods(1))
        val login = servers.requests(1).first { it.first == "account/login/start" }.second
        assertEquals(JsonPrimitive("chatgptAuthTokens"), login["type"])
        assertEquals(JsonPrimitive("access-1"), login["accessToken"])
        assertEquals(JsonPrimitive("account-1"), login["chatgptAccountId"])
    }

    @Test fun `with the switch on a server that was never given a token takes no thread or turn request`() = withServers(
        EngineProfile("desktop rules", permissionPerChat = true, externalAuthOnly = true),
    ) { servers ->
        try {
            servers.engine.openSession(chat, work, null, null, emptyList())
            fail("A thread was opened on a chat server with no token")
        } catch (e: IllegalStateException) {
            assertEquals(CodexEngine.NO_EXTERNAL_TOKEN, e.message)
        }
        assertEquals(listOf("initialize"), servers.methods(0))
    }

    @Test fun `a restart forgets the token mark, so the next supply gives it again`() = withServers(EngineProfile("phone rules")) { servers ->
        servers.engine.ensureExternalAuth(tokens) { tokens }
        servers.engine.ensureExternalAuth(tokens) { tokens }
        assertEquals(listOf("initialize", "account/login/start"), servers.methods(0))

        servers.endCurrent()
        servers.engine.ensureExternalAuth(tokens) { tokens }
        assertEquals(listOf("initialize", "account/login/start"), servers.methods(1))
    }

    @Test fun `with the switch off a restart sends no token by itself`() = withServers(EngineProfile("phone rules")) { servers ->
        servers.engine.ensureExternalAuth(tokens) { tokens }
        servers.endCurrent()
        val thread = servers.engine.openSession(work, null, null, emptyList())
        servers.engine.startTurn(thread, "Hello", emptyList())
        assertEquals(listOf("initialize", "thread/start", "turn/start"), servers.methods(1))
    }

    // ---- servers ---------------------------------------------------------------------

    private fun withServers(profile: EngineProfile, test: suspend (Servers) -> Unit) = runBlocking {
        val servers = Servers(profile)
        try { withTimeout(30_000) { test(servers) } } finally { servers.close() }
    }

    /** App-servers on pipes, a new one at each start, each recording the requests it received. */
    private class Servers(profile: EngineProfile) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val servers = CopyOnWriteArrayList<Server>()
        val started get() = servers.size

        private val host = object : RuntimeHost {
            override val status = MutableStateFlow(RuntimeStatus())
            override val homeDirectory = File("home")
            override suspend fun prepare() = Unit
            override suspend fun startAppServer(): Process = Server().also { servers += it; it.serve() }.process
            override suspend fun stop() { servers.lastOrNull()?.process?.destroy() }
        }
        val engine = CodexEngine(host, profile, diagnosticSink = {})

        fun requests(index: Int): List<Pair<String, JsonObject>> = servers[index].requests.toList()
        fun methods(index: Int): List<String> = requests(index).map { it.first }

        /** The current app-server ends by itself; the engine sees its output close. */
        suspend fun endCurrent() {
            val server = servers.last()
            server.process.destroy()
            // The engine's reader notices the closed output and drops the connection.
            withTimeout(10_000) { while (server.connected(engine)) delay(10) }
        }

        suspend fun close() {
            engine.close()
            scope.cancel()
            servers.forEach { it.closeAll() }
        }

        inner class Server {
            private val serverIn = PipedInputStream()
            private val clientOut = PipedOutputStream(serverIn)
            private val clientIn = PipedInputStream()
            private val serverOut = PipedOutputStream(clientIn)
            private val writer = serverOut.bufferedWriter()
            val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
            private var turns = 0

            val process = object : Process() {
                @Volatile private var alive = true
                override fun isAlive() = alive
                override fun getOutputStream() = clientOut
                override fun getInputStream() = clientIn
                override fun getErrorStream() = ByteArray(0).inputStream()
                override fun waitFor() = 0
                override fun exitValue() = 0
                override fun destroy() { alive = false; runCatching { serverOut.close() } }
            }

            /** Whether [engine] still talks to this server: it is alive and the engine has not started another. */
            fun connected(engine: CodexEngine): Boolean = engine.isConnectedTo(process)

            fun serve() {
                scope.launch {
                    val reader = serverIn.bufferedReader()
                    while (isActive) {
                        val line = runCatching { reader.readLine() }.getOrNull() ?: break
                        val request = Json.parseToJsonElement(line).jsonObject
                        val id = request["id"] ?: continue
                        val method = request["method"]?.jsonPrimitive?.content.orEmpty()
                        requests += method to (request["params"] as? JsonObject ?: JsonObject(emptyMap()))
                        val response = when (method) {
                            "thread/start" -> """{"id":$id,"result":{"thread":{"id":"new-thread"}}}"""
                            "turn/start" -> """{"id":$id,"result":{"turn":{"id":"turn-${++turns}"}}}"""
                            else -> """{"id":$id,"result":{}}"""
                        }
                        runCatching { synchronized(writer) { writer.write(response); writer.newLine(); writer.flush() } }
                    }
                }
            }

            fun closeAll() = listOf(serverIn, clientIn, serverOut, clientOut).forEach { runCatching { it.close() } }
        }
    }
}
