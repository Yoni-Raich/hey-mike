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

import kotlin.math.exp

/**
 * Moves the chat to its end after a send. The end is not fixed: a row below
 * the screen has no size until it shows, and the status line joins on the way.
 * So each frame takes the distance left now and keeps the speed it had, and a
 * changed end bends the motion instead of restarting it. Critically damped:
 * it eases out and never passes the end. It sets off at speed, not from rest,
 * so the first frame after the tap already moves.
 */
class FollowSpring(private val rate: Float = RATE) {
    private var speed = 0f
    private var started = false

    /** How far to move in a frame of [seconds] when [remaining] is left. */
    fun step(remaining: Float, seconds: Float): Float {
        if (remaining <= 0f || seconds <= 0f) {
            if (remaining <= 0f) speed = 0f
            return 0f
        }
        if (!started) { started = true; speed = START * rate * remaining }
        val decay = exp(-rate * seconds)
        // Speed toward the end lowers what is left.
        val pull = (rate * remaining - speed) * seconds
        val left = (remaining + pull) * decay
        val moved = (remaining - left).coerceIn(0f, remaining)
        speed = (speed + rate * pull) * decay
        return moved
    }

    companion object {
        /** Per second. 90% of the way in about 0.17 s, still by 0.4 s. */
        const val RATE = 18f
        /** Speed at the start, as a share of [RATE] times the way to go. 1 would be a plain ease-out. */
        const val START = 0.7f
    }
}
