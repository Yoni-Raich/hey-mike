/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.ApprovalCoordinator
import dev.androidagent.core.ApprovalResolutionStatus
import dev.androidagent.core.BoundApproval
import dev.androidagent.core.EngineKind
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.LedgerRecordResult
import dev.androidagent.core.NodeActiveWorkWire
import dev.androidagent.core.NodeChatMessageWire
import dev.androidagent.core.NodeEngineSummary
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RequestOutcomeState
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageState
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RunResult
import dev.androidagent.node.SetPermission
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.Origin
import dev.androidagent.remote.AccessChangeEvent
import dev.androidagent.remote.LocalNodeStatusSnapshot
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Remote `mike-node/1` endpoint hosted beside [LocalMikeNode] on Windows.
 *
 * Shares the exact same [LocalMikeNode] instance and session store as the Desktop UI:
 * - Remote runs appear live in both Desktop and Android UIs and serialize with local sends
 *   through [LocalMikeNode]'s existing chat queue.
 * - Persists acceptance in [ledger] BEFORE dispatching to [LocalMikeNode], preventing duplicate
 *   runs across dropped replies or host restarts.
 * - Enforces [grantStore] on every request and again after approval, and cancels affected
 *   watch streams and peer-initiated runs immediately when access is revoked.
 */
