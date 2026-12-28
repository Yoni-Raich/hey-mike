/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.AgentRuns
import dev.androidagent.core.ApprovalCoordinator
import dev.androidagent.core.ApprovalResolutionResult
import dev.androidagent.core.ApprovalResolutionStatus
import dev.androidagent.core.ApprovalScope
import dev.androidagent.core.BoundApproval
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.LedgerRecordResult
import dev.androidagent.core.NodeActiveWorkWire
import dev.androidagent.core.NodeChatMessageWire
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodePendingApprovalWire
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RequestOutcomeState
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.SessionRunQueue
import dev.androidagent.core.SessionStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Thin phone-side `mike-node/1` endpoint over [AgentRuns], [SessionRunQueue], and [SessionStore].
 *
 * Served strictly over the outbound `mike-node/1` connection opened by the phone to its paired
 * desktop (never opens a public phone listener) and never modifies `AgentCoordinator`.
 *
 * Guarantees:
 * - Requires authenticated reverse control credential (`session.peerAuthorizedLocally`) AND
 *   enforces phone-side [PeerGrantStore] on every request and again after approval.
 * - First valid approval wins across phone and PC screens via atomic [ApprovalCoordinator];
 *   local-only OS prompts and send confirmations reject remote PC answers (`LOCAL_ONLY`).
 * - `StopRun` targets a specific `runId`; delayed Stops for finished runs return `STALE_RUN`
 *   and never cancel a newer run. Local Stop remains available even when PC disconnects.
 */
