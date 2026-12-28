/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.snapshot
import dev.androidagent.core.GrantDecision
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeActiveChatWire
import dev.androidagent.core.NodeActiveWorkWire
import dev.androidagent.core.NodeEngineSummary
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** Raised when a peer rejects a `mike-node/1` handshake. */
class NodeLinkRejectedException(
    val reason: GrantDenialReason?,
    message: String,
) : IOException(message)

/** Snapshot of an actively connected peer over `mike-node/1`. */
data class ConnectedPeerLink(
    val identity: PeerIdentity,
    val route: PeerRouteKind,
    val connectedAtMs: Long,
    val peerAuthorizedLocally: Boolean,
    val callerAuthorizedOnPeer: Boolean,
)

/** Local status payload returned when an authorized peer sends [NodeWireMessage.StatusRequest]. */
data class LocalNodeStatusSnapshot(
    val identity: PeerIdentity,
    val appForeground: Boolean = true,
    val batteryPercent: Int? = null,
    val charging: Boolean? = null,
    val activeRuns: Int = 0,
    val activeRemoteWork: List<NodeActiveWorkWire> = emptyList(),
    val engines: List<NodeEngineSummary> = emptyList(),
    /** The chats running now. A caller gets them only with [NodeGrant.VIEW_CHATS]. */
    val activeChats: List<NodeActiveChatWire> = emptyList(),
)

/**
 * Shared responder for [NodeWireMessage.StatusRequest], enforcing target device ID,
 * peer authentication, local live switch, and [NodeGrant.READ_DEVICE_STATUS].
 */
