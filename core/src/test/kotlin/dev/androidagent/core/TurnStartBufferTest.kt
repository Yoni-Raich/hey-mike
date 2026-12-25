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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TurnStartBufferTest {
    private val buffer = TurnStartBuffer()
    private val first = EngineEvent.TextDelta("one", "chat", "turn")

    @Test fun replyReplaysOnlyConfirmedTurnInArrivalOrder() {
        assertFalse(buffer.offer("chat", first))
        buffer.begin()
        val last = first.copy(text = "two")
        assertTrue(buffer.offer("chat", first))
        assertTrue(buffer.offer("chat", first.copy(turnId = "old")))
        assertTrue(buffer.offer("chat", last))
        assertEquals(listOf(first, last), buffer.drain("turn"))
        assertFalse(buffer.pending)
        assertFalse(buffer.offer("chat", first))
        assertTrue(buffer.drain("turn").isEmpty())
    }

    @Test fun otherThreadsAndIncompleteIdsBypassBuffer() {
        buffer.begin()
        assertFalse(buffer.offer("other", first))
        assertFalse(buffer.offer(null, first))
        assertFalse(buffer.offer("chat", first.copy(turnId = " ")))
        assertTrue(buffer.drain("turn").isEmpty())
    }

    @Test fun lostReplyDoesNotBlockUncertainFailure() {
        buffer.begin()
        val lost = EngineEvent.Failure("lost", "chat", "turn", uncertain = true)
        assertFalse(buffer.offer("chat", lost))
        assertTrue(buffer.offer("chat", lost.copy(uncertain = false)))
        assertEquals(listOf(lost.copy(uncertain = false)), buffer.drain("turn"))
    }

    @Test fun stopAndRestartDiscardOldEventsEvenWhenIdsRepeat() {
        buffer.begin()
        assertTrue(buffer.offer("chat", first))
        buffer.reset()
        assertFalse(buffer.pending)
        buffer.begin()
        assertTrue(buffer.drain("turn").isEmpty())
    }
}
