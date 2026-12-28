/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.ChatHostBindingStore
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.EngineKind
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.LedgerRecordResult
import dev.androidagent.core.NodeChatMessageWire
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodePendingApprovalWire
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RequestOutcomeState
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.SyncPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID

/** Live view of one chat watched over `mike-node/1`. */
data class RemoteChatView(
    val hostDeviceId: String,
    val hostDisplayName: String,
    val chatId: String,
    val title: String,
    val engine: EngineKind,
    val projectPath: String? = null,
    val runId: String? = null,
    val runStatus: String = "IDLE",
    val lastSeq: Long = 0L,
    val messages: List<NodeChatMessageWire> = emptyList(),
    val streamingText: String? = null,
    val queuedCount: Int = 0,
    val pendingApproval: NodePendingApprovalWire? = null,
    val stopUnconfirmed: Boolean = false,
    val outcomeUnknownRequestId: String? = null,
    val gone: Boolean = false,
    /** What the host says the run is doing, in its own words. */
    val runDetail: String? = null,
    val startedAtMs: Long? = null,
) {
    /** A run is open in this chat on the host, also while it waits for the user. */
    val active: Boolean get() = !gone && runStatus in ACTIVE_RUN_STATUSES
}

/** Statuses of an open run: the host's `ChatStatus` names, and the phases older hosts sent. */
val ACTIVE_RUN_STATUSES: Set<String> = setOf(
    "STARTING", "WORKING", "THINKING", "TOOL", "CONTROLLING", "STOPPING",
    "WAITING_FOR_RESET", "NEEDS_APPROVAL", "NEEDS_ANSWER", "NEEDS_PANEL",
)

/** Outcome of submitting a remote turn over `mike-node/1`. Never falls back to SSH. */
sealed interface RemoteSubmitResult {
    data class Accepted(
        val requestId: String,
        val chatId: String,
        val runId: String,
        val queueId: String?,
        val duplicate: Boolean,
    ) : RemoteSubmitResult

    data class Denied(
        val requestId: String,
        val reason: GrantDenialReason?,
        val code: String,
        val message: String,
    ) : RemoteSubmitResult

    /**
     * Link dropped or timed out before host confirmation arrived.
     * Caller MUST query outcome on reconnect and NEVER auto-resend.
     */
    data class Unconfirmed(val requestId: String, val message: String) : RemoteSubmitResult
}

/** Result of reconciling one unconfirmed request after reconnecting. */
data class ReconciledOutcome(
    val requestId: String,
    val state: RequestOutcomeState,
    val chatId: String? = null,
    val runId: String? = null,
    val detail: String = "",
)

/** Result of requesting Stop on a specific remote run. */
data class RemoteStopResult(
    val confirmed: Boolean,
    val state: String,
    val detail: String = "",
)

/**
 * Client-side controller for watching, submitting, stopping, approving, and reconciling
 * live remote chats over `mike-node/1`.
 *
 * Guarantees:
 * - Saves `requestId` + `payloadHash` in [ledger] BEFORE sending.
 * - Never auto-replays a turn or falls back to SSH when the node denies or disconnects.
 * - Deduplicates `ChatDelta` by `runSeq`, refreshes snapshot on sequence gap, and merges
 *   completed UUID messages into [syncStore] so live previews and later `ChatSync` pages
 *   converge to one row.
 */
