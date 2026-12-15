/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PairedNode
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.LocalNodeStatusSnapshot
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkRejectedException
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID

/**
 * Commit 3 acceptance test: real TLSv1.3 `ChatSyncServer` serving both legacy `mike-chat-sync/1`
 * and live `mike-node/1` on the same listener. Proves Phone sees Pc, Pc sees Mobile in `NodeState.nodes`,
 * both read allowed status, legacy sync keeps working, sync-only keys and a third device are rejected,
 * and turning off the local live switch closes live channels while keeping legacy sync intact.
 */
class LiveNodeLinkIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    @Test(timeout = 25_000)
    fun phoneAndPcSeeEachOtherReadStatusAndRejectSyncKeyAndThirdDevice() = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val intruderId = "phone-${UUID.randomUUID()}"

        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val intruderIdentity = PeerIdentity(intruderId, "Other Phone", PeerDeviceKind.PHONE, "0.17.0")

        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneId)

        val serverSessionReady = CompletableDeferred<NodeMuxSession>()
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            statusProvider = { LocalNodeStatusSnapshot(identity = pcIdentity, activeRuns = 0) },
            onSessionReady = { serverSessionReady.complete(it) },
        )

        val pairedNodesFlow = MutableStateFlow<List<PairedNode>>(emptyList())
        val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        bridgeScope.launch {
            combine(pcGrants.state, nodeServer.connectedPeers) { state, connected ->
                state.peers.map { record ->
                    PairedNode(
                        id = record.peerDeviceId,
                        name = record.displayName,
                        kind = if (record.kind == PeerDeviceKind.PHONE) NodeKind.PHONE else NodeKind.DESKTOP,
                        reachable = record.peerDeviceId in connected,
                    )
                }
            }.collect { pairedNodesFlow.value = it }
        }

        val pcDataRoot = tmp.newFolder("pc-node")
        val desktopStore = JvmSessionStore(pcDataRoot)
        val phoneStore = JvmSessionStore(tmp.newFolder("phone-store"))
        val desktopNode = LocalMikeNode(
            NodePlatform(
                info = NodeInfo(pcId, NodeKind.DESKTOP, "0.17.0", CONTRACT_VERSION, emptySet()),
                dataRoot = pcDataRoot,
                sessions = desktopStore,
                meta = desktopStore,
                engines = emptyMap(),
                secrets = plainBox,
                memory = dev.androidagent.core.UserMemoryStore(tmp.newFolder("pc-memory")),
                pairedNodes = pairedNodesFlow,
                closeWaitMillis = 500L,
            ),
        )
        val server = ChatSyncServer(
            folder = tmp.newFolder("pc-sync"),
            box = plainBox,
            store = desktopStore,
            port = 0,
            liveNodeServer = nodeServer,
        )

        try {
            withTimeout(5_000) { desktopNode.state.first { it.phase == NodePhase.READY } }
            assertTrue("Unpaired standalone PC starts with no paired nodes", desktopNode.state.value.nodes.isEmpty())

            // 1. Legacy QR pairing + chat sync on the same TLS port.
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val ticket = invite[4]
            val port = server.boundPort
            val syncKey = ChatLink.token()

            val pairedPcName = ChatLink.connect("127.0.0.1", pin, port) { input, output, _ ->
                output.writeUTF("pair")
                output.writeUTF(ticket)
                output.writeUTF(syncKey)
                output.flush()
                input.readUTF()
            }
            assertTrue(pairedPcName.isNotBlank())

            val chat = phoneStore.createSession()
            val legacyMessage = ChatMessage(UUID.randomUUID().toString(), chat.id, "user", "Hello from legacy sync", 100L)
            phoneStore.append(legacyMessage)
            val firstPage = phoneStore.page(0)
            ChatLink.connect("127.0.0.1", pin, port) { input, output, edits ->
                output.writeUTF("sync")
                output.writeUTF(syncKey)
                output.writeLong(0L)
                ChatLink.send(output, firstPage, edits)
                ChatLink.receive(input)
            }
            assertEquals(listOf(legacyMessage), desktopStore.messages(chat.id).first())

            // Record sync-only pairing on both devices.
            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)

            // 2. Sync-only key is REJECTED on mike-node/1.
            try {
                NodeLinkClient.connectDirect(
                    host = "127.0.0.1",
                    port = port,
                    pinnedCert = pin,
                    localIdentity = phoneIdentity,
                    authToken = syncKey,
                    grantStore = phoneGrants,
                ).close()
                fail("Sync-only key must be rejected on mike-node/1")
            } catch (rejected: NodeLinkRejectedException) {
                assertEquals(GrantDenialReason.SYNC_KEY_ONLY, rejected.reason)
            }

            // 3. Confirm separate directional control credentials.
            val phoneToPcToken = ChatLink.token()
            val pcToPhoneToken = ChatLink.token()
            pcGrants.confirmInboundControl(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS), token = phoneToPcToken)
            pcGrants.bindOutboundControl(phoneId, pcToPhoneToken)
            phoneGrants.confirmInboundControl(pcId, setOf(NodeGrant.READ_DEVICE_STATUS), token = pcToPhoneToken)
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            // 4. Third device is REJECTED on mike-node/1.
            try {
                NodeLinkClient.connectDirect(
                    host = "127.0.0.1",
                    port = port,
                    pinnedCert = pin,
                    localIdentity = intruderIdentity,
                    authToken = phoneToPcToken,
                    grantStore = phoneGrants,
                ).close()
                fail("Third device must be rejected")
            } catch (rejected: NodeLinkRejectedException) {
                assertEquals(GrantDenialReason.THIRD_DEVICE_REJECTED, rejected.reason)
            }

            // 5. Authorized phone connects outbound; Phone sees Pc, Pc sees Mobile in NodeState.nodes.
            val phoneSession = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                statusProvider = { LocalNodeStatusSnapshot(identity = phoneIdentity, batteryPercent = 91, charging = false) },
            )
            try {
                assertEquals("Pc", phoneSession.peerIdentity.displayName)
                assertTrue(phoneSession.peerAuthorizedLocally)

                val nodesOnPc = withTimeout(5_000) {
                    desktopNode.state.first { state -> state.nodes.any { it.id == phoneId && it.reachable } }.nodes
                }
                assertEquals("Mobile", nodesOnPc.single().name)
                assertEquals(NodeKind.PHONE, nodesOnPc.single().kind)
                assertTrue(nodesOnPc.single().reachable)

                // Phone -> PC status succeeds.
                val pcStatus = phoneSession.request(
                    NodeWireMessage.StatusRequest("st-1", pcId),
                ) as NodeWireMessage.StatusResponse
                assertEquals("Pc", pcStatus.identity.displayName)

                // PC -> Phone status succeeds back over the same outbound link.
                val pcSession = withTimeout(5_000) { serverSessionReady.await() }
                val phoneStatus = pcSession.request(
                    NodeWireMessage.StatusRequest("st-2", phoneId),
                ) as NodeWireMessage.StatusResponse
                assertEquals("Mobile", phoneStatus.identity.displayName)
                assertEquals(91, phoneStatus.batteryPercent)

                // 6. Turning PC's local live switch OFF closes the live channel, marks Mobile unreachable,
                //    AND preserves legacy mike-chat-sync/1!
                pcGrants.setLiveChannelEnabled(false)
                assertTrue(phoneSession.awaitClosed(5_000))
                val afterDisable = withTimeout(5_000) {
                    desktopNode.state.first { state -> state.nodes.any { it.id == phoneId && !it.reachable } }.nodes
                }
                assertFalse(afterDisable.single().reachable)

                // Legacy chat sync STILL works after live channel is disabled.
                val secondMsg = ChatMessage(UUID.randomUUID().toString(), chat.id, "user", "Still syncing", 200L)
                phoneStore.append(secondMsg)
                val secondPage = phoneStore.page(0)
                ChatLink.connect("127.0.0.1", pin, port) { input, output, edits ->
                    output.writeUTF("sync")
                    output.writeUTF(syncKey)
                    output.writeLong(0L)
                    ChatLink.send(output, secondPage, edits)
                    ChatLink.receive(input)
                }
                assertEquals(listOf(legacyMessage, secondMsg), desktopStore.messages(chat.id).first())
            } finally {
                phoneSession.close()
            }
        } finally {
            server.close()
            nodeServer.close()
            desktopNode.close()
            bridgeScope.cancel()
            desktopStore.close()
            phoneStore.close()
        }
    }
}
