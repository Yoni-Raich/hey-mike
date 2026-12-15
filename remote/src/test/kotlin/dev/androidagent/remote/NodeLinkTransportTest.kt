/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import org.apache.sshd.server.shell.ProcessShellCommandFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import kotlin.concurrent.thread

class NodeLinkTransportTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    @Test(timeout = 15_000)
    fun controlFramesOvertakeQueuedDataFrames() = runBlocking {
        val aToBOut = PipedOutputStream()
        val aToBIn = PipedInputStream(aToBOut, 64 * 1024)
        val bToAOut = PipedOutputStream()
        val bToAIn = PipedInputStream(bToAOut, 64 * 1024)

        val received = CopyOnWriteArrayList<NodeWireMessage>()
        val allReceived = CountDownLatch(6)

        val phoneId = PeerIdentity("phone-1", "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val pcId = PeerIdentity("pc-1", "Pc", PeerDeviceKind.DESKTOP, "0.17.0")

        val receiver = NodeMuxSession(
            localIdentity = pcId,
            peerIdentity = phoneId,
            route = PeerRouteKind.DIRECT,
            callerAuthorizedOnPeer = true,
            peerAuthorizedLocally = true,
            initialPeerGrants = emptySet(),
            initialPeerAllowedProjects = emptySet(),
            input = DataInputStream(aToBIn),
            output = DataOutputStream(bToAOut),
            closeUnderlying = Closeable {
                runCatching { aToBIn.close() }
                runCatching { bToAOut.close() }
            },
            onMessage = { _, env ->
                received += env.message
                allReceived.countDown()
            },
        ).start()

        val sender = NodeMuxSession(
            localIdentity = phoneId,
            peerIdentity = pcId,
            route = PeerRouteKind.DIRECT,
            callerAuthorizedOnPeer = true,
            peerAuthorizedLocally = true,
            initialPeerGrants = emptySet(),
            initialPeerAllowedProjects = emptySet(),
            input = DataInputStream(bToAIn),
            output = DataOutputStream(aToBOut),
            closeUnderlying = Closeable {
                runCatching { bToAIn.close() }
                runCatching { aToBOut.close() }
            },
        )
        sender.setWriterPaused(true)
        sender.start()

        try {
            repeat(5) { idx ->
                sender.send(
                    NodeWireMessage.ChatDelta(
                        hostDeviceId = "pc-1",
                        chatId = "chat-1",
                        runSeq = idx.toLong() + 1L,
                        runStatus = "WORKING",
                        streamingText = "chunk-$idx",
                    ),
                    priority = NodeFramePriority.DATA,
                )
            }
            sender.send(
                NodeWireMessage.StopRun("stop-req", "pc-1", "chat-1", "run-1"),
                priority = NodeFramePriority.CONTROL,
            )
            sender.setWriterPaused(false)

            assertTrue("Expected all 6 frames to arrive", allReceived.await(5, TimeUnit.SECONDS))
            assertTrue("CONTROL StopRun must arrive before queued DATA frames", received.first() is NodeWireMessage.StopRun)
        } finally {
            sender.close()
            receiver.close()
        }
    }

    @Test(timeout = 15_000)
    fun malformedAndOversizedFramesCloseSessionSafely() {
        val out = PipedOutputStream()
        val input = PipedInputStream(out, 16 * 1024)
        val sinkOut = PipedOutputStream()
        val sinkIn = PipedInputStream(sinkOut, 16 * 1024)
        val closed = CountDownLatch(1)

        val session = NodeMuxSession(
            localIdentity = PeerIdentity("pc-1", "Pc", PeerDeviceKind.DESKTOP, "0.17.0"),
            peerIdentity = PeerIdentity("phone-1", "Mobile", PeerDeviceKind.PHONE, "0.17.0"),
            route = PeerRouteKind.DIRECT,
            callerAuthorizedOnPeer = true,
            peerAuthorizedLocally = true,
            initialPeerGrants = emptySet(),
            initialPeerAllowedProjects = emptySet(),
            input = DataInputStream(input),
            output = DataOutputStream(sinkOut),
            closeUnderlying = Closeable {
                runCatching { input.close() }
                runCatching { sinkOut.close() }
                runCatching { sinkIn.close() }
            },
            maxFrameBytes = 2048,
            onClosed = { _, _ -> closed.countDown() },
        ).start()

        val raw = DataOutputStream(out)
        raw.writeInt(999_999) // Oversized frame length.
        raw.flush()
        assertTrue(closed.await(5, TimeUnit.SECONDS))
        assertTrue(session.isClosed)
        runCatching { out.close() }
    }

    @Test(timeout = 25_000)
    fun twoWayStatusOverPinnedSshTunnelWithoutExtraAccess() = runBlocking {
        // Generate real TLSv1.3 server identity using JDK keytool.
        val ksFile = File(tmp.root, "desktop.p12")
        val keytool = File(System.getProperty("java.home"), "bin/keytool" + if (System.getProperty("os.name").startsWith("Windows")) ".exe" else "")
        val proc = ProcessBuilder(
            keytool.path, "-genkeypair", "-alias", "desktop", "-keyalg", "RSA", "-keysize", "2048",
            "-storetype", "PKCS12", "-keystore", ksFile.path, "-storepass", "changeit",
            "-dname", "CN=Mike Desktop", "-validity", "365",
        ).redirectErrorStream(true).start()
        assertEquals(0, proc.waitFor())

        val ks = KeyStore.getInstance("PKCS12").apply { ksFile.inputStream().use { load(it, "changeit".toCharArray()) } }
        val cert = ks.getCertificate("desktop") as X509Certificate
        val certPin = ChatLink.pin(cert)
        val kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(ks, "changeit".toCharArray()) }
        val tls = SSLContext.getInstance("TLSv1.3").apply { init(kmf.keyManagers, null, null) }

        val pcIdentity = PeerIdentity("pc-ssh-1", "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity("phone-ssh-1", "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val syncKey = ChatLink.token()
        val phoneToPcToken = ChatLink.token()
        val pcToPhoneToken = ChatLink.token()

        val pcStore = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcIdentity.deviceId, maxPeers = 1)
        val phoneStore = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneIdentity.deviceId)

        pcStore.recordSyncOnlyPairing(phoneIdentity.deviceId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
        pcStore.confirmInboundControl(phoneIdentity.deviceId, setOf(NodeGrant.READ_DEVICE_STATUS), token = phoneToPcToken)
        pcStore.bindOutboundControl(phoneIdentity.deviceId, pcToPhoneToken)

        phoneStore.recordSyncOnlyPairing(pcIdentity.deviceId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = certPin, syncKey = syncKey)
        phoneStore.confirmInboundControl(pcIdentity.deviceId, setOf(NodeGrant.READ_DEVICE_STATUS), token = pcToPhoneToken)
        phoneStore.bindOutboundControl(pcIdentity.deviceId, phoneToPcToken)

        val serverSessionReady = CompletableDeferred<NodeMuxSession>()
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcStore,
            statusProvider = { LocalNodeStatusSnapshot(identity = pcIdentity, activeRuns = 2) },
            onSessionReady = { serverSessionReady.complete(it) },
        )

        val tlsListener = (tls.serverSocketFactory.createServerSocket(0, 8, InetAddress.getByName("127.0.0.1")) as SSLServerSocket).apply {
            enabledProtocols = arrayOf("TLSv1.3")
        }
        val acceptThread = thread(isDaemon = true, name = "test-tls-accept") {
            while (!tlsListener.isClosed) {
                val peer = try { tlsListener.accept() as SSLSocket } catch (_: Exception) { break }
                thread(isDaemon = true) {
                    peer.use {
                        val input = DataInputStream(it.inputStream)
                        val output = DataOutputStream(it.outputStream)
                        if (input.readUTF() == NodeProtocol.PROTOCOL) {
                            nodeServer.handleConnection(it, input, output)
                        }
                    }
                }
            }
        }

        val sshServer = SshServer.setUpDefaultServer().apply {
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(File(tmp.root, "ssh-host.ser").toPath())
            passwordAuthenticator = PasswordAuthenticator { u, p, _ -> u == "tester" && p == "secret" }
            commandFactory = ProcessShellCommandFactory.INSTANCE
            forwardingFilter = AcceptAllForwardingFilter.INSTANCE
        }
        sshServer.start()

        val sshLink = SshLink(SshTarget("127.0.0.1", sshServer.port, "tester", "secret", pinnedHostKey = null))
        val seenKey = sshLink.connect().key
        val forward = sshLink.openForward("127.0.0.1", tlsListener.localPort, seenKey)

        try {
            val phoneSession = NodeLinkClient.connectViaForward(
                forward = forward,
                pinnedCert = certPin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneStore,
                statusProvider = { LocalNodeStatusSnapshot(identity = phoneIdentity, batteryPercent = 83, charging = true) },
            )
            try {
                assertEquals(PeerRouteKind.SSH_TUNNEL, phoneSession.route)
                assertTrue(phoneSession.peerAuthorizedLocally)

                // Phone -> PC status over SSH tunnel.
                val pcStatus = phoneSession.request(
                    NodeWireMessage.StatusRequest("req-1", pcIdentity.deviceId),
                ) as NodeWireMessage.StatusResponse
                assertEquals("Pc", pcStatus.identity.displayName)
                assertEquals(2, pcStatus.activeRuns)

                // PC -> Phone status BACK over the exact same outbound tunnel (no public phone listener).
                val pcSession = withTimeout(5_000) { serverSessionReady.await() }
                assertEquals(PeerRouteKind.SSH_TUNNEL, pcSession.route)
                val phoneStatus = pcSession.request(
                    NodeWireMessage.StatusRequest("req-2", phoneIdentity.deviceId),
                ) as NodeWireMessage.StatusResponse
                assertEquals("Mobile", phoneStatus.identity.displayName)
                assertEquals(83, phoneStatus.batteryPercent)
                assertEquals(true, phoneStatus.charging)

                // SSH route grants NO extra access: revoking READ_DEVICE_STATUS on PC immediately denies Phone.
                pcStore.updateGrants(phoneIdentity.deviceId, emptySet())
                val denied = phoneSession.request(
                    NodeWireMessage.StatusRequest("req-3", pcIdentity.deviceId),
                ) as NodeWireMessage.ErrorFrame
                assertEquals(GrantDenialReason.MISSING_GRANT, denied.denialReason)
            } finally {
                phoneSession.close()
            }
        } finally {
            runCatching { forward.close() }
            runCatching { sshLink.close() }
            runCatching { sshServer.stop(true) }
            runCatching { nodeServer.close() }
            runCatching { tlsListener.close() }
            runCatching { acceptThread.join(1000) }
        }
    }
}
