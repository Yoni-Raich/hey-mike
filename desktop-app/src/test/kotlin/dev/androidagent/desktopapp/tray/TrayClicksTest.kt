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

package dev.androidagent.desktopapp.tray

import org.junit.Assert.assertEquals
import org.junit.Test

class TrayClicksTest {
    /** A scheduler that runs tasks only when the test moves its clock. */
    private class Manual {
        private class Job(val at: Long, val task: () -> Unit) { var cancelled = false }
        private val jobs = mutableListOf<Job>()
        var now = 0L

        fun schedule(delay: Long, task: () -> Unit): AutoCloseable {
            val job = Job(now + delay, task)
            jobs += job
            return AutoCloseable { job.cancelled = true }
        }

        fun advance(millis: Long) {
            now += millis
            val due = jobs.filter { it.at <= now && !it.cancelled }
            jobs.removeAll(due.toSet())
            due.forEach { it.task() }
        }
    }

    @Test
    fun `one click runs single after the delay`() {
        val clock = Manual()
        val clicks = TrayClicks(250, clock::schedule)
        var runs = 0
        clicks.click { runs++ }
        clock.advance(249)
        assertEquals(0, runs)
        clock.advance(1)
        assertEquals(1, runs)
    }

    @Test
    fun `two clicks inside the delay run nothing`() {
        val clock = Manual()
        val clicks = TrayClicks(250, clock::schedule)
        var runs = 0
        clicks.click { runs++ }
        clock.advance(100)
        clicks.click { runs++ }
        clock.advance(1000)
        assertEquals(0, runs)
    }

    @Test
    fun `two clicks further apart run it twice`() {
        val clock = Manual()
        val clicks = TrayClicks(250, clock::schedule)
        var runs = 0
        clicks.click { runs++ }
        clock.advance(300)
        clicks.click { runs++ }
        clock.advance(300)
        assertEquals(2, runs)
    }
}
