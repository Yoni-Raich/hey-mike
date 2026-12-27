/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import dev.androidagent.core.snapshot
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerControlRecord
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.EnrollmentOutcome
import dev.androidagent.remote.LocalNodeStatusSnapshot
import dev.androidagent.remote.NodeEnrollmentClient
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkRejectedException
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.RemoteHub
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What Settings shows about the live link to one paired computer. */
data class PeerLinkState(
    val connected: Boolean = false,
    val route: PeerRouteKind = PeerRouteKind.UNKNOWN,
    val detail: String = "",
)

/**
 * The phone's live link to its paired computer, open only while Mike is in front.
 *
 * The phone always dials out (directly, or through the computer's pinned SSH forward), so it never listens.
 * Nothing connects until live control was set up with consent on both devices ([enroll]). A phone that never
 * paired, or never set up live control, makes no peer call at all.
 */
internal class PhoneNodeLink(
    private val grants: PeerGrantStore,
    private val identity: () -> PeerIdentity,
    private val targets: suspend () -> List<DesktopLinkTarget>,
    private val remote: RemoteHub?,
    private val status: () -> LocalNodeStatusSnapshot,
    private val forgetSync: suspend (pin: String) -> Unit,
    private val onMessage: suspend (NodeMuxSession, NodeWireEnvelope) -> Unit = { _, _ -> },
    private val onSessionClosed: (peerDeviceId: String) -> Unit = {},
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val sessions = ConcurrentHashMap<String, NodeMuxSession>()
    private val mutableStates = MutableStateFlow<Map<String, PeerLinkState>>(emptyMap())
    val states: StateFlow<Map<String, PeerLinkState>> = mutableStates.asStateFlow()
    val records: StateFlow<dev.androidagent.core.PeerGrantState> = grants.state
    @Volatile private var loop: Job? = null
    private val wake = MutableStateFlow(0L)

    fun session(peerDeviceId: String): NodeMuxSession? = sessions[peerDeviceId]?.takeUnless { it.isClosed }

    /** Opens links while Mike is in front and closes them when it leaves. */
    fun foreground(active: Boolean) {
        loop?.cancel()
        loop = null
        if (!active) {
            closeAll("app-in-background")
            return
        }
        loop = scope.launch { keepConnected() }
    }

    /** Tries now instead of waiting for the next backoff step. */
    fun reconnect(peerDeviceId: String) {
        sessions.remove(peerDeviceId)?.close("reconnect")
        wake.update { it + 1 }
    }

    fun setLive(peerDeviceId: String, enabled: Boolean) {
        if (grants.peer(peerDeviceId) == null) return
        grants.setPeerLiveEnabled(peerDeviceId, enabled)
        wake.update { it + 1 }
    }

    /** Changes what this phone shares with the computer; removing access applies at once. */
    fun updateShares(peerDeviceId: String, shares: Set<NodeGrant>) {
        if (grants.peer(peerDeviceId) == null) return
        grants.updateGrants(peerDeviceId, shares)
    }

    /** Drops live control and the chat-sync pairing with this computer on the phone. History stays. */
    suspend fun unpair(peerDeviceId: String) {
        val record = grants.peer(peerDeviceId) ?: return
        grants.unpair(peerDeviceId)
        sessions.remove(peerDeviceId)?.close("unpaired")
        if (record.tlsPin.isNotBlank()) forgetSync(record.tlsPin)
        mutableStates.update { it - peerDeviceId }
    }

    /** Removing a saved computer also ends live control with the desktop app paired through it. */
    suspend fun unpairComputer(computerId: String) {
        val pins = targets().filter { it.computerId == computerId }.map { it.pin }.toSet()
        grants.peers().filter { it.tlsPin in pins }.forEach { unpair(it.peerDeviceId) }
    }

    /** Stopping chat sync with a computer also ends live control with it. */
    suspend fun unpairPin(pin: String) {
        recordFor(pin)?.let { unpair(it.peerDeviceId) }
    }

    /** The record for the computer paired under [pin], if live control was ever set up with it. */
    fun recordFor(pin: String): PeerControlRecord? = grants.peers().firstOrNull { it.tlsPin == pin }

    /**
     * Sets up live control with the computer paired under [pin]. [shares] is what the person on this phone
     * chose to share; the computer's person then decides what this phone may use there.
     */
    suspend fun enroll(pin: String, shares: Set<NodeGrant>): EnrollmentOutcome = withContext(Dispatchers.IO) {
        val target = targets().firstOrNull { it.pin == pin }
            ?: return@withContext EnrollmentOutcome(false, null, "Pair this computer for chat sync first.")
        // Opened first: an SSH route needs a suspending forward, and the exchange itself owns and closes it.
        val socket = openSocket(target)
        val outcome = try {
            NodeEnrollmentClient.enroll(
                open = { socket },
                localIdentity = identity(),
                syncKey = target.key,
                tlsPin = target.pin,
                sharedGrants = shares,
                grantStore = grants,
            )
        } finally {
            runCatching { socket.close() }
        }
        if (outcome.accepted) wake.update { it + 1 }
        outcome
    }

    /** Reads the computer's status when it shares it with this phone. */
    suspend fun peerStatus(peerDeviceId: String): NodeWireMessage.StatusResponse? {
        val session = session(peerDeviceId) ?: return null
        return runCatching {
            session.request(NodeWireMessage.StatusRequest(UUID.randomUUID().toString(), peerDeviceId))
        }.getOrNull() as? NodeWireMessage.StatusResponse
    }

    private suspend fun keepConnected() {
        val attempts = ConcurrentHashMap<String, Int>()
        while (scope.isActive) {
            val live = grants.peers().filter { it.confirmed && it.liveEnabled && it.outboundControlToken != null }
            // A peer that was unpaired or switched off loses its link.
            for (id in sessions.keys - live.map { it.peerDeviceId }.toSet()) sessions.remove(id)?.close("live-off")
            if (live.isEmpty() || !grants.liveChannelEnabled()) {
                mutableStates.value = emptyMap()
                waitForChange(60_000)
                continue
            }
            val known = targets()
            var next = 30_000L
            for (record in live) {
                if (session(record.peerDeviceId) != null) continue
                val target = known.firstOrNull { it.pin == record.tlsPin }
                if (target == null) {
                    setState(record.peerDeviceId, PeerLinkState(detail = "Pair this computer for chat sync again"))
                    continue
                }
                setState(record.peerDeviceId, PeerLinkState(route = route(target), detail = "Connecting…"))
                try {
                    val session = connect(target, record)
                    sessions[record.peerDeviceId] = session
                    attempts.remove(record.peerDeviceId)
                    setState(record.peerDeviceId, PeerLinkState(connected = true, route = session.route, detail = "Connected"))
                } catch (e: CancellationException) {
                    throw e
                } catch (refused: NodeLinkRejectedException) {
                    setState(record.peerDeviceId, PeerLinkState(route = route(target), detail = refused.message ?: "Refused by the computer"))
                    next = minOf(next, 60_000L)
                } catch (_: Exception) {
                    val tries = (attempts[record.peerDeviceId] ?: 0) + 1
                    attempts[record.peerDeviceId] = tries
                    setState(record.peerDeviceId, PeerLinkState(route = route(target), detail = "Not reachable · retrying"))
                    // Bounded backoff with jitter: 2 s, 4 s … up to a minute.
                    val wait = minOf(60_000L, 2_000L shl minOf(tries - 1, 5)) + Random.nextLong(0, 1_000)
                    next = minOf(next, wait)
                }
            }
            waitForChange(next)
        }
    }

    private suspend fun waitForChange(millis: Long) {
        val seen = wake.value
        val deadline = System.currentTimeMillis() + millis
        while (wake.value == seen && System.currentTimeMillis() < deadline && sessions.values.none { it.isClosed }) {
            delay(250)
        }
        sessions.entries.removeIf { it.value.isClosed }
    }

    private suspend fun connect(target: DesktopLinkTarget, record: PeerControlRecord): NodeMuxSession {
        val token = checkNotNull(record.outboundControlToken)
        val onClosed: (NodeMuxSession, String) -> Unit = { closed, reason ->
            sessions.remove(closed.peerIdentity.deviceId, closed)
            setState(closed.peerIdentity.deviceId, PeerLinkState(route = closed.route, detail = closedDetail(reason)))
            onSessionClosed(closed.peerIdentity.deviceId)
            wake.update { it + 1 }
        }
        val session = if (!target.viaSsh) {
            NodeLinkClient.connectDirect(
                host = target.host,
                pinnedCert = target.pin,
                localIdentity = identity(),
                authToken = token,
                grantStore = grants,
                statusProvider = status,
                onMessage = onMessage,
                onClosed = onClosed,
            )
        } else {
            val hub = checkNotNull(remote) { "SSH is not available" }
            NodeLinkClient.connectViaSsh(
                remoteHub = hub,
                computerId = checkNotNull(target.computerId),
                targetHost = target.host,
                expectedHostKey = checkNotNull(target.sshKey),
                pinnedCert = target.pin,
                localIdentity = identity(),
                authToken = token,
                grantStore = grants,
                statusProvider = status,
                onMessage = onMessage,
                onClosed = onClosed,
            )
        }
        // Never talk to a different device than the one the person set up, even behind the same certificate.
        if (session.peerIdentity.deviceId != record.peerDeviceId) {
            session.close("wrong-peer")
            throw IllegalStateException("A different computer answered")
        }
        return session
    }

    private suspend fun openSocket(target: DesktopLinkTarget): Socket {
        if (!target.viaSsh) return ChatLink.openPinned(target.host, target.pin)
        val hub = checkNotNull(remote) { "SSH is not available" }
        val forward = hub.openDesktopForward(checkNotNull(target.computerId), target.host, checkNotNull(target.sshKey))
        return try {
            ForwardedSocket(ChatLink.openPinned("127.0.0.1", target.pin, forward.localPort), forward)
        } catch (failure: Throwable) {
            runCatching { forward.close() }
            throw failure
        }
    }

    private fun route(target: DesktopLinkTarget) = if (target.viaSsh) PeerRouteKind.SSH_TUNNEL else PeerRouteKind.DIRECT

    private fun setState(peerDeviceId: String, state: PeerLinkState) {
        mutableStates.update { it + (peerDeviceId to state) }
    }

    private fun closeAll(reason: String) {
        val open = sessions.values.snapshot()
        sessions.clear()
        open.forEach { it.close(reason) }
        mutableStates.update { states -> states.mapValues { (_, s) -> s.copy(connected = false, detail = "Open while Mike is open") } }
    }

    private fun closedDetail(reason: String): String = when (reason) {
        "unpaired" -> "Unpaired"
        "peer-live-disabled" -> "Live control is off on the computer"
        "app-in-background", "live-off" -> "Live control off"
        else -> "Disconnected · retrying"
    }
}

/** A pinned TLS socket over an SSH forward; closing it also closes the forward. */
private class ForwardedSocket(
    private val inner: Socket,
    private val forward: java.io.Closeable,
) : Socket() {
    override fun getInputStream() = inner.getInputStream()
    override fun getOutputStream() = inner.getOutputStream()
    override fun setSoTimeout(timeout: Int) { inner.soTimeout = timeout }
    override fun getSoTimeout() = inner.soTimeout
    override fun close() {
        try { inner.close() } finally { forward.close() }
    }
}
