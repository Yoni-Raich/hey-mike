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

package dev.androidagent.app.ui

import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.UserQuestion
import java.time.LocalDateTime
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatRowStateTest {
    @Test fun aRowSaysWhatIsOpenInItsChat() {
        val turn = QueuedTurn(sessionId = "a", prompt = "next")
        fun row(run: RunState? = null, queued: Boolean = false, hold: QueueHold? = null) = chatRowState(
            AgentUiState(
                runs = run?.let { mapOf("a" to it) }.orEmpty(),
                queuedTurns = if (queued) listOf(turn) else emptyList(),
                queueHolds = hold?.let { mapOf("a" to it) }.orEmpty(),
            ), "a",
        )
        val working = RunState(phase = RunPhase.THINKING, sessionId = "a")
        assertEquals(null, row())
        assertEquals(ChatRowState.WORKING, row(working))
        assertEquals(ChatRowState.WORKING, row(working, queued = true))
        assertEquals(ChatRowState.HELD, row(queued = true, hold = QueueHold.STOPPED))
        assertEquals(ChatRowState.QUEUED, row(queued = true))
        assertEquals(null, row(RunState(phase = RunPhase.ERROR, sessionId = "a")))
        // A hold with nothing waiting is not a state a person can act on.
        assertEquals(null, row(hold = QueueHold.STOPPED))
    }

    @Test fun aQuestionOutranksTheRunItStops() {
        val asks = RunState(phase = RunPhase.THINKING, sessionId = "a", question = UserQuestion("q", "Which one?", listOf("A", "B")))
        assertEquals(ChatRowState.NEEDS_YOU, chatRowState(AgentUiState(runs = mapOf("a" to asks)), "a"))
    }

    @Test fun theTimeIsAsShortAsTheDayAllows() {
        fun at(text: String) = LocalDateTime.parse(text).toInstant(ZoneOffset.UTC).toEpochMilli()
        val now = at("2026-12-25T20:15:00")
        fun time(text: String, hours24: Boolean = true) = chatRowTime(at(text), now, hours24, ZoneOffset.UTC)
        assertEquals("14:05", time("2026-12-25T14:05:00"))
        assertEquals("2:05 PM", time("2026-12-25T14:05:00", hours24 = false))
        assertEquals("23:59", time("2026-12-24T23:59:00"))
        assertEquals("Tue", time("2026-12-22T09:00:00"))
        assertEquals("3 Nov", time("2026-11-03T09:00:00"))
        assertEquals("3 Nov 2025", time("2025-11-03T09:00:00"))
    }
}
