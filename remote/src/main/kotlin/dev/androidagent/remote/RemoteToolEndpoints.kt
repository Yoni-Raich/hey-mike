/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.ApprovalCoordinator
import dev.androidagent.core.ApprovalResolutionStatus
import dev.androidagent.core.BoundApproval
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.DeviceLease
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeFramePriority
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireEnvelope
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.ToolResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Phone-side endpoint handling `ToolInvoke` requests from an authorized paired PC over `mike-node/1`.
 *
 * Guarantees:
 * - Direct routing only (`targetDeviceId == localIdentity.deviceId`).
 * - Enforces phone-side [PeerGrantStore] BEFORE approval and AGAIN AFTER approval.
 * - Preserves Android's [DeviceLease], visible [ControlOverlay], and local Stop cancellation.
 * - Never corrupts a local phone run when the phone screen is busy (returns `TARGET_BUSY`).
 */
class PhoneToolEndpoint(
    private val localIdentity: () -> PeerIdentity,
    private val deviceGateway: DeviceToolGateway,
    private val deviceLease: DeviceLease,
    private val overlay: ControlOverlay,
    private val grantStore: PeerGrantStore,
    val approvals: ApprovalCoordinator = ApprovalCoordinator(),
    private val workspaceForChat: (chatId: String) -> File,
    private val onApprovalRequested: (BoundApproval) -> Unit = {},
    private val leaseTimeoutMs: Long = 2_000L,
    private val approvalTimeoutMs: Long = 5 * 60 * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private data class ActiveToolKey(val peerDeviceId: String, val runId: String, val requestId: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<ActiveToolKey, Job>()
    private val unsubscribe = grantStore.addAccessChangeListener(::onAccessChanged)

    suspend fun handleToolInvoke(session: NodeMuxSession, envelope: NodeWireEnvelope, req: NodeWireMessage.ToolInvoke) {
        val local = localIdentity()
        if (!session.peerAuthorizedLocally) {
            session.reply(
                envelope,
                NodeWireMessage.ToolReply(
                    requestId = req.requestId,
                    targetDeviceId = local.deviceId,
                    ok = false,
                    errorCode = GrantDenialReason.INVALID_CREDENTIAL.name,
                    errorMessage = "Desktop is not authorized to invoke phone tools.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val args = parseArguments(req.argumentsJson)
        val requiredGrant = requiredGrantFor(req.toolName, args)
        val precheck = grantStore.authorizeInboundOperation(
            peerDeviceId = session.peerIdentity.deviceId,
            targetDeviceId = req.targetDeviceId,
            grant = requiredGrant,
        )
        if (!precheck.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ToolReply(
                    requestId = req.requestId,
                    targetDeviceId = local.deviceId,
                    ok = false,
                    errorCode = precheck.reason?.name ?: "DENIED",
                    errorMessage = precheck.detail.ifBlank { "Phone tool denied." },
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val key = ActiveToolKey(session.peerIdentity.deviceId, req.runId, req.requestId)
        val job = scope.launch {
            var holdsPhone = false
            try {
                // 1. Bound approval for screen-control / sensitive phone tools.
                if (requiresApproval(req.toolName, args)) {
                    val approvalId = req.approvalId?.takeIf { it.isNotBlank() } ?: "tool-apr-${UUID.randomUUID()}"
                    val bound = BoundApproval(
                        approvalId = approvalId,
                        chatId = req.chatId,
                        runId = req.runId,
                        targetDeviceId = local.deviceId,
                        targetDisplayName = local.displayName,
                        title = "Action on ${local.displayName}: ${req.toolName}",
                        detail = req.argumentsJson.take(240),
                        actionHash = req.payloadHash,
                        expiresAtMs = clock() + approvalTimeoutMs,
                        localOnly = false,
                    )
                    val waiter = approvals.register(bound)
                    onApprovalRequested(bound)
                    val outcome = withTimeoutOrNull(approvalTimeoutMs) { waiter.await() }
                    if (outcome == null) {
                        session.reply(
                            envelope,
                            NodeWireMessage.ToolReply(
                                requestId = req.requestId,
                                targetDeviceId = local.deviceId,
                                ok = false,
                                errorCode = "APPROVAL_EXPIRED",
                                errorMessage = "Approval on ${local.displayName} expired.",
                            ),
                        )
                        return@launch
                    }
                    if (!outcome.approved || outcome.status != ApprovalResolutionStatus.RESOLVED) {
                        val code = when (outcome.status) {
                            ApprovalResolutionStatus.EXPIRED -> "APPROVAL_EXPIRED"
                            ApprovalResolutionStatus.CANCELLED -> "APPROVAL_CANCELLED"
                            else -> "APPROVAL_DENIED"
                        }
                        session.reply(
                            envelope,
                            NodeWireMessage.ToolReply(
                                requestId = req.requestId,
                                targetDeviceId = local.deviceId,
                                ok = false,
                                errorCode = code,
                                errorMessage = "Action on ${local.displayName} was not approved.",
                            ),
                        )
                        return@launch
                    }

                    // 2. Re-check grant AFTER approval before touching the phone gateway!
                    val postcheck = grantStore.authorizeInboundOperation(
                        peerDeviceId = session.peerIdentity.deviceId,
                        targetDeviceId = req.targetDeviceId,
                        grant = requiredGrant,
                    )
                    if (!postcheck.allowed) {
                        session.reply(
                            envelope,
                            NodeWireMessage.ToolReply(
                                requestId = req.requestId,
                                targetDeviceId = local.deviceId,
                                ok = false,
                                errorCode = postcheck.reason?.name ?: "DENIED",
                                errorMessage = postcheck.detail.ifBlank { "Grant was revoked before execution." },
                            ),
                        )
                        return@launch
                    }
                }

                // 3. Acquire DeviceLease with bounded wait so a busy phone screen never corrupts a local run.
                val leaseOwner = Any()
                val needsLease = deviceGateway.requiresDeviceLease(req.toolName)
                if (needsLease) {
                    val acquired = withTimeoutOrNull(leaseTimeoutMs) {
                        deviceLease.acquire(leaseOwner)
                        true
                    } == true
                    if (!acquired) {
                        session.reply(
                            envelope,
                            NodeWireMessage.ToolReply(
                                requestId = req.requestId,
                                targetDeviceId = local.deviceId,
                                ok = false,
                                errorCode = "TARGET_BUSY",
                                errorMessage = "${local.displayName} screen is busy with another run.",
                            ),
                        )
                        return@launch
                    }
                }

                holdsPhone = needsLease
                val showsOverlay = deviceGateway.needsControl(req.toolName, args)
                try {
                    if (showsOverlay) {
                        overlay.show("Controlling · ${req.toolName}")
                    }
                    // Without the phone, only what serves this tool is armed: a run here may hold the rest.
                    if (needsLease) deviceGateway.beginRun(req.runId, workspaceForChat(req.chatId))
                    else deviceGateway.beginIndependentTool(req.toolName, req.runId, workspaceForChat(req.chatId))
                    val result: ToolResult = deviceGateway.invoke(req.toolName, args)
                    session.reply(
                        envelope,
                        NodeWireMessage.ToolReply(
                            requestId = req.requestId,
                            targetDeviceId = local.deviceId,
                            ok = result.success,
                            output = result.text,
                        ),
                    )
                } finally {
                    if (showsOverlay) runCatching { overlay.hide() }
                    if (needsLease) deviceLease.release(leaseOwner)
                }
            } catch (_: CancellationException) {
                // A call that never got the phone must not stop the run that has it.
                if (holdsPhone) {
                    runCatching { deviceGateway.revoke() }
                    runCatching { deviceGateway.cancel() }
                } else runCatching { deviceGateway.revokeIndependentTools() }
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(
                        requestId = req.requestId,
                        targetDeviceId = local.deviceId,
                        ok = false,
                        errorCode = "STOPPED",
                        errorMessage = "Tool call stopped.",
                    ),
                )
            } catch (error: Exception) {
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(
                        requestId = req.requestId,
                        targetDeviceId = local.deviceId,
                        ok = false,
                        errorCode = "TOOL_ERROR",
                        errorMessage = error.message ?: "Phone tool failed.",
                    ),
                )
            } finally {
                activeJobs.remove(key)
            }
        }
        activeJobs[key] = job
    }

    /** Cancels all in-flight phone tool calls initiated by [runId] (called on Stop). */
    fun cancelRun(runId: String) {
        for ((key, job) in activeJobs.entries) {
            if (key.runId == runId) {
                job.cancel()
            }
        }
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val stopScreen = event.liveDisabled || event.unpaired ||
            NodeGrant.SCREEN_CONTROL in event.revokedGrants ||
            NodeGrant.READ_DEVICE_STATUS in event.revokedGrants
        if (!stopScreen) return
        for ((key, job) in activeJobs.entries) {
            if (event.peerDeviceId == null || key.peerDeviceId == event.peerDeviceId) {
                job.cancel()
            }
        }
    }

    private fun requiredGrantFor(toolName: String, args: JsonObject): NodeGrant =
        when {
            toolName == "device_status" -> NodeGrant.READ_DEVICE_STATUS
            toolName in SCREEN_TOOLS || deviceGateway.needsControl(toolName, args) -> NodeGrant.SCREEN_CONTROL
            else -> NodeGrant.SCREEN_CONTROL
        }

    private fun requiresApproval(toolName: String, args: JsonObject): Boolean =
        requiredGrantFor(toolName, args) == NodeGrant.SCREEN_CONTROL

    private fun parseArguments(raw: String): JsonObject =
        runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrElse { JsonObject(emptyMap()) }

    override fun close() {
        unsubscribe()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        scope.cancel()
    }

    companion object {
        private val SCREEN_TOOLS = setOf(
            "read_ui", "tap", "tap_node", "swipe", "type_text", "set_text",
            "scroll_node", "open_app", "screenshot", "key", "act_and_observe",
        )
    }
}

/**
 * PC-side endpoint handling `ToolInvoke` requests from an authorized paired phone over `mike-node/1`.
 *
 * Guarantees:
 * - Direct routing only (`targetDeviceId == localIdentity.deviceId`).
 * - Enforces `READ_DEVICE_STATUS` for `pc_status` and `RUN_COMMANDS` + canonical `allowedProjects`
 *   scope for `pc_run_task`.
 * - Requires target-bound approval ("Action on Pc") and re-checks grants + project scope AFTER approval.
 * - Never falls back to SSH.
 */
class DesktopToolEndpoint(
    private val localIdentity: () -> PeerIdentity,
    private val grantStore: PeerGrantStore,
    private val statusProvider: () -> LocalNodeStatusSnapshot,
    private val taskExecutor: suspend (projectDir: File, taskArgs: JsonObject) -> ToolResult,
    val approvals: ApprovalCoordinator = ApprovalCoordinator(),
    private val onApprovalRequested: (BoundApproval) -> Unit = {},
    private val approvalTimeoutMs: Long = 5 * 60 * 1000L,
    private val clock: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private data class ActivePcToolKey(val peerDeviceId: String, val runId: String, val requestId: String)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<ActivePcToolKey, Job>()
    private val unsubscribe = grantStore.addAccessChangeListener(::onAccessChanged)

    suspend fun handleToolInvoke(session: NodeMuxSession, envelope: NodeWireEnvelope, req: NodeWireMessage.ToolInvoke) {
        val local = localIdentity()
        val peerId = session.peerIdentity.deviceId

        if (req.toolName == "pc_status") {
            val check = grantStore.authorizeInboundOperation(peerId, req.targetDeviceId, NodeGrant.READ_DEVICE_STATUS)
            if (!check.allowed) {
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = check.reason?.name ?: "DENIED", errorMessage = check.detail),
                    NodeFramePriority.CONTROL,
                )
                return
            }
            val snap = statusProvider()
            val summary = "Host: ${snap.identity.displayName}, active runs: ${snap.activeRuns}, engines: ${snap.engines.joinToString { it.engine.name }}"
            session.reply(envelope, NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = true, output = summary))
            return
        }

        if (req.toolName != "pc_run_task") {
            session.reply(
                envelope,
                NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = "UNSUPPORTED_TOOL", errorMessage = "Unsupported PC tool: ${req.toolName}"),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val projectPath = req.projectPath?.trim()
        if (projectPath.isNullOrEmpty()) {
            session.reply(
                envelope,
                NodeWireMessage.ToolReply(
                    req.requestId,
                    local.deviceId,
                    ok = false,
                    errorCode = GrantDenialReason.PROJECT_NOT_ALLOWED.name,
                    errorMessage = "An allowed project folder is required for pc_run_task.",
                ),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val precheck = grantStore.authorizeInboundOperation(
            peerDeviceId = peerId,
            targetDeviceId = req.targetDeviceId,
            grant = NodeGrant.RUN_COMMANDS,
            projectPath = projectPath,
        )
        if (!precheck.allowed) {
            session.reply(
                envelope,
                NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = precheck.reason?.name ?: "DENIED", errorMessage = precheck.detail),
                NodeFramePriority.CONTROL,
            )
            return
        }

        val key = ActivePcToolKey(peerId, req.runId, req.requestId)
        val job = scope.launch {
            try {
                val approvalId = req.approvalId?.takeIf { it.isNotBlank() } ?: "pc-tool-apr-${UUID.randomUUID()}"
                val bound = BoundApproval(
                    approvalId = approvalId,
                    chatId = req.chatId,
                    runId = req.runId,
                    targetDeviceId = local.deviceId,
                    targetDisplayName = local.displayName,
                    title = "Run task on ${local.displayName}",
                    detail = "$projectPath · ${req.argumentsJson.take(200)}",
                    actionHash = req.payloadHash,
                    expiresAtMs = clock() + approvalTimeoutMs,
                    localOnly = false,
                )
                val waiter = approvals.register(bound)
                onApprovalRequested(bound)
                val outcome = withTimeoutOrNull(approvalTimeoutMs) { waiter.await() }
                if (outcome == null || !outcome.approved || outcome.status != ApprovalResolutionStatus.RESOLVED) {
                    val code = if (outcome == null || outcome.status == ApprovalResolutionStatus.EXPIRED) "APPROVAL_EXPIRED" else "APPROVAL_DENIED"
                    session.reply(
                        envelope,
                        NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = code, errorMessage = "Task on ${local.displayName} was not approved."),
                    )
                    return@launch
                }

                // Re-check grant AND canonical project boundary AFTER approval!
                val postcheck = grantStore.authorizeInboundOperation(
                    peerDeviceId = peerId,
                    targetDeviceId = req.targetDeviceId,
                    grant = NodeGrant.RUN_COMMANDS,
                    projectPath = projectPath,
                )
                if (!postcheck.allowed) {
                    session.reply(
                        envelope,
                        NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = postcheck.reason?.name ?: "DENIED", errorMessage = postcheck.detail),
                    )
                    return@launch
                }

                val canonicalDir = File(projectPath).canonicalFile
                val args = runCatching { Json.parseToJsonElement(req.argumentsJson).jsonObject }.getOrElse { JsonObject(emptyMap()) }
                val result = taskExecutor(canonicalDir, args)
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = result.success, output = result.text),
                )
            } catch (_: CancellationException) {
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = "STOPPED", errorMessage = "PC task stopped."),
                )
            } catch (error: Exception) {
                session.reply(
                    envelope,
                    NodeWireMessage.ToolReply(req.requestId, local.deviceId, ok = false, errorCode = "TOOL_ERROR", errorMessage = error.message ?: "PC task failed."),
                )
            } finally {
                activeJobs.remove(key)
            }
        }
        activeJobs[key] = job
    }

    fun cancelRun(runId: String) {
        for ((key, job) in activeJobs.entries) {
            if (key.runId == runId) job.cancel()
        }
    }

    private fun onAccessChanged(event: AccessChangeEvent) {
        val stop = event.liveDisabled || event.unpaired ||
            NodeGrant.RUN_COMMANDS in event.revokedGrants ||
            event.revokedProjects.isNotEmpty()
        if (!stop) return
        for ((key, job) in activeJobs.entries) {
            if (event.peerDeviceId == null || key.peerDeviceId == event.peerDeviceId) {
                job.cancel()
            }
        }
    }

    override fun close() {
        unsubscribe()
        activeJobs.values.forEach { it.cancel() }
        activeJobs.clear()
        scope.cancel()
    }
}
