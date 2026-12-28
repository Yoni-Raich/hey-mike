/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Priority lane on a multiplexed `mike-node/1` connection. [CONTROL] always overtakes [DATA]. */
@Serializable
enum class NodeFramePriority {
    CONTROL,
    DATA,
}

/** Framed wire envelope for `mike-node/1`. */
@Serializable
data class NodeWireEnvelope(
    val seq: Long,
    val correlationId: String = "",
    val priority: NodeFramePriority = NodeFramePriority.DATA,
    val message: NodeWireMessage,
)

/** Compact per-engine health summary safe to share with an authorized peer. */
@Serializable
data class NodeEngineSummary(
    val engine: EngineKind,
    val availability: String,
    val accountStatus: String,
    val modelCount: Int = 0,
    val catalogStale: Boolean = false,
    val supportsProjectScopeOnly: Boolean = true,
)

/** Compact chat message projection over `mike-node/1`. */
@Serializable
data class NodeChatMessageWire(
    val id: String,
    val role: String,
    val text: String,
    val createdAt: Long,
    val textRevision: Long = 0L,
    val streaming: Boolean = false,
)

/** Pending approval card metadata bound to peer, run, exact action hash, target and expiry. */
@Serializable
data class NodePendingApprovalWire(
    val approvalId: String,
    val chatId: String,
    val runId: String,
    val targetDeviceId: String,
    val targetDisplayName: String,
    val title: String,
    val detail: String,
    val actionHash: String,
    val expiresAtMs: Long,
    val localOnly: Boolean = false,
)

/** Summary of active remote-initiated work currently running on a host or target. */
@Serializable
data class NodeActiveWorkWire(
    val chatId: String,
    val runId: String,
    val initiatorPeerId: String,
    val summary: String,
    val startedAtMs: Long,
)

/** One chat running on a device now, whoever started it. Sent only to a peer that may view the chats. */
@Serializable
data class NodeActiveChatWire(
    val chatId: String,
    /** A `ChatStatus` name. */
    val status: String,
    /** What the status is about: the tool, the command, the question. */
    val detail: String? = null,
    val startedAtMs: Long? = null,
)

/** Narrow versioned message set for `mike-node/1`. */
@Serializable
sealed interface NodeWireMessage {
    @Serializable @SerialName("codexRequest")
    data class CodexRequest(val target: String, val lease: String, val checkOnly: Boolean, val end: Boolean = false) : NodeWireMessage

    @Serializable @SerialName("codexReply")
    data class CodexReply(
        val allowed: Boolean, val access: String = "", val account: String = "", val plan: String? = null,
        /** Why not, in words for the user. Empty from an older phone. */
        val reason: String = "",
    ) : NodeWireMessage {
        override fun toString() = "CodexReply(redacted)"
    }

    // ---- Handshake & link control ----

    @Serializable
    @SerialName("hello")
    data class Hello(
        val identity: PeerIdentity,
        val authToken: String,
        val route: PeerRouteKind = PeerRouteKind.DIRECT,
        val maxFrameBytes: Int = NodeProtocol.MAX_FRAME_BYTES,
    ) : NodeWireMessage

    @Serializable
    @SerialName("welcome")
    data class Welcome(
        val identity: PeerIdentity,
        val accepted: Boolean,
        val denialReason: GrantDenialReason? = null,
        val detail: String = "",
        val grantedToCaller: Set<NodeGrant> = emptySet(),
        val allowedProjects: Set<String> = emptySet(),
        /** Separate control token authorizing the responder to invoke operations on the caller. */
        val reverseAuthToken: String? = null,
        val maxFrameBytes: Int = NodeProtocol.MAX_FRAME_BYTES,
    ) : NodeWireMessage

    @Serializable
    @SerialName("ping")
    data class Ping(val sentAtMs: Long) : NodeWireMessage

    @Serializable
    @SerialName("pong")
    data class Pong(val sentAtMs: Long) : NodeWireMessage

