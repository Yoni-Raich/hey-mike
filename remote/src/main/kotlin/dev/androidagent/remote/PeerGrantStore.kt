/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.ConnectedNodesJson
import dev.androidagent.core.GrantDecision
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.PeerControlRecord
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerGrantState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList

/** Immediate notification emitted when local live access is reduced, disabled, or unpaired. */
data class AccessChangeEvent(
    /** Null when the global local live-channel switch was turned off. */
    val peerDeviceId: String?,
    val liveDisabled: Boolean = false,
    val unpaired: Boolean = false,
    val revokedGrants: Set<NodeGrant> = emptySet(),
    val revokedProjects: Set<String> = emptySet(),
    val currentGrants: Set<NodeGrant> = emptySet(),
    val currentProjects: Set<String> = emptySet(),
)

/**
 * Local encrypted store of paired peers, separate directional control tokens,
 * explicit capability grants, allowed project paths, and the local live-channel switch.
 *
 * Existing pairings default to sync-only (`confirmed = false`, `liveEnabled = false`,
 * no control tokens, empty grants). Every inbound check enforces target identity,
 * distinct control credentials, explicit grants, and canonical project boundaries.
 */
class PeerGrantStore(
    private val file: SealedLinkFile,
    val localDeviceId: String,
    val maxPeers: Int = Int.MAX_VALUE,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val lock = Any()
    private val listeners = CopyOnWriteArrayList<(AccessChangeEvent) -> Unit>()
    /** The saved permissions could not be read: every device has none until it is linked again. */
    @Volatile var unreadable = false
        private set
    private val mutableState: MutableStateFlow<PeerGrantState>
    val state: StateFlow<PeerGrantState>

    init {
        require(localDeviceId.isNotBlank()) { "localDeviceId must not be blank" }
        require(maxPeers >= 1) { "maxPeers must be at least 1" }
        val loaded = loadOrEmpty()
        mutableState = MutableStateFlow(loaded)
        state = mutableState.asStateFlow()
    }

    fun liveChannelEnabled(): Boolean = mutableState.value.liveChannelEnabled

    fun peer(peerDeviceId: String): PeerControlRecord? =
        mutableState.value.peers.firstOrNull { it.peerDeviceId == peerDeviceId }

    fun peers(): List<PeerControlRecord> = mutableState.value.peers

    fun addAccessChangeListener(listener: (AccessChangeEvent) -> Unit): () -> Unit {
        listeners += listener
        return { listeners.remove(listener) }
    }

    /**
     * Local rollback switch: turning this off closes live channels immediately while
     * preserving local chats, legacy sync pairings, SSH profiles, and host bindings.
     */
    fun setLiveChannelEnabled(enabled: Boolean) {
        val emitEvent: AccessChangeEvent?
        synchronized(lock) {
            val current = mutableState.value
            if (current.liveChannelEnabled == enabled) return
            val next = current.copy(liveChannelEnabled = enabled)
            persist(next)
            emitEvent = if (!enabled) {
                AccessChangeEvent(peerDeviceId = null, liveDisabled = true)
            } else {
                null
            }
        }
        emitEvent?.let(::notifyListeners)
    }

    /**
     * Records a sync-only pairing from the existing QR/TLS flow.
     * Grants remain empty and live control remains disabled until explicitly confirmed.
     */
    fun recordSyncOnlyPairing(
        peerDeviceId: String,
        displayName: String,
        kind: PeerDeviceKind,
        tlsPin: String = "",
        syncKey: String = "",
    ): PeerControlRecord {
        require(peerDeviceId.isNotBlank()) { "peerDeviceId must not be blank" }
        require(peerDeviceId != localDeviceId) { "A device cannot pair with itself" }
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
            if (existing == null && current.peers.size >= maxPeers) {
                throw IllegalStateException("Only $maxPeers paired peer is supported on this device.")
            }
            val record = if (existing != null) {
                existing.copy(
                    displayName = displayName.ifBlank { existing.displayName },
                    kind = kind,
                    tlsPin = tlsPin.ifBlank { existing.tlsPin },
                    syncKey = syncKey.ifBlank { existing.syncKey },
                )
            } else {
                PeerControlRecord(
                    peerDeviceId = peerDeviceId,
                    displayName = displayName.ifBlank { defaultNameFor(kind) },
                    kind = kind,
                    tlsPin = tlsPin,
                    syncKey = syncKey,
                    confirmed = false,
                    liveEnabled = false,
                    inboundControlToken = null,
                    outboundControlToken = null,
                    grants = emptySet(),
                    peerGrants = emptySet(),
                    allowedProjects = emptySet(),
                    allowEngineWideAccess = false,
                    pairedAtMs = clock(),
                )
            }
            val updatedPeers = current.peers.filterNot { it.peerDeviceId == peerDeviceId } + record
            persist(current.copy(peers = updatedPeers))
            return record
        }
    }

    /**
     * Confirms a paired peer locally on THIS device and binds a fresh inbound control credential
     * strictly separate from the sync key and from any outbound control token.
     */
    fun confirmInboundControl(
        peerDeviceId: String,
        grants: Set<NodeGrant>,
        allowedProjects: Set<String> = emptySet(),
        allowEngineWideAccess: Boolean = false,
        token: String = ChatLink.token(),
    ): PeerControlRecord {
        require(ChatLink.validToken(token)) { "Control token must be a valid 256-bit token" }
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
                ?: throw IllegalArgumentException("Unknown peer: $peerDeviceId")
            require(existing.syncKey.isEmpty() || !constantTimeEquals(token, existing.syncKey)) {
                "Control token must be distinct from the sync key"
            }
            require(existing.outboundControlToken == null || !constantTimeEquals(token, existing.outboundControlToken!!)) {
                "Inbound and outbound control tokens must be distinct"
            }
            val canonicalProjects = canonicalizeProjects(allowedProjects)
            val updated = existing.copy(
                confirmed = true,
                liveEnabled = true,
                inboundControlToken = token,
                grants = grants.toSet(),
                allowedProjects = canonicalProjects,
                allowEngineWideAccess = allowEngineWideAccess,
                confirmedAtMs = existing.confirmedAtMs ?: clock(),
            )
            persist(current.copy(peers = current.peers.map { if (it.peerDeviceId == peerDeviceId) updated else it }))
            return updated
        }
    }

    /**
     * Stores the separate control token issued by the peer so THIS device can authenticate
     * outbound requests to that peer.
     */
    fun bindOutboundControl(
        peerDeviceId: String,
        token: String,
        peerGrants: Set<NodeGrant> = emptySet(),
    ): PeerControlRecord {
        require(ChatLink.validToken(token)) { "Outbound control token must be a valid 256-bit token" }
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
                ?: throw IllegalArgumentException("Unknown peer: $peerDeviceId")
            require(existing.syncKey.isEmpty() || !constantTimeEquals(token, existing.syncKey)) {
                "Outbound control token must be distinct from the sync key"
            }
            require(existing.inboundControlToken == null || !constantTimeEquals(token, existing.inboundControlToken!!)) {
                "Outbound and inbound control tokens must be distinct"
            }
            val updated = existing.copy(
                outboundControlToken = token,
                peerGrants = peerGrants.toSet(),
            )
            persist(current.copy(peers = current.peers.map { if (it.peerDeviceId == peerDeviceId) updated else it }))
            return updated
        }
    }

    /**
     * Updates the explicit grants or allowed projects THIS device shares with [peerDeviceId].
     * Any removed grants or removed projects notify active sessions immediately.
     */
    fun updateGrants(
        peerDeviceId: String,
        grants: Set<NodeGrant>,
        allowedProjects: Set<String>? = null,
        allowEngineWideAccess: Boolean? = null,
    ): PeerControlRecord {
        val updated: PeerControlRecord
        val event: AccessChangeEvent?
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
                ?: throw IllegalArgumentException("Unknown peer: $peerDeviceId")
            val nextProjects = allowedProjects?.let(::canonicalizeProjects) ?: existing.allowedProjects
            val nextWide = allowEngineWideAccess ?: existing.allowEngineWideAccess
            updated = existing.copy(
                grants = grants.toSet(),
                allowedProjects = nextProjects,
                allowEngineWideAccess = nextWide,
            )
            persist(current.copy(peers = current.peers.map { if (it.peerDeviceId == peerDeviceId) updated else it }))
            val removedGrants = existing.grants - updated.grants
            val removedProjects = existing.allowedProjects - updated.allowedProjects
            event = if (removedGrants.isNotEmpty() || removedProjects.isNotEmpty() || existing.grants != updated.grants) {
                AccessChangeEvent(
                    peerDeviceId = peerDeviceId,
                    revokedGrants = removedGrants,
                    revokedProjects = removedProjects,
                    currentGrants = updated.grants,
                    currentProjects = updated.allowedProjects,
                )
            } else {
                null
            }
        }
        event?.let(::notifyListeners)
        return updated
    }

    /** Enables or disables live control for one peer while keeping its sync pairing record. */
    fun setPeerLiveEnabled(peerDeviceId: String, enabled: Boolean): PeerControlRecord {
        val updated: PeerControlRecord
        val event: AccessChangeEvent?
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
                ?: throw IllegalArgumentException("Unknown peer: $peerDeviceId")
            updated = existing.copy(liveEnabled = enabled)
            persist(current.copy(peers = current.peers.map { if (it.peerDeviceId == peerDeviceId) updated else it }))
            event = if (!enabled && existing.liveEnabled) {
                AccessChangeEvent(
                    peerDeviceId = peerDeviceId,
                    liveDisabled = true,
                    revokedGrants = existing.grants,
                    revokedProjects = existing.allowedProjects,
                )
            } else {
                null
            }
        }
        event?.let(::notifyListeners)
        return updated
    }

    /** Updates informational view of what the peer currently advertises as shared with THIS device. */
    fun updatePeerAdvertisedGrants(peerDeviceId: String, peerGrants: Set<NodeGrant>) {
        synchronized(lock) {
            val current = mutableState.value
            val existing = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId } ?: return
            if (existing.peerGrants == peerGrants) return
            val updated = existing.copy(peerGrants = peerGrants.toSet())
            persist(current.copy(peers = current.peers.map { if (it.peerDeviceId == peerDeviceId) updated else it }))
        }
    }

    /** Unpairs [peerDeviceId], dropping its keys/tokens and closing live channels immediately. */
    fun unpair(peerDeviceId: String) {
        val removed = synchronized(lock) {
            val current = mutableState.value
            val target = current.peers.firstOrNull { it.peerDeviceId == peerDeviceId } ?: return@synchronized null
            persist(current.copy(peers = current.peers.filterNot { it.peerDeviceId == peerDeviceId }))
            target
        } ?: return
        notifyListeners(
            AccessChangeEvent(
                peerDeviceId = peerDeviceId,
                liveDisabled = true,
                unpaired = true,
                revokedGrants = removed.grants,
                revokedProjects = removed.allowedProjects,
            ),
        )
    }

    /**
     * Authorizes a peer presenting [presentedToken] to authenticate inbound control
     * requests on THIS device.
     */
    fun authorizeInboundHandshake(
        peerDeviceId: String,
        presentedToken: String,
        protocolVersion: Int,
    ): GrantDecision {
        if (protocolVersion != NodeProtocol.VERSION) {
            return GrantDecision.deny(
                GrantDenialReason.PROTOCOL_MISMATCH,
                "Protocol version $protocolVersion is not supported (expected ${NodeProtocol.VERSION}).",
            )
        }
        val snapshot = mutableState.value
        if (!snapshot.liveChannelEnabled) {
            return GrantDecision.deny(GrantDenialReason.LIVE_DISABLED, "Live device link is disabled on this device.")
        }
        val record = snapshot.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
            ?: return if (maxPeers == 1 && snapshot.peers.isNotEmpty()) {
                GrantDecision.deny(GrantDenialReason.THIRD_DEVICE_REJECTED, "This device already has a paired peer.")
            } else {
                GrantDecision.deny(GrantDenialReason.UNKNOWN_PEER, "This peer is not paired with this device.")
            }
        if (record.syncKey.isNotEmpty() && constantTimeEquals(presentedToken, record.syncKey)) {
            return GrantDecision.deny(GrantDenialReason.SYNC_KEY_ONLY, "A sync-only key cannot open live control.")
        }
        if (!record.confirmed) {
            return GrantDecision.deny(GrantDenialReason.UNCONFIRMED_PEER, "Confirm live control on this device first.")
        }
        if (!record.liveEnabled) {
            return GrantDecision.deny(GrantDenialReason.LIVE_DISABLED, "Live control is turned off for this peer.")
        }
        val expected = record.inboundControlToken
            ?: return GrantDecision.deny(GrantDenialReason.INVALID_CREDENTIAL, "No control credential is bound for this peer.")
        if (!ChatLink.validToken(presentedToken) || !constantTimeEquals(presentedToken, expected)) {
            return GrantDecision.deny(GrantDenialReason.INVALID_CREDENTIAL, "Control credential rejected.")
        }
        return GrantDecision.allow()
    }

    /**
     * Enforces target identity, local live switch, peer confirmation, directional grant,
     * canonical project scope, and optional wide-access opt-in. Call on EVERY request
     * and AGAIN after user approval before performing any action.
     */
    fun authorizeInboundOperation(
        peerDeviceId: String,
        targetDeviceId: String,
        grant: NodeGrant,
        projectPath: String? = null,
        requiresWideAccess: Boolean = false,
    ): GrantDecision {
        if (targetDeviceId != localDeviceId) {
            return GrantDecision.deny(GrantDenialReason.WRONG_TARGET, "Request targeted a different device.")
        }
        val snapshot = mutableState.value
        if (!snapshot.liveChannelEnabled) {
            return GrantDecision.deny(GrantDenialReason.LIVE_DISABLED, "Live device link is disabled on this device.")
        }
        val record = snapshot.peers.firstOrNull { it.peerDeviceId == peerDeviceId }
            ?: return GrantDecision.deny(GrantDenialReason.UNKNOWN_PEER, "Unknown peer.")
        if (!record.confirmed) {
            return GrantDecision.deny(GrantDenialReason.UNCONFIRMED_PEER, "Peer is not confirmed for live control.")
        }
        if (!record.liveEnabled || record.inboundControlToken == null) {
            return GrantDecision.deny(GrantDenialReason.LIVE_DISABLED, "Live control is disabled for this peer.")
        }
        if (grant !in record.grants) {
            return GrantDecision.deny(GrantDenialReason.MISSING_GRANT, "Grant ${grant.name} is not enabled for this peer.")
        }
        if (projectPath != null && grant in PROJECT_SCOPED_GRANTS) {
            if (!isPathWithinAllowedProjects(projectPath, record.allowedProjects)) {
                return GrantDecision.deny(GrantDenialReason.PROJECT_NOT_ALLOWED, "Project path is outside allowed projects.")
            }
        }
        if (requiresWideAccess && !record.allowEngineWideAccess) {
            return GrantDecision.deny(
                GrantDenialReason.WIDE_ACCESS_REQUIRED,
                "This engine requires explicit wider-access opt-in on the host.",
            )
        }
        return GrantDecision.allow()
    }

    private fun loadOrEmpty(): PeerGrantState {
        // The Android Keystore can fail once and work a moment later.
        repeat(READ_TRIES) {
            val read = runCatching { file.read()?.let(ConnectedNodesJson::decodeGrantState) }
            if (read.isSuccess) return (read.getOrNull() ?: PeerGrantState()).copy(localDeviceId = localDeviceId)
        }
        unreadable = true
        return PeerGrantState(localDeviceId = localDeviceId)
    }

    private fun persist(next: PeerGrantState) {
        // Nothing may replace permissions that could not be read before a copy of them is kept.
        if (unreadable) { file.keepDamaged(); unreadable = false }
        file.write(ConnectedNodesJson.encodeGrantState(next))
        mutableState.value = next
    }

    private fun notifyListeners(event: AccessChangeEvent) {
        for (listener in listeners) {
            runCatching { listener(event) }
        }
    }

    companion object {
        private const val READ_TRIES = 3
        private val PROJECT_SCOPED_GRANTS = setOf(
            NodeGrant.START_RUNS,
            NodeGrant.RUN_COMMANDS,
            NodeGrant.FILE_TRANSFER,
        )

        fun canonicalizeProjects(paths: Set<String>): Set<String> =
            paths.mapNotNull { raw ->
                val trimmed = raw.trim()
                if (trimmed.isEmpty()) null else runCatching { File(trimmed).canonicalPath }.getOrNull()
            }.toSet()

        fun isPathWithinAllowedProjects(candidatePath: String, allowedRoots: Set<String>): Boolean {
            if (candidatePath.isBlank() || allowedRoots.isEmpty()) return false
            val candidate = runCatching { File(candidatePath).canonicalFile }.getOrNull() ?: return false
            return allowedRoots.any { root ->
                val allowed = runCatching { File(root).canonicalFile }.getOrNull() ?: return@any false
                isSameOrDescendant(candidate, allowed)
            }
        }

        fun isSameOrDescendant(child: File, ancestor: File): Boolean {
            var current: File? = child
            while (current != null) {
                if (current == ancestor) return true
                current = current.parentFile
            }
            return false
        }

        internal fun constantTimeEquals(a: String, b: String): Boolean =
            MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))

        private fun defaultNameFor(kind: PeerDeviceKind): String = when (kind) {
            PeerDeviceKind.PHONE -> "Mobile"
            PeerDeviceKind.DESKTOP -> "Pc"
            PeerDeviceKind.SERVER -> "Server"
            PeerDeviceKind.UNKNOWN -> "Device"
        }
    }
}
