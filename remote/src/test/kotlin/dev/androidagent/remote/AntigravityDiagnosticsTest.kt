package dev.androidagent.remote

import dev.androidagent.core.*
import dev.androidagent.enginecodex.CodexEngine
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*

class AntigravityDiagnosticsTest {
    @get:Rule val tmp = TemporaryFolder()

    private class PipeHost(stderr: String = "") : Process() {
        private val clientIn = PipedInputStream()
        private val serverOut = PipedOutputStream(clientIn)
        private val serverIn = PipedInputStream()
        private val clientOut = PipedOutputStream(serverIn)
        private val lines = serverIn.bufferedReader()
        private val err = ByteArrayInputStream(stderr.toByteArray(Charsets.UTF_8))
        @Volatile private var alive = true
        override fun getOutputStream() = clientOut
        override fun getInputStream() = clientIn
        override fun getErrorStream() = err
        override fun isAlive() = alive
        override fun waitFor() = 0
        override fun exitValue() = if (alive) throw IllegalThreadStateException("Still running") else 0
        override fun destroy() { alive = false; runCatching { clientOut.close() }; runCatching { serverOut.close() } }
        fun receive() = Json.parseToJsonElement(lines.readLine()).jsonObject
        fun send(line: String) { serverOut.write((line + "\n").toByteArray()); serverOut.flush() }
        fun reply(call: JsonObject, result: String) = send("""{"jsonrpc":"2.0","id":${call["id"]},"result":$result}""")
        fun replyError(call: JsonObject, code: Int, message: String, data: String? = null) {
            val extra = data?.let { ""","data":$it""" } ?: ""
            send("""{"jsonrpc":"2.0","id":${call["id"]},"error":{"code":$code,"message":"$message"$extra}}""")
        }
    }

    private fun testStore(): RemoteStore {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        return RemoteStore(File(tmp.newFolder(), "computers.bin"), box)
    }

