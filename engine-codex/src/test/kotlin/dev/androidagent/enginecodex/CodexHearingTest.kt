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

import dev.androidagent.core.AgentSkill
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RecordingShape
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.VoiceNotes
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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Which model listens is what the server's own model list says, so a new one that does needs no new Mike. */
class CodexHearingTest {
    @get:Rule val folder = TemporaryFolder()
    private val recording by lazy { VoiceNotes.file(folder.root, "0f8fad5b-d9cb-469f-a165-70867728950e").apply { writeBytes(byteArrayOf(1, 2, 3)) } }

    @Test fun theListSaysWhichModelHearsAlsoOneMikeNeverSaw() = withServer { server ->
        assertEquals(mapOf("new-with-ears" to true, "plain" to false, "old" to false), server.engine.modelCatalog().associate { it.id to it.hears })
        assertTrue(server.hears(null, "new-with-ears"))
        assertFalse(server.hears(null, "plain"))
        assertFalse(server.hears(null, "not-listed"))
        assertFalse(server.engine.hears(EngineKind.CLAUDE, folder.root, null, "new-with-ears", recording))
    }

    @Test fun withoutAChoiceItIsTheThreadsModelAndThenTheDefault() = withServer { server ->
        assertFalse("the default", server.hears(null, null))
        server.opens = "new-with-ears"
        val thread = server.engine.openSession(folder.root, null, null, emptyList())
        assertTrue("what the server opened it with", server.hears(thread, null))
        assertFalse("what is asked for now", server.hears(thread, "plain"))
        server.engine.openSession(folder.root, thread, "plain", emptyList())
        assertFalse("what the user chose", server.hears(thread, null))
    }

    @Test fun aRecordingTooLongOrGoneIsNotForTheModel() = withServer { server ->
        assertFalse(server.engine.hears(EngineKind.CODEX, folder.root, null, "new-with-ears", File(folder.root, "gone.m4a")))
        VoiceNotes.saveShape(recording, RecordingShape(VoiceNotes.MAX_MILLIS + 1, listOf(1)))
        assertFalse(server.hears(null, "new-with-ears"))
    }

    @Test fun theTurnCarriesTheRecordingAndADeafModelIsNeverSentOne() = withServer { server ->
        val thread = server.engine.openSession(folder.root, null, "new-with-ears", emptyList())
        server.start(thread)
        val input = server.last("turn/start")["input"]!!.jsonArray.map { it.jsonObject }
        assertEquals("localAudio", input.last()["type"]!!.jsonPrimitive.content)
        assertEquals(recording.absolutePath, input.last()["path"]!!.jsonPrimitive.content)
        server.engine.openSession(folder.root, thread, "plain", emptyList())
        val turns = server.requests.count { it.first == "turn/start" }
        assertThrows(IllegalStateException::class.java) { runBlocking { server.start(thread) } }
        assertEquals(turns, server.requests.count { it.first == "turn/start" })
    }

    @Test fun aRecordingForAnotherMachineTravelsInsideTheRequest() {
        val item = CodexEngine.turnStartParams("t", "note", emptyList(), null, inlineImages = true, recording = recording)["input"]!!.jsonArray.last().jsonObject
        assertEquals("audio", item["type"]!!.jsonPrimitive.content)
        assertEquals("data:audio/mp4;base64,AQID", item["url"]!!.jsonPrimitive.content)
    }

    private fun withServer(test: suspend (Server) -> Unit) = runBlocking {
        val server = Server()
        try { test(server) } finally { server.close() }
    }

    private suspend fun Server.hears(thread: String?, model: String?) = engine.hears(EngineKind.CODEX, folder.root, thread, model, recording)
    private suspend fun Server.start(thread: String) =
        engine.startTurn(thread, VoiceNotes.NOTE, emptyList(), null, null as AgentSkill?, DeviceCapabilities(), null, recording)

    private class Server {
        private val serverIn = PipedInputStream()
        private val clientOut = PipedOutputStream(serverIn)
        private val clientIn = PipedInputStream()
        private val serverOut = PipedOutputStream(clientIn)
        private val writer = serverOut.bufferedWriter()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val requests = CopyOnWriteArrayList<Pair<String, JsonObject>>()
        /** The model the server names when it opens a thread. */
        @Volatile var opens = "plain"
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
        val engine = CodexEngine(object : RuntimeHost {
            override val status = MutableStateFlow(RuntimeStatus())
            override val homeDirectory = File("home")
            override suspend fun prepare() = Unit
            override suspend fun startAppServer() = process
            override suspend fun stop() { process.destroy() }
        }, EngineProfile("rules"), diagnosticSink = {})

        init {
            scope.launch {
                val reader = serverIn.bufferedReader()
                while (isActive) {
                    val request = Json.parseToJsonElement(reader.readLine() ?: break).jsonObject
                    val id = request["id"] ?: continue
                    val method = request["method"]?.jsonPrimitive?.content.orEmpty()
                    val params = request["params"] as? JsonObject ?: JsonObject(emptyMap())
                    requests += method to params
                    val model = params["model"]?.jsonPrimitive?.content ?: opens
                    val result = when (method) {
                        "initialize" -> """{"userAgent":"codex/0.177.3 (test)"}"""
                        "model/list" -> MODELS
                        "thread/start", "thread/resume" -> """{"thread":{"id":"t1"},"model":"$model"}"""
                        "turn/start" -> """{"turn":{"id":"u1"}}"""
                        else -> "{}"
                    }
                    synchronized(writer) { writer.write("""{"id":$id,"result":$result}"""); writer.newLine(); writer.flush() }
                }
            }
        }

        fun last(method: String): JsonObject = requests.last { it.first == method }.second

        suspend fun close() {
            engine.close()
            scope.cancel()
            listOf(serverIn, clientIn, serverOut, clientOut).forEach { runCatching { it.close() } }
        }
    }

    private companion object {
        const val MODELS = """{"data":[{"model":"plain","isDefault":true,"inputModalities":["text","image"]},""" +
            """{"model":"new-with-ears","inputModalities":["text","image","audio"]},{"model":"old"}]}"""
    }
}
