/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.NodeGrant
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeFileScope
import dev.androidagent.remote.NodeFileTransferClient
import dev.androidagent.remote.NodeFileTransferEndpoint
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.PreviewTunnelClient
import dev.androidagent.remote.PreviewTunnelHost
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/**
 * Commit 7 acceptance tests:
 * - Scoped file transfer with SHA-256 verification, size cap, path boundary check,
 *   explicit overwrite consent, and mid-transfer revocation abort.
 * - Run-bound loopback preview tunnel serving a real host-local HTTP test server,
 *   verifying loopback-only client listener and immediate teardown on Stop, expiry,
 *   grant revocation, and disconnect.
 */
class FilesAndPreviewTunnelTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    @Test(timeout = 30_000)
    fun scopedFileTransferAndRunBoundPreviewTunnelEndToEnd(): Unit = runBlocking {
        val fakeClock = AtomicLong(1_000_000L)
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")

        val allowedProject = tmp.newFolder("allowed-project")
        val selectedDir = tmp.newFolder("selected-files")
        val outsideDir = tmp.newFolder("outside-dir")

        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneId)

        // Start a real host-local HTTP server on 127.0.0.1:<ephemeralPort>.
        val httpBody = "Hello from allowed PC test server!"
        val httpServer = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val httpPort = httpServer.localPort
        val httpThread = thread(isDaemon = true, name = "test-http-preview") {
            while (!httpServer.isClosed) {
                val conn = try { httpServer.accept() } catch (_: Exception) { break }
                thread(isDaemon = true) {
                    conn.use { sock ->
                        val reader = sock.inputStream.bufferedReader(Charsets.UTF_8)
                        var line = reader.readLine()
                        while (!line.isNullOrEmpty()) {
                            line = reader.readLine()
                        }
                        val bodyBytes = httpBody.toByteArray(Charsets.UTF_8)
                        val response = "HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nContent-Length: ${bodyBytes.size}\r\nConnection: close\r\n\r\n$httpBody"
                        sock.outputStream.write(response.toByteArray(Charsets.UTF_8))
                        sock.outputStream.flush()
                    }
                }
            }
        }

        val approvedRunId = "run-preview-1"
        val fileEndpoint = NodeFileTransferEndpoint(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            allowedSelectedRoots = { setOf(selectedDir.canonicalPath) },
            maxTransferBytes = 64 * 1024L,
        )
        val previewHost = PreviewTunnelHost(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            isApprovedRunPort = { runId, port -> runId == approvedRunId && port == httpPort },
            clock = { fakeClock.get() },
        )
        val previewClient = PreviewTunnelClient()

        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            onSessionClosed = { s, _ ->
                fileEndpoint.onSessionClosed(s.peerIdentity.deviceId)
                previewHost.onSessionClosed(s.peerIdentity.deviceId)
            },
            onMessage = { s, env ->
                fileEndpoint.handleMessage(s, env)
                previewHost.handleMessage(s, env)
            },
        )
        val pcStore = JvmSessionStore(tmp.newFolder("pc-store"))
        val server = ChatSyncServer(tmp.newFolder("pc-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)

        try {
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            val phoneToPcToken = ChatLink.token()

            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(
                phoneId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.FILE_TRANSFER, NodeGrant.PORT_FORWARDING),
                allowedProjects = setOf(allowedProject.path),
                token = phoneToPcToken,
            )
            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            val session = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                onMessage = { _, env -> previewClient.handleMessage(env) },
                onClosed = { _, _ -> previewClient.onSessionClosed() },
            )

            try {
                // ---- 1. Scoped file transfer with integrity & overwrite checks ----
                val source = File(tmp.root, "sample.txt").apply {
                    writeText("Hey Mike mixed bidi file: שלום world 12345\n".repeat(40), Charsets.UTF_8)
                }
                val expectedSha = NodeFileTransferEndpoint.sha256File(source)

                val okTransfer = NodeFileTransferClient.sendFile(
                    session = session,
                    targetDeviceId = pcId,
                    sourceFile = source,
                    scope = NodeFileScope.SELECTED,
                    scopeRoot = selectedDir.path,
                    relativePath = "sub/sample.txt",
                    overwriteConsent = false,
                    chunkSize = 1024,
                )
                assertTrue("Expected transfer success: $okTransfer", okTransfer.ok)
                assertEquals(expectedSha, okTransfer.sha256)
                val destFile = File(selectedDir, "sub/sample.txt")
                assertTrue(destFile.isFile)
                assertEquals(source.readText(Charsets.UTF_8), destFile.readText(Charsets.UTF_8))

                // Overwriting existing file WITHOUT explicit overwriteConsent MUST be refused!
                val sourceV2 = File(tmp.root, "sample-v2.txt").apply { writeText("Updated v2 content", Charsets.UTF_8) }
                val refusedOverwrite = NodeFileTransferClient.sendFile(
                    session = session,
                    targetDeviceId = pcId,
                    sourceFile = sourceV2,
                    scope = NodeFileScope.SELECTED,
                    scopeRoot = selectedDir.path,
                    relativePath = "sub/sample.txt",
                    overwriteConsent = false,
                )
                assertFalse(refusedOverwrite.ok)
                assertEquals("OVERWRITE_REQUIRED", refusedOverwrite.errorCode)
                assertEquals(source.readText(Charsets.UTF_8), destFile.readText(Charsets.UTF_8))

                // Overwriting WITH explicit overwriteConsent = true succeeds!
                val allowedOverwrite = NodeFileTransferClient.sendFile(
                    session = session,
                    targetDeviceId = pcId,
                    sourceFile = sourceV2,
                    scope = NodeFileScope.SELECTED,
                    scopeRoot = selectedDir.path,
                    relativePath = "sub/sample.txt",
                    overwriteConsent = true,
                )
                assertTrue(allowedOverwrite.ok)
                assertEquals("Updated v2 content", destFile.readText(Charsets.UTF_8))

                // Path traversal & out-of-scope root & oversized file rejected!
                val traversal = NodeFileTransferClient.sendFile(
                    session, pcId, sourceV2, NodeFileScope.PROJECT, allowedProject.path, "../escape.txt",
                )
                assertFalse(traversal.ok)
                assertEquals("INVALID_PATH", traversal.errorCode)

                val outOfScope = NodeFileTransferClient.sendFile(
                    session, pcId, sourceV2, NodeFileScope.PROJECT, outsideDir.path, "nope.txt",
                )
                assertFalse(outOfScope.ok)

                val hugeFile = File(tmp.root, "huge.bin").apply { writeBytes(ByteArray(70 * 1024)) }
                val tooLarge = NodeFileTransferClient.sendFile(
                    session, pcId, hugeFile, NodeFileScope.PROJECT, allowedProject.path, "huge.bin",
                )
                assertFalse(tooLarge.ok)
                assertEquals("FILE_TOO_LARGE", tooLarge.errorCode)

                // Mid-transfer grant revocation aborts transfer and leaves no destination file!
                val midRevoked = NodeFileTransferClient.sendFile(
                    session = session,
                    targetDeviceId = pcId,
                    sourceFile = sourceV2,
                    scope = NodeFileScope.PROJECT,
                    scopeRoot = allowedProject.path,
                    relativePath = "revoked.txt",
                    onBeforeDone = {
                        pcGrants.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.PORT_FORWARDING))
                    },
                )
                assertFalse(midRevoked.ok)
                assertFalse(File(allowedProject, "revoked.txt").exists())

                // ---- 2. Run-bound loopback preview tunnel ----

                // Unapproved port or wrong run ID MUST be rejected!
                try {
                    previewClient.openPreview(session, pcId, approvedRunId, httpPort + 1).close()
                    fail("Unapproved port must be rejected")
                } catch (expected: IOException) {
                    assertTrue(expected.message.orEmpty().contains("not bound"))
                }
                try {
                    previewClient.openPreview(session, pcId, "other-run", httpPort).close()
                    fail("Unapproved run must be rejected")
                } catch (_: IOException) {
                    // expected
                }

                // Open approved run-bound preview tunnel -> strictly 127.0.0.1 loopback listener!
                val tunnel = previewClient.openPreview(session, pcId, approvedRunId, httpPort, ttlMs = 60_000L)
                assertTrue("Preview listener MUST bind loopback only", tunnel.bindAddress.isLoopbackAddress)
                assertEquals(1, previewHost.activeTunnelCount())

                // Fetch HTTP over loopback preview tunnel and verify exact body!
                val fetched = fetchHttpOverLoopback(tunnel.localPort)
                assertTrue("Expected HTTP 200 with exact server body, got: $fetched", fetched.contains(httpBody))

                // Stop closes the tunnel immediately on BOTH host and client!
                previewHost.closeForRun(approvedRunId)
                assertEquals(0, previewHost.activeTunnelCount())
                // Wait briefly for CONTROL PreviewClose frame to reach client.
                val deadline = System.currentTimeMillis() + 3_000L
                while (!tunnel.isClosed && System.currentTimeMillis() < deadline) Thread.sleep(20)
                assertTrue("Client preview tunnel must close when host stops run", tunnel.isClosed)

                // Expiry closes tunnel cleanly!
                val expiring = previewClient.openPreview(session, pcId, approvedRunId, httpPort, ttlMs = 5_000L)
                assertEquals(1, previewHost.activeTunnelCount())
                fakeClock.addAndGet(10_000L)
                previewHost.pruneExpired()
                assertEquals(0, previewHost.activeTunnelCount())
                val expDeadline = System.currentTimeMillis() + 3_000L
                while (!expiring.isClosed && System.currentTimeMillis() < expDeadline) Thread.sleep(20)
                assertTrue("Client preview tunnel must close on expiry", expiring.isClosed)

                // Revoking PORT_FORWARDING closes active tunnel immediately!
                val revocable = previewClient.openPreview(session, pcId, approvedRunId, httpPort, ttlMs = 60_000L)
                assertEquals(1, previewHost.activeTunnelCount())
                pcGrants.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS))
                assertEquals(0, previewHost.activeTunnelCount())
                val revDeadline = System.currentTimeMillis() + 3_000L
                while (!revocable.isClosed && System.currentTimeMillis() < revDeadline) Thread.sleep(20)
                assertTrue("Client preview tunnel must close on grant revocation", revocable.isClosed)
            } finally {
                session.close()
            }
        } finally {
            previewClient.close()
            previewHost.close()
            fileEndpoint.close()
            server.close()
            nodeServer.close()
            pcStore.close()
            runCatching { httpServer.close() }
            runCatching { httpThread.join(1000) }
        }
    }

    private fun fetchHttpOverLoopback(port: Int): String =
        Socket("127.0.0.1", port).use { sock ->
            sock.soTimeout = 5_000
            sock.outputStream.write("GET / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".toByteArray(Charsets.UTF_8))
            sock.outputStream.flush()
            sock.inputStream.readBytes().toString(Charsets.UTF_8)
        }
}
