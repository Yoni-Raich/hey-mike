/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.remote

import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.RequestLedger
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/** Result of invoking a remote tool directly over `mike-node/1`. Never falls back to SSH. */
data class RemoteToolCallResult(
    val ok: Boolean,
    val output: String = "",
    val errorCode: String? = null,
    val errorMessage: String = "",
)

/**
 * Engine-facing [DeviceToolGateway] that routes remote tool calls over an authenticated
 * `mike-node/1` [NodeMuxSession] directly to the authorized target device.
 *
 * Never falls back to SSH when the peer is offline or denies a request.
 */
class RemoteToolGateway(
    private val targetDeviceId: String,
    private val targetDisplayName: String,
    private val sessionProvider: () -> NodeMuxSession?,
    private val chatIdProvider: () -> String = { "remote-chat" },
    private val exposedDefinitions: List<ToolDefinition> = defaultDefinitions(targetDisplayName),
    private val timeoutMs: Long = 30_000L,
) : DeviceToolGateway {
    @Volatile private var currentRunId: String = "run-${UUID.randomUUID()}"
    private val revoked = AtomicBoolean(false)

    override val definitions: List<ToolDefinition> get() = exposedDefinitions

    override fun beginRun(runId: String, workspace: File) {
        currentRunId = runId
        revoked.set(false)
    }

    override fun revoke() {
        revoked.set(true)
    }

    override fun needsControl(name: String): Boolean = false

    override fun requiresDeviceLease(name: String): Boolean = false

    override suspend fun cancel() {
        revoked.set(true)
    }

    override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
        val call = invokeRemote(
            toolName = name,
            arguments = arguments,
            projectPath = arguments["projectPath"]?.jsonPrimitive?.contentOrNull,
            targetDeviceIdOverride = targetDeviceId,
        )
        return if (call.ok) {
            ToolResult(call.output)
        } else {
            ToolResult("ERROR [${call.errorCode ?: "DENIED"}]: ${call.errorMessage}")
        }
    }

    /** Direct typed invocation helper used by coordinators and tests. */
    suspend fun invokeRemote(
        toolName: String,
        arguments: JsonObject = JsonObject(emptyMap()),
        projectPath: String? = null,
        approvalId: String? = null,
        targetDeviceIdOverride: String = targetDeviceId,
        requestId: String = UUID.randomUUID().toString(),
    ): RemoteToolCallResult {
        if (revoked.get()) {
            return RemoteToolCallResult(false, errorCode = "STOPPED", errorMessage = "Run was stopped.")
        }
        val session = sessionProvider()?.takeIf { !it.isClosed }
            ?: return RemoteToolCallResult(
                ok = false,
                errorCode = "TARGET_OFFLINE",
                errorMessage = "$targetDisplayName is not connected over mike-node/1.",
            )
        val argsJson = arguments.toString()
        val payloadHash = RequestLedger.payloadHash(
            targetDeviceIdOverride, currentRunId, toolName, argsJson, projectPath,
        )
        val reply = try {
            session.request(
                NodeWireMessage.ToolInvoke(
                    requestId = requestId,
                    targetDeviceId = targetDeviceIdOverride,
                    runId = currentRunId,
                    chatId = chatIdProvider(),
                    toolName = toolName,
                    argumentsJson = argsJson,
                    payloadHash = payloadHash,
                    projectPath = projectPath,
                    approvalId = approvalId,
                ),
                timeoutMs = timeoutMs,
            )
        } catch (error: Exception) {
            return RemoteToolCallResult(
                ok = false,
                errorCode = "TARGET_OFFLINE",
                errorMessage = error.message ?: "Link lost while calling $toolName on $targetDisplayName.",
            )
        }
        return when (reply) {
            is NodeWireMessage.ToolReply -> RemoteToolCallResult(
                ok = reply.ok,
                output = reply.output,
                errorCode = reply.errorCode,
                errorMessage = reply.errorMessage,
            )
            is NodeWireMessage.ErrorFrame -> RemoteToolCallResult(
                ok = false,
                errorCode = reply.denialReason?.name ?: reply.code,
                errorMessage = reply.message,
            )
            else -> RemoteToolCallResult(
                ok = false,
                errorCode = "PROTOCOL_ERROR",
                errorMessage = "Unexpected tool response ${reply::class.simpleName}.",
            )
        }
    }

    companion object {
        fun defaultDefinitions(targetName: String): List<ToolDefinition> = listOf(
            ToolDefinition(
                name = "device_status",
                description = "Read battery and status on $targetName.",
                inputSchema = buildJsonObject { put("type", "object") },
            ),
            ToolDefinition(
                name = "pc_status",
                description = "Read status on $targetName.",
                inputSchema = buildJsonObject { put("type", "object") },
            ),
            ToolDefinition(
                name = "pc_run_task",
                description = "Run an approved project task on $targetName.",
                inputSchema = buildJsonObject { put("type", "object") },
            ),
        )
    }
}
