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

package dev.androidagent.desktop.text

import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

/** At the sample clock's `NOW`: Monday 15 December 2025, 12:00 UTC. */
class FormatsTest {
    private val now = 1_765_800_000_000L
    private val utc = ZoneId.of("UTC")
    private val en = Formats(utc)

    private val second = 1_000L
    private val minute = 60 * second
    private val hour = 60 * minute
    private val day = 24 * hour

    @Test
    fun clock() {
        assertEquals("12:00", en.clock(now))
        assertEquals("14:20", en.clock(now + 2 * hour + 20 * minute))
        assertEquals("09:05", en.clock(now - 3 * hour + 5 * minute))
        assertEquals("00:00", en.clock(now + 12 * hour))
    }

    @Test
    fun `clock follows the zone`() {
        assertEquals("14:00", Formats(ZoneId.of("Asia/Jerusalem")).clock(now))
    }

    @Test
    fun resetTime() {
        val todayAt1420 = now + 2 * hour + 20 * minute
        assertEquals("14:20", en.resetTime(todayAt1420, now))
        assertEquals("14:20", en.resetTime(todayAt1420, now))

        val tomorrowAt1420 = todayAt1420 + day
        assertEquals("Tue 14:20", en.resetTime(tomorrowAt1420, now))

        val sundayAt0900 = now + 6 * day - 3 * hour
        assertEquals("Sun 09:00", en.resetTime(sundayAt0900, now))

        val inTenDays = todayAt1420 + 10 * day
        assertEquals("25 Dec, 14:20", en.resetTime(inTenDays, now))
    }

    @Test
    fun ago() {
        assertEquals("now", en.ago(now - 30 * second, now))
        assertEquals("now", en.ago(now + 5 * minute, now))

        assertEquals("12 min", en.ago(now - 12 * minute, now))

        assertEquals("3 h", en.ago(now - 3 * hour, now))

        assertEquals("Yesterday", en.ago(now - 20 * hour, now))

        assertEquals("3 Dec", en.ago(now - 12 * day, now))

        assertEquals("5 Nov 2024", en.ago(now - 405 * day, now))
    }

    @Test
    fun elapsed() {
        assertEquals("0:00", en.elapsed(0))
        assertEquals("0:05", en.elapsed(5 * second))
        assertEquals("3:12", en.elapsed(3 * minute + 12 * second))
        assertEquals("3:12", en.elapsed(3 * minute + 12 * second + 999))
        assertEquals("1:03:12", en.elapsed(hour + 3 * minute + 12 * second))
        assertEquals("1:03:12", en.elapsed(hour + 3 * minute + 12 * second))
        assertEquals("0:00", en.elapsed(-5 * second))
    }

    @Test
    fun percent() {
        assertEquals("62%", en.percent(0.62))
        assertEquals("62%", en.percent(0.624))
        assertEquals("0%", en.percent(0.0))
        assertEquals("100%", en.percent(1.0))
    }

    @Test
    fun size() {
        assertEquals("512 B", en.size(512))
        assertEquals("48 KB", en.size(48 * 1024))
        assertEquals("1.5 MB", en.size(1536 * 1024))
        assertEquals("61 MB", en.size(61L * 1024 * 1024))
        assertEquals("2 GB", en.size(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun tokens() {
        assertEquals("950", en.tokens(950))
        assertEquals("950", en.tokens(950))
        assertEquals("1.5k", en.tokens(1_500))
        assertEquals("241k", en.tokens(241_000))
        assertEquals("1.2M", en.tokens(1_200_000))
    }
}
