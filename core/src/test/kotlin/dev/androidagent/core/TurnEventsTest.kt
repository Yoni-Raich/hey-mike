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

import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnEventsTest {
    @Test fun twoChatsCanShareATurnIdWithoutSharingTextOrApprovals() {
        val text = EngineEvent.TextDelta("hello", "a", "1")
        val approval = EngineEvent.Approval("request", "tool", JsonObject(emptyMap()), "a", "1")
        for (event in listOf(text, approval, EngineEvent.TurnFinished("done", threadId = "a", turnId = "1"))) {
            assertTrue(TurnEvents.matches("a", "1", event))
            assertFalse(TurnEvents.matches("b", "1", event))
            assertFalse(TurnEvents.matches("a", "2", event))
            assertFalse(TurnEvents.matches("a", null, event))
        }
    }

    @Test fun missingIdsCannotAuthorizeOrdinaryEvents() {
        assertFalse(TurnEvents.matches(null, null, EngineEvent.TextDelta("late")))
        assertFalse(TurnEvents.matches("a", " ", EngineEvent.TextDelta("late", "a", " ")))
        assertFalse(TurnEvents.matches("a", "1", EngineEvent.SkillsChanged))
    }

    @Test fun uncertainFailureCanOmitTheTurnButCannotCrossThreads() {
        val lost = EngineEvent.Failure("lost", "a", uncertain = true)
        assertTrue(TurnEvents.matches("a", "1", lost))
        assertFalse(TurnEvents.matches("b", "1", lost))
        assertFalse(TurnEvents.matches("a", "1", lost.copy(uncertain = false)))
        assertFalse(TurnEvents.matches("a", "1", lost.copy(turnId = "old")))
        assertTrue(TurnEvents.matches("a", null, EngineEvent.Failure("global")))
    }

    @Test fun connectionStatusCanSpanTurnsWithinTheSameThread() {
        val status = EngineEvent.Activity("retry", "a", connectionStatus = true)
        assertTrue(TurnEvents.matches("a", "1", status))
        assertFalse(TurnEvents.matches("b", "1", status))
        assertFalse(TurnEvents.matches("a", "1", status.copy(connectionStatus = false)))
        assertFalse(TurnEvents.matches("a", "1", status.copy(turnId = "old")))
        assertTrue(TurnEvents.matches("a", "1", EngineEvent.Activity("global")))
    }
}
