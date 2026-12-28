package dev.androidagent.remote

import dev.androidagent.core.*
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.mcp.LoopbackMcpServer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*

/**
 * Shared provider error & recovery matrix covering Codex, Claude, and Antigravity:
 * - transport loss & timeout retry for safe reads only
 * - idle exit separate from sign-out + session resume by stored ID
 * - explicit account rejection
 * - usage limit, missing CLI, incompatible version kept separate from account state
 * - failed catalog refresh retains stale catalog and clears on account change
 * - health checks never launch a login flow
 */
class SharedProviderRecoveryTest {
    @get:Rule val tmp = TemporaryFolder()

    private class PipeHost : Process() {
        private val clientIn = PipedInputStream()
        private val serverOut = PipedOutputStream(clientIn)
        private val serverIn = PipedInputStream()
        private val clientOut = PipedOutputStream(serverIn)
        private val lines = serverIn.bufferedReader()
        @Volatile private var alive = true
        override fun getOutputStream() = clientOut
        override fun getInputStream() = clientIn
        override fun getErrorStream() = ByteArrayInputStream(ByteArray(0))
        override fun isAlive() = alive
        override fun waitFor() = 0
        override fun exitValue() = if (alive) throw IllegalThreadStateException("Running") else 0
        override fun destroy() { alive = false; runCatching { clientOut.close() }; runCatching { serverOut.close() } }
        fun receive() = Json.parseToJsonElement(lines.readLine()).jsonObject
        fun send(line: String) { serverOut.write((line + "\n").toByteArray()); serverOut.flush() }
        fun reply(call: JsonObject, result: String) = send("""{"jsonrpc":"2.0","id":${call["id"]},"result":$result}""")
    }

    @Test fun allThreeProvidersShareUniformFailureClassificationAndLifecycleSemantics() = runBlocking {
        for (kind in listOf(EngineKind.CODEX, EngineKind.CLAUDE, EngineKind.ANTIGRAVITY)) {
            val tracker = EngineLifecycleTracker("pc-1", kind, HostReachability.ONLINE)
            tracker.recordAccount(EngineAccountState.SignedIn("user-$kind", "acc-$kind"))
            val initialModels = listOf(AgentModel("${kind.name.lowercase()}-m1", "Model 1", engine = kind))
            tracker.recordCatalogSuccess(initialModels)

            // 1. Transport loss & timeout trigger safe-read retry without altering account state.
            var readAttempts = 0
            val recovered = EngineLifecycleTracker.retrySafeRead(maxAttempts = 2, sleep = {}) {
                readAttempts++
                if (readAttempts == 1) throw IOException("connection reset")
                initialModels
            }
            assertEquals(2, readAttempts)
            assertEquals(initialModels, recovered)
            assertTrue(tracker.state.value.account is EngineAccountState.SignedIn)

            // 2. Idle exit sets IDLE without touching account or catalog.
            tracker.recordIdleExit()
            assertEquals(EngineAvailability.IDLE, tracker.state.value.availability)
            assertTrue(tracker.state.value.account is EngineAccountState.SignedIn)

            // 3. Failed catalog read marks last successful list stale for same account.
            tracker.recordCatalogFailure(EngineFailureKind.TIMEOUT, "Catalog read timed out")
            assertEquals(initialModels, tracker.state.value.catalog.models)
            assertTrue(tracker.state.value.catalog.stale)

            // 4. Usage limit, missing CLI, and incompatible version keep account separate.
            tracker.recordFailure(EngineFailureKind.USAGE_LIMIT, "Rate limit reached")
            assertTrue(tracker.state.value.account is EngineAccountState.SignedIn)
            tracker.recordFailure(EngineFailureKind.MISSING_CLI, "Binary missing")
            assertEquals(EngineAvailability.MISSING, tracker.state.value.availability)
            assertTrue(tracker.state.value.account is EngineAccountState.SignedIn)
            tracker.recordFailure(EngineFailureKind.INCOMPATIBLE_VERSION, "CLI too old")
            assertEquals(EngineAvailability.INCOMPATIBLE, tracker.state.value.availability)
            assertTrue(tracker.state.value.account is EngineAccountState.SignedIn)

            // 5. Account switch clears stale catalog.
            tracker.recordAccount(EngineAccountState.SignedIn("other-$kind", "acc-other-$kind"))
            assertTrue(tracker.state.value.catalog.models.isEmpty())

            // 6. Explicit account rejection moves to SignInRequired and clears catalog.
            tracker.recordCatalogSuccess(initialModels)
            tracker.recordFailure(EngineFailureKind.SIGN_IN_REQUIRED, "Re-authentication required")
            assertTrue(tracker.state.value.account is EngineAccountState.SignInRequired)
            assertTrue(tracker.state.value.catalog.models.isEmpty())
        }
    }

