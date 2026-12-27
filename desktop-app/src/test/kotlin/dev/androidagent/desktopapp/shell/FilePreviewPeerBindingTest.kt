/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeFileTransferEndpoint
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.PreviewTunnelHost
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A transfer or preview tunnel answers only the peer that opened it, and each peer has a bounded number of
 * open transfers and tunnels. Two phones are linked to one PC so one can try to use the other's IDs.
 */
class FilePreviewPeerBindingTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    private class Rig(
        val pcId: String,
        val selected: File,
        val files: NodeFileTransferEndpoint,
        val preview: PreviewTunnelHost,
        val first: NodeMuxSession,
        val second: NodeMuxSession,
        val closeAll: () -> Unit,
    )

    private fun rig(approvedPort: Int = 1): Rig {
        val pcId = "pc-${UUID.randomUUID()}"
        val pc = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val selected = tmp.newFolder("selected-${UUID.randomUUID()}")
        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-${UUID.randomUUID()}.bin"), plainBox), pcId)
        val files = NodeFileTransferEndpoint({ pc }, pcGrants, allowedSelectedRoots = { setOf(selected.canonicalPath) })
        val preview = PreviewTunnelHost({ pc }, pcGrants, isApprovedRunPort = { run, port -> run == "run-1" && port == approvedPort })
        val server = NodeLinkServer(
            localIdentity = { pc },
            grantStore = pcGrants,
            onSessionClosed = { s, _ ->
                files.onSessionClosed(s.peerIdentity.deviceId)
                preview.onSessionClosed(s.peerIdentity.deviceId)
            },
            onMessage = { s, env ->
                files.handleMessage(s, env)
                preview.handleMessage(s, env)
            },
        )
        val sync = ChatSyncServer(tmp.newFolder(), plainBox, JvmSessionStore(tmp.newFolder()), port = 0, liveNodeServer = server)
        val pin = sync.invite("127.0.0.1").split(':')[3]
        fun phone(name: String): NodeMuxSession {
            val id = "phone-${UUID.randomUUID()}"
            val token = ChatLink.token()
            pcGrants.recordSyncOnlyPairing(id, name, PeerDeviceKind.PHONE, syncKey = ChatLink.token())
            pcGrants.confirmInboundControl(id, setOf(NodeGrant.FILE_TRANSFER, NodeGrant.PORT_FORWARDING), token = token)
            val grants = PeerGrantStore(SealedLinkFile(File(tmp.root, "$id.bin"), plainBox), id)
            grants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = ChatLink.token())
            grants.bindOutboundControl(pcId, token)
            return NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = sync.boundPort,
                pinnedCert = pin,
                localIdentity = PeerIdentity(id, name, PeerDeviceKind.PHONE, "0.17.0"),
                authToken = token,
                grantStore = grants,
            )
        }
        val first = phone("Mobile A")
        val second = phone("Mobile B")
        return Rig(pcId, selected, files, preview, first, second) {
            first.close("test-end")
            second.close("test-end")
            files.close()
            preview.close()
            server.close()
            sync.close()
        }
    }

    private fun init(pcId: String, root: File, name: String, bytes: ByteArray) = NodeWireMessage.FileTransferInit(
        requestId = UUID.randomUUID().toString(),
        targetDeviceId = pcId,
        direction = "PUSH",
        scope = "SELECTED",
        scopeRoot = root.path,
        relativePath = name,
        totalBytes = bytes.size.toLong(),
        sha256 = sha256(bytes),
    )

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test(timeout = 30_000)
    fun anotherPeerCannotFeedOrCommitATransfer(): Unit = runBlocking {
        val r = rig()
        try {
            val body = "only the first phone may write this".toByteArray()
            val ready = r.first.request(init(r.pcId, r.selected, "a.txt", body)) as NodeWireMessage.FileTransferReady
            assertTrue(ready.message, ready.accepted)

            // The second phone sends the right bytes and then tries to commit under the first phone's transfer ID.
            r.second.send(NodeWireMessage.FileChunk(ready.transferId, 0, Base64.getEncoder().encodeToString(body), eof = true))
            val stolen = r.second.request(NodeWireMessage.FileTransferDone(UUID.randomUUID().toString(), ready.transferId, ok = true))
            assertEquals("UNKNOWN_TRANSFER", (stolen as NodeWireMessage.FileTransferDone).errorCode)
            assertFalse(File(r.selected, "a.txt").exists())

            // The owner still completes its own transfer; the foreign chunk was never written into it.
            r.first.send(NodeWireMessage.FileChunk(ready.transferId, 0, Base64.getEncoder().encodeToString(body), eof = true))
            val done = r.first.request(NodeWireMessage.FileTransferDone(UUID.randomUUID().toString(), ready.transferId, ok = true))
            assertTrue((done as NodeWireMessage.FileTransferDone).ok)
            assertEquals(String(body), File(r.selected, "a.txt").readText())
        } finally {
            r.closeAll()
        }
    }

    @Test(timeout = 30_000)
    fun eachPeerHasABoundedNumberOfOpenTransfers(): Unit = runBlocking {
        val r = rig()
        try {
            val body = "x".toByteArray()
            repeat(NodeFileTransferEndpoint.MAX_ACTIVE_PER_PEER) { i ->
                val ready = r.first.request(init(r.pcId, r.selected, "f$i.txt", body)) as NodeWireMessage.FileTransferReady
                assertTrue(ready.accepted)
            }
            val refused = r.first.request(init(r.pcId, r.selected, "extra.txt", body)) as NodeWireMessage.FileTransferReady
            assertFalse(refused.accepted)
            assertEquals("TOO_MANY_TRANSFERS", refused.errorCode)
            // The limit is per peer: the other phone can still start one.
            val other = r.second.request(init(r.pcId, r.selected, "other.txt", body)) as NodeWireMessage.FileTransferReady
            assertTrue(other.accepted)
        } finally {
            r.closeAll()
        }
    }

    @Test(timeout = 30_000)
    fun tunnelsAreBoundToTheirOpenerAndBounded(): Unit = runBlocking {
        val r = rig(approvedPort = 45_871)
        try {
            fun open() = NodeWireMessage.PreviewOpen(UUID.randomUUID().toString(), r.pcId, "run-1", 45_871)
            val opened = r.first.request(open()) as NodeWireMessage.PreviewOpened
            assertTrue(opened.message, opened.accepted)

            // A close from the other phone is ignored; the tunnel stays open for its owner.
            r.second.send(NodeWireMessage.PreviewClose(tunnelId = opened.tunnelId, reason = "stolen"))
            r.second.request(NodeWireMessage.PreviewOpen(UUID.randomUUID().toString(), r.pcId, "run-1", 45_871))
            assertEquals(2, r.preview.activeTunnelCount())

            repeat(PreviewTunnelHost.MAX_TUNNELS_PER_PEER - 1) { assertTrue((r.first.request(open()) as NodeWireMessage.PreviewOpened).accepted) }
            val refused = r.first.request(open()) as NodeWireMessage.PreviewOpened
            assertFalse(refused.accepted)
            assertEquals("TOO_MANY_TUNNELS", refused.errorCode)

            // Its owner can close it: the first phone keeps all but one, the second phone keeps its one.
            r.first.send(NodeWireMessage.PreviewClose(tunnelId = opened.tunnelId, reason = "done"))
            val expected = (PreviewTunnelHost.MAX_TUNNELS_PER_PEER - 1) + 1
            val deadline = System.currentTimeMillis() + 5_000
            while (r.preview.activeTunnelCount() != expected && System.currentTimeMillis() < deadline) Thread.sleep(20)
            assertEquals(expected, r.preview.activeTunnelCount())
        } finally {
            r.closeAll()
        }
    }
}
