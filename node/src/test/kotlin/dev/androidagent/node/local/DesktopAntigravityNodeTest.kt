package dev.androidagent.node.local

import dev.androidagent.core.*
import dev.androidagent.node.*
import dev.androidagent.remote.AntigravityEngine
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.*
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Proves Desktop LocalMikeNode supports Antigravity end-to-end:
 * - lists Antigravity models into NodeState.engines
 * - opens a session with session/new
 * - lets the ACP worker close on idle (separate from sign-out)
 * - resumes the exact session by stored ID via session/load on the next turn
 */
class DesktopAntigravityNodeTest {
    @get:Rule val tmp = TemporaryFolder()

    private class AcpPipeHost : Process() {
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
        override fun exitValue() = if (alive) throw IllegalThreadStateException("Still running") else 0
        override fun destroy() { alive = false; runCatching { clientOut.close() }; runCatching { serverOut.close() } }
        fun receive() = Json.parseToJsonElement(lines.readLine()).jsonObject
        fun send(line: String) { serverOut.write((line + "\n").toByteArray()); serverOut.flush() }
        fun reply(call: JsonObject, result: String) = send("""{"jsonrpc":"2.0","id":${call["id"]},"result":$result}""")
    }

    @Test fun desktopListsAntigravityModelsAndResumesSessionByStoredIdAfterIdleExit() = runBlocking {
        withTimeout(15_000) {
            val root = tmp.newFolder()
            val storeRoot = File(root, "store").apply { mkdirs() }
            val dataRoot = File(root, "data").apply { mkdirs() }
            val projectDir = File(root, "project").apply { mkdirs() }
            val box = object : SecretBox {
                override fun seal(plain: ByteArray) = plain
                override fun open(sealed: ByteArray) = sealed
            }
            val hosts = CopyOnWriteArrayList<AcpPipeHost>()
            val openedMethods = CopyOnWriteArrayList<Pair<String, String?>>()

            val agyEngine = AntigravityEngine(
                idleTimeoutMs = 150L,
                routeKind = { EngineRouteKind.LOCAL },
                hostId = "local",
                hostLabel = "Pc",
                probeInstall = { RuntimeStatus(RuntimePhase.READY, "Antigravity 1.5.0", version = "1.5.0") },
                probeAccount = { EngineAccountState.SignedIn("Antigravity", "local") },
                listModels = {
                    listOf(
                        AgentModel("agy/gemini-4-neon-high", "Gemini 4 Neon (High)", engine = EngineKind.ANTIGRAVITY),
                        AgentModel("agy/claude-sonnet", "Claude Sonnet", engine = EngineKind.ANTIGRAVITY),
                    )
                },
                launchWithSandbox = { _, _ -> AcpPipeHost().also { hosts += it } },
            )

            // Responder loop serving each spawned ACP worker cleanly.
            val responder = launch(Dispatchers.IO) {
                var served = 0
                while (isActive) {
                    if (hosts.size <= served) {
                        delay(10)
                        continue
                    }
                    val host = hosts[served++]
                    launch(Dispatchers.IO) {
                        runCatching {
                            val init = host.receive()
                            host.reply(init, """{"protocolVersion":1}""")
                            val open = host.receive()
                            val method = open["method"]!!.jsonPrimitive.content
                            val requestedId = open["params"]?.jsonObject?.get("sessionId")?.jsonPrimitive?.contentOrNull
                            openedMethods += method to requestedId
                            if (method == "session/new") {
                                host.reply(open, """{"sessionId":"desktop-agy-77","configOptions":[{"id":"model","category":"model","currentValue":"gemini-4-neon-high"}]}""")
                            } else {
                                host.reply(open, """{"configOptions":[{"id":"model","category":"model","currentValue":"gemini-4-neon-high"}]}""")
                            }
                            while (isActive && host.isAlive) {
                                val next = runCatching { host.receive() }.getOrNull() ?: break
                                when (next["method"]?.jsonPrimitive?.content) {
                                    "session/set_config_option" -> host.reply(next, "{}")
                                    "session/prompt" -> {
                                        val turnReply = if (served == 1) "First desktop reply" else "Resumed desktop reply"
                                        host.send("""{"method":"session/update","params":{"sessionId":"desktop-agy-77","update":{"sessionUpdate":"agent_message_chunk","content":{"type":"text","text":"$turnReply"}}}}""")
                                        host.reply(next, """{"stopReason":"end_turn"}""")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val runtime = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Antigravity 1.5.0", version = "1.5.0"))
            JvmSessionStore(storeRoot).use { store ->
                val platform = NodePlatform(
                    info = NodeInfo("desktop-1", NodeKind.DESKTOP, "0.19.0", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
                    dataRoot = dataRoot,
                    sessions = store,
                    meta = store,
                    engines = mapOf(
                        EngineKind.ANTIGRAVITY to NodeEngine(agyEngine, runtime, prepare = {}),
                    ),
                    secrets = box,
                    memory = UserMemoryStore(File(dataRoot, "memory")),
                    storeRoot = storeRoot,
                )
                val node = LocalMikeNode(platform)
                try {
                    node.state.first { it.phase == NodePhase.READY }
                    assertTrue(node.perform(AcceptConsent("consent-1", 1)) is IntentResult.Accepted)

                    // 1. Desktop lists Antigravity models into NodeState.engines.
                    val readyState = node.state.first { state ->
                        state.engines.any { it.kind == Engine.ANTIGRAVITY && it.models.size == 2 && it.signIn is SignIn.SignedIn }
                    }
                    val agyState = readyState.engines.single { it.kind == Engine.ANTIGRAVITY }
                    assertEquals(listOf("agy/gemini-4-neon-high", "agy/claude-sonnet"), agyState.models.map { it.id })

                    // 2. First turn opens via session/new.
                    val created = node.perform(CreateChat("c1", engine = Engine.ANTIGRAVITY, folder = projectDir.absolutePath)) as IntentResult.Accepted
                    val chatId = requireNotNull(created.value)
                    assertTrue(node.perform(Submit("s1", chatId, "Hello Antigravity")) is IntentResult.Accepted)
                    val afterFirst = node.chat(chatId).first { chat ->
                        chat.messages.any { it.role == MessageRole.ASSISTANT && it.text.contains("First desktop reply") && it.state == MessageState.COMPLETE }
                    }
                    assertEquals(2, afterFirst.messages.size)
                    assertEquals("agy:desktop-agy-77", store.getSession(chatId)?.engineThreadId)

                    // 3. Wait for idle worker exit -> account stays signed in.
                    withTimeout(4_000) { while (hosts[0].isAlive) delay(15) }
                    assertEquals(EngineAvailability.IDLE, agyEngine.lifecycle.value.availability)
                    assertTrue(node.state.value.engines.single { it.kind == Engine.ANTIGRAVITY }.signIn is SignIn.SignedIn)

                    // 4. Second turn reopens via session/load with the stored session ID.
                    assertTrue(node.perform(Submit("s2", chatId, "Continue after idle")) is IntentResult.Accepted)
                    val afterSecond = node.chat(chatId).first { chat ->
                        chat.messages.any { it.role == MessageRole.ASSISTANT && it.text.contains("Resumed desktop reply") && it.state == MessageState.COMPLETE }
                    }
                    assertEquals(4, afterSecond.messages.size)
                    assertEquals(
                        listOf("session/new" to null, "session/load" to "desktop-agy-77"),
                        openedMethods.toList(),
                    )
                } finally {
                    responder.cancel()
                    node.close()
                }
            }
        }
    }
}
