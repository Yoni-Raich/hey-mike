/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.snapshot
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Host-side run-bound preview tunnel over `mike-node/1`.
 *
 * Security guarantees:
 * - Requires `NodeGrant.PORT_FORWARDING` and explicit approval for `(runId, hostLocalPort)`.
 * - Connects ONLY to `127.0.0.1:<hostLocalPort>` (host-local loopback service only).
 * - No arbitrary forwarding and no public listener.
 * - Immediately closes all sockets and notifies peer with `PreviewClose` on Stop, expiry,
 *   grant revocation, local kill-switch off, or session disconnect.
 */
class PreviewTunnelHost(
    private val localIdentity: () -> PeerIdentity,
    private val grantStore: PeerGrantStore,
    private val isApprovedRunPort: (runId: String, port: Int) -> Boolean,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxTtlMs: Long = MAX_TTL_MS,
    private val maxStreamsPerTunnel: Int = MAX_STREAMS_PER_TUNNEL,
    private val maxTunnelsPerPeer: Int = MAX_TUNNELS_PER_PEER,
) : AutoCloseable {
    private class HostTunnel(
        val tunnelId: String,
        val peerDeviceId: String,
        val runId: String,
        val hostLocalPort: Int,
        val expiresAtMs: Long,
        val session: NodeMuxSession,
    ) {
        val closed = AtomicBoolean(false)
        val streams = ConcurrentHashMap<String, Socket>()
    }

    private val tunnels = ConcurrentHashMap<String, HostTunnel>()
    private val unsubscribe = grantStore.addAccessChangeListener(::onAccessChanged)

    fun activeTunnelCount(): Int = tunnels.size

    fun handleMessage(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        when (val msg = envelope.message) {
            is NodeWireMessage.PreviewOpen -> handleOpen(session, envelope, msg)
            is NodeWireMessage.PreviewData -> ownedBy(session, msg.tunnelId)?.let { handleData(it, msg) }
            is NodeWireMessage.PreviewClose -> ownedBy(session, msg.tunnelId)?.let {
                closeTunnel(it.tunnelId, msg.reason.ifBlank { "peer-closed" }, notifyPeer = false)
            }
            else -> Unit
        }
    }

    /** A tunnel only answers the session that opened it; frames naming another peer's tunnel are dropped. */
    private fun ownedBy(session: NodeMuxSession, tunnelId: String): HostTunnel? =
        tunnels[tunnelId]?.takeIf { it.session === session && it.peerDeviceId == session.peerIdentity.deviceId }

    /** Closes all preview tunnels bound to [runId] immediately (called on Stop or run end). */
    fun closeForRun(runId: String) {
        val matching = tunnels.values.filter { it.runId == runId }
        matching.forEach { closeTunnel(it.tunnelId, "run-stopped", notifyPeer = true) }
    }

    fun onSessionClosed(peerDeviceId: String) {
        val matching = tunnels.values.filter { it.peerDeviceId == peerDeviceId }
        matching.forEach { closeTunnel(it.tunnelId, "disconnected", notifyPeer = false) }
    }

    /** Closes any tunnel whose TTL has expired according to [clock]. */
    fun pruneExpired() {
        val now = clock()
        for (tunnel in tunnels.values) {
            if (now > tunnel.expiresAtMs) {
                closeTunnel(tunnel.tunnelId, "expired", notifyPeer = true)
            }
        }
    }

    private fun handleOpen(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.PreviewOpen,
    ) {
        val peerId = session.peerIdentity.deviceId
        val decision = grantStore.authorizeInboundOperation(peerId, req.targetDeviceId, NodeGrant.PORT_FORWARDING)
        if (!decision.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.PreviewOpened(
                    requestId = req.requestId,
                    tunnelId = "",
                    accepted = false,
                    errorCode = decision.reason?.name ?: "DENIED",
                    message = decision.detail.ifBlank { "Port forwarding is not granted." },
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        if (req.hostLocalPort !in 1..65535 || !isApprovedRunPort(req.runId, req.hostLocalPort)) {
            session.reply(
                envelope,
                NodeWireMessage.PreviewOpened(
                    requestId = req.requestId,
                    tunnelId = "",
                    accepted = false,
                    errorCode = "PORT_NOT_APPROVED",
                    message = "Port ${req.hostLocalPort} is not bound to an approved active run.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        if (tunnels.values.count { it.peerDeviceId == peerId } >= maxTunnelsPerPeer) {
            session.reply(
                envelope,
                NodeWireMessage.PreviewOpened(
                    requestId = req.requestId,
                    tunnelId = "",
                    accepted = false,
                    errorCode = "TOO_MANY_TUNNELS",
                    message = "Close an open preview before starting another.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val ttl = req.ttlMs.coerceIn(MIN_TTL_MS, maxTtlMs)
        val expiresAt = clock() + ttl
        val tunnelId = "pv-${UUID.randomUUID()}"
        tunnels[tunnelId] = HostTunnel(
            tunnelId = tunnelId,
            peerDeviceId = peerId,
            runId = req.runId,
            hostLocalPort = req.hostLocalPort,
            expiresAtMs = expiresAt,
            session = session,
        )
        session.reply(
            envelope,
            NodeWireMessage.PreviewOpened(
                requestId = req.requestId,
                tunnelId = tunnelId,
                accepted = true,
                expiresAtMs = expiresAt,
            ),
        )
    }

    private fun handleData(tunnel: HostTunnel, msg: NodeWireMessage.PreviewData) {
        if (tunnel.closed.get()) return
        if (clock() > tunnel.expiresAtMs) {
            closeTunnel(tunnel.tunnelId, "expired", notifyPeer = true)
            return
        }
        val recheck = grantStore.authorizeInboundOperation(
            tunnel.peerDeviceId,
            localIdentity().deviceId,
            NodeGrant.PORT_FORWARDING,
        )
        if (!recheck.allowed) {
            closeTunnel(tunnel.tunnelId, "revoked", notifyPeer = true)
            return
        }
        if (msg.closeStream) {
            tunnel.streams.remove(msg.streamId)?.let { runCatching { it.close() } }
            return
        }
        if (!tunnel.streams.containsKey(msg.streamId) && tunnel.streams.size >= maxStreamsPerTunnel) {
            sendStreamClose(tunnel, msg.streamId)
            return
        }
        val socket = tunnel.streams.computeIfAbsent(msg.streamId) {
            openLoopbackBackend(tunnel, msg.streamId)
        }
        if (socket.isClosed) return
        if (msg.dataBase64.isNotEmpty()) {
            val bytes = runCatching { Base64.getDecoder().decode(msg.dataBase64) }.getOrNull() ?: return
            runCatching {
                socket.outputStream.write(bytes)
                socket.outputStream.flush()
            }.onFailure {
                tunnel.streams.remove(msg.streamId)
                runCatching { socket.close() }
                sendStreamClose(tunnel, msg.streamId)
            }
        }
        if (msg.eof) {
            runCatching { socket.shutdownOutput() }
        }
    }

    private fun openLoopbackBackend(tunnel: HostTunnel, streamId: String): Socket {
        val socket = Socket()
        try {
            // Strictly connect ONLY to 127.0.0.1:<approved hostLocalPort>.
            socket.connect(InetSocketAddress(InetAddress.getByName("127.0.0.1"), tunnel.hostLocalPort), 3_000)
        } catch (_: Exception) {
            runCatching { socket.close() }
            sendStreamClose(tunnel, streamId)
            return socket
        }
        Thread({
            val buf = ByteArray(16 * 1024)
            try {
                val input = socket.inputStream
                while (!tunnel.closed.get() && !socket.isClosed) {
                    val read = input.read(buf)
                    if (read < 0) break
                    val slice = if (read == buf.size) buf else buf.copyOf(read)
                    tunnel.session.send(
                        NodeWireMessage.PreviewData(
                            tunnelId = tunnel.tunnelId,
                            streamId = streamId,
                            dataBase64 = Base64.getEncoder().encodeToString(slice),
                            eof = false,
                        ),
                        priority = NodeFramePriority.DATA,
                    )
                }
                if (!tunnel.closed.get()) {
                    tunnel.session.send(
                        NodeWireMessage.PreviewData(
                            tunnelId = tunnel.tunnelId,
                            streamId = streamId,
                            eof = true,
                            closeStream = true,
                        ),
                        priority = NodeFramePriority.DATA,
                    )
                }
            } catch (_: Exception) {
                if (!tunnel.closed.get()) sendStreamClose(tunnel, streamId)
            } finally {
                tunnel.streams.remove(streamId, socket)
                runCatching { socket.close() }
            }
        }, "mike-preview-backend-${streamId.take(6)}").apply { isDaemon = true }.start()
        return socket
    }

    private fun sendStreamClose(tunnel: HostTunnel, streamId: String) {
        runCatching {
            tunnel.session.send(
                NodeWireMessage.PreviewData(
                    tunnelId = tunnel.tunnelId,
                    streamId = streamId,
                    eof = true,
                    closeStream = true,
                ),
                priority = NodeFramePriority.DATA,
            )
        }
    }

    private fun closeTunnel(tunnelId: String, reason: String, notifyPeer: Boolean) {
        val tunnel = tunnels.remove(tunnelId) ?: return
        if (!tunnel.closed.compareAndSet(false, true)) return
        val sockets = tunnel.streams.values.snapshot()
        tunnel.streams.clear()
        sockets.forEach { runCatching { it.close() } }
        if (notifyPeer && !tunnel.session.isClosed) {
            runCatching {
                tunnel.session.send(
                    NodeWireMessage.PreviewClose(tunnelId = tunnelId, reason = reason),
                    priority = NodeFramePriority.CONTROL,
                )
            }
        }
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val revoke = event.liveDisabled || event.unpaired || NodeGrant.PORT_FORWARDING in event.revokedGrants
        if (!revoke) return
        val affected = tunnels.values.filter { event.peerDeviceId == null || it.peerDeviceId == event.peerDeviceId }
        affected.forEach { closeTunnel(it.tunnelId, "revoked", notifyPeer = true) }
    }

    override fun close() {
        unsubscribe()
        tunnels.keys.snapshot().forEach { closeTunnel(it, "host-closed", notifyPeer = true) }
    }

    companion object {
        const val MIN_TTL_MS = 1_000L
        const val MAX_TTL_MS = 15 * 60 * 1000L
        const val MAX_STREAMS_PER_TUNNEL = 32
        const val MAX_TUNNELS_PER_PEER = 4
    }
}

/** Opened loopback-only preview endpoint on the viewer device (e.g. `127.0.0.1:<localPort>`). */
class ActivePreviewTunnel internal constructor(
    val tunnelId: String,
    val localPort: Int,
    val bindAddress: InetAddress,
    val expiresAtMs: Long,
    private val closeFn: () -> Unit,
) : AutoCloseable {
    val localUrl: String get() = "http://127.0.0.1:$localPort/"
    private val closed = AtomicBoolean(false)
    val isClosed: Boolean get() = closed.get()

    internal fun markClosed() {
        closed.set(true)
    }

    override fun close() {
        if (closed.compareAndSet(false, true)) closeFn()
    }
}

/**
 * Client-side loopback preview listener over `mike-node/1`.
 * Opens ONLY a `127.0.0.1` loopback ephemeral port — NEVER a public listener!
 */
class PreviewTunnelClient : AutoCloseable {
    private class ClientTunnel(
        val tunnelId: String,
        val serverSocket: ServerSocket,
        val session: NodeMuxSession,
        val handle: ActivePreviewTunnel,
    ) {
        val closed = AtomicBoolean(false)
        val streams = ConcurrentHashMap<String, Socket>()
    }

    private val tunnels = ConcurrentHashMap<String, ClientTunnel>()

    suspend fun openPreview(
        session: NodeMuxSession,
        targetDeviceId: String,
        runId: String,
        hostLocalPort: Int,
        ttlMs: Long = 300_000L,
    ): ActivePreviewTunnel {
        val reply = session.request(
            NodeWireMessage.PreviewOpen(
                requestId = UUID.randomUUID().toString(),
                targetDeviceId = targetDeviceId,
                runId = runId,
                hostLocalPort = hostLocalPort,
                ttlMs = ttlMs,
            ),
        )
        if (reply !is NodeWireMessage.PreviewOpened || !reply.accepted) {
            val denied = reply as? NodeWireMessage.PreviewOpened
            throw IOException(denied?.message?.ifBlank { denied.errorCode } ?: "Preview tunnel rejected.")
        }

        // Loopback 127.0.0.1 ONLY — never bind 0.0.0.0 or a public interface!
        val loopback = InetAddress.getByName("127.0.0.1")
        val listener = ServerSocket(0, 8, loopback)
        val tunnelId = reply.tunnelId
        lateinit var clientTunnel: ClientTunnel
        val handle = ActivePreviewTunnel(
            tunnelId = tunnelId,
            localPort = listener.localPort,
            bindAddress = listener.inetAddress,
            expiresAtMs = reply.expiresAtMs,
            closeFn = { closeTunnel(tunnelId, "client-closed", notifyPeer = true) },
        )
        clientTunnel = ClientTunnel(tunnelId, listener, session, handle)
        tunnels[tunnelId] = clientTunnel

        Thread({
            while (!clientTunnel.closed.get() && !listener.isClosed) {
                val localClient = try {
                    listener.accept()
                } catch (_: Exception) {
                    break
                }
                val streamId = UUID.randomUUID().toString()
                clientTunnel.streams[streamId] = localClient
                Thread({
                    val buf = ByteArray(16 * 1024)
                    try {
                        val input = localClient.inputStream
                        while (!clientTunnel.closed.get() && !localClient.isClosed) {
                            val read = input.read(buf)
                            if (read < 0) break
                            val slice = if (read == buf.size) buf else buf.copyOf(read)
                            session.send(
                                NodeWireMessage.PreviewData(
                                    tunnelId = tunnelId,
                                    streamId = streamId,
                                    dataBase64 = Base64.getEncoder().encodeToString(slice),
                                    eof = false,
                                ),
                                priority = NodeFramePriority.DATA,
                            )
                        }
                        if (!clientTunnel.closed.get()) {
                            session.send(
                                NodeWireMessage.PreviewData(
                                    tunnelId = tunnelId,
                                    streamId = streamId,
                                    eof = true,
                                ),
                                priority = NodeFramePriority.DATA,
                            )
                        }
                    } catch (_: Exception) {
                        runCatching {
                            session.send(
                                NodeWireMessage.PreviewData(
                                    tunnelId = tunnelId,
                                    streamId = streamId,
                                    closeStream = true,
                                ),
                                priority = NodeFramePriority.DATA,
                            )
                        }
                    }
                }, "mike-preview-client-${streamId.take(6)}").apply { isDaemon = true }.start()
            }
        }, "mike-preview-accept-${tunnelId.take(6)}").apply { isDaemon = true }.start()

        return handle
    }

    fun handleMessage(envelope: NodeWireEnvelope) {
        when (val msg = envelope.message) {
            is NodeWireMessage.PreviewData -> handleIncomingData(msg)
            is NodeWireMessage.PreviewClose -> closeTunnel(msg.tunnelId, msg.reason.ifBlank { "host-closed" }, notifyPeer = false)
            else -> Unit
        }
    }

    fun onSessionClosed() {
        tunnels.keys.snapshot().forEach { closeTunnel(it, "disconnected", notifyPeer = false) }
    }

    private fun handleIncomingData(msg: NodeWireMessage.PreviewData) {
        val tunnel = tunnels[msg.tunnelId] ?: return
        val socket = tunnel.streams[msg.streamId] ?: return
        if (msg.dataBase64.isNotEmpty()) {
            val bytes = runCatching { Base64.getDecoder().decode(msg.dataBase64) }.getOrNull() ?: return
            runCatching {
                socket.outputStream.write(bytes)
                socket.outputStream.flush()
            }.onFailure {
                tunnel.streams.remove(msg.streamId)
                runCatching { socket.close() }
            }
        }
        if (msg.closeStream) {
            tunnel.streams.remove(msg.streamId)
            runCatching { socket.close() }
        } else if (msg.eof) {
            runCatching { socket.shutdownOutput() }
        }
    }

    private fun closeTunnel(tunnelId: String, reason: String, notifyPeer: Boolean) {
        val tunnel = tunnels.remove(tunnelId) ?: return
        if (!tunnel.closed.compareAndSet(false, true)) return
        tunnel.handle.markClosed()
        runCatching { tunnel.serverSocket.close() }
        val sockets = tunnel.streams.values.snapshot()
        tunnel.streams.clear()
        sockets.forEach { runCatching { it.close() } }
        if (notifyPeer && !tunnel.session.isClosed) {
            runCatching {
                tunnel.session.send(
                    NodeWireMessage.PreviewClose(tunnelId = tunnelId, reason = reason),
                    priority = NodeFramePriority.CONTROL,
                )
            }
        }
    }

    override fun close() {
        tunnels.keys.snapshot().forEach { closeTunnel(it, "client-closed", notifyPeer = true) }
    }
}
