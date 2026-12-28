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
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RequestOutcomeState
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.Submit
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodeEngine
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.RemoteNodeClient
import dev.androidagent.remote.RemoteSubmitResult
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * Commit 4 acceptance test & First Demo from `docs/design/CONNECTED_NODES.md`:
 *
 * Uses a fake PC engine that counts starts, a real `LocalMikeNode` + `JvmSessionStore` on PC,
 * a separate `JvmSessionStore` on Phone, and a real TLSv1.3 `ChatSyncServer` + `DesktopNodeHost`.
 */
class FirstDemoPcChatTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private class CountingPcEngine(
        private val gateTurn: (Int) -> CompletableDeferred<String>? = { null },
    ) : AgentEngine {
        val starts = AtomicInteger(0)
        val prompts = CopyOnWriteArrayList<String>()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val eventFlow = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64)
        override val events: Flow<EngineEvent> = eventFlow.asSharedFlow()

        override suspend fun connect() = Unit
        override suspend fun account(): AccountStatus = AccountStatus(signedIn = true, label = "pc@test.local")
        override suspend fun login(): AccountStatus = account()
        override suspend fun logout() = Unit
        override suspend fun models(): List<String> = listOf("gpt-5.4")
        override suspend fun openSession(
            workspace: File,
            threadId: String?,
            model: String?,
            tools: List<ToolDefinition>,
        ): String = threadId ?: "pc-thread-${UUID.randomUUID()}"

        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            val count = starts.incrementAndGet()
            prompts += prompt
            val turnId = "turn-$count"
            val itemId = "item-$count"
            val gate = gateTurn(count)
            scope.launch {
                eventFlow.emit(EngineEvent.TurnStarted(threadId, turnId))
                val reply = gate?.await() ?: "PC reply #$count for: $prompt"
                eventFlow.emit(EngineEvent.TextDelta(reply, threadId, turnId, itemId))
                eventFlow.emit(EngineEvent.MessageCompleted(reply, threadId, turnId, itemId))
                eventFlow.emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turnId))
            }
            return turnId
        }

        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit
        override suspend fun interrupt(threadId: String, turnId: String) {
            eventFlow.emit(EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
        }

        override suspend fun answerTool(requestId: String, result: dev.androidagent.core.ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() {
            scope.cancel()
        }
    }

    private suspend fun createReadyPcNode(
        root: File,
        pcId: String,
        engine: AgentEngine,
    ): Pair<LocalMikeNode, JvmSessionStore> {
        val store = JvmSessionStore(root)
        val ready = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready", version = "test"))
        val node = LocalMikeNode(
            NodePlatform(
                info = NodeInfo(pcId, NodeKind.DESKTOP, "0.17.0", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
                dataRoot = root,
                sessions = store,
                meta = store,
                engines = mapOf(EngineKind.CODEX to NodeEngine(engine, ready, prepare = {})),
                secrets = plainBox,
                memory = UserMemoryStore(File(root, "memory")),
                closeWaitMillis = 500L,
            ),
        )
        withTimeout(5_000) { node.state.first { it.phase == NodePhase.READY } }
        node.perform(AcceptConsent("consent-1", textVersion = 1))
        withTimeout(5_000) {
            node.state.first { state -> state.engines.any { it.kind == Engine.CODEX && it.ready } }
        }
        return node to store
    }

    @Test(timeout = 30_000)
    fun firstDemoDropReplyAfterAcceptanceFinishOnPcReconnectVerifyOneStartAndOneRow() = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val allowedProject = tmp.newFolder("allowed-pc-project")
        val forbiddenProject = tmp.newFolder("forbidden-pc-project")

        val releaseFirstPcTurn = CompletableDeferred<String>()
        val pcEngine = CountingPcEngine(gateTurn = { n -> if (n == 1) releaseFirstPcTurn else null })
        val (pcNode, pcStore) = createReadyPcNode(tmp.newFolder("pc-node"), pcId, pcEngine)
        val phoneStore = JvmSessionStore(tmp.newFolder("phone-store"))

        // 1. Standalone local phone chat BEFORE pairing: zero PC calls.
        val localChat = phoneStore.createSession(EngineKind.CODEX)
        phoneStore.append(ChatMessage(UUID.randomUUID().toString(), localChat.id, "user", "Local note before pairing", 100L))
        assertEquals(0, pcEngine.starts.get())

        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneId)

        val pcLedger = RequestLedger(File(tmp.root, "pc-ledger.json"))
        val phoneLedger = RequestLedger(File(tmp.root, "phone-ledger.json"))
        val phoneBindings = ChatHostBindingStore(File(tmp.root, "phone-bindings.json"), phoneId)

        val pcHost = DesktopNodeHost(
            localIdentity = { pcIdentity },
            node = pcNode,
            grantStore = pcGrants,
            ledger = pcLedger,
        )
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            statusProvider = pcHost::statusSnapshot,
            onSessionClosed = { s, _ -> pcHost.onSessionClosed(s.peerIdentity.deviceId) },
            onMessage = { s, env -> pcHost.handleMessage(s, env) },
        )
        val server = ChatSyncServer(tmp.newFolder("pc-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)
        val client = RemoteNodeClient(phoneId, phoneLedger, phoneBindings, syncStore = phoneStore)

        try {
            // 2. Pair PC + Phone over TLSv1.3 and grant access to ONE test project.
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val ticket = invite[4]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            ChatLink.connect("127.0.0.1", pin, port) { input, output, _ ->
                output.writeUTF("pair"); output.writeUTF(ticket); output.writeUTF(syncKey); output.flush()
                input.readUTF()
            }

            val phoneToPcToken = ChatLink.token()
            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(
                peerDeviceId = phoneId,
                grants = setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS),
                allowedProjects = setOf(allowedProject.path),
                token = phoneToPcToken,
            )
            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            val session1 = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                onMessage = { s, env -> client.onIncomingEnvelope(s, env) },
            )

            // Submitting to an ungranted project folder is strictly denied.
            val deniedFolder = client.submitTurn(
                session = session1,
                hostDeviceId = pcId,
                chatId = null,
                prompt = "Should not run outside allowed project",
                engine = EngineKind.CODEX,
                projectPath = forbiddenProject.path,
            )
            assertTrue(deniedFolder is RemoteSubmitResult.Denied)
            assertEquals(GrantDenialReason.PROJECT_NOT_ALLOWED, (deniedFolder as RemoteSubmitResult.Denied).reason)
            assertEquals(0, pcEngine.starts.get())

            // 3. Start a PC turn in the allowed project, then DROP the link right AFTER host acceptance
            //    and BEFORE SubmitAccepted reaches the phone!
            val acceptedChatId = CompletableDeferred<String>()
            pcHost.onBeforeSubmitReply = { liveSession, accepted ->
                acceptedChatId.complete(accepted.chatId)
                liveSession.close("simulated-link-drop-before-reply")
            }

            val requestId = "demo-req-${UUID.randomUUID()}"
            val submitOutcome = client.submitTurn(
                session = session1,
                hostDeviceId = pcId,
                chatId = null,
                prompt = "Run project check on PC",
                engine = EngineKind.CODEX,
                projectPath = allowedProject.path,
                requestId = requestId,
            )
            assertTrue("Expected Unconfirmed when link dropped before reply", submitOutcome is RemoteSubmitResult.Unconfirmed)
            assertEquals(RequestOutcomeState.SENT_UNCONFIRMED, phoneLedger.find(requestId)?.state)

            val pcChatId = withTimeout(5_000) { acceptedChatId.await() }
            // PC UI sees the active run immediately, and engine started strictly ONCE.
            withTimeout(5_000) {
                pcNode.chat(pcChatId).first { state ->
                    state.summary?.status == ChatStatus.WORKING || state.summary?.status == ChatStatus.STARTING
                }
            }
            // STARTING can show before the engine call itself; wait for the start, then make sure it was the only one.
            withTimeout(5_000) { while (pcEngine.starts.get() == 0) kotlinx.coroutines.delay(10) }
            kotlinx.coroutines.delay(200)
            assertEquals(1, pcEngine.starts.get())

            // 4. Finish the turn on the PC while the phone is offline.
            pcHost.onBeforeSubmitReply = null
            releaseFirstPcTurn.complete("PC answer finished while phone was offline")
            withTimeout(5_000) {
                pcNode.chat(pcChatId).first { state ->
                    state.messages.any { it.role == "assistant" && it.text.contains("finished while phone was offline") } &&
                        state.summary?.status == ChatStatus.DONE
                }
            }
            assertEquals(1, pcEngine.starts.get())

            // 5. Reconnect Phone and reconcile pending requests via QueryOutcome (NO second send!).
            val session2 = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                onMessage = { s, env -> client.onIncomingEnvelope(s, env) },
            )
            try {
                val reconciled = client.reconcilePending(session2, pcId)
                assertEquals(1, reconciled.size)
                assertEquals(requestId, reconciled.single().requestId)
                assertEquals(pcChatId, reconciled.single().chatId)
                assertTrue(
                    reconciled.single().state == RequestOutcomeState.COMPLETED ||
                        reconciled.single().state == RequestOutcomeState.ACCEPTED,
                )

                // Engine STILL ran strictly once — ZERO second billable prompt!
                assertEquals(1, pcEngine.starts.get())
                val watched = client.watchedChats.value[pcChatId]
                assertTrue(watched != null)
                assertTrue(watched!!.messages.any { it.text.contains("finished while phone was offline") })

                // Merge a later legacy ChatSync page into Phone store -> STILL strictly one user + one assistant row!
                val pcPage = pcStore.page(0)
                phoneStore.merge(pcPage)
                val phoneHistory = phoneStore.messages(pcChatId).first()
                assertEquals("Live preview + ChatSync must converge to one user row and one assistant row", 2, phoneHistory.size)
                assertEquals("Run project check on PC", phoneHistory[0].text)
                assertEquals("PC answer finished while phone was offline", phoneHistory[1].text)

                // Re-submitting the exact same requestId with different prompt is rejected with CONFLICT.
                val conflictReply = session2.request(
                    NodeWireMessage.SubmitTurn(
                        requestId = requestId,
                        hostDeviceId = pcId,
                        chatId = pcChatId,
                        prompt = "Tampered prompt",
                        payloadHash = RequestLedger.payloadHash(pcId, pcChatId, "Tampered prompt"),
                    ),
                ) as NodeWireMessage.ErrorFrame
                assertEquals("CONFLICT", conflictReply.code)
                assertEquals(1, pcEngine.starts.get())

                // 6. Revoke START_RUNS access on PC -> next request is DENIED (never falls back to SSH).
                pcGrants.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS))
                val afterRevoke = client.submitTurn(
                    session = session2,
                    hostDeviceId = pcId,
                    chatId = pcChatId,
                    prompt = "Should be denied after revoke",
                )
                assertTrue(afterRevoke is RemoteSubmitResult.Denied)
                assertEquals(GrantDenialReason.MISSING_GRANT, (afterRevoke as RemoteSubmitResult.Denied).reason)
                assertEquals(1, pcEngine.starts.get())
            } finally {
                session2.close()
            }

            // 7. Send a local phone message again -> standalone local phone chat still works!
            phoneStore.append(ChatMessage(UUID.randomUUID().toString(), localChat.id, "user", "Local note after revoke", 200L))
            assertEquals(2, phoneStore.messages(localChat.id).first().size)
            assertEquals(1, pcEngine.starts.get())
        } finally {
            client.close()
            server.close()
            nodeServer.close()
            pcHost.close()
            pcNode.close()
            pcEngine.close()
            pcStore.close()
            phoneStore.close()
        }
    }

    @Test(timeout = 30_000)
    fun competingSendsSerializeUnknownOutcomeNeverReplaysAndGapRefreshesSnapshot() = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val allowedProject = tmp.newFolder("shared-project")

        val releaseTurn1 = CompletableDeferred<String>()
        val pcEngine = CountingPcEngine(gateTurn = { n -> if (n == 1) releaseTurn1 else null })
        val (pcNode, pcStore) = createReadyPcNode(tmp.newFolder("pc-node-2"), pcId, pcEngine)
        val phoneStore = JvmSessionStore(tmp.newFolder("phone-store-2"))

        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc2-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone2-grants.bin"), plainBox), phoneId)

        val pcLedgerFile = File(tmp.root, "pc2-ledger.json")
        val pcLedger = RequestLedger(pcLedgerFile)
        val phoneLedger = RequestLedger(File(tmp.root, "phone2-ledger.json"))
        val phoneBindings = ChatHostBindingStore(File(tmp.root, "phone2-bindings.json"), phoneId)

        val pcHost = DesktopNodeHost({ pcIdentity }, pcNode, pcGrants, pcLedger)
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            statusProvider = pcHost::statusSnapshot,
            onMessage = { s, env -> pcHost.handleMessage(s, env) },
        )
        val server = ChatSyncServer(tmp.newFolder("pc2-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)
        val client = RemoteNodeClient(phoneId, phoneLedger, phoneBindings, syncStore = phoneStore)

        try {
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            val phoneToPcToken = ChatLink.token()

            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(
                phoneId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS),
                allowedProjects = setOf(allowedProject.path),
                token = phoneToPcToken,
            )
            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            // Record an outbound request that NEVER reached the host (lost before acceptance).
            val lostReqId = "lost-before-host-${UUID.randomUUID()}"
            phoneLedger.recordOutboundBeforeSend(
                lostReqId,
                RequestLedger.payloadHash(pcId, null, "Lost prompt"),
                phoneId,
                pcId,
            )

            val session = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                onMessage = { s, env -> client.onIncomingEnvelope(s, env) },
            )
            try {
                // 1. Reconcile lost request -> Outcome unknown, NEVER replays!
                val reconciled = client.reconcilePending(session, pcId)
                assertEquals(RequestOutcomeState.OUTCOME_UNKNOWN, reconciled.single().state)
                assertTrue(reconciled.single().detail.contains("Outcome unknown"))
                assertEquals(0, pcEngine.starts.get())

                // 2. Competing sends (Android starts turn 1, PC UI queues turn 2 on the same chat) serialize cleanly!
                val accepted1 = client.submitTurn(
                    session = session,
                    hostDeviceId = pcId,
                    chatId = null,
                    prompt = "First turn from Android",
                    engine = EngineKind.CODEX,
                    projectPath = allowedProject.path,
                ) as RemoteSubmitResult.Accepted
                val chatId = accepted1.chatId
                val snap = client.watchChat(session, pcId, chatId)
                assertEquals(chatId, snap.chatId)

                withTimeout(5_000) {
                    pcNode.chat(chatId).first { it.summary?.status == ChatStatus.WORKING || it.summary?.status == ChatStatus.STARTING }
                }
                // Competing local PC UI submit while turn 1 is still active -> queues cleanly on PC.
                val localSubmit = pcNode.perform(
                    Submit("local-pc-turn-2", chatId, "Second turn from PC UI", delivery = dev.androidagent.node.Delivery.QUEUE),
                )
                assertTrue(localSubmit is dev.androidagent.node.IntentResult.Accepted)

                // Finish turn 1; turn 2 automatically runs after turn 1 via host queue.
                releaseTurn1.complete("Reply to Android turn 1")
                withTimeout(5_000) {
                    pcNode.chat(chatId).first { state ->
                        state.messages.any { it.text.contains("Reply to Android turn 1") } &&
                            state.messages.any { it.text.contains("Second turn from PC UI") } &&
                            state.messages.count { it.role == "assistant" } >= 2
                    }
                }
                assertEquals(2, pcEngine.starts.get())

                // 3. Simulate sequence gap & duplicate delta -> duplicate ignored, gap refreshes snapshot!
                val beforeGap = client.watchedChats.value[chatId]!!
                client.onIncomingEnvelope(
                    session,
                    dev.androidagent.core.NodeWireEnvelope(
                        seq = 10L,
                        message = NodeWireMessage.ChatDelta(
                            hostDeviceId = pcId,
                            chatId = chatId,
                            runSeq = beforeGap.lastSeq, // Duplicate seq -> must be ignored.
                            runStatus = "BOGUS_IGNORED",
                        ),
                    ),
                )
                assertFalse(client.watchedChats.value[chatId]?.runStatus == "BOGUS_IGNORED")

                client.onIncomingEnvelope(
                    session,
                    dev.androidagent.core.NodeWireEnvelope(
                        seq = 11L,
                        message = NodeWireMessage.ChatDelta(
                            hostDeviceId = pcId,
                            chatId = chatId,
                            runSeq = beforeGap.lastSeq + 50L, // Sequence gap -> triggers WatchChat snapshot refresh!
                            runStatus = "WORKING",
                        ),
                    ),
                )
                withTimeout(5_000) {
                    client.watchedChats.first { map ->
                        map[chatId]?.messages?.count { it.role == "assistant" } ?: 0 >= 2
                    }
                }

                // 4. Host restart after acceptance preserves ledger entry.
                val restartedLedger = RequestLedger(pcLedgerFile)
                assertEquals(chatId, restartedLedger.find(accepted1.requestId)?.chatId)
            } finally {
                session.close()
            }
        } finally {
            client.close()
            server.close()
            nodeServer.close()
            pcHost.close()
            pcNode.close()
            pcEngine.close()
            pcStore.close()
            phoneStore.close()
        }
    }
}
