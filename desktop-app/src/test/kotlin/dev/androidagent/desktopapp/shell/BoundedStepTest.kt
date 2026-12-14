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

package dev.androidagent.desktopapp.shell

import java.util.concurrent.CountDownLatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BoundedStepTest {
    @Test
    fun `a step that does not end returns to the caller at the bound, and goes on`() {
        val release = CountDownLatch(1)
        val ended = CountDownLatch(1)
        val waits = mutableListOf<Long>()
        // The join is given up at once, as if the bound had passed.
        BoundedStep("node", 3_500, wait = { _, ms -> waits += ms }).run {
            try {
                release.await()
            } finally {
                ended.countDown()
            }
        }
        assertEquals(listOf(3_500L), waits)
        assertEquals(1L, ended.count)
        release.countDown()
        assertTrue(ended.await(10, java.util.concurrent.TimeUnit.SECONDS))
    }

    @Test
    fun `a step that ends is waited for, and one that throws does not throw`() {
        var done = false
        BoundedStep("node").run { done = true }
        assertTrue(done)
        BoundedStep("node").run { error("boom") }
    }
}
