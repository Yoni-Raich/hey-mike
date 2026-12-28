/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.RunStage
import dev.androidagent.node.Submit
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodeEngine
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.RemoteChatView
import dev.androidagent.remote.RemoteNodeClient
import dev.androidagent.remote.RemoteSubmitResult
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * A run the person started on the computer, seen and steered from the phone, over the real link:
 * TLS, [DesktopNodeHost] and [RemoteNodeClient].
 */
class LiveRunFromPhoneTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    /** Runs until the test says what happens next. */
    private class HeldEngine : AgentEngine {
        val steers = CopyOnWriteArrayList<String>()
        val interrupts = AtomicInteger(0)
        val turns = AtomicInteger(0)
        @Volatile private var thread = ""
        private val turn get() = "turn-${turns.get()}"
        private val item get() = "item-${turns.get()}"
        private val flow = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 4096)
        override val events: Flow<EngineEvent> = flow.asSharedFlow()

        suspend fun say(text: String) = flow.emit(EngineEvent.TextDelta(text, thread, turn, item))
        suspend fun ask(question: String, vararg options: String) = flow.emit(
            EngineEvent.ToolCall("ask", "ask_user", buildJsonObject {
                put("question", question)
                putJsonArray("options") { options.forEach { add(it) } }
            }, thread, turn),
        )
        val toolAnswers = CopyOnWriteArrayList<String>()
        suspend fun finish(text: String) {
            flow.emit(EngineEvent.MessageCompleted(text, thread, turn, item))
            flow.emit(EngineEvent.TurnFinished("completed", threadId = thread, turnId = turn))
        }

        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(signedIn = true, label = "test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("gpt-5.4")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
            (threadId ?: "thread-${UUID.randomUUID()}").also { thread = it }
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            turns.incrementAndGet()
            flow.emit(EngineEvent.TurnStarted(threadId, turn))
            return turn
        }
        override suspend fun steer(threadId: String, turnId: String, prompt: String) { steers += prompt }
        override suspend fun interrupt(threadId: String, turnId: String) {
            interrupts.incrementAndGet()
            flow.emit(EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
        }
        override suspend fun answerTool(requestId: String, result: dev.androidagent.core.ToolResult) { toolAnswers += result.toString() }
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
    }

    private inner class Rig(
        val pcId: String,
        val phoneId: String,
        val engine: HeldEngine,
        val node: LocalMikeNode,
        val store: JvmSessionStore,
        val grants: PeerGrantStore,
        val client: RemoteNodeClient,
        private val open: suspend () -> NodeMuxSession,
    ) {
        lateinit var link: NodeMuxSession
        suspend fun connect() { link = open() }

        suspend fun startHere(chat: String, text: String) {
            val before = engine.turns.get()
            val result = node.perform(Submit(UUID.randomUUID().toString(), chat, text))
            assertTrue("$result", result is IntentResult.Accepted)
            // Accepted comes before the engine has a turn to speak in.
            withTimeout(8_000) { while (engine.turns.get() == before) delay(10) }
            withTimeout(8_000) { node.chat(chat).first { it.run.active && it.run.stage != RunStage.STARTING } }
        }

        suspend fun see(chat: String, what: (RemoteChatView) -> Boolean): RemoteChatView =
            withTimeout(8_000) { client.watchedChats.first { it[chat]?.let(what) == true }.getValue(chat) }

        suspend fun status() = link.request(
            NodeWireMessage.StatusRequest(UUID.randomUUID().toString(), pcId),
        ) as NodeWireMessage.StatusResponse
    }

    private fun rig(
        access: Set<NodeGrant> = setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS),
        block: suspend Rig.() -> Unit,
    ) = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val root = tmp.newFolder("pc")
        val engine = HeldEngine()
        val store = JvmSessionStore(root)
        val node = LocalMikeNode(
            NodePlatform(
                info = NodeInfo(pcId, NodeKind.DESKTOP, "1", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
                dataRoot = root,
                sessions = store,
                meta = store,
                engines = mapOf(
                    EngineKind.CODEX to NodeEngine(engine, MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready", version = "test")), prepare = {}),
                ),
                secrets = plainBox,
                memory = UserMemoryStore(File(root, "memory")),
                closeWaitMillis = 500L,
            ),
        )
        withTimeout(5_000) { node.state.first { it.phase == NodePhase.READY } }
        node.perform(AcceptConsent("consent", textVersion = 1))
        withTimeout(5_000) { node.state.first { s -> s.engines.any { it.kind == Engine.CODEX && it.ready } } }

        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "1")
        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone.bin"), plainBox), phoneId)
        val host = DesktopNodeHost({ pcIdentity }, node, pcGrants, RequestLedger(File(tmp.root, "pc.json")))
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            statusProvider = host::statusSnapshot,
            onSessionClosed = { s, _ -> host.onSessionClosed(s.peerIdentity.deviceId) },
            onMessage = { s, e -> host.handleMessage(s, e) },
        )
        val server = ChatSyncServer(tmp.newFolder("sync"), plainBox, store, port = 0, liveNodeServer = nodeServer)
        val client = RemoteNodeClient(
            phoneId, RequestLedger(File(tmp.root, "phone.json")), ChatHostBindingStore(File(tmp.root, "bind.json"), phoneId),
        )
        try {
            val pin = server.invite("127.0.0.1").split(':')[3]
            val key = ChatLink.token()
            val token = ChatLink.token()
            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = key)
            pcGrants.confirmInboundControl(phoneId, access, allowedProjects = emptySet(), token = token)
            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = key)
            phoneGrants.bindOutboundControl(pcId, token)
            val rig = Rig(pcId, phoneId, engine, node, store, pcGrants, client) {
                NodeLinkClient.connectDirect(
                    host = "127.0.0.1", port = server.boundPort, pinnedCert = pin,
                    localIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "1"),
                    authToken = token, grantStore = phoneGrants,
                    onMessage = { s, e -> client.onIncomingEnvelope(s, e) },
                )
            }
            rig.connect()
            try { rig.block() } finally { rig.link.close() }
        } finally {
            client.close(); server.close(); nodeServer.close(); host.close(); node.close(); store.close()
        }
    }

    @Test(timeout = 40_000)
    fun aRunStartedOnThePcIsSeenJoinedAndStoppedFromThePhone() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "Fix the build")
        engine.say("Looking at the ")

        // The list on the phone learns that this chat runs without watching it.
        withTimeout(8_000) { while (status().activeChats.none { it.chatId == chat }) delay(50) }

        // It joins in the middle: what was already said, then what comes.
        client.watchChat(link, pcId, chat)
        see(chat) { it.active && it.streamingText == "Looking at the " }
        engine.say("log")
        val live = see(chat) { it.streamingText == "Looking at the log" }
        assertFalse("A run has an id to stop it by", live.runId.isNullOrEmpty())
        assertTrue(live.startedAtMs != null)
        assertEquals(listOf("Fix the build"), live.messages.map { it.text })

        val joined = client.submitTurn(link, pcId, chat, "Only the Android part")
        assertTrue("$joined", joined is RemoteSubmitResult.Accepted)
        assertEquals(live.runId, (joined as RemoteSubmitResult.Accepted).runId)
        withTimeout(5_000) { while (engine.steers.isEmpty()) delay(20) }
        assertEquals("Only the Android part", engine.steers.single())
        see(chat) { v -> v.messages.any { it.text == "Only the Android part" } }

        val stopped = client.stopRun(link, pcId, chat, live.runId!!)
        assertTrue("$stopped", stopped.confirmed)
        see(chat) { !it.active }
        assertEquals(1, engine.interrupts.get())
        withTimeout(5_000) { while (status().activeChats.isNotEmpty()) delay(50) }
    }

    @Test(timeout = 40_000)
    fun aLateStopDoesNotEndTheNextRunOnThePc() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "First")
        client.watchChat(link, pcId, chat)
        val first = see(chat) { it.active && it.runId != null }.runId!!
        engine.finish("Done with the first")
        see(chat) { !it.active }
        startHere(chat, "Second")
        see(chat) { it.active && it.runId != null && it.runId != first }

        val stale = client.submitTurn(link, pcId, chat, "For the first", expectedRunId = first)
        assertEquals("STALE_RUN", (stale as RemoteSubmitResult.Denied).code)
        assertTrue(engine.steers.isEmpty())
        assertFalse(client.stopRun(link, pcId, chat, "").confirmed)
        val late = client.stopRun(link, pcId, chat, first)
        assertFalse(late.confirmed)
        assertEquals("STALE_RUN", late.state)
        assertEquals(0, engine.interrupts.get())
    }

    @Test(timeout = 40_000)
    fun takingAccessAwayAfterJoiningLeavesTheRunOfThePcAlone() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "Mine")
        client.watchChat(link, pcId, chat)
        see(chat) { it.active }
        assertTrue(client.submitTurn(link, pcId, chat, "Also this") is RemoteSubmitResult.Accepted)

        grants.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS))
        delay(500)
        assertEquals(0, engine.interrupts.get())
        assertTrue(node.chat(chat).first { !it.loading }.run.active)
        assertTrue("No access to chats, no word of which ones run", status().activeChats.isEmpty())
    }

    @Test(timeout = 40_000)
    fun aChatLargerThanAFrameStillShowsItsNewestMessages() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        repeat(60) { i ->
            store.append(ChatMessage(UUID.randomUUID().toString(), chat, if (i % 2 == 0) "user" else "assistant", "$i " + "א\"".repeat(15_000), 1_000L + i))
        }
        startHere(chat, "Go on")
        val view = client.watchChat(link, pcId, chat)
        assertEquals("Go on", view.messages.last().text)
        assertTrue(view.messages.size in 2..59)
        engine.say("Still here")
        see(chat) { it.active && it.streamingText == "Still here" }
        assertFalse(link.isClosed)
    }

    @Test(timeout = 40_000)
    fun theRunIsPickedUpAgainAfterTheLinkDrops() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "Long work")
        client.watchChat(link, pcId, chat)
        see(chat) { it.active }
        link.close("test-drop")
        engine.say("Said while away")
        connect()
        client.watchChat(link, pcId, chat)
        see(chat) { it.streamingText == "Said while away" }
        engine.finish("Said while away, and after")
        val done = see(chat) { !it.active }
        assertEquals("Said while away, and after", done.messages.last().text)
        assertEquals(null, done.streamingText)
    }

    @Test(timeout = 40_000)
    fun aMessageQueuedFromThePhoneWaitsForTheRunToEnd() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "First")
        client.watchChat(link, pcId, chat)
        see(chat) { it.active }
        val sent = client.submitTurn(link, pcId, chat, "Then this", queue = true)
        assertTrue("$sent", sent is RemoteSubmitResult.Accepted)
        see(chat) { it.queuedCount == 1 }
        assertTrue("It did not join the run", engine.steers.isEmpty())
        assertEquals(1, engine.turns.get())
        engine.finish("Done with the first")
        withTimeout(8_000) { while (engine.turns.get() < 2) delay(20) }
        see(chat) { v -> v.queuedCount == 0 && v.messages.any { it.text == "Then this" } }
    }

    @Test(timeout = 40_000)
    fun aQuestionOfTheRunIsReadAndAnsweredOnThePhone() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "Paint it")
        client.watchChat(link, pcId, chat)
        see(chat) { it.active }
        engine.ask("Which color?", "Red", "Blue")
        val asked = see(chat) { it.runDetail?.startsWith("Which color?") == true }
        assertEquals("Which color?\n1. Red\n2. Blue", asked.runDetail)
        assertTrue(asked.active)
        // Also with "queue": an answer to the question never waits behind the run that waits for it.
        assertTrue(client.submitTurn(link, pcId, chat, "2", queue = true) is RemoteSubmitResult.Accepted)
        withTimeout(8_000) { while (engine.toolAnswers.isEmpty()) delay(20) }
        assertTrue(engine.toolAnswers.single(), "Blue" in engine.toolAnswers.single())
    }

    @Test(timeout = 60_000)
    fun aFastRunDoesNotFloodThePhone() = rig {
        val chat = store.createSession(EngineKind.CODEX).id
        startHere(chat, "Write a lot")
        val before = client.watchChat(link, pcId, chat).lastSeq
        repeat(400) { engine.say("word$it "); delay(5) }
        val view = see(chat) { it.streamingText?.trimEnd()?.endsWith("word399") == true }
        assertTrue("${view.lastSeq - before} updates", view.lastSeq - before < 40)
    }
}