    @Test fun separatesTimeoutSignOutIdleExitUsageLimitMissingCliAndVersionMismatch() = runBlocking {
        // 1. Timeout during session/new -> TIMEOUT, never login advice.
        val silentHost = PipeHost()
        val timeoutLog = EngineTraceLog()
        val timeoutEngine = AntigravityEngine(
            openTimeoutMs = 120L,
            traceLog = timeoutLog,
            hostLabel = "Pc",
        ) { silentHost }
        try {
            val err = assertThrows(EngineErrorException::class.java) {
                runBlocking { timeoutEngine.openAt("/project", null) }
            }
            assertEquals(EngineFailureKind.TIMEOUT, err.category)
            assertFalse(err.message!!.contains("agy acp --login"))
            assertEquals(EngineFailureKind.TIMEOUT, timeoutLog.snapshot().last().category)
            assertEquals(EngineTracePhase.SESSION_OPEN, timeoutLog.snapshot().last().phase)
        } finally {
            timeoutEngine.close()
        }

        // 2. Explicit ACP auth rejection -> SIGN_IN_REQUIRED with host login hint.
        val authHost = PipeHost()
        val authLog = EngineTraceLog()
        val authEngine = AntigravityEngine(traceLog = authLog, hostLabel = "Pc") { authHost }
        try {
            val responder = launch(Dispatchers.IO) {
                authHost.reply(authHost.receive(), """{"protocolVersion":1}""")
                val req = authHost.receive()
                authHost.replyError(req, -32001, "Not authenticated. Run agy acp --login.", """{"reason":"UNAUTHENTICATED"}""")
            }
            val err = runCatching { authEngine.openAt("/project", null) }.exceptionOrNull() as EngineErrorException
            responder.join()
            assertEquals(EngineFailureKind.SIGN_IN_REQUIRED, err.category)
            assertTrue(err.message!!.contains("agy acp --login"))
            assertEquals(EngineFailureKind.SIGN_IN_REQUIRED, authLog.snapshot().last().category)
        } finally {
            authEngine.close()
        }

        // 3. Broad substring false positives must NOT trigger SIGN_IN_REQUIRED or agy acp --login.
        val sshAuthTimeout = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 1, stdout = "", stderr = "SSH authentication timed out while connecting to proxy"),
            hostLabel = "Pc",
            fallback = "Could not list Antigravity models",
        )
        assertEquals(EngineFailureKind.TIMEOUT, sshAuthTimeout.category)
        assertFalse(sshAuthTimeout.message!!.contains("agy acp --login"))

        val proxyAuthReset = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 1, stdout = "", stderr = "Proxy authentication error: connection reset by peer"),
            hostLabel = "Pc",
            fallback = "Could not list Antigravity models",
        )
        assertEquals(EngineFailureKind.TRANSPORT_LOST, proxyAuthReset.category)
        assertFalse(proxyAuthReset.message!!.contains("agy acp --login"))

        val usageLimit = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 1, stdout = "", stderr = "429 RESOURCE_EXHAUSTED: quota exceeded"),
            hostLabel = "Pc",
            fallback = "Could not list Antigravity models",
        )
        assertEquals(EngineFailureKind.USAGE_LIMIT, usageLimit.category)
        assertFalse(usageLimit.message!!.contains("agy acp --login"))

        val missing = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 127, stdout = "", stderr = "agy: command not found"),
            hostLabel = "Pc",
            fallback = "Could not list Antigravity models",
        )
        assertTrue(missing is AntigravityNotInstalledException)
        assertEquals(EngineFailureKind.MISSING_CLI, missing.category)

        val badVersion = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 2, stdout = "", stderr = "unknown flag: --print-timeout"),
            hostLabel = "Pc",
            fallback = "Could not read Antigravity usage",
        )
        assertEquals(EngineFailureKind.INCOMPATIBLE_VERSION, badVersion.category)

        val genuineCliSignOut = AntigravityErrors.classifyCliResult(
            ExecResult(exitCode = 1, stdout = "", stderr = "Error: Not authenticated. Please run agy acp --login."),
            hostLabel = "Pc",
            fallback = "Could not list Antigravity models",
        )
        assertEquals(EngineFailureKind.SIGN_IN_REQUIRED, genuineCliSignOut.category)
        assertTrue(genuineCliSignOut.message!!.contains("agy acp --login"))
    }

    @Test fun sessionNewThenIdleExitThenSessionLoadResumesCleanlyWithoutFalseSignOut() = runBlocking {
        withTimeout(10_000) {
            val hosts = mutableListOf<PipeHost>()
            val trace = EngineTraceLog()
            val engine = AntigravityEngine(
                idleTimeoutMs = 120L,
                traceLog = trace,
                hostLabel = "Pc",
            ) { PipeHost().also { hosts += it } }
            try {
                // First session/new.
                val open1 = async(Dispatchers.IO) { engine.openAt("/secret/private/repo", null) }
                withTimeout(3_000) { while (hosts.isEmpty()) delay(5) }
                val h1 = hosts[0]
                h1.reply(h1.receive(), """{"protocolVersion":1}""")
                val newReq = h1.receive()
                assertEquals("session/new", newReq["method"]?.jsonPrimitive?.content)
                h1.reply(newReq, """{"sessionId":"resume-42"}""")
                val thread = open1.await()
                assertEquals("agy:resume-42", thread)

                // Wait for idle worker cleanup -> recorded as IDLE_EXIT, never SIGN_IN_REQUIRED.
                withTimeout(3_000) {
                    while (trace.snapshot().none { it.phase == EngineTracePhase.IDLE_CLEANUP }) delay(10)
                }
                assertFalse(h1.isAlive)
                val idleEvent = trace.snapshot().first { it.phase == EngineTracePhase.IDLE_CLEANUP }
                assertEquals(EngineFailureKind.IDLE_EXIT, idleEvent.category)

                // Next openAt reopens via session/load with stored ID.
                val open2 = async(Dispatchers.IO) { engine.openAt("/secret/private/repo", thread) }
                withTimeout(3_000) { while (hosts.size < 2) delay(5) }
                val h2 = hosts[1]
                h2.reply(h2.receive(), """{"protocolVersion":1}""")
                val loadReq = h2.receive()
                assertEquals("session/load", loadReq["method"]?.jsonPrimitive?.content)
                assertEquals("resume-42", loadReq["params"]!!.jsonObject["sessionId"]!!.jsonPrimitive.content)
                h2.reply(loadReq, "{}")
                assertEquals(thread, open2.await())

                // Trace excludes private paths, chat text, raw stderr, keys, and account identifiers.
                val serialized = Json.encodeToString(trace.snapshot())
                assertFalse(serialized.contains("/secret/private/repo"))
                assertFalse(serialized.contains("resume-42"))
            } finally {
                engine.close()
            }
        }
    }

    @Test fun failedCatalogReadDuringHealthyTurnDoesNotBreakTurnOrSuggestLogin() = runBlocking {
        withTimeout(10_000) {
            val store = testStore()
            val pc = store.save(RemoteComputer("pc-1", "Pc", "10.0.0.2", 22, "user"), "pw")
            val hub = RemoteHub(store)
            val host = PipeHost()
            hub.createAntigravity = {
                AntigravityEngine(traceLog = hub.engineTrace, hostLabel = pc.label) { host }
            }
            hub.antigravityCliOverride = { _, _, _ ->
                ExecResult(exitCode = 124, stdout = "", stderr = "Command timed out after 20s")
            }
            try {
                val engine = hub.antigravity(pc.id)
                val opening = async(Dispatchers.IO) { engine.openAt("/project", null) }
                host.reply(host.receive(), """{"protocolVersion":1}""")
                host.reply(host.receive(), """{"sessionId":"healthy-1"}""")
                val thread = opening.await()

                val finished = async(start = CoroutineStart.UNDISPATCHED) {
                    engine.events.first { it is EngineEvent.TurnFinished } as EngineEvent.TurnFinished
                }
                engine.startTurn(thread, "Private secret user prompt text", emptyList())
                val prompt = host.receive()

                // Catalog read times out while the turn is actively running.
                val catalogFailure = runCatching { hub.antigravityModels(pc.id) }.exceptionOrNull() as EngineErrorException
                assertEquals(EngineFailureKind.TIMEOUT, catalogFailure.category)
                assertFalse(catalogFailure.message!!.contains("agy acp --login"))

                // Healthy turn still finishes normally.
                host.send("""{"method":"session/update","params":{"sessionId":"healthy-1","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"All good"}}}}""")
                host.reply(prompt, """{"stopReason":"end_turn"}""")
                assertEquals("completed", finished.await().status)

                val traceJson = Json.encodeToString(hub.engineTrace.snapshot())
                assertFalse(traceJson.contains("Private secret user prompt text"))
                assertTrue(hub.engineTrace.snapshot().any { it.phase == EngineTracePhase.MODELS && it.category == EngineFailureKind.TIMEOUT })
                assertTrue(hub.engineTrace.snapshot().any { it.phase == EngineTracePhase.TURN && it.category == EngineFailureKind.NONE })
            } finally {
                hub.closeAll()
            }
        }
    }

    @Test fun standalonePhoneLocalSendPathNeverTouchesRemoteHubOrPeer() = runBlocking {
        withTimeout(10_000) {
            val store = testStore() // Zero computers configured.
            var remoteAuthCalls = 0
            val hub = RemoteHub(store, authTokens = { _, _ ->
                remoteAuthCalls++
                error("Standalone phone must not contact any PC")
            })
            val phoneHost = PipeHost()
            val runtime = object : RuntimeHost {
                override val status = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready"))
                override val homeDirectory = tmp.newFolder()
                override suspend fun prepare() {}
                override suspend fun startAppServer(): Process = phoneHost
                override suspend fun stop() { phoneHost.destroy() }
            }
            val localCodex = CodexEngine(runtime)
            val router = RoutingAgentEngine(localCodex, hub)
            val workspace = File(tmp.newFolder(), "sessions/local-chat-1/workspace").apply { mkdirs() }
            try {
                val responder = launch(Dispatchers.IO) {
                    val init = phoneHost.receive()
                    phoneHost.reply(init, """{"userAgent":"test"}""")
                    while (isActive) {
                        val req = runCatching { phoneHost.receive() }.getOrNull() ?: break
                        when (req["method"]?.jsonPrimitive?.content) {
                            "initialized" -> Unit
                            "thread/start" -> phoneHost.reply(req, """{"thread":{"id":"phone-thread-1"}}""")
                            "turn/start" -> phoneHost.reply(req, """{"turn":{"id":"phone-turn-1"}}""")
                        }
                    }
                }
                val thread = router.openSession(workspace, null, null, emptyList())
                assertEquals("phone-thread-1", thread)
                val turn = router.startTurn(thread, "Hello locally on phone", emptyList())
                assertEquals("phone-turn-1", turn)
                assertEquals(0, remoteAuthCalls)
                assertTrue(store.state.value.computers.isEmpty())
                responder.cancel()
            } finally {
                router.close()
                hub.closeAll()
            }
        }
    }
}
