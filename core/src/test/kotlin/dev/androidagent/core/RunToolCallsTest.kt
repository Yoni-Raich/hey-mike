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

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class RunToolCallsTest {
    @Test fun failureDuringReplyDoesNotSendASecondAnswer() = runTest {
        var attempts = 0
        val call = InFlightCall("id", "chat", "turn") { _, _ -> attempts++; error("offline") }
        assertTrue(runCatching { call.answer(ToolResult("done")) }.isFailure)
        call.answerMissing("read_ui")
        assertEquals(1, attempts)
    }

    @Test fun engineCancellationReleasesOnlyItsOwnCallAndUnblocksQueue() = runTest {
        val replies = mutableListOf<String>()
        val tools = RunToolCalls(this, Any()) { id, _ -> replies.add(id) }
        val first = EngineEvent.ToolCall("one", "ask_user", kotlinx.serialization.json.JsonObject(emptyMap()), "chat", "turn")
        tools.launch(first, { it.answerMissing(first.name) }) { awaitCancellation() }
        tools.launch(first.copy(requestId = "two"), { it.answerMissing(first.name) }) { it.answer(ToolResult("ok")) }
        testScheduler.runCurrent()
        tools.cancel(EngineEvent.ApprovalResolved("one", "chat", "old"))
        testScheduler.runCurrent()
        assertTrue(replies.isEmpty())
        tools.cancel(EngineEvent.ApprovalResolved("one", "chat", "turn"))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("two"), replies)
    }

    @Test fun missingResultIsReportedOnce() = runTest {
        val results = mutableListOf<ToolResult>()
        val call = InFlightCall("id", "chat", "turn") { _, result -> results.add(result) }
        call.answerMissing("read_ui")
        assertFalse(call.answer(ToolResult("late")))
        assertFalse(results.single().success)
    }
}