class DesktopNodeHost(
    private val localIdentity: () -> PeerIdentity,
    private val node: LocalMikeNode,
    private val grantStore: PeerGrantStore,
    val ledger: RequestLedger,
    val approvals: ApprovalCoordinator = ApprovalCoordinator(),
    private val clock: () -> Long = System::currentTimeMillis,
    /** Optional test hook invoked right after host acceptance and before the reply crosses the wire. */
    var onBeforeSubmitReply: ((NodeMuxSession, NodeWireMessage.SubmitAccepted) -> Unit)? = null,
) : AutoCloseable {
    private data class WatchKey(val peerDeviceId: String, val chatId: String)
    private data class ActiveRemoteRun(
        val chatId: String,
        val runId: String,
        val peerDeviceId: String,
        val requestId: String,
        val summary: String,
        val startedAtMs: Long,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val submitLock = Mutex()
    private val watches = ConcurrentHashMap<WatchKey, Job>()
    private val activeRunsByChat = ConcurrentHashMap<String, ActiveRemoteRun>()
    private val chatSeqs = ConcurrentHashMap<String, AtomicLong>()
    private val unsubscribeGrants = grantStore.addAccessChangeListener(::onAccessChanged)

    /** Builds the compact status snapshot returned for authorized `StatusRequest` queries. */
    fun statusSnapshot(): LocalNodeStatusSnapshot {
        val state = node.state.value
        val activeRuns = state.chats.count { it.inProgress }
        val activeRemote = activeRunsByChat.values.map { run ->
            NodeActiveWorkWire(
                chatId = run.chatId,
                runId = run.runId,
                initiatorPeerId = run.peerDeviceId,
                summary = run.summary,
                startedAtMs = run.startedAtMs,
            )
        }
        val engines = state.engines.map { engine ->
            NodeEngineSummary(
                engine = engine.kind.toCoreKind(),
                availability = engine.runtime.stage.name,
                accountStatus = engine.signIn::class.simpleName.orEmpty(),
                modelCount = engine.models.size,
                catalogStale = false,
                supportsProjectScopeOnly = true,
            )
        }
        return LocalNodeStatusSnapshot(
            identity = localIdentity(),
            appForeground = true,
            activeRuns = activeRuns,
            activeRemoteWork = activeRemote,
            engines = engines,
        )
    }

    /** Handles one authenticated `mike-node/1` frame received by [dev.androidagent.remote.NodeLinkServer]. */
    suspend fun handleMessage(session: NodeMuxSession, envelope: NodeWireEnvelope) {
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
        for (key in keys) {
            watches.remove(key)?.cancel()
        }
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

        val initial = node.chat(req.chatId).first { !it.loading || it.gone }
        val seqCounter = chatSeqs.computeIfAbsent(req.chatId) { AtomicLong(0L) }
        val firstSeq = seqCounter.incrementAndGet()
        val snapshot = toSnapshot(req.requestId, initial, firstSeq)
        session.reply(envelope, snapshot)
        if (initial.gone) return

        val lastSentIds = ConcurrentHashMap<String, Pair<String, Long>>()
        for (m in snapshot.messages) {
            lastSentIds[m.id] = m.text to m.textRevision
        }
        var lastStreaming = snapshot.streamingText
        var lastStatus = snapshot.runStatus
        var lastQueued = snapshot.queuedCount
        var lastApprovalId = snapshot.pendingApproval?.approvalId

        val job = scope.launch {
            try {
                node.chat(req.chatId).collect { state ->
                    if (session.isClosed) return@collect
                    val recheck = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS)
                    if (!recheck.allowed) {
                        watches.remove(key)?.cancel()
                        return@collect
                    }
                    if (state.loading) return@collect
                    val wireMessages = state.toWireMessages()
                    val changed = wireMessages.filter { msg ->
                        val prev = lastSentIds[msg.id]
                        prev == null || prev.first != msg.text || prev.second != msg.textRevision
                    }
                    val streaming = state.streamingTextOrNull()
                    val status = state.summary?.status?.name ?: state.run.stage.name
                    val queued = state.queued.size
                    val pendingApproval = registerApprovalIfNeeded(state)

                    if (
                        changed.isNotEmpty() ||
                        streaming != lastStreaming ||
                        status != lastStatus ||
                        queued != lastQueued ||
                        pendingApproval?.approvalId != lastApprovalId
                    ) {
                        changed.forEach { lastSentIds[it.id] = it.text to it.textRevision }
                        lastStreaming = streaming
                        lastStatus = status
                        lastQueued = queued
                        lastApprovalId = pendingApproval?.approvalId

                        val nextSeq = seqCounter.incrementAndGet()
                        runCatching {
                            session.send(
                                NodeWireMessage.ChatDelta(
                                    hostDeviceId = localIdentity().deviceId,
                                    chatId = req.chatId,
                                    runId = activeRunsByChat[req.chatId]?.runId,
                                    runSeq = nextSeq,
                                    runStatus = status,
                                    streamingText = streaming,
                                    appendedMessages = changed,
                                    queuedCount = queued,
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
            // 1. Check durable request ledger first so retries never start a second run
            //    and reused IDs with different payloads are rejected immediately.
            val existing = ledger.find(req.requestId)
            if (existing != null) {
                if (existing.payloadHash != req.payloadHash || existing.peerDeviceId != peerId) {
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(
                            requestId = req.requestId,
                            code = "CONFLICT",
                            message = "Request ID was reused with different payload.",
                        ),
                        NodeFramePriority.CONTROL,
                    )
                    return
                }
                val accepted = NodeWireMessage.SubmitAccepted(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    chatId = existing.chatId.orEmpty(),
                    runId = existing.runId.orEmpty(),
                    queueId = existing.queueId,
                    duplicate = true,
                )
                session.reply(envelope, accepted)
                return
            }

            // 2. Enforce target ID, START_RUNS grant, canonical project scope, and wide-access opt-in.
            val existingChatFolder = req.chatId?.let { cid ->
                node.state.value.chats.firstOrNull { it.id == cid }?.folder?.path
            }
            val effectiveProject = req.projectPath ?: existingChatFolder
            val decision = grantStore.authorizeInboundOperation(
                peerDeviceId = peerId,
                targetDeviceId = req.hostDeviceId,
                grant = NodeGrant.START_RUNS,
                projectPath = effectiveProject,
                requiresWideAccess = req.requiresWideAccess,
            )
            if (!decision.allowed) {
                session.reply(
                    envelope,
                    NodeWireMessage.ErrorFrame(req.requestId, "DENIED", decision.reason, decision.detail),
                    NodeFramePriority.CONTROL,
                )
                return
            }

            // 3. Create project chat if needed (always enforcing ASK permission for remote runs).
            val requestedChatId = req.chatId
            val targetChatId: String = if (requestedChatId != null) {
                requestedChatId
            } else {
                val createResult = node.perform(
                    CreateChat(
                        id = "create-${req.requestId}",
                        engine = req.engine?.toContractEngine(),
                        folder = effectiveProject,
                    ),
                    Origin.Local,
                )
                when (createResult) {
                    is IntentResult.Accepted -> {
                        val createdId = createResult.value
                            ?: run {
                                session.reply(
                                    envelope,
                                    NodeWireMessage.ErrorFrame(req.requestId, "FAILED", message = "Host failed to create chat."),
                                    NodeFramePriority.CONTROL,
                                )
                                return
                            }
                        // Remotely initiated chats ALWAYS start in ASK mode.
                        node.perform(SetPermission("perm-${req.requestId}", createdId, PermissionLevel.ASK), Origin.Local)
                        createdId
                    }
                    is IntentResult.Refused -> {
                        session.reply(
                            envelope,
                            NodeWireMessage.ErrorFrame(req.requestId, createResult.code.name, message = createResult.message),
                            NodeFramePriority.CONTROL,
                        )
                        return
                    }
                    is IntentResult.Unrecognized -> {
                        session.reply(
                            envelope,
                            NodeWireMessage.ErrorFrame(req.requestId, "FAILED", message = "Unrecognized chat creation result."),
                            NodeFramePriority.CONTROL,
                        )
                        return
                    }
                }
            }

            // 4. Record acceptance durably BEFORE dispatching to the engine.
            val runId = "run-${UUID.randomUUID()}"
            when (
                val recorded = ledger.recordHostAcceptance(
                    requestId = req.requestId,
                    payloadHash = req.payloadHash,
                    peerDeviceId = peerId,
                    hostDeviceId = localId,
                    chatId = targetChatId,
                    runId = runId,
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
                    val dup = recorded.entry
                    session.reply(
                        envelope,
                        NodeWireMessage.SubmitAccepted(
                            requestId = req.requestId,
                            hostDeviceId = localId,
                            chatId = dup.chatId.orEmpty(),
                            runId = dup.runId.orEmpty(),
                            queueId = dup.queueId,
                            duplicate = true,
                        ),
                    )
                    return
                }
                is LedgerRecordResult.Recorded -> Unit
            }

            val activeRun = ActiveRemoteRun(
                chatId = targetChatId,
                runId = runId,
                peerDeviceId = peerId,
                requestId = req.requestId,
                summary = req.prompt.take(80),
                startedAtMs = clock(),
            )
            activeRunsByChat[targetChatId] = activeRun

            // 5. Dispatch through LocalMikeNode so Desktop UI and Android UI observe the exact same run
            //    and competing sends serialize through the host's chat queue.
            val submitResult = node.perform(
                Submit(id = req.requestId, chatId = targetChatId, text = req.prompt),
                Origin.Remote(peerId),
            )
            when (submitResult) {
                is IntentResult.Accepted -> {
                    trackRunCompletion(activeRun)
                    val accepted = NodeWireMessage.SubmitAccepted(
                        requestId = req.requestId,
                        hostDeviceId = localId,
                        chatId = targetChatId,
                        runId = runId,
                        duplicate = false,
                    )
                    onBeforeSubmitReply?.invoke(session, accepted)
                    if (!session.isClosed) {
                        runCatching { session.reply(envelope, accepted) }
                    }
                }
                is IntentResult.Refused -> {
                    activeRunsByChat.remove(targetChatId, activeRun)
                    ledger.updateState(req.requestId, RequestOutcomeState.FAILED, detail = submitResult.message)
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, submitResult.code.name, message = submitResult.message),
                        NodeFramePriority.CONTROL,
                    )
                }
                is IntentResult.Unrecognized -> {
                    activeRunsByChat.remove(targetChatId, activeRun)
                    ledger.updateState(req.requestId, RequestOutcomeState.FAILED, detail = "Unrecognized submit result.")
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, "FAILED", message = "Unrecognized submit result."),
                        NodeFramePriority.CONTROL,
                    )
                }
            }
        }
    }

    private suspend fun handleQueryOutcome(
        session: NodeMuxSession,
        envelope: NodeWireEnvelope,
        req: NodeWireMessage.QueryOutcome,
    ) {
        val peerId = session.peerIdentity.deviceId
        val localId = localIdentity().deviceId
        val canRead = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS).allowed ||
            grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS).allowed
        if (!canRead) {
            val denial = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS)
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", denial.reason, denial.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val entry = ledger.find(req.queriedRequestId)?.takeIf { it.peerDeviceId == peerId }
        if (entry != null) {
            session.reply(
                envelope,
                NodeWireMessage.OutcomeReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    queriedRequestId = req.queriedRequestId,
                    state = entry.state.name,
                    chatId = entry.chatId,
                    runId = entry.runId,
                    queueId = entry.queueId,
                    detail = entry.detail,
                ),
            )
            return
        }

        val nodeOutcome = node.ask(Query.Outcome(req.queriedRequestId))
        val reply = when (nodeOutcome) {
            is QueryResult.Outcome -> when (val result = nodeOutcome.result) {
                is IntentResult.Accepted -> NodeWireMessage.OutcomeReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    queriedRequestId = req.queriedRequestId,
                    state = "ACCEPTED",
                    chatId = result.value,
                )
                is IntentResult.Refused -> NodeWireMessage.OutcomeReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    queriedRequestId = req.queriedRequestId,
                    state = "FAILED",
                    detail = result.message,
                )
                else -> NodeWireMessage.OutcomeReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    queriedRequestId = req.queriedRequestId,
                    state = "UNKNOWN",
                    detail = "Outcome unknown. Check the host before retrying.",
                )
            }
            else -> NodeWireMessage.OutcomeReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                queriedRequestId = req.queriedRequestId,
                state = "UNKNOWN",
                detail = "Outcome unknown. Check the host before retrying.",
            )
        }
        session.reply(envelope, reply)
    }

    private suspend fun handleStop(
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
        if (active != null && active.runId != req.runId) {
            // Delayed Stop must NEVER cancel a newer run!
            session.reply(
                envelope,
                NodeWireMessage.StopReply(
                    requestId = req.requestId,
                    hostDeviceId = localId,
                    chatId = req.chatId,
                    runId = req.runId,
                    confirmed = false,
                    state = "STALE_RUN",
                    detail = "Run ${req.runId} is no longer the active run for this chat.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }
        approvals.cancelForRun(req.chatId, req.runId)
        val result = node.perform(StopChat(req.requestId, req.chatId), Origin.Remote(peerId))
        val confirmed = result is IntentResult.Accepted
        if (confirmed && active != null) {
            ledger.updateState(active.requestId, RequestOutcomeState.STOPPED, detail = "Stopped by peer.")
            activeRunsByChat.remove(req.chatId, active)
        }
        session.reply(
            envelope,
            NodeWireMessage.StopReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                chatId = req.chatId,
                runId = req.runId,
                confirmed = confirmed,
                state = if (confirmed) "STOPPED" else "STOP_NOT_CONFIRMED",
                detail = if (result is IntentResult.Refused) result.message else "",
            ),
            NodeFramePriority.CONTROL,
        )
    }

    private suspend fun handleApproval(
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
        // Re-check grant AFTER approval before forwarding to the engine.
        val postcheck = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.ANSWER_APPROVALS)
        if (!postcheck.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", postcheck.reason, postcheck.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val choice = if (req.approved) ApprovalChoice.ALLOW else ApprovalChoice.DENY
        val answerResult = node.perform(
            AnswerApproval(req.requestId, req.chatId, req.approvalId, choice),
            Origin.Remote(peerId),
        )
        session.reply(
            envelope,
            NodeWireMessage.ApprovalReply(
                requestId = req.requestId,
                hostDeviceId = localId,
                approvalId = req.approvalId,
                status = if (answerResult is IntentResult.Accepted) "RESOLVED" else "FAILED",
                detail = if (answerResult is IntentResult.Refused) answerResult.message else "",
            ),
            NodeFramePriority.CONTROL,
        )
    }

    private fun trackRunCompletion(run: ActiveRemoteRun) {
        scope.launch {
            try {
                var sawActive = false
                node.chat(run.chatId).collect { state ->
                    if (state.loading) return@collect
                    val status = state.summary?.status
                    if (status == ChatStatus.STARTING || status == ChatStatus.WORKING || status == ChatStatus.NEEDS_APPROVAL) {
                        sawActive = true
                    }
                    val lastResult = state.run.result
                    val terminal = state.gone ||
                        status == ChatStatus.DONE ||
                        status == ChatStatus.STOPPED ||
                        status == ChatStatus.FAILED ||
                        (sawActive && status == ChatStatus.IDLE)
                    if (terminal) {
                        val finalState = when {
                            status == ChatStatus.STOPPED || lastResult == RunResult.STOPPED -> RequestOutcomeState.STOPPED
                            status == ChatStatus.FAILED || lastResult == RunResult.FAILED -> RequestOutcomeState.FAILED
                            else -> RequestOutcomeState.COMPLETED
                        }
                        ledger.updateState(run.requestId, finalState)
                        activeRunsByChat.remove(run.chatId, run)
                        throw CancellationException("Run reached terminal state $finalState")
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
        val stopRuns = event.liveDisabled || event.unpaired ||
            NodeGrant.START_RUNS in event.revokedGrants ||
            event.revokedProjects.isNotEmpty()
        if (stopRuns) {
            val affected = activeRunsByChat.values.filter { peerId == null || it.peerDeviceId == peerId }
            for (run in affected) {
                approvals.cancelForRun(run.chatId, run.runId)
                scope.launch {
                    runCatching { node.perform(StopChat("revoke-${UUID.randomUUID()}", run.chatId), Origin.Local) }
                    ledger.updateState(run.requestId, RequestOutcomeState.STOPPED, detail = "Stopped because access was revoked.")
                    activeRunsByChat.remove(run.chatId, run)
                }
            }
        }
    }

    private fun toSnapshot(requestId: String, state: ChatState, seq: Long): NodeWireMessage.ChatSnapshot {
        val localId = localIdentity().deviceId
        val summary = state.summary
        val approval = registerApprovalIfNeeded(state)
        return NodeWireMessage.ChatSnapshot(
            requestId = requestId,
            hostDeviceId = localId,
            chatId = state.chatId,
            title = summary?.title.orEmpty(),
            engine = (summary?.engine ?: state.selection.engine).toCoreKind(),
            projectPath = summary?.folder?.path,
            runId = activeRunsByChat[state.chatId]?.runId,
            runStatus = summary?.status?.name ?: state.run.stage.name,
            runSeq = seq,
            messages = state.toWireMessages(),
            streamingText = state.streamingTextOrNull(),
            queuedCount = state.queued.size,
            pendingApproval = approval,
            gone = state.gone,
        )
    }

    private fun registerApprovalIfNeeded(state: ChatState): dev.androidagent.core.NodePendingApprovalWire? {
        val card = state.run.approval ?: return null
        val local = localIdentity()
        val runId = activeRunsByChat[state.chatId]?.runId ?: "local-run-${state.chatId}"
        val actionHash = RequestLedger.payloadHash(card.id, card.title, card.summary, card.command, card.workingFolder)
        val bound = BoundApproval(
            approvalId = card.id,
            chatId = state.chatId,
            runId = runId,
            targetDeviceId = local.deviceId,
            targetDisplayName = local.displayName,
            title = card.title,
            detail = card.command ?: card.summary,
            actionHash = actionHash,
            expiresAtMs = (card.waitingSince ?: clock()) + APPROVAL_TTL_MS,
            localOnly = false,
        )
        approvals.register(bound)
        return bound.toWire()
    }

    private fun ChatState.toWireMessages(): List<NodeChatMessageWire> =
        messages.map { msg ->
            NodeChatMessageWire(
                id = msg.id,
                role = msg.role,
                text = msg.text,
                createdAt = msg.createdAt,
                textRevision = 0L,
                streaming = msg.state == MessageState.STREAMING,
            )
        }

    private fun ChatState.streamingTextOrNull(): String? =
        messages.lastOrNull { it.state == MessageState.STREAMING }?.text

    /** Short lines naming the runs [peerDeviceId] started here and that still run, for Settings. */
    fun activeWorkFor(peerDeviceId: String): List<String> =
        activeRunsByChat.values.filter { it.peerDeviceId == peerDeviceId }.sortedBy { it.startedAtMs }.map { it.summary }

    /** The local Stop in Settings: stops every run [peerDeviceId] started here, without changing its access. */
    fun stopRemoteWork(peerDeviceId: String) {
        for (run in activeRunsByChat.values.filter { it.peerDeviceId == peerDeviceId }) {
            approvals.cancelForRun(run.chatId, run.runId)
            scope.launch {
                runCatching { node.perform(StopChat("local-stop-${UUID.randomUUID()}", run.chatId), Origin.Local) }
                ledger.updateState(run.requestId, RequestOutcomeState.STOPPED, detail = "Stopped on this computer.")
                activeRunsByChat.remove(run.chatId, run)
            }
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
    }
}

private fun EngineKind.toContractEngine(): Engine = when (this) {
    EngineKind.CODEX -> Engine.CODEX
    EngineKind.CLAUDE -> Engine.CLAUDE
    EngineKind.ANTIGRAVITY -> Engine.ANTIGRAVITY
}

private fun Engine.toCoreKind(): EngineKind = when (this) {
    Engine.CODEX -> EngineKind.CODEX
    Engine.CLAUDE -> EngineKind.CLAUDE
    Engine.ANTIGRAVITY -> EngineKind.ANTIGRAVITY
    Engine.UNKNOWN -> EngineKind.CODEX
}
