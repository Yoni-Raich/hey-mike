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

package dev.androidagent.uilogic

import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class LimitClockTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = ZonedDateTime.of(2026, 12, 26, 14, 0, 0, 0, zone).toInstant().toEpochMilli()
    private val minute = 60_000L
    private val day = 24 * 60 * minute

    @Test fun `a reset that is coming says when and in how long`() {
        assertEquals("resets at 15:35, in 1h 35m", limitResetNote(now + 95 * minute, now, zone))
    }

    @Test fun `a reset that has passed is in the past, not unknown`() {
        assertEquals("reset at 13:50", limitResetNote(now - 10 * minute, now, zone))
        assertEquals("reset at 14:00", limitResetNote(now, now, zone))
        assertEquals("reset at Fri 14:00", limitResetNote(now - day, now, zone))
        assertEquals("reset at 5 Dec, 14:00", limitResetNote(now - 21 * day, now, zone))
    }

    @Test fun `no time from the engine says so`() {
        assertEquals("reset time not reported", limitResetNote(null, now, zone))
    }
}
