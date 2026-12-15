/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Device class of a paired node. */
@Serializable
enum class PeerDeviceKind {
    PHONE,
    DESKTOP,
    SERVER,
    UNKNOWN,
}

/** Route used for the live channel between paired nodes. */
@Serializable
enum class PeerRouteKind {
    DIRECT,
    SSH_TUNNEL,
    UNKNOWN,
}

/**
 * Explicit capability grants shared by one device with a confirmed paired peer.
 * Grants are always directional and enforced by the target device on every request
 * and again after any user approval.
 */
@Serializable
enum class NodeGrant {
    VIEW_CHATS,
    START_RUNS,
    ANSWER_APPROVALS,
    READ_DEVICE_STATUS,
    SCREEN_CONTROL,
    FILE_TRANSFER,
    RUN_COMMANDS,
    PORT_FORWARDING,
}

/** Direction of a control relationship between two paired devices. */
@Serializable
enum class ControlDirection {
    PHONE_TO_DESKTOP,
    DESKTOP_TO_PHONE,
}

/** Typed denial reasons for live link authentication and operation checks. */
@Serializable
enum class GrantDenialReason {
    LIVE_DISABLED,
    UNKNOWN_PEER,
    UNCONFIRMED_PEER,
    INVALID_CREDENTIAL,
    SYNC_KEY_ONLY,
    MISSING_GRANT,
    PROJECT_NOT_ALLOWED,
    WIDE_ACCESS_REQUIRED,
    THIRD_DEVICE_REJECTED,
    WRONG_TARGET,
    PROTOCOL_MISMATCH,
    EXPIRED,
}

/** Result of evaluating whether a peer may perform an operation on this device. */
@Serializable
data class GrantDecision(
    val allowed: Boolean,
    val reason: GrantDenialReason? = null,
    val detail: String = "",
) {
    companion object {
        fun allow(): GrantDecision = GrantDecision(allowed = true)
        fun deny(reason: GrantDenialReason, detail: String = ""): GrantDecision =
            GrantDecision(allowed = false, reason = reason, detail = detail)
    }
}

/**
 * Stable identity advertised during `mike-node/1` handshake and status checks.
 * [deviceId] is a persistent UUID, separate from display names, SSH entries,
 * addresses, and provider accounts.
 */
@Serializable
data class PeerIdentity(
    val deviceId: String,
    val displayName: String,
    val kind: PeerDeviceKind,
    val appVersion: String,
    val protocolVersion: Int = NodeProtocol.VERSION,
    val capabilities: Set<String> = emptySet(),
    val supportedEngines: Set<EngineKind> = emptySet(),
)

/**
 * Persisted local control record for one paired peer.
 * Existing sync pairings start with [confirmed] = false, [liveEnabled] = false,
 * no control tokens, and empty [grants].
 */
@Serializable
data class PeerControlRecord(
    val peerDeviceId: String,
    val displayName: String,
    val kind: PeerDeviceKind,
    val tlsPin: String = "",
    /** Reference to the legacy sync bearer key so control tokens are guaranteed distinct. */
    val syncKey: String = "",
    val confirmed: Boolean = false,
    val liveEnabled: Boolean = false,
    /** Token the peer must present to authenticate requests aimed at THIS device. */
    val inboundControlToken: String? = null,
    /** Token THIS device presents to authenticate requests aimed at the peer. */
    val outboundControlToken: String? = null,
    /** Grants THIS device shares with the peer ("What this device shares"). */
    val grants: Set<NodeGrant> = emptySet(),
    /** Last negotiated grants the peer shares with THIS device ("What I can use on peer"). */
    val peerGrants: Set<NodeGrant> = emptySet(),
    /** Canonical project directories on THIS device allowed for remote runs, commands, or files. */
    val allowedProjects: Set<String> = emptySet(),
    /** Explicit opt-in when an engine's native access cannot be restricted to [allowedProjects]. */
    val allowEngineWideAccess: Boolean = false,
    val pairedAtMs: Long = 0L,
    val confirmedAtMs: Long? = null,
)

/** Whole persisted state of a device's paired peer grants and local live kill-switch. */
@Serializable
data class PeerGrantState(
    val localDeviceId: String = "",
    /** Local switch that closes all live channels while preserving local chats, sync and SSH. */
    val liveChannelEnabled: Boolean = true,
    val peers: List<PeerControlRecord> = emptyList(),
)

/** Serializable JSON codec shared by modules that do not run the Kotlin serialization compiler plugin. */
object ConnectedNodesJson {
    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "type"
    }

    fun encodeGrantState(state: PeerGrantState): ByteArray =
        json.encodeToString(state).toByteArray(Charsets.UTF_8)

    fun decodeGrantState(bytes: ByteArray): PeerGrantState =
        json.decodeFromString(PeerGrantState.serializer(), bytes.toString(Charsets.UTF_8))
}
