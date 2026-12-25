/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.core

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject

internal data class ApprovalRequest(val token: Long, val approval: EngineEvent.Approval)
internal data class PendingLocalApproval(
    val id: String,
    val token: Long,
    val threadId: String,
    val turnId: String,
    val decision: CompletableDeferred<Boolean>,
    /** Set for a send approval, so an "always" answer knows what to remember. */
    val send: SendRequest? = null,
)

/** One approval slot per coordinator. The caller holds the lifecycle lock for slot changes. */
internal class RunApprovals(
    private val state: MutableStateFlow<RunState>,
    private val sendGrants: SendGrantStore,
    private val fullAccess: (String) -> Boolean,
) {
    private var pendingLocalApproval: PendingLocalApproval? = null
    /** One accepted engine answer, claimed before asynchronous transport work starts. */
    private var answeringApproval: ApprovalRequest? = null
    val hasLocal get() = pendingLocalApproval != null

    fun hasFullAccess(sessionId: String?): Boolean =
        sessionId != null && runCatching { fullAccess(sessionId) }.getOrDefault(false)

    fun covers(request: SendRequest) = runCatching { sendGrants.covers(request) }.getOrDefault(false)

    fun open(prefix: String, method: String, details: JsonObject, send: SendRequest?,
             token: Long, currentThread: String, currentTurn: String): PendingLocalApproval {
        check(state.value.approval == null && pendingLocalApproval == null) {
            "Another approval is already waiting for the user."
        }
        val id = "$prefix-${UUID.randomUUID()}"
        val approval = EngineEvent.Approval(
            requestId = id,
            method = method,
            details = details,
            threadId = currentThread,
            turnId = currentTurn,
        )
        return PendingLocalApproval(
            id = id,
            token = token,
            threadId = currentThread,
            turnId = currentTurn,
            decision = CompletableDeferred(),
            send = send,
        ).also {
            pendingLocalApproval = it
            state.value = state.value.copy(
                approval = approval,
                status = "Waiting for your approval",
            )
        }
    }

    fun answerLocal(requestId: String, allow: Boolean, scope: ApprovalScope,
                    isCurrent: (Long, String, String) -> Boolean): Boolean {
        val pending = pendingLocalApproval ?: return false
        if (pending.id != requestId || state.value.pendingApproval?.requestId != requestId ||
            pending.decision.isCompleted || !isCurrent(pending.token, pending.threadId, pending.turnId)) return false
        val send = pending.send
        if (allow && send != null) {
            val grant = when (scope) {
                ApprovalScope.ONCE -> null
                // No recipient on screen means nothing to pin the grant
                // to; never widen it to the whole app on the user's behalf.
                ApprovalScope.CONTACT -> send.recipient?.let { SendGrant(send.packageName, send.appLabel, it) }
                ApprovalScope.APP -> SendGrant(send.packageName, send.appLabel, null)
            }
            grant?.let { runCatching { sendGrants.add(it) } }
        }
        pending.decision.complete(allow)
        return true
    }

    fun claimEngine(requestId: String, token: Long, matches: (EngineEvent.Approval) -> Boolean): ApprovalRequest? {
        val approval = state.value.pendingApproval ?: return null
        if (approval.requestId != requestId || hasLocal || !matches(approval)) return null
        return ApprovalRequest(token, approval).takeUnless { it == answeringApproval }
            ?.also { answeringApproval = it }
    }

    fun release(request: ApprovalRequest) {
        if (answeringApproval == request) answeringApproval = null
    }

    fun owns(pending: PendingLocalApproval) = pendingLocalApproval === pending

    fun clear(pending: PendingLocalApproval) {
        if (pendingLocalApproval !== pending) return
        pendingLocalApproval = null
        if (state.value.approval?.requestId == pending.id) {
            state.value = state.value.copy(approval = null, status = "Working")
        }
    }

    fun cancel() {
        val pending = pendingLocalApproval ?: return
        pending.decision.complete(false)
        pendingLocalApproval = null
        // The waiter clears its own card, but only while it still owns the
        // pending slot. It no longer does, so leaving the card in the state
        // would strand it: every later approval, local or engine, is refused
        // while one is already showing.
        if (state.value.approval?.requestId == pending.id) {
            state.value = state.value.copy(approval = null)
        }
    }
}