class RemoteNodeClient(
    private val localDeviceId: String,
    val ledger: RequestLedger,
    val hostBindings: ChatHostBindingStore,
    private val syncStore: ChatSyncStore? = null,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableWatched = MutableStateFlow<Map<String, RemoteChatView>>(emptyMap())
    val watchedChats: StateFlow<Map<String, RemoteChatView>> = mutableWatched.asStateFlow()

    /** Handles unsolicited server push frames (such as `ChatDelta` and `ChatSnapshot`). */
    suspend fun onIncomingEnvelope(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        when (val msg = envelope.message) {
            is NodeWireMessage.ChatSnapshot -> applySnapshot(session.peerIdentity.displayName, msg)
            is NodeWireMessage.ChatDelta -> applyDelta(session, msg)
            else -> Unit
        }
    }

    /** Subscribes to live updates for [chatId] on [hostDeviceId]. */
    suspend fun watchChat(session: NodeMuxSession, hostDeviceId: String, chatId: String): RemoteChatView {
        val currentSeq = mutableWatched.value[chatId]?.lastSeq ?: 0L
        val reply = session.request(
            NodeWireMessage.WatchChat(
                requestId = UUID.randomUUID().toString(),
                hostDeviceId = hostDeviceId,
                chatId = chatId,
                lastSeenSeq = currentSeq,
            ),
        )
        return when (reply) {
            is NodeWireMessage.ChatSnapshot -> applySnapshot(session.peerIdentity.displayName, reply)
            is NodeWireMessage.ErrorFrame -> throw IOException(reply.message)
            else -> throw IOException("Unexpected reply to WatchChat: ${reply::class.simpleName}")
        }
    }

    suspend fun unwatchChat(session: NodeMuxSession, hostDeviceId: String, chatId: String) {
        runCatching {
            session.send(
                NodeWireMessage.UnwatchChat(
                    requestId = UUID.randomUUID().toString(),
                    hostDeviceId = hostDeviceId,
                    chatId = chatId,
                ),
                priority = NodeFramePriority.CONTROL,
            )
        }
    }

    /**
     * Persists the outbound request in [ledger] BEFORE sending `SubmitTurn`.
     * Never falls back to SSH on denial or disconnect.
     */
    suspend fun submitTurn(
        session: NodeMuxSession,
        hostDeviceId: String,
        chatId: String?,
        prompt: String,
        engine: EngineKind? = null,
        model: String? = null,
        projectPath: String? = null,
        requiresWideAccess: Boolean = false,
        requestId: String = UUID.randomUUID().toString(),
        queue: Boolean = false,
        expectedRunId: String? = null,
    ): RemoteSubmitResult {
        val baseHash = RequestLedger.payloadHash(
            hostDeviceId, chatId, prompt, engine?.name, model, projectPath, requiresWideAccess.toString(),
        )
        val payloadHash = if (expectedRunId == null && !queue) baseHash
            else RequestLedger.payloadHash(baseHash, expectedRunId, queue.toString())
        when (val recorded = ledger.recordOutboundBeforeSend(requestId, payloadHash, localDeviceId, hostDeviceId, chatId)) {
            is LedgerRecordResult.Conflict -> {
                return RemoteSubmitResult.Denied(
                    requestId = requestId,
                    reason = null,
                    code = "CONFLICT",
                    message = "Request ID already exists with different payload.",
                )
            }
            is LedgerRecordResult.Duplicate -> {
                val existing = recorded.entry
                val existingChatId = existing.chatId
                val existingRunId = existing.runId
                if (existing.state == RequestOutcomeState.ACCEPTED && existingChatId != null && existingRunId != null) {
                    return RemoteSubmitResult.Accepted(
                        requestId = requestId,
                        chatId = existingChatId,
                        runId = existingRunId,
                        queueId = existing.queueId,
                        duplicate = true,
                    )
                }
            }
            is LedgerRecordResult.Recorded -> Unit
        }

        val reply = try {
            session.request(
                NodeWireMessage.SubmitTurn(
                    requestId = requestId,
                    hostDeviceId = hostDeviceId,
                    chatId = chatId,
                    prompt = prompt,
                    payloadHash = payloadHash,
                    engine = engine,
                    model = model,
                    projectPath = projectPath,
                    requiresWideAccess = requiresWideAccess,
                    queue = queue,
                    expectedRunId = expectedRunId,
                ),
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            return RemoteSubmitResult.Unconfirmed(
                requestId = requestId,
                message = error.message ?: "Link lost before host confirmed submission.",
            )
        }

        return when (reply) {
            is NodeWireMessage.SubmitAccepted -> {
                ledger.updateState(
                    requestId = requestId,
                    state = RequestOutcomeState.ACCEPTED,
                    chatId = reply.chatId,
                    runId = reply.runId,
                    queueId = reply.queueId,
                )
                hostBindings.bind(
                    chatId = reply.chatId,
                    homeNodeId = hostDeviceId,
                    homeDisplayName = session.peerIdentity.displayName,
                    projectPath = projectPath,
                    route = session.route,
                )
                RemoteSubmitResult.Accepted(
                    requestId = requestId,
                    chatId = reply.chatId,
                    runId = reply.runId,
                    queueId = reply.queueId,
                    duplicate = reply.duplicate,
                )
            }
            is NodeWireMessage.ErrorFrame -> {
                val state = if (reply.denialReason != null) RequestOutcomeState.DENIED else RequestOutcomeState.FAILED
                ledger.updateState(requestId = requestId, state = state, detail = reply.message)
                RemoteSubmitResult.Denied(
                    requestId = requestId,
                    reason = reply.denialReason,
                    code = reply.code,
                    message = reply.message,
                )
            }
            else -> RemoteSubmitResult.Unconfirmed(
                requestId = requestId,
                message = "Unexpected response type ${reply::class.simpleName}.",
            )
        }
    }

    /**
     * Queries the host for every unconfirmed outbound request on reconnect.
     * - If accepted/completed on the host: binds & re-attaches via `WatchChat` without resending.
     * - If unknown on the host: marks `OUTCOME_UNKNOWN` ("Outcome unknown") and never replays.
     */
    suspend fun reconcilePending(session: NodeMuxSession, hostDeviceId: String): List<ReconciledOutcome> {
        val pending = ledger.pendingVerification(hostDeviceId)
        val outcomes = mutableListOf<ReconciledOutcome>()
        for (entry in pending) {
            val reply = session.request(
                NodeWireMessage.QueryOutcome(
                    requestId = UUID.randomUUID().toString(),
                    hostDeviceId = hostDeviceId,
                    queriedRequestId = entry.requestId,
                ),
            )
            if (reply !is NodeWireMessage.OutcomeReply) continue
            when (reply.state) {
                "ACCEPTED", "COMPLETED", "STOPPED", "FAILED" -> {
                    val mapped = when (reply.state) {
                        "COMPLETED" -> RequestOutcomeState.COMPLETED
                        "STOPPED" -> RequestOutcomeState.STOPPED
                        "FAILED" -> RequestOutcomeState.FAILED
                        else -> RequestOutcomeState.ACCEPTED
                    }
                    ledger.updateState(
                        requestId = entry.requestId,
                        state = mapped,
                        chatId = reply.chatId,
                        runId = reply.runId,
                        queueId = reply.queueId,
                        detail = reply.detail,
                    )
                    val resolvedChatId = reply.chatId
                    if (resolvedChatId != null) {
                        hostBindings.bind(
                            chatId = resolvedChatId,
                            homeNodeId = hostDeviceId,
                            homeDisplayName = session.peerIdentity.displayName,
                            route = session.route,
                        )
                        runCatching { watchChat(session, hostDeviceId, resolvedChatId) }
                    }
                    outcomes += ReconciledOutcome(entry.requestId, mapped, resolvedChatId, reply.runId, reply.detail)
                }
                else -> {
                    val detail = reply.detail.ifBlank { "Outcome unknown. Check the host before retrying." }
                    ledger.markOutcomeUnknown(entry.requestId, detail)
                    entry.chatId?.let { cid ->
                        mutableWatched.update { map ->
                            val existing = map[cid] ?: return@update map
                            map + (cid to existing.copy(outcomeUnknownRequestId = entry.requestId))
                        }
                    }
                    outcomes += ReconciledOutcome(entry.requestId, RequestOutcomeState.OUTCOME_UNKNOWN, entry.chatId, null, detail)
                }
            }
        }
        return outcomes
    }

    /**
     * Requests Stop for a specific [runId] using [NodeFramePriority.CONTROL].
     * Marks `stopUnconfirmed = true` ("Stop not confirmed") until the host confirms.
     */
    suspend fun stopRun(
        session: NodeMuxSession,
        hostDeviceId: String,
        chatId: String,
        runId: String,
    ): RemoteStopResult {
        mutableWatched.update { map ->
            val current = map[chatId] ?: return@update map
            map + (chatId to current.copy(stopUnconfirmed = true))
        }
        return try {
            val reply = session.request(
                NodeWireMessage.StopRun(
                    requestId = UUID.randomUUID().toString(),
                    hostDeviceId = hostDeviceId,
                    chatId = chatId,
                    runId = runId,
                ),
                priority = NodeFramePriority.CONTROL,
            )
            when (reply) {
                is NodeWireMessage.StopReply -> {
                    if (reply.confirmed) {
                        mutableWatched.update { map ->
                            val current = map[chatId] ?: return@update map
                            if (current.runId != runId || current.hostDeviceId != hostDeviceId) return@update map
                            map + (chatId to current.copy(stopUnconfirmed = false, runStatus = reply.state))
                        }
                    }
                    RemoteStopResult(reply.confirmed, reply.state, reply.detail)
                }
                is NodeWireMessage.ErrorFrame -> {
                    RemoteStopResult(false, reply.code, reply.message)
                }
                else -> RemoteStopResult(false, "UNCONFIRMED", "Stop not confirmed")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            RemoteStopResult(false, "STOP_NOT_CONFIRMED", "Stop not confirmed")
        }
    }

    /** Answers a bound pending approval on the host using [NodeFramePriority.CONTROL]. */
    suspend fun answerApproval(
        session: NodeMuxSession,
        hostDeviceId: String,
        approval: NodePendingApprovalWire,
        approved: Boolean,
    ): NodeWireMessage {
        return session.request(
            NodeWireMessage.ApprovalDecision(
                requestId = UUID.randomUUID().toString(),
                hostDeviceId = hostDeviceId,
                chatId = approval.chatId,
                runId = approval.runId,
                approvalId = approval.approvalId,
                actionHash = approval.actionHash,
                approved = approved,
            ),
            priority = NodeFramePriority.CONTROL,
        )
    }

    // Updates arrive in parallel with a Stop. Each one is worked out inside `update`, from the view it
    // replaces: an older copy would put back "no Stop is waiting".
    private suspend fun applySnapshot(hostName: String, snapshot: NodeWireMessage.ChatSnapshot): RemoteChatView {
        val view = mutableWatched.updateAndGet { map ->
            val prev = map[snapshot.chatId]
            map + (snapshot.chatId to RemoteChatView(
                hostDeviceId = snapshot.hostDeviceId,
                hostDisplayName = hostName,
                chatId = snapshot.chatId,
                title = snapshot.title,
                engine = snapshot.engine,
                projectPath = snapshot.projectPath,
                runId = snapshot.runId,
                runStatus = snapshot.runStatus,
                lastSeq = snapshot.runSeq,
                messages = snapshot.messages,
                streamingText = snapshot.streamingText,
                queuedCount = snapshot.queuedCount,
                pendingApproval = snapshot.pendingApproval,
                stopUnconfirmed = prev?.stopUnconfirmed == true && snapshot.runStatus in ACTIVE_RUN_STATUSES,
                outcomeUnknownRequestId = prev?.outcomeUnknownRequestId,
                gone = snapshot.gone,
                runDetail = snapshot.runDetail,
                startedAtMs = snapshot.startedAtMs,
            ))
        }.getValue(snapshot.chatId)
        mergeCompletedToSyncStore(view, snapshot.messages)
        return view
    }

    private suspend fun applyDelta(session: NodeMuxSession, delta: NodeWireMessage.ChatDelta) {
        var updated: RemoteChatView? = null
        var refresh = false
        mutableWatched.update { map ->
            val existing = map[delta.chatId]
            // Unknown chat or a gap: ask the host for the whole chat. A duplicate or stale delta is ignored.
            refresh = existing == null || (existing.lastSeq > 0L && delta.runSeq > existing.lastSeq + 1L)
            updated = if (existing == null || refresh || delta.runSeq <= existing.lastSeq) null else existing.copy(
                // A run that has no id yet is not the run before it: its Stop must not name the old one.
                runId = delta.runId ?: existing.runId.takeIf { delta.runStatus !in ACTIVE_RUN_STATUSES },
                runStatus = delta.runStatus,
                lastSeq = delta.runSeq,
                messages = mergeMessagesById(existing.messages, delta.appendedMessages),
                streamingText = delta.streamingText,
                queuedCount = delta.queuedCount,
                pendingApproval = delta.pendingApproval,
                stopUnconfirmed = existing.stopUnconfirmed && delta.runStatus in ACTIVE_RUN_STATUSES,
                runDetail = delta.runDetail,
                startedAtMs = delta.startedAtMs,
            )
            updated?.let { map + (delta.chatId to it) } ?: map
        }
        if (refresh) scope.launch { runCatching { watchChat(session, delta.hostDeviceId, delta.chatId) } }
        updated?.takeIf { delta.appendedMessages.isNotEmpty() }?.let { mergeCompletedToSyncStore(it, delta.appendedMessages) }
    }

    private suspend fun mergeCompletedToSyncStore(view: RemoteChatView, incoming: List<NodeChatMessageWire>) {
        val store = syncStore ?: return
        val chatUuid = runCatching { UUID.fromString(view.chatId).toString() }.getOrNull() ?: return
        if (chatUuid != view.chatId) return
        val eligible = incoming.filter { msg ->
            !msg.streaming &&
                (msg.role == "user" || msg.role == "assistant") &&
                runCatching { UUID.fromString(msg.id).toString() == msg.id }.getOrDefault(false)
        }
        if (eligible.isEmpty()) return
        val opened = (view.messages.minOfOrNull { it.createdAt } ?: eligible.minOf { it.createdAt }).coerceAtLeast(0L)
        for (chunk in eligible.chunked(ChatSyncStore.PAGE_SIZE)) {
            val shared = chunk.map { msg ->
                SharedMessage(
                    chat = view.chatId,
                    title = view.title.ifBlank { "Chat" }.take(1024),
                    engine = view.engine.name,
                    opened = opened,
                    id = msg.id,
                    role = msg.role,
                    text = msg.text,
                    time = msg.createdAt.coerceAtLeast(0L),
                    titleRevision = 0L,
                    textRevision = msg.textRevision.coerceAtLeast(0L),
                )
            }
            runCatching { store.merge(SyncPage(cursor = 0L, messages = shared)) }
        }
    }

    private fun mergeMessagesById(
        current: List<NodeChatMessageWire>,
        incoming: List<NodeChatMessageWire>,
    ): List<NodeChatMessageWire> {
        if (incoming.isEmpty()) return current
        val byId = LinkedHashMap<String, NodeChatMessageWire>(current.size + incoming.size)
        for (msg in current) byId[msg.id] = msg
        for (msg in incoming) {
            val prev = byId[msg.id]
            if (prev == null || msg.textRevision >= prev.textRevision || (prev.streaming && !msg.streaming)) {
                byId[msg.id] = msg
            }
        }
        return byId.values.toList()
    }

    override fun close() {
        scope.cancel()
    }
}
