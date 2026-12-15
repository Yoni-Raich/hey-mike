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

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.*
import org.junit.Test

class RunApprovalsTest {
    private val state = MutableStateFlow(RunState(phase = RunPhase.TOOL))
    private val store = InMemorySendGrantStore()
    private val approvals = RunApprovals(state, store) { error("unavailable") }
    private val details = JsonObject(emptyMap())
    private val send = SendRequest("pkg", "App", null, "test")

    @Test fun missingContactNeverWidensPermission() {
        val pending = approvals.open("send", "send", details, send, 1, "chat", "turn")
        assertFalse(approvals.answerLocal(pending.id, true, ApprovalScope.APP) { _, _, _ -> false })
        assertTrue(approvals.answerLocal(pending.id, true, ApprovalScope.CONTACT) { _, _, _ -> true })
        assertFalse(approvals.answerLocal(pending.id, true, ApprovalScope.APP) { _, _, _ -> true })
        assertFalse(approvals.covers(send))
        assertFalse(approvals.hasFullAccess("chat"))
    }

    @Test fun cancelledWaiterCannotClearAnotherCard() {
        val old = approvals.open("send", "send", details, send, 1, "chat", "one")
        approvals.cancel()
        val next = approvals.open("send", "send", details, send, 2, "chat", "two")
        approvals.clear(old)
        assertTrue(approvals.owns(next))
        assertEquals(next.id, state.value.pendingApproval?.requestId)
    }

    @Test fun engineAnswerCanOnlyBeClaimedOnceWhilePending() {
        state.value = state.value.copy(approval = EngineEvent.Approval("id", "method", details))
        val claim = requireNotNull(approvals.claimEngine("id", 1) { true })
        assertNull(approvals.claimEngine("id", 1) { true })
        approvals.release(claim)
        state.value = state.value.copy(phase = RunPhase.STOPPING)
        assertNull(approvals.claimEngine("id", 1) { true })
    }
}
