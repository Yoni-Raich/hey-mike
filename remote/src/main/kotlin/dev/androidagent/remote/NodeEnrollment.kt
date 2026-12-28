/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.util.UUID

/** What the person on the target device is asked to decide. [callerShares] is what the caller already allowed. */
data class EnrollmentPrompt(
    val caller: PeerIdentity,
    val callerShares: Set<NodeGrant>,
)

/** The target person's answer: what this device lets the caller use, and in which project folders. */
data class EnrollmentDecision(
    val grants: Set<NodeGrant>,
    val allowedProjects: Set<String> = emptySet(),
)

/** The caller's view of a finished enrollment. */
data class EnrollmentOutcome(
    val accepted: Boolean,
    val peer: PeerIdentity?,
    val detail: String,
    val grantedToCaller: Set<NodeGrant> = emptySet(),
)

/**
 * Turns an existing chat-sync pairing into live control, with consent on both devices.
 *
 * - The sync key only proves the existing pairing. It never opens a live session (`PeerGrantStore` refuses it).
 * - Each device generates the credential that others must present to it, and stores it as its own inbound token.
 *   The caller sends its inbound token; the target generates the caller's token after a person confirms.
 * - Each device decides only what it shares. The caller confirms its side before it sends the request;
 *   the target asks its person through [confirm] and stores nothing if the answer is no or never comes.
 */
class NodeEnrollmentServer(
    private val localIdentity: () -> PeerIdentity,
    private val grantStore: PeerGrantStore,
    /** True when [key] is the sync key of the pairing on this device (constant-time compare). */
    private val syncKeyMatches: (key: String) -> Boolean,
    /** Blocks until a person answers on this device, or returns null to decline. Called off the UI thread. */
    private val confirm: (EnrollmentPrompt) -> EnrollmentDecision?,
) {
    /** Handles a socket whose UTF header already matched [NodeProtocol.ENROLL_PROTOCOL]. */
    fun handleConnection(socket: Socket, input: DataInputStream, output: DataOutputStream) {
        socket.soTimeout = READ_TIMEOUT_MS
        val request = readFrame(input) as? NodeWireMessage.EnrollRequest ?: return
        val me = localIdentity()
        fun refuse(detail: String) = writeFrame(output, NodeWireMessage.EnrollReply(identity = me, accepted = false, detail = detail))

        val caller = request.identity
        if (!isUuid(caller.deviceId) || caller.deviceId == me.deviceId) return refuse("This device ID is not valid.")
        if (caller.protocolVersion != NodeProtocol.VERSION) return refuse("Update Mike on both devices to set up live control.")
        if (!ChatLink.validToken(request.syncKey) || !syncKeyMatches(request.syncKey)) {
            return refuse("Pair the devices for chat sync first.")
        }
        if (!ChatLink.validToken(request.inboundToken) || request.inboundToken == request.syncKey) {
            return refuse("The request did not include a valid credential.")
        }
        val others = grantStore.peers().filter { it.peerDeviceId != caller.deviceId }
        val other = others.firstOrNull()
        if (other != null && others.size >= grantStore.maxPeers) {
            return refuse("${me.displayName} already has live control set up with ${other.displayName}. Unpair it first.")
        }

        // The person decides while the caller waits; the read timeout on the caller covers this wait.
        socket.soTimeout = 0
        val decision = runCatching { confirm(EnrollmentPrompt(caller, request.sharedGrants)) }.getOrNull()
            ?: return refuse("Declined on ${me.displayName}.")
        // Chat sync may have been disconnected while the person was reading.
        if (!syncKeyMatches(request.syncKey)) return refuse("Pair the devices for chat sync first.")

        val token = ChatLink.token()
        grantStore.recordSyncOnlyPairing(
            peerDeviceId = caller.deviceId,
            displayName = caller.displayName,
            kind = caller.kind,
            syncKey = request.syncKey,
        )
        // Enrolling again replaces both credentials of this pair; nothing else changes.
        val record = grantStore.confirmInboundControl(
            peerDeviceId = caller.deviceId,
            grants = decision.grants,
            allowedProjects = decision.allowedProjects,
            token = token,
        )
        grantStore.bindOutboundControl(caller.deviceId, request.inboundToken, peerGrants = request.sharedGrants)
        writeFrame(
            output,
            NodeWireMessage.EnrollReply(
                identity = me,
                accepted = true,
                token = token,
                grantedToCaller = record.grants,
                allowedProjects = record.allowedProjects,
            ),
        )
    }

    companion object {
        /** Long enough for a person to read the prompt; the request is refused, not stored, after it. */
        const val CONFIRM_WINDOW_MS = 3 * 60 * 1000
        private const val READ_TIMEOUT_MS = 10_000
    }
}