    @Serializable
    @SerialName("grants_changed")
    data class GrantsChanged(
        val grantedToPeer: Set<NodeGrant>,
        val allowedProjects: Set<String> = emptySet(),
        val liveEnabled: Boolean = true,
    ) : NodeWireMessage

    @Serializable
    @SerialName("error")
    data class ErrorFrame(
        val requestId: String = "",
        val code: String,
        val denialReason: GrantDenialReason? = null,
        val message: String,
    ) : NodeWireMessage

    // ---- Status ----

    @Serializable
    @SerialName("status_request")
    data class StatusRequest(
        val requestId: String,
        val targetDeviceId: String,
    ) : NodeWireMessage

    @Serializable
    @SerialName("status_response")
    data class StatusResponse(
        val requestId: String,
        val identity: PeerIdentity,
        val reachable: Boolean = true,
        val appForeground: Boolean = true,
        val batteryPercent: Int? = null,
        val charging: Boolean? = null,
        val activeRuns: Int = 0,
        val activeRemoteWork: List<NodeActiveWorkWire> = emptyList(),
        val engines: List<NodeEngineSummary> = emptyList(),
        val grantedToCaller: Set<NodeGrant> = emptySet(),
        val allowedProjects: Set<String> = emptySet(),
        val allowEngineWideAccess: Boolean = false,
        val activeChats: List<NodeActiveChatWire> = emptyList(),
    ) : NodeWireMessage

    // ---- Live chats, runs, outcomes, stop & approvals ----

    @Serializable
    @SerialName("watch_chat")
    data class WatchChat(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
        val lastSeenSeq: Long = 0L,
    ) : NodeWireMessage

    @Serializable
    @SerialName("unwatch_chat")
    data class UnwatchChat(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
    ) : NodeWireMessage

    @Serializable
    @SerialName("chat_snapshot")
    data class ChatSnapshot(
        val requestId: String = "",
        val hostDeviceId: String,
        val chatId: String,
        val title: String,
        val engine: EngineKind,
        val projectPath: String? = null,
        val runId: String? = null,
        val runStatus: String = "IDLE",
        val runSeq: Long = 0L,
        val messages: List<NodeChatMessageWire> = emptyList(),
        val streamingText: String? = null,
        val queuedCount: Int = 0,
        val pendingApproval: NodePendingApprovalWire? = null,
        val gone: Boolean = false,
        /** What the run does now, or the question it asks. */
        val runDetail: String? = null,
        val startedAtMs: Long? = null,
    ) : NodeWireMessage

    @Serializable
    @SerialName("chat_delta")
    data class ChatDelta(
        val hostDeviceId: String,
        val chatId: String,
        val runId: String? = null,
        val runSeq: Long,
        val runStatus: String,
        val streamingText: String? = null,
        val appendedMessages: List<NodeChatMessageWire> = emptyList(),
        val queuedCount: Int = 0,
        val pendingApproval: NodePendingApprovalWire? = null,
        val runDetail: String? = null,
        val startedAtMs: Long? = null,
    ) : NodeWireMessage

    @Serializable
    @SerialName("submit_turn")
    data class SubmitTurn(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String? = null,
        val prompt: String,
        val payloadHash: String,
        val engine: EngineKind? = null,
        val model: String? = null,
        val projectPath: String? = null,
        val requiresWideAccess: Boolean = false,
        /** A turn of its own after the run that goes now, instead of joining that run. */
        val queue: Boolean = false,
        /** A live reply belongs only to the run that was on screen. */
        val expectedRunId: String? = null,
    ) : NodeWireMessage

    @Serializable
    @SerialName("submit_accepted")
    data class SubmitAccepted(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
        val runId: String,
        val queueId: String? = null,
        val duplicate: Boolean = false,
    ) : NodeWireMessage

