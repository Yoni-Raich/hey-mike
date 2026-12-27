package dev.androidagent.remote

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RealtimeTransport
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SessionStore
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.enginecodex.ExternalChatgptTokens
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RoutingAgentEngineTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun aRenameAfterRestartIsPersistedOnTheCorrectComputerOnly() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "computers.bin"), box)
        val peers = mutableListOf<ReplyRuntime>()
        val profiles = mutableListOf<dev.androidagent.enginecodex.EngineProfile>()
        for (pc in listOf("one", "two")) {
            store.save(RemoteComputer(pc, pc, "localhost", user = "test"), "test-only")
            store.bind("chat-$pc", RemoteBinding(pc, "C:\\project", "thread-$pc"))
        }
        val local = ReplyRuntime()
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("test-token", "test-account") }) { _, profile ->
            profiles += profile
            CodexEngine(ReplyRuntime().also { peers += it }, profile)
        }
        val router = RoutingAgentEngine(CodexEngine(local), hub)
        try {
            router.renameThread("thread-two", "תיקון שמות הסשנים")
            assertTrue(local.requests.isEmpty())
            assertEquals(1, peers.size)
            assertTrue(profiles.single().developerInstructions.contains("computer \"two\""))
            val request = peers.single().requests.single { it["method"]?.jsonPrimitive?.content == "thread/name/set" }
            assertEquals("thread-two", request["params"]?.jsonObject?.get("threadId")?.jsonPrimitive?.content)
            assertEquals("תיקון שמות הסשנים", request["params"]?.jsonObject?.get("name")?.jsonPrimitive?.content)
        } finally { router.close() }
    }

    @Test fun aForkIsMadeOnTheChatsComputerAndBecomesItsThread() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "computers.bin"), box)
        store.save(RemoteComputer("pc", "PC", "localhost", user = "test"), "test-only")
        store.bind("chat", RemoteBinding("pc", "C:\\project", "old", importedFromPc = true))
        val local = ReplyRuntime()
        val peer = ReplyRuntime().apply { userAgent = "codex/0.177.3"; fork = "copy" }
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("test-token", "test-account") }) { _, profile -> CodexEngine(peer, profile) }
        val router = RoutingAgentEngine(CodexEngine(local), hub)
        try {
            val workspace = File(temp.root, "sessions/chat/workspace").apply { mkdirs() }
            assertEquals("copy", router.forkSession(ChatContext("chat", EngineKind.CODEX, true), workspace, "old", "turn-2", null, emptyList()))
            val params = peer.requests.single { it["method"]?.jsonPrimitive?.content == "thread/fork" }["params"]!!.jsonObject
            assertEquals("C:\\project", params["cwd"]?.jsonPrimitive?.content)
            assertEquals("turn-2", params["lastTurnId"]?.jsonPrimitive?.content)
            assertTrue(local.requests.isEmpty())
            val bound = store.binding("chat")!!
            assertEquals("copy", bound.threadId)
            assertEquals("the copy is Mike's, also of a thread that came from the computer", false, bound.importedFromPc)
            assertEquals("turn-3", router.turnPoint("copy", "turn-3"))
        } finally { router.close() }
    }

    @Test fun resumingAnImportedThreadKeepsItsOriginAcrossReconnects() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val stateFile = File(temp.root, "computers.bin")
        val store = RemoteStore(stateFile, box)
        store.save(RemoteComputer("pc", "PC", "localhost", user = "test"), "test-only")
        var phoneTokens = ExternalChatgptTokens("test-token", "test-account")
        val remoteRuntimes = mutableListOf<ReplyRuntime>()
        val hub = RemoteHub(store, { _, _ -> phoneTokens }) { _, profile ->
            CodexEngine(ReplyRuntime().also { remoteRuntimes += it }, profile)
        }
        val router = RoutingAgentEngine(CodexEngine(ReplyRuntime()), hub)
        try {
            for (origin in listOf(true, null, false)) {
                val chat = "chat-$origin"
                val threadId = "thread-$origin"
                val binding = RemoteBinding("pc", "C:\\project", threadId, importedFromPc = origin)
                store.bind(chat, binding)
                val workspace = File(temp.root, "sessions/$chat/workspace").apply { mkdirs() }
                repeat(2) {
                    assertEquals(threadId, withTimeout(5_000) { router.openSession(workspace, threadId, null, emptyList()) })
                    assertTrue(remoteRuntimes.any { runtime -> runtime.requests.any {
                        it["method"]?.jsonPrimitive?.content == "account/login/start" &&
                            it["params"]?.jsonObject?.get("chatgptAccountId")?.jsonPrimitive?.content == "test-account"
                    } })
                    assertEquals(binding, RemoteStore(stateFile, box).binding(chat))
                    hub.disconnect("pc")
                }
            }
            val workspace = File(temp.root, "sessions/new/workspace").apply { mkdirs() }
            store.bind("new", RemoteBinding("pc", "C:\\project"))
            assertEquals("new-thread", withTimeout(5_000) { router.openSession(workspace, null, null, emptyList()) })
            assertEquals(false, store.binding("new")?.importedFromPc)
            assertEquals("new-thread", store.binding("new")?.threadId)
            phoneTokens = ExternalChatgptTokens("second-token", "second-account")
            assertEquals("new-thread", withTimeout(5_000) { router.openSession(workspace, "new-thread", "gpt-6-sol", emptyList()) })
            assertTrue(remoteRuntimes.any { runtime -> runtime.requests.any {
                it["method"]?.jsonPrimitive?.content == "account/login/start" &&
                    it["params"]?.jsonObject?.get("chatgptAccountId")?.jsonPrimitive?.content == "second-account"
            } })
            assertTrue(remoteRuntimes.any { runtime -> runtime.requests.any {
                it["method"]?.jsonPrimitive?.content == "thread/resume" &&
                    it["params"]?.jsonObject?.get("model")?.jsonPrimitive?.content == "gpt-6-sol"
            } })
        } finally { router.close() }
    }

    /** Back from Claude, the chat resumes the Codex thread it had on the computer instead of starting an empty one. */
    @Test fun aCodexThreadParkedDuringClaudeTurnsIsResumed() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "computers.bin"), box)
        store.save(RemoteComputer("pc", "PC", "localhost", user = "test"), "test-only")
        val remote = mutableListOf<ReplyRuntime>()
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("t", "a") }) { _, profile -> CodexEngine(ReplyRuntime().also { remote += it }, profile) }
        val router = RoutingAgentEngine(CodexEngine(ReplyRuntime()), hub)
        try {
            store.bind("chat", RemoteBinding("pc", "C:\\project", "claude-id", false, EngineKind.CLAUDE,
                ParkedBinding(EngineKind.CODEX, "codex-thread", true)))
            val workspace = File(temp.root, "sessions/chat/workspace").apply { mkdirs() }
            assertEquals("codex-thread", withTimeout(5_000) { router.openSession(workspace, "codex-thread", null, emptyList()) })
            val methods = remote.flatMap { runtime -> runtime.requests.mapNotNull { it["method"]?.jsonPrimitive?.content } }
            assertTrue(methods.contains("thread/resume"))
            assertFalse(methods.contains("thread/start"))
            assertEquals(RemoteBinding("pc", "C:\\project", "codex-thread", true, EngineKind.CODEX,
                ParkedBinding(EngineKind.CLAUDE, "claude-id", false)), store.binding("chat"))
        } finally { router.close() }
    }

    private fun claudeRig(sessions: List<ChatSession>): Triple<RoutingAgentEngine, FakeClaude, File> {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "computers.bin"), box)
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("t", "a") }) { _, profile -> CodexEngine(ReplyRuntime(), profile) }
        val claude = FakeClaude()
        val router = RoutingAgentEngine(CodexEngine(ReplyRuntime()), hub, claude, FakeSessions(sessions))
        return Triple(router, claude, File(temp.root, "sessions"))
    }

    @Test fun aClaudeChatOpensOnClaudeAndEveryLaterCallStaysThere() = runBlocking {
        val (router, claude, root) = claudeRig(listOf(ChatSession("c1", "C", 0, 0, engine = EngineKind.CLAUDE)))
        try {
            val workspace = File(root, "c1/workspace").apply { mkdirs() }
            val thread = router.openSession(workspace, null, "sonnet", emptyList())
            assertEquals("claude-thread", thread)
            assertEquals(listOf("sonnet"), claude.openedModels)
            router.startTurn(thread, "hi", emptyList(), "high", null, DeviceCapabilities(), null)
            router.steer(thread, "turn", "more")
            router.interrupt(thread, "turn")
            router.compact(thread)
            assertEquals(1, claude.turns)
            assertEquals(listOf("more"), claude.steers)
            assertEquals(listOf(thread), claude.interrupts)
            assertEquals(listOf(thread), claude.compacted)
            router.connect(EngineKind.CLAUDE)
            assertEquals("Claude user", router.account(EngineKind.CLAUDE).label)
            assertEquals(1, claude.connects)
        } finally { router.close() }
        assertTrue(claude.closed)
    }

    @Test fun aRecordingIsAskedOfTheChatsCodexAndNeverOfClaude() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "computers.bin"), box)
        store.save(RemoteComputer("pc", "PC", "localhost", user = "test"), "test-only")
        store.bind("there", RemoteBinding("pc", "C:\\project", "old"))
        fun runtime(ears: Boolean) = ReplyRuntime().apply {
            models = """{"data":[{"model":"m","inputModalities":["text"${if (ears) ",\"audio\"" else ""}]}]}"""
        }
        val local = runtime(false)
        val peer = runtime(true)
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("test-token", "test-account") }) { _, profile -> CodexEngine(peer, profile) }
        val router = RoutingAgentEngine(CodexEngine(local), hub)
        try {
            fun chat(id: String) = File(temp.root, "sessions/$id/workspace").apply { mkdirs() }
            val note = dev.androidagent.core.VoiceNotes.file(temp.root, "0f8fad5b-d9cb-469f-a165-70867728950e").apply { writeText("x") }
            assertTrue(router.hears(EngineKind.CODEX, chat("there"), null, "m", note))
            assertEquals(false, router.hears(EngineKind.CODEX, chat("here"), null, "m", note))
            assertEquals(false, router.hears(EngineKind.CLAUDE, chat("there"), null, "m", note))
            assertEquals("a computer gets it inside the request, which has an end", false,
                router.hears(EngineKind.CODEX, chat("there"), null, "m", note.apply { writeBytes(ByteArray(11 * 1024 * 1024)) }))
        } finally { router.close() }
    }

    @Test fun aCodexChatBesideAClaudeChatStillOpensOnThePhonesCodex() = runBlocking {
        val (router, claude, root) = claudeRig(listOf(ChatSession("p1", "P", 0, 0)))
        try {
            val workspace = File(root, "p1/workspace").apply { mkdirs() }
            assertEquals("new-thread", withTimeout(5_000) { router.openSession(workspace, null, null, emptyList()) })
            assertTrue(claude.openedModels.isEmpty())
        } finally { router.close() }
    }

    @Test fun claudeToolRequestsAreTaggedSoTheyCannotMeetCodexIds() = runBlocking {
        val (router, claude, root) = claudeRig(listOf(ChatSession("c1", "C", 0, 0, engine = EngineKind.CLAUDE)))
        try {
            val first = async(Dispatchers.Default) {
                withTimeout(5_000) { router.events.first { it is EngineEvent.ToolCall } as EngineEvent.ToolCall }
            }
            // The fake's flow has no replay: wait until the router listens, or a busy build drops the event.
            withTimeout(5_000) { claude.listeners.first { it > 0 } }
            claude.emit(EngineEvent.ToolCall("1", "tap", JsonObject(emptyMap()), "claude-thread", "turn"))
            val call = first.await()
            assertNotEquals("1", call.requestId)
            router.answerTool(call.requestId, ToolResult("ok"))
            assertEquals(listOf("1"), claude.answered)
            // An untagged id is Codex's, never Claude's. This Codex is not
            // connected, so it refuses; what matters is that Claude never hears it.
            runCatching { router.answerTool("1", ToolResult("ok")) }
            assertEquals(listOf("1"), claude.answered)
        } finally { router.close() }
    }

    @Test fun afterARestartAClaudeThreadIsFoundThroughItsChat() = runBlocking {
        val (router, claude, _) = claudeRig(
            listOf(ChatSession("c2", "C", 0, 0, engineThreadId = "old-claude", engine = EngineKind.CLAUDE)),
        )
        try {
            router.compact("old-claude")
            assertEquals(listOf("old-claude"), claude.compacted)
        } finally { router.close() }
    }

    @Test fun voiceIsRefusedInAClaudeChat() = runBlocking {
        val (router, _, root) = claudeRig(listOf(ChatSession("c1", "C", 0, 0, engine = EngineKind.CLAUDE)))
        try {
            val thread = router.openSession(File(root, "c1/workspace").apply { mkdirs() }, null, null, emptyList())
            val failure = runCatching { router.startVoice(thread, null, RealtimeTransport.WEBSOCKET, null) }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
        } finally { router.close() }
    }

    @Test fun antigravityChatRoutesToolCallsApprovalsAndRefusesVoice() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val store = RemoteStore(File(temp.root, "agy-computers.bin"), box)
        store.save(RemoteComputer("pc", "Pc", "localhost", user = "test"), "test-only")
        store.bind("a1", RemoteBinding("pc", "/project"))
        val clientIn = PipedInputStream()
        val serverOut = PipedOutputStream(clientIn)
        val serverIn = PipedInputStream()
        val clientOut = PipedOutputStream(serverIn)
        val lines = serverIn.bufferedReader()
        val host = object : Process() {
            override fun getOutputStream() = clientOut
            override fun getInputStream() = clientIn
            override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
            override fun waitFor() = 0
            override fun exitValue() = 0
            override fun destroy() { runCatching { clientOut.close() }; runCatching { serverOut.close() } }
        }
        fun send(line: String) { serverOut.write((line + "\n").toByteArray()); serverOut.flush() }
        fun receive() = Json.parseToJsonElement(lines.readLine()).jsonObject
        lateinit var phoneCall: PhoneCall
        val hub = RemoteHub(store, { _, _ -> ExternalChatgptTokens("t", "a") }) { _, profile -> CodexEngine(ReplyRuntime(), profile) }
        hub.createAntigravity = {
            AntigravityEngine(phoneBridge = { _, handler ->
                phoneCall = handler
                object : AcpPhoneBridge {
                    override val serverConfig = buildJsonObject { put("name", "mike") }
                    override fun close() = Unit
                }
            }) { host }
        }
        val sessions = FakeSessions(listOf(ChatSession("a1", "Agy", 0, 0, engine = EngineKind.ANTIGRAVITY)))
        val router = RoutingAgentEngine(CodexEngine(ReplyRuntime()), hub, sessions = sessions)
        try {
            val workspace = File(temp.root, "sessions/a1/workspace").apply { mkdirs() }
            val opening = async(Dispatchers.IO) {
                router.openSession(workspace, null, "antigravity", listOf(ToolDefinition("device_status", "Status", JsonObject(emptyMap()))))
            }
            val init = receive()
            send("""{"jsonrpc":"2.0","id":${init["id"]},"result":{"protocolVersion":1}}""")
            val created = receive()
            send("""{"jsonrpc":"2.0","id":${created["id"]},"result":{"sessionId":"s-1"}}""")
            val thread = withTimeout(5_000) { opening.await() }
            assertEquals("agy:s-1", thread)
            assertTrue(runCatching { router.startVoice(thread, null, RealtimeTransport.WEBSOCKET, null) }.isFailure)

            // Subscribe both collectors before the fake host emits a non-replayed event.
            val toolEvent = async(Dispatchers.Unconfined) {
                withTimeout(5_000) { router.events.first { it is EngineEvent.ToolCall } as EngineEvent.ToolCall }
            }
            val approvalEvent = async(Dispatchers.Unconfined) {
                withTimeout(5_000) { router.events.first { it is EngineEvent.Approval } as EngineEvent.Approval }
            }
            router.startTurn(thread, "Check", emptyList())
            val prompt = receive()
            val phoneReply = async { phoneCall("device_status", JsonObject(emptyMap())) }
            val call = toolEvent.await()
            assertTrue(call.requestId.startsWith("remote-agy|pc|"))
            router.answerTool(call.requestId, ToolResult("phone-ok"))
            assertEquals("phone-ok", withTimeout(5_000) { phoneReply.await().text })

            send("""{"id":42,"method":"session/request_permission","params":{"sessionId":"s-1","options":[{"kind":"allow_once","optionId":"once"}],"toolCall":{"title":"Run test"}}}""")
            val approval = approvalEvent.await()
            assertTrue(approval.requestId.startsWith("remote-agy|pc|"))
            router.answerApproval(approval.requestId, true)
            val outcome = receive()["result"]!!.jsonObject["outcome"]!!.jsonObject
            assertEquals("selected", outcome["outcome"]!!.jsonPrimitive.content)
            assertEquals("once", outcome["optionId"]!!.jsonPrimitive.content)

            send("""{"jsonrpc":"2.0","id":${prompt["id"]},"result":{"stopReason":"end_turn"}}""")
        } finally { router.close() }
    }

    private class FakeClaude : AgentEngine {
        private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 16)
        override val events = stream.asSharedFlow()
        val listeners get() = stream.subscriptionCount
        val openedModels = mutableListOf<String?>()
        val steers = mutableListOf<String>()
        val interrupts = mutableListOf<String>()
        val compacted = mutableListOf<String>()
        val answered = mutableListOf<String>()
        var turns = 0
        var connects = 0
        var closed = false
        suspend fun emit(event: EngineEvent) = stream.emit(event)
        override suspend fun connect() { connects++ }
        override suspend fun account() = AccountStatus(true, "Claude user")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("sonnet")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
            openedModels += model
            return threadId ?: "claude-thread"
        }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String { turns++; return "turn" }
        override suspend fun compact(threadId: String): dev.androidagent.core.CompactResult? { compacted += threadId; return null }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { steers += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) { interrupts += threadId }
        override suspend fun answerTool(requestId: String, result: ToolResult) { answered += requestId }
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() { closed = true }
    }

    private class FakeSessions(list: List<ChatSession>) : SessionStore {
        override val sessions = MutableStateFlow(list)
        override suspend fun createSession(engine: EngineKind) = error("not used")
        override suspend fun getSession(id: String) = sessions.value.firstOrNull { it.id == id }
        override fun messages(sessionId: String) = flowOf(emptyList<ChatMessage>())
        override suspend fun append(message: ChatMessage) = Unit
        override suspend fun updateMessage(id: String, text: String, state: String) = Unit
        override suspend fun setThread(sessionId: String, threadId: String) = Unit
        override suspend fun rename(sessionId: String, title: String) = Unit
        override suspend fun deleteSession(sessionId: String) = Unit
        override fun workspace(sessionId: String) = File(sessionId)
    }

    /** A protocol peer which resumes the requested thread; no SSH or account is used. */
    private class ReplyRuntime : RuntimeHost {
        val requests = java.util.Collections.synchronizedList(mutableListOf<JsonObject>())
        override val status = MutableStateFlow(RuntimeStatus())
        override val homeDirectory = File(".")
        var userAgent: String? = null
        /** The id of the thread a fork makes. */
        var fork: String? = null
        /** What this runtime answers to model/list. */
        var models: String? = null
        private val input = PipedInputStream()
        private val replies = PipedOutputStream(input)
        private val output = object : ByteArrayOutputStream() {
            override fun flush() {
                val lines = toString(Charsets.UTF_8).lineSequence().filter { it.isNotBlank() }.toList()
                reset()
                lines.forEach { line ->
                    val request = Json.parseToJsonElement(line).jsonObject
                    requests.add(request)
                    val id = request["id"] ?: return@forEach
                    val method = request["method"]?.jsonPrimitive?.content
                    val thread = fork?.takeIf { method == "thread/fork" }?.let(::JsonPrimitive)
                        ?: (request["params"] as? JsonObject)?.get("threadId") ?: JsonPrimitive("new-thread")
                    val reply = buildJsonObject {
                        put("id", id)
                        put("result", if (method == "initialize") buildJsonObject { userAgent?.let { put("userAgent", it) } }
                        else if (method == "model/list" && models != null) Json.parseToJsonElement(models!!) else buildJsonObject {
                            put("thread", buildJsonObject { put("id", thread) })
                        })
                    }
                    replies.write((reply.toString() + "\n").toByteArray())
                    replies.flush()
                }
            }
        }
        override suspend fun prepare() = Unit
        override suspend fun startAppServer(): Process = object : Process() {
            override fun getInputStream() = input
            override fun getOutputStream() = output
            override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
            override fun isAlive() = true
            override fun waitFor() = 0
            override fun exitValue() = 0
            override fun destroy() = Unit
        }
        override suspend fun stop() { replies.close(); input.close() }
    }
}
