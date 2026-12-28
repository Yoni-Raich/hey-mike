/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.coroutines.CompletableDeferred
import java.util.concurrent.ConcurrentHashMap

/** Outcome of attempting to answer a bound pending approval. */
enum class ApprovalResolutionStatus {
    RESOLVED,
    ALREADY_RESOLVED,
    EXPIRED,
    LOCAL_ONLY,
    MISMATCH,
    NOT_FOUND,
    CANCELLED,
}

/** Result returned to the caller who attempted to resolve a pending approval. */
data class ApprovalResolutionResult(
    val status: ApprovalResolutionStatus,
    val winningActor: String? = null,
    val approved: Boolean? = null,
    val detail: String = "",
)

/** Outcome awaited by the component waiting for a user decision on an approval. */
data class ApprovalWaitOutcome(
    val approved: Boolean,
    val actor: String,
    val status: ApprovalResolutionStatus,
)

/** Registered approval bound to peer/chat/run/target/exact action hash/expiry. */
data class BoundApproval(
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
) {
    fun toWire(): NodePendingApprovalWire = NodePendingApprovalWire(
        approvalId = approvalId,
        chatId = chatId,
        runId = runId,
        targetDeviceId = targetDeviceId,
        targetDisplayName = targetDisplayName,
        title = title,
        detail = detail,
        actionHash = actionHash,
        expiresAtMs = expiresAtMs,
        localOnly = localOnly,
    )
}

/**
 * Atomic first-valid-approval-wins coordinator shared by Desktop and Android hosts.
 *
 * Guarantees:
 * - Each approval is bound to `(chatId, runId, approvalId, actionHash, expiresAtMs)`.
 * - Local-only prompts (OS permissions, Android send confirmations) reject remote answers
 *   with [ApprovalResolutionStatus.LOCAL_ONLY] while remaining pending locally.
 * - Expired approvals are rejected with [ApprovalResolutionStatus.EXPIRED].
 * - Racing local and remote answers resolve strictly once; the loser gets
 *   [ApprovalResolutionStatus.ALREADY_RESOLVED].
 */
class ApprovalCoordinator(
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private class Entry(val binding: BoundApproval) {
        var resolved: Boolean = false
        var winningActor: String? = null
        var winningApproved: Boolean? = null
        var finalStatus: ApprovalResolutionStatus? = null
        val waiter = CompletableDeferred<ApprovalWaitOutcome>()
    }

    private val lock = Any()
    private val entries = ConcurrentHashMap<String, Entry>()

    fun register(approval: BoundApproval): CompletableDeferred<ApprovalWaitOutcome> = synchronized(lock) {
        val existing = entries[approval.approvalId]
        if (existing != null && existing.binding == approval) {
            return@synchronized existing.waiter
        }
        val entry = Entry(approval)
        entries[approval.approvalId] = entry
        entry.waiter
    }

    fun pendingForChat(chatId: String): BoundApproval? = synchronized(lock) {
        val now = clock()
        entries.values.firstOrNull { !it.resolved && it.binding.chatId == chatId && now <= it.binding.expiresAtMs }?.binding
    }

    fun get(approvalId: String): BoundApproval? = synchronized(lock) {
        entries[approvalId]?.binding
    }

    fun resolve(
        approvalId: String,
        actor: String,
        isRemote: Boolean,
        chatId: String,
        runId: String,
        actionHash: String,
        approved: Boolean,
    ): ApprovalResolutionResult {
        val outcome: ApprovalWaitOutcome?
        val result: ApprovalResolutionResult
        val waiter: CompletableDeferred<ApprovalWaitOutcome>?
        synchronized(lock) {
            val entry = entries[approvalId] ?: return ApprovalResolutionResult(
                status = ApprovalResolutionStatus.NOT_FOUND,
                detail = "Approval request not found.",
            )
            if (entry.resolved) {
                return ApprovalResolutionResult(
                    status = ApprovalResolutionStatus.ALREADY_RESOLVED,
                    winningActor = entry.winningActor,
                    approved = entry.winningApproved,
                    detail = "Approval was already answered.",
                )
            }
            if (clock() > entry.binding.expiresAtMs) {
                entry.resolved = true
                entry.finalStatus = ApprovalResolutionStatus.EXPIRED
                waiter = entry.waiter
                outcome = ApprovalWaitOutcome(false, "system", ApprovalResolutionStatus.EXPIRED)
                result = ApprovalResolutionResult(
                    status = ApprovalResolutionStatus.EXPIRED,
                    detail = "Approval request expired.",
                )
            } else if (isRemote && entry.binding.localOnly) {
                return ApprovalResolutionResult(
                    status = ApprovalResolutionStatus.LOCAL_ONLY,
                    detail = "This confirmation must be answered on the target device.",
                )
            } else if (
                entry.binding.chatId != chatId ||
                entry.binding.runId != runId ||
                entry.binding.actionHash != actionHash
            ) {
                return ApprovalResolutionResult(
                    status = ApprovalResolutionStatus.MISMATCH,
                    detail = "Approval details do not match the pending action.",
                )
            } else {
                entry.resolved = true
                entry.winningActor = actor
                entry.winningApproved = approved
                entry.finalStatus = ApprovalResolutionStatus.RESOLVED
                waiter = entry.waiter
                outcome = ApprovalWaitOutcome(approved, actor, ApprovalResolutionStatus.RESOLVED)
                result = ApprovalResolutionResult(
                    status = ApprovalResolutionStatus.RESOLVED,
                    winningActor = actor,
                    approved = approved,
                )
            }
        }
        if (waiter != null && outcome != null) {
            waiter.complete(outcome)
        }
        return result
    }

    fun cancelForRun(chatId: String, runId: String) {
        val toComplete = mutableListOf<CompletableDeferred<ApprovalWaitOutcome>>()
        synchronized(lock) {
            for (entry in entries.values) {
                if (!entry.resolved && entry.binding.chatId == chatId && entry.binding.runId == runId) {
                    entry.resolved = true
                    entry.finalStatus = ApprovalResolutionStatus.CANCELLED
                    toComplete += entry.waiter
                }
            }
        }
        val cancelled = ApprovalWaitOutcome(false, "system", ApprovalResolutionStatus.CANCELLED)
        toComplete.forEach { it.complete(cancelled) }
    }

    fun cancelAllForChat(chatId: String) {
        val toComplete = mutableListOf<CompletableDeferred<ApprovalWaitOutcome>>()
        synchronized(lock) {
            for (entry in entries.values) {
                if (!entry.resolved && entry.binding.chatId == chatId) {
                    entry.resolved = true
                    entry.finalStatus = ApprovalResolutionStatus.CANCELLED
                    toComplete += entry.waiter
                }
            }
        }
        val cancelled = ApprovalWaitOutcome(false, "system", ApprovalResolutionStatus.CANCELLED)
        toComplete.forEach { it.complete(cancelled) }
    }
}