    @Serializable
    @SerialName("query_outcome")
    data class QueryOutcome(
        val requestId: String,
        val hostDeviceId: String,
        val queriedRequestId: String,
    ) : NodeWireMessage

    @Serializable
    @SerialName("outcome_reply")
    data class OutcomeReply(
        val requestId: String,
        val hostDeviceId: String,
        val queriedRequestId: String,
        val state: String,
        val chatId: String? = null,
        val runId: String? = null,
        val queueId: String? = null,
        val detail: String = "",
    ) : NodeWireMessage

    @Serializable
    @SerialName("stop_run")
    data class StopRun(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
        val runId: String,
    ) : NodeWireMessage

    @Serializable
    @SerialName("stop_reply")
    data class StopReply(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
        val runId: String,
        val confirmed: Boolean,
        val state: String,
        val detail: String = "",
    ) : NodeWireMessage

    @Serializable
    @SerialName("approval_decision")
    data class ApprovalDecision(
        val requestId: String,
        val hostDeviceId: String,
        val chatId: String,
        val runId: String,
        val approvalId: String,
        val actionHash: String,
        val approved: Boolean,
    ) : NodeWireMessage

    @Serializable
    @SerialName("approval_reply")
    data class ApprovalReply(
        val requestId: String,
        val hostDeviceId: String,
        val approvalId: String,
        val status: String,
        val detail: String = "",
    ) : NodeWireMessage

    // ---- Remote tools ----

    @Serializable
    @SerialName("tool_invoke")
    data class ToolInvoke(
        val requestId: String,
        val targetDeviceId: String,
        val runId: String,
        val chatId: String,
        val toolName: String,
        val argumentsJson: String,
        val payloadHash: String,
        val projectPath: String? = null,
        val approvalId: String? = null,
    ) : NodeWireMessage

    @Serializable
    @SerialName("tool_reply")
    data class ToolReply(
        val requestId: String,
        val targetDeviceId: String,
        val ok: Boolean,
        val output: String = "",
        val errorCode: String? = null,
        val errorMessage: String = "",
        val pendingApproval: NodePendingApprovalWire? = null,
    ) : NodeWireMessage

    // ---- Scoped file transfer ----

    @Serializable
    @SerialName("file_transfer_init")
    data class FileTransferInit(
        val requestId: String,
        val targetDeviceId: String,
        val direction: String,
        val scope: String,
        val scopeRoot: String,
        val relativePath: String,
        val totalBytes: Long,
        val sha256: String,
        val overwriteConsent: Boolean = false,
    ) : NodeWireMessage

    @Serializable
    @SerialName("file_transfer_ready")
    data class FileTransferReady(
        val requestId: String,
        val transferId: String,
        val accepted: Boolean,
        val errorCode: String? = null,
        val message: String = "",
    ) : NodeWireMessage

    @Serializable
    @SerialName("file_chunk")
    data class FileChunk(
        val transferId: String,
        val offset: Long,
        val dataBase64: String,
        val eof: Boolean = false,
    ) : NodeWireMessage

    @Serializable
    @SerialName("file_transfer_done")
    data class FileTransferDone(
        val requestId: String,
        val transferId: String,
        val ok: Boolean,
        val sha256: String = "",
        val errorCode: String? = null,
        val message: String = "",
    ) : NodeWireMessage

    // ---- Run-bound loopback preview tunnel ----

    @Serializable
    @SerialName("preview_open")
    data class PreviewOpen(
        val requestId: String,
        val targetDeviceId: String,
        val runId: String,
        val hostLocalPort: Int,
        val ttlMs: Long = 300_000L,
    ) : NodeWireMessage

    @Serializable
    @SerialName("preview_opened")
    data class PreviewOpened(
        val requestId: String,
        val tunnelId: String,
        val accepted: Boolean,
        val expiresAtMs: Long = 0L,
        val errorCode: String? = null,
        val message: String = "",
    ) : NodeWireMessage

