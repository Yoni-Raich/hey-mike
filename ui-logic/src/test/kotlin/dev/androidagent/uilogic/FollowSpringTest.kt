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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowSpringTest {
    private fun run(hz: Int, seconds: Float, distance: Float, grow: (Int) -> Float = { 0f }): List<Float> {
        val spring = FollowSpring()
        var left = distance
        return (0 until (hz * seconds).toInt()).map { frame ->
            left += grow(frame)
            left -= spring.step(left, 1f / hz)
            left
        }
    }

    @Test fun easesToTheEndWithoutPassingIt() {
        val left = run(120, 0.6f, 800f)
        assertTrue(left.zipWithNext().all { (a, b) -> b <= a && b >= 0f })
        assertTrue("left ${left.last()}", left.last() < 1f)
        assertTrue("too slow", left[(120 * 0.22f).toInt()] < 90f)
    }

    @Test fun movesTheSameAtAnyFrameRate() {
        assertEquals(run(60, 0.2f, 800f).last(), run(120, 0.2f, 800f).last(), 2f)
    }

    @Test fun aRowAddedOnTheWayDoesNotJerk() {
        val left = run(120, 0.8f, 400f) { if (it == 12) 120f else 0f }
        val steps = left.zipWithNext { a, b -> a - b }.filterIndexed { i, _ -> i != 11 }
        // No frame moves much more than the one before it.
        assertTrue(steps.zipWithNext().all { (a, b) -> b - a < 6f })
        assertTrue(left.last() < 1f)
    }

    @Test fun staysAtTheEnd() = assertEquals(0f, FollowSpring().step(0f, 0.01f))
}
