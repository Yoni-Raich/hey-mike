/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentCoordinator
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentRuns
import dev.androidagent.core.ApprovalCoordinator
import dev.androidagent.core.ApprovalResolutionStatus
import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.SessionRunQueue
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.PhoneNodeHost
import dev.androidagent.remote.RemoteSubmitResult
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Commit 5 acceptance tests:
 * Windows follows and controls an allowed phone run back over the phone's outbound `mike-node/1`
 * TLSv1.3 link. Proves:
 * - Racing two approvals (phone vs PC) resolves strictly once.
 * - Local-only send confirmations reject remote PC answers (`LOCAL_ONLY`).
 * - Expired approvals and mismatched action hashes are rejected.
 * - Disconnecting during Stop shows "Stop not confirmed" until reconnect confirms `STOPPED`.
 * - A delayed Stop for an older run ID is rejected (`STALE_RUN`) without cancelling a newer run.
 * - Offline phone reports "Open Mike on your phone".
 */
class PhoneHostAndSharedControlsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private object EmptyTools : DeviceToolGateway {
        override val definitions: List<ToolDefinition> = emptyList()
        override fun beginRun(runId: String, workspace: File) = Unit
        override fun revoke() = Unit
        override fun needsControl(name: String): Boolean = false
        override suspend fun invoke(name: String, arguments: JsonObject): ToolResult = ToolResult("ok")
        override suspend fun cancel() = Unit
    }

    private object NoOpOverlay : ControlOverlay {
        override suspend fun show(status: String) = Unit
        override fun update(status: String) = Unit
        override fun hide() = Unit
    }

    private class ControllablePhoneEngine(
        private val onTurn: suspend (turnNum: Int, threadId: String, turnId: String, prompt: String, emit: suspend (EngineEvent) -> Unit) -> Unit,
    ) : AgentEngine {
        val starts = AtomicInteger(0)
        val approvalAnswers = AtomicInteger(0)
        val approvalWaiters = java.util.concurrent.ConcurrentHashMap<String, CompletableDeferred<Boolean>>()
        val interrupts = AtomicInteger(0)
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val eventFlow = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64)
        override val events: Flow<EngineEvent> = eventFlow.asSharedFlow()

        override suspend fun connect() = Unit
        override suspend fun account(): AccountStatus = AccountStatus(signedIn = true, label = "phone@test.local")
        override suspend fun login(): AccountStatus = account()
        override suspend fun logout() = Unit
        override suspend fun models(): List<String> = listOf("gpt-5.4")
        override suspend fun openSession(
            workspace: File,
            threadId: String?,
            model: String?,
            tools: List<ToolDefinition>,
        ): String = threadId ?: "phone-thread-${UUID.randomUUID()}"

        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String {
            val n = starts.incrementAndGet()
            val turnId = "phone-turn-$n"
            scope.launch {
                eventFlow.emit(EngineEvent.TurnStarted(threadId, turnId))
                onTurn(n, threadId, turnId, prompt) { eventFlow.emit(it) }
            }
            return turnId
        }

        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit

        override suspend fun interrupt(threadId: String, turnId: String) {
            interrupts.incrementAndGet()
            eventFlow.emit(EngineEvent.TurnFinished("interrupted", threadId = threadId, turnId = turnId))
        }

        override suspend fun answerTool(requestId: String, result: ToolResult) = Unit

        override suspend fun answerApproval(requestId: String, allow: Boolean) {
            approvalAnswers.incrementAndGet()
            approvalWaiters[requestId]?.complete(allow)
        }

        override suspend fun close() {
            scope.cancel()
        }
    }

    @Test(timeout = 30_000)
    fun windowsFollowsPhoneRunRacesApprovalsRejectsLocalOnlyAndExpired(): Unit = runBlocking {
        val fakeClock = AtomicLong(1_000_000L)
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")

        val phoneStore = JvmSessionStore(tmp.newFolder("phone-store"))
        val pcStore = JvmSessionStore(tmp.newFolder("pc-store"))
        val phoneScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        lateinit var phoneEngine: ControllablePhoneEngine
        phoneEngine = ControllablePhoneEngine { turnNum, threadId, turnId, _, emit ->
            when (turnNum) {
                1 -> {
                    // Normal approval: race local phone vs remote PC.
                    val reqId = "apr-race-1"
                    val waiter = CompletableDeferred<Boolean>()
                    phoneEngine.approvalWaiters[reqId] = waiter
                    emit(
                        EngineEvent.Approval(
                            requestId = reqId,
                            method = "commandExecution/requestApproval",
                            details = buildJsonObject {
                                put("title", "Run action on Mobile")
                                put("command", "echo hello")
                            },
                            threadId = threadId,
                            turnId = turnId,
                        ),
                    )
                    val allowed = waiter.await()
                    val text = if (allowed) "Approved action completed" else "Action denied"
                    emit(EngineEvent.TextDelta(text, threadId, turnId, "item-1"))
                    emit(EngineEvent.MessageCompleted(text, threadId, turnId, "item-1"))
                    emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turnId))
                }
                2 -> {
                    // Local-only send confirmation: remote PC MUST get LOCAL_ONLY; local phone can approve.
                    val reqId = "apr-local-only-2"
                    val waiter = CompletableDeferred<Boolean>()
                    phoneEngine.approvalWaiters[reqId] = waiter
                    emit(
                        EngineEvent.Approval(
                            requestId = reqId,
                            method = "send_confirmation",
                            details = buildJsonObject {
                                put("title", "Send SMS on Mobile")
                                put("summary", "Confirm sending message")
                                put("sendConfirmation", true)
                            },
                            threadId = threadId,
                            turnId = turnId,
                        ),
                    )
                    waiter.await()
                    emit(EngineEvent.TextDelta("Sent after local confirmation", threadId, turnId, "item-2"))
                    emit(EngineEvent.MessageCompleted("Sent after local confirmation", threadId, turnId, "item-2"))
                    emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turnId))
                }
                else -> {
                    // Expired approval test.
                    val reqId = "apr-expire-3"
                    val waiter = CompletableDeferred<Boolean>()
                    phoneEngine.approvalWaiters[reqId] = waiter
                    emit(
                        EngineEvent.Approval(
                            requestId = reqId,
                            method = "commandExecution/requestApproval",
                            details = buildJsonObject { put("title", "Expiring approval") },
                            threadId = threadId,
                            turnId = turnId,
                        ),
                    )
                    waiter.await()
                    emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turnId))
                }
            }
        }

        val runs = AgentRuns(phoneScope, phoneEngine) { share ->
            AgentCoordinator(phoneScope, phoneEngine, phoneStore, EmptyTools, NoOpOverlay, share = share)
        }
        val queue = SessionRunQueue(phoneScope, runs, phoneStore)

        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneId)
        val phoneHost = PhoneNodeHost(
            localIdentity = { phoneIdentity },
            runs = runs,
            queue = queue,
            sessions = phoneStore,
            grantStore = phoneGrants,
            ledger = RequestLedger(File(tmp.root, "phone-ledger.json")),
            approvals = ApprovalCoordinator(clock = { fakeClock.get() }),
            clock = { fakeClock.get() },
        )

        val pcLedger = RequestLedger(File(tmp.root, "pc-ledger.json"))
        val pcBindings = ChatHostBindingStore(File(tmp.root, "pc-bindings.json"), pcId)
        lateinit var pcPeerClient: DesktopPhonePeerClient
        val serverReady = CompletableDeferred<Unit>()
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            onSessionReady = { serverReady.complete(Unit) },
            onMessage = { s, env -> pcPeerClient.onIncomingEnvelope(s, env) },
        )
        pcPeerClient = DesktopPhonePeerClient(pcId, nodeServer, pcLedger, pcBindings, syncStore = pcStore)
        val server = ChatSyncServer(tmp.newFolder("pc-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)

        try {
            // Before phone connects, PC reports "Open Mike on your phone".
            assertEquals(DesktopPhonePeerClient.OPEN_MIKE_ON_PHONE, pcPeerClient.reachabilityNotice(phoneId))

            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            val phoneToPcToken = ChatLink.token()
            val pcToPhoneToken = ChatLink.token()

            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS), token = phoneToPcToken)
            pcGrants.bindOutboundControl(phoneId, pcToPhoneToken)

            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.confirmInboundControl(
                pcId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS, NodeGrant.ANSWER_APPROVALS),
                token = pcToPhoneToken,
            )
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            val phoneSession = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                statusProvider = phoneHost::statusSnapshot,
                onMessage = { s, env -> phoneHost.handleMessage(s, env) },
            )
            try {
                withTimeout(5_000) { serverReady.await() }
                assertEquals("Connected", pcPeerClient.reachabilityNotice(phoneId))

                // 1. Windows submits and watches a phone run; approval appears on PC.
                val accepted1 = pcPeerClient.submitPhoneTurn(phoneId, null, "Run task 1 on phone") as RemoteSubmitResult.Accepted
                val chatId = accepted1.chatId
                pcPeerClient.watchPhoneChat(phoneId, chatId)
                val approval1 = withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { it[chatId]?.pendingApproval?.approvalId == "apr-race-1" }[chatId]!!.pendingApproval!!
                }

                // Wrong actionHash MUST be rejected with MISMATCH while keeping approval pending.
                val mismatch = pcPeerClient.answerPhoneApproval(
                    phoneId,
                    approval1.copy(actionHash = "tampered-hash"),
                    approved = true,
                ) as NodeWireMessage.ApprovalReply
                assertEquals("MISMATCH", mismatch.status)
                assertEquals(0, phoneEngine.approvalAnswers.get())

                // 2. Race local phone screen approval vs remote PC approval simultaneously!
                val remoteDeferred = async(Dispatchers.IO) {
                    pcPeerClient.answerPhoneApproval(phoneId, approval1, approved = true) as NodeWireMessage.ApprovalReply
                }
                val localDeferred = async(Dispatchers.IO) {
                    phoneHost.answerApprovalLocally(
                        approvalId = approval1.approvalId,
                        chatId = approval1.chatId,
                        runId = approval1.runId,
                        actionHash = approval1.actionHash,
                        approved = true,
                    )
                }
                val remoteRes = remoteDeferred.await()
                val localRes = localDeferred.await()
                val winnerCount = listOf(
                    remoteRes.status == "RESOLVED",
                    localRes.status == ApprovalResolutionStatus.RESOLVED,
                ).count { it }
                val loserCount = listOf(
                    remoteRes.status == "ALREADY_RESOLVED",
                    localRes.status == ApprovalResolutionStatus.ALREADY_RESOLVED,
                ).count { it }
                assertEquals("Strictly ONE screen must win the approval race", 1, winnerCount)
                assertEquals("The losing screen must receive ALREADY_RESOLVED", 1, loserCount)
                // Resolution schedules delivery. The engine emits this message only after receiving the answer.
                withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { view ->
                        view[chatId]?.messages?.any { it.text.contains("Approved action completed") } == true
                    }
                }

                assertEquals("Underlying phone engine must receive strictly ONE approval answer", 1, phoneEngine.approvalAnswers.get())

                // 3. Local-only send confirmation: remote PC gets LOCAL_ONLY, local phone succeeds!
                pcPeerClient.submitPhoneTurn(phoneId, chatId, "Run send confirmation task") as RemoteSubmitResult.Accepted
                val approval2 = withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { it[chatId]?.pendingApproval?.approvalId == "apr-local-only-2" }[chatId]!!.pendingApproval!!
                }
                assertTrue(approval2.localOnly)
                val remoteLocalOnly = pcPeerClient.answerPhoneApproval(phoneId, approval2, approved = true) as NodeWireMessage.ApprovalReply
                assertEquals("LOCAL_ONLY", remoteLocalOnly.status)
                assertEquals(1, phoneEngine.approvalAnswers.get())

                // Phone local screen CAN approve it!
                val localConfirm = phoneHost.answerApprovalLocally(
                    approval2.approvalId, approval2.chatId, approval2.runId, approval2.actionHash, approved = true,
                )
                assertEquals(ApprovalResolutionStatus.RESOLVED, localConfirm.status)
                withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { view ->
                        view[chatId]?.messages?.any { it.text.contains("Sent after local confirmation") } == true
                    }
                }
                assertEquals(2, phoneEngine.approvalAnswers.get())

                // 4. Expired approval is rejected with EXPIRED.
                pcPeerClient.submitPhoneTurn(phoneId, chatId, "Run expiring task") as RemoteSubmitResult.Accepted
                val approval3 = withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { it[chatId]?.pendingApproval?.approvalId == "apr-expire-3" }[chatId]!!.pendingApproval!!
                }
                fakeClock.addAndGet(PhoneNodeHost.APPROVAL_TTL_MS + 10_000L)
                val expiredReply = pcPeerClient.answerPhoneApproval(phoneId, approval3, approved = true) as NodeWireMessage.ApprovalReply
                assertEquals("EXPIRED", expiredReply.status)
                assertEquals(2, phoneEngine.approvalAnswers.get())

                // Stop expiring run cleanly.
                runs.stop(chatId)
                phoneEngine.approvalWaiters["apr-expire-3"]?.complete(false)
            } finally {
                phoneSession.close()
            }
        } finally {
            pcPeerClient.close()
            server.close()
            nodeServer.close()
            phoneHost.close()
            phoneScope.cancel()
            phoneEngine.close()
            phoneStore.close()
            pcStore.close()
        }
    }

    @Test(timeout = 30_000)
    fun disconnectDuringStopShowsStopNotConfirmedAndStaleStopDoesNotCancelNewerRun(): Unit = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")

        val phoneStore = JvmSessionStore(tmp.newFolder("phone-stop-store"))
        val pcStore = JvmSessionStore(tmp.newFolder("pc-stop-store"))
        val phoneScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        val turn1Hold = CompletableDeferred<Unit>()
        val turn2Gate = CompletableDeferred<String>()
        val phoneEngine = ControllablePhoneEngine { turnNum, threadId, turnId, _, emit ->
            if (turnNum == 1) {
                turn1Hold.await()
            } else {
                val reply = turn2Gate.await()
                emit(EngineEvent.TextDelta(reply, threadId, turnId, "item-2"))
                emit(EngineEvent.MessageCompleted(reply, threadId, turnId, "item-2"))
                emit(EngineEvent.TurnFinished("completed", threadId = threadId, turnId = turnId))
            }
        }
        val runs = AgentRuns(phoneScope, phoneEngine) { share ->
            AgentCoordinator(phoneScope, phoneEngine, phoneStore, EmptyTools, NoOpOverlay, share = share)
        }
        val queue = SessionRunQueue(phoneScope, runs, phoneStore)

        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-stop-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-stop-grants.bin"), plainBox), phoneId)
        val phoneHost = PhoneNodeHost(
            localIdentity = { phoneIdentity },
            runs = runs,
            queue = queue,
            sessions = phoneStore,
            grantStore = phoneGrants,
            ledger = RequestLedger(File(tmp.root, "phone-stop-ledger.json")),
        )

        val pcLedger = RequestLedger(File(tmp.root, "pc-stop-ledger.json"))
        val pcBindings = ChatHostBindingStore(File(tmp.root, "pc-stop-bindings.json"), pcId)
        lateinit var pcPeerClient: DesktopPhonePeerClient
        var sessionCounter = 0
        val ready1 = CompletableDeferred<Unit>()
        val ready2 = CompletableDeferred<Unit>()
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            onSessionReady = {
                if (++sessionCounter == 1) ready1.complete(Unit) else ready2.complete(Unit)
            },
            onMessage = { s, env -> pcPeerClient.onIncomingEnvelope(s, env) },
        )
        pcPeerClient = DesktopPhonePeerClient(pcId, nodeServer, pcLedger, pcBindings, syncStore = pcStore)
        val server = ChatSyncServer(tmp.newFolder("pc-stop-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)

        try {
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            val phoneToPcToken = ChatLink.token()
            val pcToPhoneToken = ChatLink.token()

            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS), token = phoneToPcToken)
            pcGrants.bindOutboundControl(phoneId, pcToPhoneToken)

            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.confirmInboundControl(
                pcId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.VIEW_CHATS, NodeGrant.START_RUNS, NodeGrant.ANSWER_APPROVALS),
                token = pcToPhoneToken,
            )
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            val session1 = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                statusProvider = phoneHost::statusSnapshot,
                onMessage = { s, env -> phoneHost.handleMessage(s, env) },
            )
            withTimeout(5_000) { ready1.await() }

            // Start run 1 on phone from PC.
            val run1 = pcPeerClient.submitPhoneTurn(phoneId, null, "Long phone run 1") as RemoteSubmitResult.Accepted
            val chatId = run1.chatId
            pcPeerClient.watchPhoneChat(phoneId, chatId)
            withTimeout(5_000) { runs.sessionStates.first { it[chatId]?.active == true } }

            // 1. Disconnect during Stop: drop link right before StopReply crosses the wire!
            phoneHost.onBeforeStopReply = { live, _ -> live.close("drop-during-stop") }
            val stop1 = pcPeerClient.stopPhoneRun(phoneId, chatId, run1.runId)
            assertFalse("Stop must remain unconfirmed when link drops before reply", stop1.confirmed)
            assertTrue(stop1.detail.contains("Stop not confirmed"))
            // The phone may report the end of run 1 just before the link drops. Only that clears the mark.
            pcPeerClient.watchedChats.value.getValue(chatId).let { view ->
                assertTrue("shown: $view", view.stopUnconfirmed || view.runStatus in setOf("STOPPED", "IDLE"))
            }

            // Meanwhile phone STILL stopped run 1 locally!
            withTimeout(5_000) { runs.sessionStates.first { it[chatId]?.active != true } }
            assertEquals(1, phoneEngine.interrupts.get())
            phoneHost.onBeforeStopReply = null

            // Reconnect phone -> WatchChat confirms run 1 is STOPPED and clears stopUnconfirmed.
            val session2 = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                statusProvider = phoneHost::statusSnapshot,
                onMessage = { s, env -> phoneHost.handleMessage(s, env) },
            )
            try {
                withTimeout(5_000) { ready2.await() }
                val afterReconnect = pcPeerClient.watchPhoneChat(phoneId, chatId)
                assertFalse(afterReconnect.stopUnconfirmed)

                // 2. Start run 2 on the same chat, then send a delayed Stop targeting run1.runId -> MUST be rejected (STALE_RUN)!
                val run2 = pcPeerClient.submitPhoneTurn(phoneId, chatId, "New phone run 2") as RemoteSubmitResult.Accepted
                assertNotEquals(run1.runId, run2.runId)
                withTimeout(5_000) { runs.sessionStates.first { it[chatId]?.active == true } }

                val staleStop = pcPeerClient.stopPhoneRun(phoneId, chatId, run1.runId)
                assertFalse(staleStop.confirmed)
                assertEquals("STALE_RUN", staleStop.state)
                assertEquals("Stale Stop must NOT interrupt run 2", 1, phoneEngine.interrupts.get())

                // Run 2 finishes cleanly!
                turn2Gate.complete("Run 2 survived stale Stop")
                withTimeout(5_000) {
                    pcPeerClient.watchedChats.first { view ->
                        view[chatId]?.messages?.any { it.text.contains("Run 2 survived stale Stop") } == true
                    }
                }

                // 3. Revoking phone START_RUNS grant denies further PC submissions.
                phoneGrants.updateGrants(pcId, setOf(NodeGrant.READ_DEVICE_STATUS))
                val denied = pcPeerClient.submitPhoneTurn(phoneId, chatId, "After revoke")
                assertTrue(denied is RemoteSubmitResult.Denied)
                assertEquals(GrantDenialReason.MISSING_GRANT, (denied as RemoteSubmitResult.Denied).reason)
            } finally {
                session2.close()
                session1.close()
            }
        } finally {
            turn1Hold.complete(Unit)
            pcPeerClient.close()
            server.close()
            nodeServer.close()
            phoneHost.close()
            phoneScope.cancel()
            phoneEngine.close()
            phoneStore.close()
            pcStore.close()
        }
    }
}