    @Serializable
    @SerialName("preview_data")
    data class PreviewData(
        val tunnelId: String,
        val streamId: String,
        val dataBase64: String = "",
        val eof: Boolean = false,
        val closeStream: Boolean = false,
    ) : NodeWireMessage

    @Serializable
    @SerialName("preview_close")
    data class PreviewClose(
        val requestId: String = "",
        val tunnelId: String,
        val reason: String = "",
    ) : NodeWireMessage

    // ---- Live-control enrollment (separate `mike-node-enroll/1` header, one request and one reply) ----

    /**
     * Sent by a device that is already paired for chat sync. [syncKey] proves that pairing; it never grants
     * control by itself. [inboundToken] is the credential the target must later present to the caller, chosen
     * by the caller for its own inbound side. [sharedGrants] is what the caller already confirmed it shares.
     */
    @Serializable
    @SerialName("enroll_request")
    data class EnrollRequest(
        val identity: PeerIdentity,
        val syncKey: String,
        val inboundToken: String,
        val sharedGrants: Set<NodeGrant> = emptySet(),
    ) : NodeWireMessage

    /**
     * The target's answer after a person decided on the target. [token] is the caller's credential on the
     * target, generated by the target. Declining or a timeout returns [accepted] = false and no token.
     */
    @Serializable
    @SerialName("enroll_reply")
    data class EnrollReply(
        val identity: PeerIdentity,
        val accepted: Boolean,
        val detail: String = "",
        val token: String? = null,
        val grantedToCaller: Set<NodeGrant> = emptySet(),
        val allowedProjects: Set<String> = emptySet(),
    ) : NodeWireMessage
}

/** Protocol constants and bounded JSON wire codec for `mike-node/1`. */
object NodeProtocol {
    const val PROTOCOL = "mike-node/1"
    /** Header for the one-shot enrollment exchange on the same pinned TLS listener. */
    const val ENROLL_PROTOCOL = "mike-node-enroll/1"
    const val VERSION = 1
    const val MAX_FRAME_BYTES = 1 * 1024 * 1024
    const val MAX_QUEUE_DEPTH = 256
    const val DEFAULT_REQUEST_TIMEOUT_MS = 15_000L
    const val HEARTBEAT_INTERVAL_MS = 15_000L
    const val HEARTBEAT_TIMEOUT_MS = 45_000L

    val json: Json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        classDiscriminator = "kind"
    }

    fun encodeEnvelope(envelope: NodeWireEnvelope, maxBytes: Int = MAX_FRAME_BYTES): ByteArray {
        val cap = maxBytes.coerceIn(1, MAX_FRAME_BYTES)
        val bytes = json.encodeToString(envelope).toByteArray(Charsets.UTF_8)
        require(bytes.size <= cap) { "Wire frame exceeds limit ($cap bytes)" }
        return bytes
    }

    fun decodeEnvelope(bytes: ByteArray, maxBytes: Int = MAX_FRAME_BYTES): NodeWireEnvelope {
        val cap = maxBytes.coerceIn(1, MAX_FRAME_BYTES)
        require(bytes.size in 1..cap) { "Wire frame size out of range: ${bytes.size}" }
        return json.decodeFromString(NodeWireEnvelope.serializer(), bytes.toString(Charsets.UTF_8))
    }

    fun defaultPriority(message: NodeWireMessage): NodeFramePriority = when (message) {
        is NodeWireMessage.Hello,
        is NodeWireMessage.Welcome,
        is NodeWireMessage.Ping,
        is NodeWireMessage.Pong,
        is NodeWireMessage.GrantsChanged,
        is NodeWireMessage.ErrorFrame,
        is NodeWireMessage.StopRun,
        is NodeWireMessage.StopReply,
        is NodeWireMessage.ApprovalDecision,
        is NodeWireMessage.ApprovalReply,
        is NodeWireMessage.PreviewClose,
        -> NodeFramePriority.CONTROL
        else -> NodeFramePriority.DATA
    }
}
