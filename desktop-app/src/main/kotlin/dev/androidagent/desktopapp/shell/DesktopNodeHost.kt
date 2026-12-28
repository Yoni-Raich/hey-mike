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
import dev.androidagent.core.NodeActiveChatWire
import dev.androidagent.core.NodeActiveWorkWire
import dev.androidagent.core.NodeChatMessageWire
import dev.androidagent.core.NodeEngineSummary
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodePendingApprovalWire
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.RequestOutcomeState
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageState
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.QuestionCard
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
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
    private class Watch(val session: NodeMuxSession, val job: Job)

    /** What a watcher sees of the run, apart from the chat's finished messages. */
    private data class RunFrame(
        val runId: String?,
        val status: String,
        val detail: String?,
        val startedAt: Long?,
        val streaming: String?,
        val queued: Int,
        val approval: NodePendingApprovalWire?,
    )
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
    private val watches = ConcurrentHashMap<WatchKey, Watch>()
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
            activeChats = state.chats.filter { it.inProgress || it.status in WAITING_FOR_USER }.take(MAX_ACTIVE_CHATS).map { chat ->
                NodeActiveChatWire(chat.id, chat.status.name, chat.statusDetail?.take(DETAIL_CHARS), chat.statusSince)
            },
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
        // The phone may already watch again over a newer link: only what the closed one watched ends.
        for ((key, watch) in watches) {
            if (key.peerDeviceId == peerDeviceId && watch.session.isClosed && watches.remove(key, watch)) watch.job.cancel()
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
        watches.remove(key)?.job?.cancel()

        val initial = node.chat(req.chatId).first { !it.loading || it.gone }
        val seqCounter = chatSeqs.computeIfAbsent(req.chatId) { AtomicLong(0L) }
        var last = frameOf(initial)
        session.reply(envelope, toSnapshot(req.requestId, initial, last, seqCounter.incrementAndGet()))
        if (initial.gone) return

        // Every message of the chat, also those the snapshot had no room for: they are not news.
        val lastSent = HashMap<String, String>()
        for (m in initial.messages) if (m.state != MessageState.STREAMING) lastSent[m.id] = m.text

        val job = scope.launch {
            // The snapshot goes first: an update that overtakes it looks like a gap to the watcher.
            delay(WATCH_INTERVAL_MS)
            // A run changes with every word. Only the newest state is worth sending, a few times a second.
            node.chat(req.chatId).conflate().collect { state ->
                if (session.isClosed) throw CancellationException("The link closed")
                if (!grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.VIEW_CHATS).allowed) {
                    throw CancellationException("Access was revoked")
                }
                if (state.loading) return@collect
                val changed = state.messages.filter { it.state != MessageState.STREAMING && lastSent[it.id] != it.text }
                val frame = frameOf(state)
                if (changed.isEmpty() && frame == last) return@collect
                changed.forEach { lastSent[it.id] = it.text }
                last = frame
                runCatching {
                    session.send(
                        NodeWireMessage.ChatDelta(
                            hostDeviceId = localIdentity().deviceId,
                            chatId = req.chatId,
                            runId = frame.runId,
                            runSeq = seqCounter.incrementAndGet(),
                            runStatus = frame.status,
                            streamingText = frame.streaming,
                            appendedMessages = newestWithinFrame(changed),
                            queuedCount = frame.queued,
                            pendingApproval = frame.approval,
                            runDetail = frame.detail,
                            startedAtMs = frame.startedAt,
                        ),
                        priority = NodeFramePriority.DATA,
                    )
                }
                delay(WATCH_INTERVAL_MS)
            }
        }
        watches.put(key, Watch(session, job))?.job?.cancel()
    }

    private fun handleUnwatch(session: NodeMuxSession, req: NodeWireMessage.UnwatchChat) {
        watches.remove(WatchKey(session.peerIdentity.deviceId, req.chatId))?.job?.cancel()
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
            val effectiveProject = if (req.chatId != null) existingChatFolder else req.projectPath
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

            // A message to a chat that waits for a yes or no is that answer, and needs the same access.
            val current = req.chatId?.let { cid -> node.chat(cid).first { !it.loading || it.gone } }
            if (req.expectedRunId != null && (current == null || !current.run.active || req.expectedRunId != runIdOf(current))) {
                session.reply(
                    envelope,
                    NodeWireMessage.ErrorFrame(req.requestId, "STALE_RUN", message = "The run changed. Check the chat before sending again."),
                    NodeFramePriority.CONTROL,
                )
                return
            }
            if (current?.run?.approval != null) {
                val mayAnswer = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.ANSWER_APPROVALS)
                if (!mayAnswer.allowed) {
                    session.reply(
                        envelope,
                        NodeWireMessage.ErrorFrame(req.requestId, "DENIED", mayAnswer.reason, mayAnswer.detail),
                        NodeFramePriority.CONTROL,
                    )
                    return
                }
            }
            // The message joins (or waits for) a run that is already there. That run is not the peer's:
            // taking its access away must not stop the work of the person at this computer.
            val joins = current?.run?.active == true
            val waitsForAnswer = current?.run?.let { it.approval != null || it.question != null || it.panel != null } == true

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
            val runId = current?.takeIf { joins }?.let(::runIdOf) ?: "run-${UUID.randomUUID()}"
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
            if (!joins) activeRunsByChat[targetChatId] = activeRun

            // 5. Dispatch through LocalMikeNode so Desktop UI and Android UI observe the exact same run
            //    and competing sends serialize through the host's chat queue.
            val submitResult = node.perform(
                Submit(
                    id = req.requestId, chatId = targetChatId, text = req.prompt,
                    // A card or an idle chat takes no queued turn: the node decides then, as for any message.
                    delivery = if (req.queue && joins && !waitsForAnswer) Delivery.QUEUE else Delivery.AUTO,
                ),
                Origin.Remote(peerId),
            )
            when (submitResult) {
                is IntentResult.Accepted -> {
                    if (!joins) trackRunCompletion(activeRun)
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
        val folder = node.state.value.chats.firstOrNull { it.id == req.chatId }?.folder?.path
        val decision = grantStore.authorizeInboundOperation(peerId, req.hostDeviceId, NodeGrant.START_RUNS, projectPath = folder)
        if (!decision.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ErrorFrame(req.requestId, "DENIED", decision.reason, decision.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }
        val active = activeRunsByChat[req.chatId]
        val current = active?.runId ?: node.chat(req.chatId).first { !it.loading || it.gone }.let(::runIdOf)
        if (req.runId.isBlank() || current != req.runId) {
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
        approvals.cancelForRun(req.chatId, current ?: req.runId)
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
            keys.forEach { watches.remove(it)?.job?.cancel() }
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

    /** The id a watcher knows the live run by: the peer's own for a run it started, else the run's. Null when idle. */
    private fun runIdOf(state: ChatState): String? =
        activeRunsByChat[state.chatId]?.runId ?: state.run.runId?.takeIf { state.run.active }

    private fun frameOf(state: ChatState): RunFrame {
        val active = state.run.active
        return RunFrame(
            runId = runIdOf(state),
            status = state.summary?.status?.name ?: state.run.stage.name,
            detail = state.run.question?.let(::questionText)
                ?: (state.summary?.statusDetail ?: state.run.status).takeIf { active && it.isNotBlank() }?.take(DETAIL_CHARS),
            startedAt = state.run.startedAt.takeIf { active },
            streaming = state.messages.lastOrNull { it.state == MessageState.STREAMING }?.text?.let(::clipStart),
            queued = state.queued.size,
            approval = registerApprovalIfNeeded(state),
        )
    }

    private fun toSnapshot(requestId: String, state: ChatState, frame: RunFrame, seq: Long): NodeWireMessage.ChatSnapshot {
        val summary = state.summary
        return NodeWireMessage.ChatSnapshot(
            requestId = requestId,
            hostDeviceId = localIdentity().deviceId,
            chatId = state.chatId,
            title = summary?.title.orEmpty(),
            engine = (summary?.engine ?: state.selection.engine).toCoreKind(),
            projectPath = summary?.folder?.path,
            runId = frame.runId,
            runStatus = frame.status,
            runSeq = seq,
            messages = newestWithinFrame(state.messages.filter { it.state != MessageState.STREAMING }),
            streamingText = frame.streaming,
            queuedCount = frame.queued,
            pendingApproval = frame.approval,
            gone = state.gone,
            runDetail = frame.detail,
            startedAtMs = frame.startedAt,
        )
    }

    private fun registerApprovalIfNeeded(state: ChatState): NodePendingApprovalWire? {
        val card = state.run.approval ?: return null
        val local = localIdentity()
        val runId = runIdOf(state) ?: "local-run-${state.chatId}"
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

    /** The newest of [messages] that fit one frame, in their order. Older ones reach the peer by chat sync. */
    private fun newestWithinFrame(messages: List<ChatMessageView>): List<NodeChatMessageWire> {
        var room = MESSAGES_BYTES
        val kept = ArrayDeque<NodeChatMessageWire>()
        for (msg in messages.asReversed()) {
            val text = if (msg.text.length > MESSAGE_CHARS) msg.text.take(MESSAGE_CHARS) + "…" else msg.text
            room -= text.encodeToByteArray().size + MESSAGE_OVERHEAD
            if (room < 0) break
            kept.addFirst(NodeChatMessageWire(id = msg.id, role = msg.role, text = text, createdAt = msg.createdAt))
        }
        return kept
    }

    /** The question with its options by number: a reply that is only the number picks that option. */
    private fun questionText(card: QuestionCard): String =
        (listOf(card.question) + card.options.mapIndexed { i, option -> "${i + 1}. $option" }).joinToString("\n").take(QUESTION_CHARS)

    private fun clipStart(text: String): String =
        if (text.length > MESSAGE_CHARS) "…" + text.takeLast(MESSAGE_CHARS) else text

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
        watches.values.forEach { it.job.cancel() }
        watches.clear()
        scope.cancel()
    }

    companion object {
        const val APPROVAL_TTL_MS = 5 * 60 * 1000L
        private const val WATCH_INTERVAL_MS = 200L
        // A frame holds 1 MiB. Escaping can double a text, and the live text goes beside the messages.
        private const val MESSAGES_BYTES = 256 * 1024
        private const val MESSAGE_CHARS = 48_000
        private const val MESSAGE_OVERHEAD = 200
        private const val DETAIL_CHARS = 400
        private const val QUESTION_CHARS = 4_000
        private const val MAX_ACTIVE_CHATS = 100

        /** The run is open and waits for the user: `inProgress` leaves these out. */
        private val WAITING_FOR_USER = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)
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