object NodeStatusResponder {
    fun handle(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        request: NodeWireMessage.StatusRequest,
        grantStore: PeerGrantStore,
        statusProvider: () -> LocalNodeStatusSnapshot,
    ) {
        if (!session.peerAuthorizedLocally) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(
                    requestId = request.requestId,
                    code = "UNAUTHORIZED",
                    denialReason = GrantDenialReason.INVALID_CREDENTIAL,
                    message = "Peer is not authorized to query this device.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val decision = grantStore.authorizeInboundOperation(
            peerDeviceId = session.peerIdentity.deviceId,
            targetDeviceId = request.targetDeviceId,
            grant = NodeGrant.READ_DEVICE_STATUS,
        )
        if (!decision.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(
                    requestId = request.requestId,
                    code = "DENIED",
                    denialReason = decision.reason,
                    message = decision.detail.ifBlank { "Status access denied." },
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val snapshot = statusProvider()
        val record = grantStore.peer(session.peerIdentity.deviceId)
        // Which chats run is part of the chats, not of the device's status.
        val mayViewChats = grantStore.authorizeInboundOperation(
            peerDeviceId = session.peerIdentity.deviceId,
            targetDeviceId = request.targetDeviceId,
            grant = NodeGrant.VIEW_CHATS,
        ).allowed
        session.reply(
            envelope,
            NodeWireMessage.StatusResponse(
                requestId = request.requestId,
                identity = snapshot.identity,
                reachable = true,
                appForeground = snapshot.appForeground,
                batteryPercent = snapshot.batteryPercent,
                charging = snapshot.charging,
                activeRuns = snapshot.activeRuns,
                activeRemoteWork = snapshot.activeRemoteWork,
                engines = snapshot.engines,
                grantedToCaller = record?.grants.orEmpty(),
                allowedProjects = record?.allowedProjects.orEmpty(),
                allowEngineWideAccess = record?.allowEngineWideAccess ?: false,
                activeChats = if (mayViewChats) snapshot.activeChats else emptyList(),
            ),
        )
    }
}

/**
 * Server-side handler for `mike-node/1` connections multiplexed onto the existing
 * TLSv1.3 `ChatSyncServer` listener. Never opens a listener of its own on Android.
 */
class NodeLinkServer(
    private val localIdentity: () -> PeerIdentity,
    private val grantStore: PeerGrantStore,
    private val statusProvider: () -> LocalNodeStatusSnapshot = { LocalNodeStatusSnapshot(localIdentity()) },
    private val onSessionReady: (NodeMuxSession) -> Unit = {},
    private val onSessionClosed: (NodeMuxSession, String) -> Unit = { _, _ -> },
    private val onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val activeSessions = ConcurrentHashMap<String, NodeMuxSession>()
    private val mutableConnected = MutableStateFlow<Map<String, ConnectedPeerLink>>(emptyMap())
    val connectedPeers: StateFlow<Map<String, ConnectedPeerLink>> = mutableConnected.asStateFlow()

    private val unsubscribe = grantStore.addAccessChangeListener(::onAccessChanged)

    fun session(peerDeviceId: String): NodeMuxSession? = activeSessions[peerDeviceId]

    /**
     * Handles a TLS socket whose UTF protocol header already matched [NodeProtocol.PROTOCOL].
     * Blocks until the live session closes so the caller's socket ownership stays clean.
     */
    fun handleConnection(socket: SSLSocket, input: DataInputStream, output: DataOutputStream) {
        socket.soTimeout = HANDSHAKE_TIMEOUT_MS
        val hello = readHandshakeFrame(input, output) ?: return
        val identity = localIdentity()
        val decision = grantStore.authorizeInboundHandshake(
            peerDeviceId = hello.identity.deviceId,
            presentedToken = hello.authToken,
            protocolVersion = hello.identity.protocolVersion,
        )
        if (!decision.allowed) {
            writeHandshakeFrame(
                output,
                NodeWireMessage.Welcome(
                    identity = identity,
                    accepted = false,
                    denialReason = decision.reason,
                    detail = decision.detail,
                ),
            )
            return
        }
        val record = grantStore.peer(hello.identity.deviceId) ?: run {
            writeHandshakeFrame(
                output,
                NodeWireMessage.Welcome(
                    identity = identity,
                    accepted = false,
                    denialReason = GrantDenialReason.UNKNOWN_PEER,
                    detail = "Peer record missing.",
                ),
            )
            return
        }
        val maxFrame = minOf(hello.maxFrameBytes.coerceAtLeast(1024), NodeProtocol.MAX_FRAME_BYTES)
        writeHandshakeFrame(
            output,
            NodeWireMessage.Welcome(
                identity = identity,
                accepted = true,
                grantedToCaller = record.grants,
                allowedProjects = record.allowedProjects,
                reverseAuthToken = record.outboundControlToken,
                maxFrameBytes = maxFrame,
            ),
        )
        socket.soTimeout = 0
        val session = NodeMuxSession(
            localIdentity = identity,
            peerIdentity = hello.identity,
            route = hello.route,
            callerAuthorizedOnPeer = record.outboundControlToken != null,
            peerAuthorizedLocally = true,
            initialPeerGrants = record.peerGrants,
            initialPeerAllowedProjects = emptySet(),
            input = input,
            output = output,
            closeUnderlying = socket,
            maxFrameBytes = maxFrame,
            onMessage = { live, envelope -> dispatchIncoming(live, envelope) },
            onClosed = { closedSession, reason ->
                if (activeSessions.remove(closedSession.peerIdentity.deviceId, closedSession)) {
                    publishConnected()
                }
                onSessionClosed(closedSession, reason)
            },
        )
        activeSessions.put(hello.identity.deviceId, session)?.close("replaced")
        publishConnected()
        session.start()
        onSessionReady(session)
        session.awaitClosed()
    }

    private suspend fun dispatchIncoming(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        when (val msg = envelope.message) {
            is NodeWireMessage.StatusRequest -> {
                NodeStatusResponder.handle(session, envelope, msg, grantStore, statusProvider)
            }
            is NodeWireMessage.GrantsChanged -> {
                grantStore.updatePeerAdvertisedGrants(session.peerIdentity.deviceId, msg.grantedToPeer)
                onMessage(session, envelope)
            }
            else -> onMessage(session, envelope)
        }
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val targets = if (event.peerDeviceId == null) {
            activeSessions.values.snapshot()
        } else {
            listOfNotNull(activeSessions[event.peerDeviceId])
        }
        for (session in targets) {
            if (event.liveDisabled || event.unpaired) {
                runCatching {
                    session.send(
                        NodeWireMessage.GrantsChanged(
                            grantedToPeer = emptySet(),
                            allowedProjects = emptySet(),
                            liveEnabled = false,
                        ),
                        priority = NodeFramePriority.CONTROL,
                    )
                }
                session.close(if (event.unpaired) "unpaired" else "live-disabled")
            } else {
                runCatching {
                    session.send(
                        NodeWireMessage.GrantsChanged(
                            grantedToPeer = event.currentGrants,
                            allowedProjects = event.currentProjects,
                            liveEnabled = true,
                        ),
                        priority = NodeFramePriority.CONTROL,
                    )
                }
            }
        }
    }

    private fun publishConnected() {
        mutableConnected.value = activeSessions.values.associate { session ->
            session.peerIdentity.deviceId to ConnectedPeerLink(
                identity = session.peerIdentity,
                route = session.route,
                connectedAtMs = clock(),
                peerAuthorizedLocally = session.peerAuthorizedLocally,
                callerAuthorizedOnPeer = session.callerAuthorizedOnPeer,
            )
        }
    }

    override fun close() {
        unsubscribe()
        val sessions = activeSessions.values.snapshot()
        activeSessions.clear()
        sessions.forEach { it.close("server-closed") }
        publishConnected()
    }

    private fun readHandshakeFrame(input: DataInputStream, output: DataOutputStream): NodeWireMessage.Hello? {
        val size = try {
            input.readInt()
        } catch (_: Exception) {
            return null
        }
        if (size !in 1..NodeProtocol.MAX_FRAME_BYTES) {
            writeHandshakeFrame(
                output,
                NodeWireMessage.ErrorFrame(code = "FRAME_TOO_LARGE", message = "Handshake frame exceeds size limit."),
            )
            return null
        }
        val bytes = ByteArray(size)
        try {
            input.readFully(bytes)
        } catch (_: Exception) {
            return null
        }
        val envelope = try {
            NodeProtocol.decodeEnvelope(bytes, NodeProtocol.MAX_FRAME_BYTES)
        } catch (_: Exception) {
            writeHandshakeFrame(
                output,
                NodeWireMessage.ErrorFrame(code = "MALFORMED_FRAME", message = "Malformed handshake frame."),
            )
            return null
        }
        val hello = envelope.message as? NodeWireMessage.Hello
        if (hello == null) {
            writeHandshakeFrame(
                output,
                NodeWireMessage.ErrorFrame(code = "EXPECTED_HELLO", message = "Expected Hello handshake frame."),
            )
        }
        return hello
    }

    private fun writeHandshakeFrame(output: DataOutputStream, message: NodeWireMessage) {
        runCatching {
            val encoded = NodeProtocol.encodeEnvelope(
                NodeWireEnvelope(seq = 0L, priority = NodeFramePriority.CONTROL, message = message),
            )
            output.writeInt(encoded.size)
            output.write(encoded)
            output.flush()
        }
    }

    companion object {
        private const val HANDSHAKE_TIMEOUT_MS = 10_000
    }
}

/**
 * Outbound `mike-node/1` client opened by the phone (directly or via its pinned SSH tunnel).
 * The peer can send requests back on this same TLS connection once authenticated.
 */
object NodeLinkClient {
    private const val CONNECT_TIMEOUT_MS = 4_000
    private const val HANDSHAKE_TIMEOUT_MS = 10_000

    /** Opens a direct pinned-TLSv1.3 `mike-node/1` session. */
    fun connectDirect(
        host: String,
        port: Int = ChatLink.port,
        pinnedCert: String,
        localIdentity: PeerIdentity,
        authToken: String,
        grantStore: PeerGrantStore,
        statusProvider: () -> LocalNodeStatusSnapshot = { LocalNodeStatusSnapshot(localIdentity) },
        onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
        onClosed: (NodeMuxSession, String) -> Unit = { _, _ -> },
    ): NodeMuxSession = openPinnedSocket(
        connectHost = host,
        connectPort = port,
        pinnedCert = pinnedCert,
        route = PeerRouteKind.DIRECT,
        localIdentity = localIdentity,
        authToken = authToken,
        grantStore = grantStore,
        extraCloseable = null,
        statusProvider = statusProvider,
        onMessage = onMessage,
        onClosed = onClosed,
    )

    /** Opens a pinned-TLSv1.3 `mike-node/1` session through a pinned SSH forward. */
    suspend fun connectViaSsh(
        remoteHub: RemoteHub,
        computerId: String,
        targetHost: String,
        expectedHostKey: String,
        remotePort: Int = ChatLink.port,
        pinnedCert: String,
        localIdentity: PeerIdentity,
        authToken: String,
        grantStore: PeerGrantStore,
        statusProvider: () -> LocalNodeStatusSnapshot = { LocalNodeStatusSnapshot(localIdentity) },
        onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
        onClosed: (NodeMuxSession, String) -> Unit = { _, _ -> },
    ): NodeMuxSession {
        val forward = remoteHub.openDesktopForward(computerId, targetHost, expectedHostKey, remotePort)
        return try {
            openPinnedSocket(
                connectHost = "127.0.0.1",
                connectPort = forward.localPort,
                pinnedCert = pinnedCert,
                route = PeerRouteKind.SSH_TUNNEL,
                localIdentity = localIdentity,
                authToken = authToken,
                grantStore = grantStore,
                extraCloseable = forward,
                statusProvider = statusProvider,
                onMessage = onMessage,
                onClosed = onClosed,
            )
        } catch (error: Throwable) {
            runCatching { forward.close() }
            throw error
        }
    }

    /** Opens a pinned-TLSv1.3 `mike-node/1` session through an already-opened [PortForwardHandle]. */
    fun connectViaForward(
        forward: PortForwardHandle,
        pinnedCert: String,
        localIdentity: PeerIdentity,
        authToken: String,
        grantStore: PeerGrantStore,
        statusProvider: () -> LocalNodeStatusSnapshot = { LocalNodeStatusSnapshot(localIdentity) },
        onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
        onClosed: (NodeMuxSession, String) -> Unit = { _, _ -> },
    ): NodeMuxSession = try {
        openPinnedSocket(
            connectHost = "127.0.0.1",
            connectPort = forward.localPort,
            pinnedCert = pinnedCert,
            route = PeerRouteKind.SSH_TUNNEL,
            localIdentity = localIdentity,
            authToken = authToken,
            grantStore = grantStore,
            extraCloseable = forward,
            statusProvider = statusProvider,
            onMessage = onMessage,
            onClosed = onClosed,
        )
    } catch (error: Throwable) {
        runCatching { forward.close() }
        throw error
    }

    private fun openPinnedSocket(
        connectHost: String,
        connectPort: Int,
        pinnedCert: String,
        route: PeerRouteKind,
        localIdentity: PeerIdentity,
        authToken: String,
        grantStore: PeerGrantStore,
        extraCloseable: Closeable?,
        statusProvider: () -> LocalNodeStatusSnapshot,
        onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit,
        onClosed: (NodeMuxSession, String) -> Unit,
    ): NodeMuxSession {
        require(ChatLink.validToken(pinnedCert)) { "Invalid pinned certificate digest" }
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
                throw java.security.cert.CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty() || ChatLink.pin(chain.first()) != pinnedCert) {
                    throw java.security.cert.CertificateException("Computer identity changed")
                }
                chain.first().checkValidity()
            }
        }
        val tlsContext = SSLContext.getInstance("TLSv1.3").apply {
            init(null, arrayOf<TrustManager>(trust), null)
        }
        val raw = Socket()
        var tls: SSLSocket? = null
        try {
            raw.connect(InetSocketAddress(connectHost, connectPort), CONNECT_TIMEOUT_MS)
            raw.soTimeout = HANDSHAKE_TIMEOUT_MS
            tls = (tlsContext.socketFactory.createSocket(raw, connectHost, connectPort, true) as SSLSocket).apply {
                enabledProtocols = arrayOf("TLSv1.3")
                startHandshake()
            }
            val output = DataOutputStream(tls.outputStream)
            val input = DataInputStream(tls.inputStream)
            output.writeUTF(NodeProtocol.PROTOCOL)
            val helloBytes = NodeProtocol.encodeEnvelope(
                NodeWireEnvelope(
                    seq = 0L,
                    priority = NodeFramePriority.CONTROL,
                    message = NodeWireMessage.Hello(
                        identity = localIdentity,
                        authToken = authToken,
                        route = route,
                        maxFrameBytes = NodeProtocol.MAX_FRAME_BYTES,
                    ),
                ),
            )
            output.writeInt(helloBytes.size)
            output.write(helloBytes)
            output.flush()

            val size = input.readInt()
            require(size in 1..NodeProtocol.MAX_FRAME_BYTES) { "Invalid Welcome frame size: $size" }
            val welcomeBytes = ByteArray(size)
            input.readFully(welcomeBytes)
            val welcomeEnvelope = NodeProtocol.decodeEnvelope(welcomeBytes, NodeProtocol.MAX_FRAME_BYTES)
            val welcome = welcomeEnvelope.message as? NodeWireMessage.Welcome
                ?: throw NodeLinkRejectedException(GrantDenialReason.PROTOCOL_MISMATCH, "Expected Welcome frame.")
            if (!welcome.accepted) {
                throw NodeLinkRejectedException(
                    welcome.denialReason,
                    welcome.detail.ifBlank { "Peer rejected live link (${welcome.denialReason})." },
                )
            }
            if (welcome.identity.protocolVersion != NodeProtocol.VERSION) {
                throw NodeLinkRejectedException(
                    GrantDenialReason.PROTOCOL_MISMATCH,
                    "Unsupported peer protocol version ${welcome.identity.protocolVersion}.",
                )
            }

            // Evaluate whether the desktop holds a valid separate control token for THIS device.
            val reverseDecision: GrantDecision = welcome.reverseAuthToken?.let { token ->
                grantStore.authorizeInboundHandshake(
                    peerDeviceId = welcome.identity.deviceId,
                    presentedToken = token,
                    protocolVersion = welcome.identity.protocolVersion,
                )
            } ?: GrantDecision.deny(GrantDenialReason.UNCONFIRMED_PEER, "No reverse control credential presented.")

            grantStore.updatePeerAdvertisedGrants(welcome.identity.deviceId, welcome.grantedToCaller)

            tls.soTimeout = 0
            val maxFrame = minOf(welcome.maxFrameBytes.coerceAtLeast(1024), NodeProtocol.MAX_FRAME_BYTES)
            val closeTarget = Closeable {
                runCatching { tls.close() }
                runCatching { extraCloseable?.close() }
            }
            var unsubscribe: (() -> Unit)? = null
            val session = NodeMuxSession(
                localIdentity = localIdentity,
                peerIdentity = welcome.identity,
                route = route,
                callerAuthorizedOnPeer = true,
                peerAuthorizedLocally = reverseDecision.allowed,
                initialPeerGrants = welcome.grantedToCaller,
                initialPeerAllowedProjects = welcome.allowedProjects,
                input = input,
                output = output,
                closeUnderlying = closeTarget,
                maxFrameBytes = maxFrame,
                onMessage = { live, envelope ->
                    when (val msg = envelope.message) {
                        is NodeWireMessage.StatusRequest -> {
                            NodeStatusResponder.handle(live, envelope, msg, grantStore, statusProvider)
                        }
                        is NodeWireMessage.GrantsChanged -> {
                            grantStore.updatePeerAdvertisedGrants(live.peerIdentity.deviceId, msg.grantedToPeer)
                            onMessage(live, envelope)
                        }
                        else -> onMessage(live, envelope)
                    }
                },
                onClosed = { closedSession, reason ->
                    unsubscribe?.invoke()
                    onClosed(closedSession, reason)
                },
            )
            unsubscribe = grantStore.addAccessChangeListener { event ->
                val affectsPeer = event.peerDeviceId == null || event.peerDeviceId == welcome.identity.deviceId
                if (!affectsPeer) return@addAccessChangeListener
                if (event.peerDeviceId == null && event.liveDisabled) {
                    session.close("local-live-disabled")
                } else if (event.unpaired) {
                    session.close("unpaired")
                } else if (event.liveDisabled) {
                    runCatching {
                        session.send(
                            NodeWireMessage.GrantsChanged(
                                grantedToPeer = emptySet(),
                                allowedProjects = emptySet(),
                                liveEnabled = false,
                            ),
                            priority = NodeFramePriority.CONTROL,
                        )
                    }
                } else {
                    runCatching {
                        session.send(
                            NodeWireMessage.GrantsChanged(
                                grantedToPeer = event.currentGrants,
                                allowedProjects = event.currentProjects,
                                liveEnabled = true,
                            ),
                            priority = NodeFramePriority.CONTROL,
                        )
                    }
                }
            }
            return session.start()
        } catch (error: Throwable) {
            runCatching { tls?.close() }
            runCatching { raw.close() }
            throw error
        }
    }
}