class PhoneNodeHost(
    private val localIdentity: () -> PeerIdentity,
    private val runs: AgentRuns,
    private val queue: SessionRunQueue,
    private val sessions: SessionStore,
    private val grantStore: PeerGrantStore,
    val ledger: RequestLedger,
    val approvals: ApprovalCoordinator = ApprovalCoordinator(),
    private val isAppForeground: () -> Boolean = { true },
    private val batteryProvider: () -> Pair<Int?, Boolean?> = { null to null },
    private val clock: () -> Long = System::currentTimeMillis,
    /** Optional test hook invoked right after stopping the local run and before `StopReply` is sent. */
    var onBeforeStopReply: ((NodeMuxSession, NodeWireMessage.StopReply) -> Unit)? = null,
) : AutoCloseable {
    private data class WatchKey(val peerDeviceId: String, val chatId: String)
    private data class ActivePhoneRun(
        val chatId: String,
        val runId: String,
        val initiatorPeerId: String?,
        val requestId: String?,
        val summary: String,
        val startedAtMs: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val submitLock = Mutex()
    private val watches = ConcurrentHashMap<WatchKey, Job>()
    private val activeRunsByChat = ConcurrentHashMap<String, ActivePhoneRun>()
    private val chatSeqs = ConcurrentHashMap<String, AtomicLong>()
    private val unsubscribeGrants = grantStore.addAccessChangeListener(::onAccessChanged)

    /** Builds the compact phone status snapshot returned for authorized `StatusRequest` calls. */
    fun statusSnapshot(): LocalNodeStatusSnapshot {
        val (battery, charging) = batteryProvider()
        val activeCount = runs.sessionStates.value.values.count { it.active }
        val activeRemote = activeRunsByChat.values.mapNotNull { run ->
            val peerId = run.initiatorPeerId ?: return@mapNotNull null
            NodeActiveWorkWire(
                chatId = run.chatId,
                runId = run.runId,
                initiatorPeerId = peerId,
                summary = run.summary,
                startedAtMs = run.startedAtMs,
            )
        }
        return LocalNodeStatusSnapshot(
            identity = localIdentity(),
            appForeground = isAppForeground(),
            batteryPercent = battery,
            charging = charging,
            activeRuns = activeCount,
            activeRemoteWork = activeRemote,
        )
    }

    /**
     * Registers or returns the active run ID for [chatId] so local phone runs and remote-started
     * runs both have exact run-ID targeting for Stop and approvals.
     */
    fun currentRunId(chatId: String): String? = activeRunsByChat[chatId]?.runId ?: runs.stateOf(chatId)?.runId

    /**
     * Registers a local phone-initiated run ID (useful for local chat runs watched by PC).
     */
    fun trackLocalRun(chatId: String, runId: String, summary: String = "") {
        activeRunsByChat[chatId] = ActivePhoneRun(
            chatId = chatId,
            runId = runId,
            initiatorPeerId = null,
            requestId = null,
            summary = summary.take(80),
            startedAtMs = clock(),
        )
    }

    /**
     * Answers a pending approval from the phone's local screen using the exact same atomic
     * [ApprovalCoordinator] as remote PC decisions. Strictly first valid approval wins!
     */
    fun answerApprovalLocally(
        approvalId: String,
        chatId: String,
        runId: String,
        actionHash: String,
        approved: Boolean,
        scopeChoice: ApprovalScope = ApprovalScope.ONCE,
    ): ApprovalResolutionResult {
        val res = approvals.resolve(
            approvalId = approvalId,
            actor = "local-phone",
            isRemote = false,
            chatId = chatId,
            runId = runId,
            actionHash = actionHash,
            approved = approved,
        )
        if (res.status == ApprovalResolutionStatus.RESOLVED) {
            runs.approve(approvalId, approved, scopeChoice)
        }
        return res
    }

    /** Handles one inbound `mike-node/1` request sent by the paired desktop over the outbound socket. */
    suspend fun handleMessage(session: NodeMuxSession, envelope: NodeWireEnvelope) {
        if (!session.peerAuthorizedLocally) {
            if (envelope.correlationId.isNotEmpty()) {
                session.reply(
                    envelope,
                    NodeWireMessage.ErrorFrame(
                        code = "UNAUTHORIZED",
                        denialReason = GrantDenialReason.INVALID_CREDENTIAL,
                        message = "Desktop is not authorized to control this phone.",
                    ),
                    NodeFramePriority.CONTROL,
                )
            }
            return
        }
        when (val msg = envelope.message) {
            is NodeWireMessage.WatchChat -> handleWatch(session, envelope, msg)
            is NodeWireMessage.UnwatchChat -> handleUnwatch(session, msg)
            is NodeWireMessage.SubmitTurn -> handleSubmit(session, envelope, msg)
            is NodeWireMessage.QueryOutcome -> handleQueryOutcome(session, envelope, msg)
            is NodeWireMessage.StopRun -> handleStop(session, envelope, msg)
            is NodeWireMessage.ApprovalDecision -> handleApproval(session, envelope, msg)
            else -> Unit
        }
    }

    fun onSessionClosed(peerDeviceId: String) {
        val keys = watches.keys.filter { it.peerDeviceId == peerDeviceId }
        keys.forEach { watches.remove(it)?.cancel() }
    }

    private suspend fun handleWatch(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.WatchChat,
    ) {
        val peerId = session.peerIdentity.deviceId
        val decision = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS)
        if (!decision.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", decision.reason, decision.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val key = WatchKey(peerId, req.chatId)
        watches.remove(key)?.cancel()

        val chatSession = sessions.getSession(req.chatId)
        val seqCounter = chatSeqs.computeIfAbsent(req.chatId) { AtomicLong(0L) }
        val firstSeq = seqCounter.incrementAndGet()
        if (chatSession == null) {
            session.reply(
                envelope,
                NodeWireMessage.ChatSnapshot(
                    requestId = req.requestId,
                    hostDeviceId = localIdentity().deviceId,
                    chatId = req.chatId,
                    title = "",
                    engine = EngineKind.CODEX,
                    runSeq = firstSeq,
                    gone = true,
                ),
            )
            return
        }

        val initialMessages = sessions.messages(req.chatId).first()
        val initialRun = runs.sessionStates.value[req.chatId] ?: runs.outcomes.value[req.chatId]
        val initialQueued = queue.turns.value.count { it.sessionId == req.chatId }
        val snapshot = buildSnapshot(req.requestId, chatSession.title, chatSession.engine, req.chatId, initialMessages, initialRun, initialQueued, firstSeq)
        session.reply(envelope, snapshot)

        val lastSent = ConcurrentHashMap<String, Pair<String, Boolean>>()
        snapshot.messages.forEach { lastSent[it.id] = it.text to it.streaming }
        var lastStreaming = snapshot.streamingText
        var lastStatus = snapshot.runStatus
        var lastQueued = snapshot.queuedCount
        var lastApprovalId = snapshot.pendingApproval?.approvalId

        val job = scope.launch {
            try {
                combine(
                    sessions.messages(req.chatId),
                    runs.sessionStates,
                    runs.outcomes,
                    queue.turns,
                ) { messages, activeStates, outcomes, queued ->
                    val run = activeStates[req.chatId] ?: outcomes[req.chatId]
                    val queuedCount = queued.count { it.sessionId == req.chatId }
                    Triple(messages, run, queuedCount)
                }.collect { (messages, run, queuedCount) ->
                    if (session.isClosed) return@collect
                    val recheck = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS)
                    if (!recheck.allowed) {
                        watches.remove(key)?.cancel()
                        return@collect
                    }
                    val wireMessages = messages.map { m ->
                        NodeChatMessageWire(
                            id = m.id,
                            role = m.role,
                            text = m.text,
                            createdAt = m.createdAt,
                            textRevision = 0L,
                            streaming = m.state == "streaming",
                        )
                    }
                    val changed = wireMessages.filter { m ->
                        val prev = lastSent[m.id]
                        prev == null || prev.first != m.text || prev.second != m.streaming
                    }
                    val streaming = wireMessages.lastOrNull { it.streaming }?.text
                    val status = runStatusName(run)
                    val pendingApproval = registerApprovalIfNeeded(req.chatId, run)

                    if (
                        changed.isNotEmpty() ||
                        streaming != lastStreaming ||
                        status != lastStatus ||
                        queuedCount != lastQueued ||
                        pendingApproval?.approvalId != lastApprovalId
                    ) {
                        changed.forEach { lastSent[it.id] = it.text to it.streaming }
                        lastStreaming = streaming
                        lastStatus = status
                        lastQueued = queuedCount
                        lastApprovalId = pendingApproval?.approvalId

                        val nextSeq = seqCounter.incrementAndGet()
                        runCatching {
                            session.send(
                                NodeWireMessage.ChatDelta(
                                    hostDeviceId = localIdentity().deviceId,
                                    chatId = req.chatId,
                                    runId = currentRunId(req.chatId),
                                    runSeq = nextSeq,
                                    runStatus = status,
                                    streamingText = streaming,
                                    appendedMessages = changed,
                                    queuedCount = queuedCount,
                                    pendingApproval = pendingApproval,
                                ),
                                priority = NodeFramePriority.DATA,
                            )
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal unwatch / revocation teardown.
            }
        }
        watches[key] = job
    }

    private fun handleUnwatch(session: NodeMuxSession, req: NodeWireMessage.UnwatchChat) {
        watches.remove(WatchKey(session.peerIdentity.deviceId, req.chatId))?.cancel()
    }

    private suspend fun handleSubmit(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.SubmitTurn,
    ) {
        val peerId = session.peerIdentity.deviceId
        val localId = localIdentity().deviceId

        submitLock.withLock {
            val existing = ledger.find(req.requestId)
            if (existing != null) {
                if (existing.payloadHash != req.payloadHash || existing.peerDeviceId != peerId) {
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, "CONFLICT", message = "Request ID reused with different payload."),
                        NodeFramePriority.CONTROL,
                    )
                    return
                }
                session.reply(
                    envelope,
                    NodeWireMessage.SubmitAccepted(
                        requestId = req.requestId,
                        hostDeviceId = localId,
                        chatId = existing.chatId.orEmpty(),
                        runId = existing.runId.orEmpty(),
                        queueId = existing.queueId,
                        duplicate = true,
                    ),
                )
                return
            }

            val decision = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS)
            if (!decision.allowed) {
                session.reply(
                    envelope,
                    NodeWireMessage.ErrorFrame(req.requestId, "DENIED", decision.reason, decision.detail),
                    NodeFramePriority.CONTROL,
                )
                return
            }

            val requestedChatId = req.chatId
            val targetChatId = if (requestedChatId != null) {
                val found = sessions.getSession(requestedChatId)
                if (found == null) {
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, "NOT_FOUND", message = "Phone chat not found."),
                        NodeFramePriority.CONTROL,
                    )
                    return
                }
                found.id
            } else {
                sessions.createSession(req.engine ?: EngineKind.CODEX).id
            }

            val runId = "phone-run-${UUID.randomUUID()}"
            val turnId = "turn-${UUID.randomUUID()}"
            when (
                val recorded = ledger.recordHostAcceptance(
                    requestId = req.requestId,
                    payloadHash = req.payloadHash,
                    peerDeviceId = peerId,
                    hostDeviceId = localId,
                    chatId = targetChatId,
                    runId = runId,
                    queueId = turnId,
                )
            ) {
                is LedgerRecordResult.Conflict -> {
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, "CONFLICT", message = "Request ID conflict."),
                        NodeFramePriority.CONTROL,
                    )
                    return
                }
                is LedgerRecordResult.Duplicate -> {
                    session.reply(
                        envelope,
                        NodeWireMessage.SubmitAccepted(
                            requestId = req.requestId,
                            hostDeviceId = localId,
                            chatId = recorded.entry.chatId.orEmpty(),
                            runId = recorded.entry.runId.orEmpty(),
                            queueId = recorded.entry.queueId,
                            duplicate = true,
                        ),
                    )
                    return
                }
                is LedgerRecordResult.Recorded -> Unit
            }

            val activeRun = ActivePhoneRun(
                chatId = targetChatId,
                runId = runId,
                initiatorPeerId = peerId,
                requestId = req.requestId,
                summary = req.prompt.take(80),
                startedAtMs = clock(),
            )
            activeRunsByChat[targetChatId] = activeRun

            queue.enqueue(
                QueuedTurn(
                    id = turnId,
                    sessionId = targetChatId,
                    prompt = req.prompt,
                    model = req.model,
                    engine = req.engine,
                ),
            )
            trackPhoneRunCompletion(activeRun)
            session.reply(
                envelope,
                NodeWireMessage.SubmitAccepted(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    chatId = targetChatId,
                    runId = runId,
                    queueId = turnId,
                    duplicate = false,
                ),
            )
        }
    }

    private fun handleQueryOutcome(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.QueryOutcome,
    ) {
        val peerId = session.peerIdentity.deviceId
        val localId = localIdentity().deviceId
        val allowed = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS).allowed ||
            grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS).allowed
        if (!allowed) {
            val denial = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS)
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", denial.reason, denial.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val entry = ledger.find(req.queriedRequestId)?.takeIf { it.peerDeviceId == peerId }
        val reply = if (entry != null) {
            NodeWireMessage.OutcomeReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                queriedRequestId = req.queriedRequestId,
                state = entry.state.name,
                chatId = entry.chatId,
                runId = entry.runId,
                queueId = entry.queueId,
                detail = entry.detail,
            )
        } else {
            NodeWireMessage.OutcomeReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                queriedRequestId = req.queriedRequestId,
                state = "UNKNOWN",
                detail = "Outcome unknown. Check your phone before retrying.",
            )
        }
        session.reply(envelope, reply)
    }

    private fun handleStop(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.StopRun,
    ) {
        val peerId = session.peerIdentity.deviceId
        val localId = localIdentity().deviceId
        val decision = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS)
        if (!decision.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", decision.reason, decision.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val active = activeRunsByChat[req.chatId]
        val liveRunId = active?.runId ?: runs.stateOf(req.chatId)?.runId
        if (liveRunId == null || liveRunId != req.runId) {
            // Delayed or mismatched Stop MUST NEVER cancel a newer run!
            session.reply(
                envelope,
                NodeWireMessage.StopReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    chatId = req.chatId,
                    runId = req.runId,
                    confirmed = false,
                    state = "STALE_RUN",
                    detail = "Run ${req.runId} is no longer the active run.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        approvals.cancelForRun(req.chatId, req.runId)
        runs.stop(req.chatId)
        active?.requestId?.let { rid ->
            ledger.updateState(rid, RequestOutcomeState.STOPPED, detail = "Stopped by desktop.")
        }
        activeRunsByChat.remove(req.chatId)
        val reply = NodeWireMessage.StopReply(
            requestId = req.requestId,
            hostDeviceId = localId,
            chatId = req.chatId,
            runId = req.runId,
            confirmed = true,
            state = "STOPPED",
        )
        onBeforeStopReply?.invoke(session, reply)
        if (!session.isClosed) {
            runCatching { session.reply(envelope, reply, NodeFramePriority.CONTROL) }
        }
    }

    private fun handleApproval(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.ApprovalDecision,
    ) {
        val peerId = session.peerIdentity.deviceId
        val localId = localIdentity().deviceId
        val precheck = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.ANSWER_APPROVALS)
        if (!precheck.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", precheck.reason, precheck.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val resolution = approvals.resolve(
            approvalId = req.approvalId,
            actor = peerId,
            isRemote = true,
            chatId = req.chatId,
            runId = req.runId,
            actionHash = req.actionHash,
            approved = req.approved,
        )
        if (resolution.status != ApprovalResolutionStatus.RESOLVED) {
            session.reply(
                envelope,
                NodeWireMessage.ApprovalReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    approvalId = req.approvalId,
                    status = resolution.status.name,
                    detail = resolution.detail,
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        // Re-check grant AFTER approval before forwarding to the phone run!
        val postcheck = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.ANSWER_APPROVALS)
        if (!postcheck.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", postcheck.reason, postcheck.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        runs.approve(req.approvalId, req.approved, ApprovalScope.ONCE)
        session.reply(
            envelope,
            NodeWireMessage.ApprovalReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                approvalId = req.approvalId,
                status = "RESOLVED",
            ),
            NodeFramePriority.CONTROL,
        )
    }

    private fun trackPhoneRunCompletion(run: ActivePhoneRun) {
        scope.launch {
            try {
                var sawActive = false
                combine(runs.sessionStates, runs.outcomes) { active, outcomes ->
                    active[run.chatId] to outcomes[run.chatId]
                }.collect { (live, outcome) ->
                    if (live?.active == true) sawActive = true
                    val terminal = when {
                        outcome != null && !outcome.active -> outcome
                        sawActive && (live == null || !live.active) -> live
                        else -> null
                    }
                    if (terminal != null || (sawActive && live == null)) {
                        val finalState = when (terminal?.outcome) {
                            RunOutcome.STOPPED -> RequestOutcomeState.STOPPED
                            RunOutcome.FAILED -> RequestOutcomeState.FAILED
                            RunOutcome.UNKNOWN -> RequestOutcomeState.OUTCOME_UNKNOWN
                            else -> RequestOutcomeState.COMPLETED
                        }
                        run.requestId?.let { rid ->
                            val current = ledger.find(rid)?.state
                            if (current == RequestOutcomeState.ACCEPTED) {
                                ledger.updateState(rid, finalState)
                            }
                        }
                        activeRunsByChat.remove(run.chatId, run)
                        throw CancellationException("Phone run finished ($finalState)")
                    }
                }
            } catch (_: CancellationException) {
                // Finished tracking.
            }
        }
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val peerId = event.peerDeviceId
        val dropWatches = event.liveDisabled || event.unpaired || NodeGrant.VIEW_CHATS in event.revokedGrants
        if (dropWatches) {
            val keys = watches.keys.filter { peerId == null || it.peerDeviceId == peerId }
            keys.forEach { watches.remove(it)?.cancel() }
        }
        val stopRuns = event.liveDisabled || event.unpaired || NodeGrant.START_RUNS in event.revokedGrants
        if (stopRuns) {
            val affected = activeRunsByChat.values.filter { run ->
                run.initiatorPeerId != null && (peerId == null || run.initiatorPeerId == peerId)
            }
            for (run in affected) {
                approvals.cancelForRun(run.chatId, run.runId)
                runs.stop(run.chatId)
                run.requestId?.let { ledger.updateState(it, RequestOutcomeState.STOPPED, detail = "Stopped because phone access was revoked.") }
                activeRunsByChat.remove(run.chatId, run)
            }
        }
    }

    private fun buildSnapshot(
        requestId: String,
        title: String,
        engine: EngineKind,
        chatId: String,
        messages: List<dev.androidagent.core.ChatMessage>,
        run: RunState?,
        queuedCount: Int,
        seq: Long,
    ): NodeWireMessage.ChatSnapshot {
        val wireMessages = messages.map { m ->
            NodeChatMessageWire(
                id = m.id,
                role = m.role,
                text = m.text,
                createdAt = m.createdAt,
                textRevision = 0L,
                streaming = m.state == "streaming",
            )
        }
        return NodeWireMessage.ChatSnapshot(
            requestId = requestId,
            hostDeviceId = localIdentity().deviceId,
            chatId = chatId,
            title = title,
            engine = engine,
            runId = currentRunId(chatId),
            runStatus = runStatusName(run),
            runSeq = seq,
            messages = wireMessages,
            streamingText = wireMessages.lastOrNull { it.streaming }?.text,
            queuedCount = queuedCount,
            pendingApproval = registerApprovalIfNeeded(chatId, run),
        )
    }

    internal fun registerApprovalIfNeeded(chatId: String, run: RunState?): NodePendingApprovalWire? {
        val pending: EngineEvent.Approval = run?.pendingApproval ?: return null
        val local = localIdentity()
        val runId = currentRunId(chatId) ?: "local-phone-run-$chatId"
        val localOnly = isLocalOnlyApproval(pending)
        val detail = pending.details.toString()
        val actionHash = RequestLedger.payloadHash(pending.requestId, pending.method, detail, local.deviceId)
        val existing = approvals.get(pending.requestId)
        if (existing != null) return existing.toWire()
        val bound = BoundApproval(
            approvalId = pending.requestId,
            chatId = chatId,
            runId = runId,
            targetDeviceId = local.deviceId,
            targetDisplayName = local.displayName,
            title = pending.details["title"]?.jsonPrimitive?.contentOrNull ?: pending.method,
            detail = pending.details["command"]?.jsonPrimitive?.contentOrNull
                ?: pending.details["summary"]?.jsonPrimitive?.contentOrNull
                ?: detail,
            actionHash = actionHash,
            expiresAtMs = clock() + APPROVAL_TTL_MS,
            localOnly = localOnly,
        )
        approvals.register(bound)
        return bound.toWire()
    }

    private fun isLocalOnlyApproval(approval: EngineEvent.Approval): Boolean {
        if (approval.method in LOCAL_ONLY_METHODS) return true
        val localFlag = approval.details["localOnly"]?.jsonPrimitive?.booleanOrNull == true
        val sendFlag = approval.details["sendConfirmation"]?.jsonPrimitive?.booleanOrNull == true
        val osPrompt = approval.details["osPrompt"]?.jsonPrimitive?.booleanOrNull == true
        return localFlag || sendFlag || osPrompt
    }

    private fun runStatusName(run: RunState?): String {
        if (run == null) return "IDLE"
        if (run.pendingApproval != null) return "NEEDS_APPROVAL"
        if (run.active) return when (run.phase) {
            RunPhase.STARTING -> "STARTING"
            RunPhase.STOPPING -> "STOPPING"
            RunPhase.CONTROLLING -> "CONTROLLING"
            RunPhase.TOOL -> "TOOL"
            else -> "WORKING"
        }
        return when (run.outcome) {
            RunOutcome.STOPPED -> "STOPPED"
            RunOutcome.FAILED -> "FAILED"
            RunOutcome.COMPLETED -> "DONE"
            RunOutcome.UNKNOWN -> "UNKNOWN"
            null -> "IDLE"
        }
    }

    override fun close() {
        unsubscribeGrants()
        watches.values.forEach { it.cancel() }
        watches.clear()
        scope.cancel()
    }

    companion object {
        const val APPROVAL_TTL_MS = 5 * 60 * 1000L
        private val LOCAL_ONLY_METHODS = setOf(
            "send_confirmation",
            "android_send_confirmation",
            "os_permission_prompt",
            "system_permission",
        )
    }
}