/** The caller side of [NodeEnrollmentServer]. */
object NodeEnrollmentClient {
    /**
     * Opens one enrollment exchange over [open] (a pinned TLS socket to the paired computer, direct or through
     * its SSH forward). [sharedGrants] must already be confirmed by the person on this device.
     * Stores the peer and both credentials only after the target accepted.
     */
    fun enroll(
        open: () -> Socket,
        localIdentity: PeerIdentity,
        syncKey: String,
        tlsPin: String,
        sharedGrants: Set<NodeGrant>,
        grantStore: PeerGrantStore,
    ): EnrollmentOutcome {
        require(ChatLink.validToken(syncKey)) { "Pair for chat sync first" }
        // Check every local limit before the computer asks its person, so a refusal here never leaves the
        // computer holding credentials this device did not keep.
        val known = grantStore.peers()
        if (known.none { it.tlsPin == tlsPin } && known.size >= grantStore.maxPeers) {
            return EnrollmentOutcome(false, null, "Unpair the other computer on this device first.")
        }
        val inbound = generateSequence { ChatLink.token() }.first { it != syncKey }
        val reply = open().use { socket ->
            socket.soTimeout = NodeEnrollmentServer.CONFIRM_WINDOW_MS + 15_000
            val output = DataOutputStream(socket.getOutputStream())
            val input = DataInputStream(socket.getInputStream())
            output.writeUTF(NodeProtocol.ENROLL_PROTOCOL)
            writeFrame(output, NodeWireMessage.EnrollRequest(localIdentity, syncKey, inbound, sharedGrants))
            readFrame(input) as? NodeWireMessage.EnrollReply
        } ?: return EnrollmentOutcome(false, null, "The computer did not answer. Update Mike on the computer.")

        if (!reply.accepted) return EnrollmentOutcome(false, reply.identity, reply.detail.ifBlank { "Declined." })
        val token = reply.token
        val peer = reply.identity
        if (token == null || !ChatLink.validToken(token) || token == syncKey || token == inbound ||
            !isUuid(peer.deviceId) || peer.deviceId == localIdentity.deviceId
        ) {
            return EnrollmentOutcome(false, peer, "The computer sent an answer Mike cannot use.")
        }
        grantStore.recordSyncOnlyPairing(
            peerDeviceId = peer.deviceId,
            displayName = peer.displayName,
            kind = if (peer.kind == PeerDeviceKind.UNKNOWN) PeerDeviceKind.DESKTOP else peer.kind,
            tlsPin = tlsPin,
            syncKey = syncKey,
        )
        grantStore.confirmInboundControl(peer.deviceId, sharedGrants, token = inbound)
        grantStore.bindOutboundControl(peer.deviceId, token, peerGrants = reply.grantedToCaller)
        return EnrollmentOutcome(true, peer, "", reply.grantedToCaller)
    }
}

private fun isUuid(text: String): Boolean =
    text.length == 36 && runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)

private fun writeFrame(output: DataOutputStream, message: NodeWireMessage) {
    val bytes = NodeProtocol.encodeEnvelope(NodeWireEnvelope(seq = 0L, priority = NodeFramePriority.CONTROL, message = message))
    output.writeInt(bytes.size)
    output.write(bytes)
    output.flush()
}

private fun readFrame(input: DataInputStream): NodeWireMessage? = runCatching {
    val size = input.readInt()
    require(size in 1..ENROLL_FRAME_LIMIT)
    val bytes = ByteArray(size).also(input::readFully)
    NodeProtocol.decodeEnvelope(bytes, ENROLL_FRAME_LIMIT).message
}.getOrNull()

private const val ENROLL_FRAME_LIMIT = 64 * 1024
