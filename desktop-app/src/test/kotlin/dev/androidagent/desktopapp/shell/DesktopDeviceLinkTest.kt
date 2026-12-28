/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodeEngine
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.EnrollmentDecision
import dev.androidagent.remote.NodeEnrollmentClient
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The Windows wiring as the product builds it: [DesktopDeviceLink] beside a real node and the chat-sync
 * listener. A phone sets up live control, Settings shows it, and Unpair drops both pairings on this computer.
 */
class DesktopDeviceLinkTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private object IdleEngine : AgentEngine {
        override val events: Flow<EngineEvent> = emptyFlow()
        override suspend fun connect() = Unit
        override suspend fun account() = AccountStatus(signedIn = true, label = "test")
        override suspend fun login() = account()
        override suspend fun logout() = Unit
        override suspend fun models() = listOf("test-model")
        override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) =
            threadId ?: "thread"
        override suspend fun startTurn(threadId: String, prompt: String, images: List<File>) = "turn"
        override suspend fun steer(threadId: String, turnId: String, prompt: String) = Unit
        override suspend fun interrupt(threadId: String, turnId: String) = Unit
        override suspend fun answerTool(requestId: String, result: dev.androidagent.core.ToolResult) = Unit
        override suspend fun answerApproval(requestId: String, allow: Boolean) = Unit
        override suspend fun close() = Unit
    }

    @Test(timeout = 60_000)
    fun aPhoneSetUpOverChatSyncShowsInSettingsAndUnpairDropsBothPairings(): Unit = runBlocking {
        val pcId = UUID.randomUUID().toString()
        val root = tmp.newFolder("node")
        val store = JvmSessionStore(root)
        val node = LocalMikeNode(
            NodePlatform(
                info = NodeInfo(pcId, NodeKind.DESKTOP, "0.17.0", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
                dataRoot = root,
                sessions = store,
                meta = store,
                engines = mapOf(
                    EngineKind.CODEX to NodeEngine(IdleEngine, MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready", version = "t")), prepare = {}),
                ),
                secrets = plainBox,
                memory = UserMemoryStore(File(root, "memory")),
                closeWaitMillis = 500L,
            ),
        )
        withTimeout(5_000) { node.state.first { it.phase == NodePhase.READY } }

        val project = tmp.newFolder("project").canonicalPath
        val unpairAsked = AtomicInteger()
        val devices = DesktopDeviceLink(
            folder = tmp.newFolder("desktop"),
            box = plainBox,
            nodeId = pcId,
            version = "0.17.0",
            nodeName = { "Pc" },
            ask = { EnrollmentDecision(setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.START_RUNS), setOf(project)) },
            confirmUnpair = { unpairAsked.incrementAndGet(); true },
        )
        val sync = ChatSyncServer(
            tmp.newFolder("sync"),
            plainBox,
            store,
            port = 0,
            liveNodeServer = devices.attach(node),
            onDisconnectPhone = devices::dropAllPeers,
            enrollment = devices::enrollment,
        )
        devices.forgetSyncPairing = sync::forgetPhone
        try {
            val invite = sync.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val syncKey = ChatLink.token()
            ChatLink.connect("127.0.0.1", pin, sync.boundPort) { input, output, _ ->
                output.writeUTF("pair"); output.writeUTF(invite[4]); output.writeUTF(syncKey); output.flush()
                input.readUTF()
            }
            assertTrue("no paired node before live control is set up", devices.pairedNodes.value.isEmpty())

            val phoneId = UUID.randomUUID().toString()
            val phone = PeerIdentity(phoneId, "Pixel", PeerDeviceKind.PHONE, "0.17.0")
            val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone.bin"), plainBox), phoneId)
            val outcome = NodeEnrollmentClient.enroll(
                open = { ChatLink.openPinned("127.0.0.1", pin, sync.boundPort) },
                localIdentity = phone,
                syncKey = syncKey,
                tlsPin = pin,
                sharedGrants = setOf(NodeGrant.READ_DEVICE_STATUS),
                grantStore = phoneGrants,
            )
            assertTrue(outcome.detail, outcome.accepted)

            val session = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = sync.boundPort,
                pinnedCert = pin,
                localIdentity = phone,
                authToken = checkNotNull(phoneGrants.peer(pcId)?.outboundControlToken),
                grantStore = phoneGrants,
            )
            val shown = withTimeout(5_000) { devices.pairedNodes.first { nodes -> nodes.any { it.reachable } } }.single()
            assertEquals(phoneId, shown.id)
            assertEquals("Pixel", shown.name)
            assertEquals(NodeKind.PHONE, shown.kind)
            assertEquals("Direct", shown.route)
            assertEquals(listOf("Start runs", "Device status"), shown.sharedByThisDevice)
            assertEquals(listOf("Device status"), shown.usableOnPeer)
            assertEquals(listOf(project), shown.allowedProjects)

            // The phone reads the status the computer shares with it.
            val status = session.request(NodeWireMessage.StatusRequest(UUID.randomUUID().toString(), pcId))
            assertTrue("$status", status is NodeWireMessage.StatusResponse)

            // Turning live control off here closes the phone's link at once.
            devices.setLive(phoneId, false)
            withTimeout(5_000) { while (!session.isClosed) delay(20) }
            assertEquals("Live control off", devices.pairedNodes.first { it.single().statusNote.isNotEmpty() }.single().statusNote)

            devices.unpair(phoneId)
            assertEquals(1, unpairAsked.get())
            withTimeout(5_000) { devices.pairedNodes.first { it.isEmpty() } }
            assertTrue("the chat-sync pairing is gone too", !sync.paired.value)
        } finally {
            sync.close()
            devices.close()
            node.close()
        }
    }
}
