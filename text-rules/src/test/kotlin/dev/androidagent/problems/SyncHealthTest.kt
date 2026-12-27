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

package dev.androidagent.problems

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncHealthTest {
    private val now = 1_000_000_000_000L

    @Test fun saysWhenItWorkedAndWhatWaits() {
        assertEquals("Not synced yet · 1 message waits", SyncHealth(waiting = 1).summary(now))
        val synced = SyncHealth().succeeded(now, 0)
        assertEquals("Last synced just now", synced.summary(now + 60_000))
        assertEquals("Last synced 5 minutes ago · 3 messages wait", synced.copy(waiting = 3).summary(now + 300_000))
        assertEquals("Last synced an hour ago", synced.summary(now + 90 * 60_000L))
        assertEquals("Last synced 2 days ago", synced.summary(now + 50 * 3_600_000L))
    }

    @Test fun aHealthyLinkStaysTheSameValueWithinAMinute() {
        val first = SyncHealth().succeeded(now, 0)
        assertEquals(first, first.succeeded(now + 3_000, 0))
        assertEquals(now + 61_000, first.succeeded(now + 61_000, 0).lastSuccess)
        // After a failure, or a clock that was set back, the new time counts at once.
        assertEquals(SyncHealth(now + 3_000), first.copy(problem = SyncProblem.OFFLINE).succeeded(now + 3_000, 0))
        assertEquals(now - 5_000, first.succeeded(now - 5_000, 0).lastSuccess)
    }

    @Test fun everyProblemSaysWhatAndWhatNext() {
        for (problem in SyncProblem.entries) {
            assertTrue(problem.what("Pc").endsWith("."))
            assertTrue(problem.next("Pc").endsWith("."))
        }
    }
}