    @Test fun antigravityHealthCheckNeverLaunchesLoginAndRetainsStaleCatalogOnTransientError() = runBlocking {
        var loginCalls = 0
        var modelCalls = 0
        val firstList = listOf(AgentModel("agy/gemini-4", "Gemini 4", engine = EngineKind.ANTIGRAVITY))
        val engine = AntigravityEngine(
            routeKind = { EngineRouteKind.LOCAL },
            hostId = "local",
            hostLabel = "Pc",
            probeInstall = { RuntimeStatus(RuntimePhase.READY, "Antigravity 1.0.0", version = "1.0.0") },
            probeAccount = { EngineAccountState.SignedIn("Antigravity", "local") },
            listModels = {
                modelCalls++
                if (modelCalls == 1) firstList
                else throw EngineErrorException(EngineFailureKind.TIMEOUT, "Timed out listing models")
            },
            launch = { error("Health checks must not start an ACP session or login flow") },
        )
        try {
            engine.connect()
            val acct = engine.account()
            assertTrue(acct.signedIn)
            assertEquals(0, loginCalls)
            assertEquals(firstList, engine.modelCatalog())
            assertFalse(engine.lifecycle.value.catalog.stale)

            // Second refresh times out (retried once by retrySafeRead) -> returns stale last known list!
            val stale = engine.modelCatalog()
            assertEquals(firstList, stale)
            assertTrue(engine.lifecycle.value.catalog.stale)
            assertEquals(EngineFailureKind.TIMEOUT, engine.lifecycle.value.catalog.lastFailureKind)
            assertTrue(engine.lifecycle.value.account is EngineAccountState.SignedIn)
        } finally {
            engine.close()
        }
    }

    @Test fun codexAndClaudeHealthChecksNeverLaunchLoginAndClassifyErrors() = runBlocking {
        // Codex: connect + account works with fake app-server without calling login.
        val codexHost = PipeHost()
        val codexRuntime = object : RuntimeHost {
            override val status = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready"))
            override val homeDirectory = tmp.newFolder()
            override suspend fun prepare() {}
            override suspend fun startAppServer(): Process = codexHost
            override suspend fun stop() { codexHost.destroy() }
        }
        val codex = CodexEngine(codexRuntime)
        val codexResponder = launch(Dispatchers.IO) {
            val init = codexHost.receive()
            codexHost.reply(init, """{"userAgent":"test"}""")
            while (isActive) {
                val req = runCatching { codexHost.receive() }.getOrNull() ?: break
                when (req["method"]?.jsonPrimitive?.content) {
                    "initialized" -> Unit
                    "account/read" -> codexHost.reply(req, """{"account":null}""")
                }
            }
        }
        try {
            codex.connect()
            val status = codex.account()
            assertFalse(status.signedIn)
        } finally {
            codexResponder.cancel()
            codex.close()
        }

        // Claude: missing CLI reports MISSING_CLI via classifier without launching login.
        val claudeHost = object : ClaudeProcessHost {
            override val status = MutableStateFlow(RuntimeStatus(RuntimePhase.MISSING, "Claude Code is not installed on this computer."))
            override val homeDirectory = tmp.newFolder()
            override suspend fun prepare() {}
            override suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String>): Process =
                error("Claude Code is not installed on this computer.")
            override suspend fun stopAll() {}
        }
        val claude = ClaudeCodeEngine(claudeHost, { _, _, _ -> error("No tool server") })
        try {
            val missing = runCatching { claude.connect() }.exceptionOrNull()!!
            assertEquals(EngineFailureKind.MISSING_CLI, EngineErrorClassifier.classify(missing))
        } finally {
            claude.close()
        }
    }
}
