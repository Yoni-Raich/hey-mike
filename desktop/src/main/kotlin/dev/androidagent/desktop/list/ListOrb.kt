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

package dev.androidagent.desktop.list

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Mike's orb as the list draws it (DESIGN §4.1; the mockups' dotted ring in a soft glow), in
 * [tone]: `needs` when anything needs the user, `working` while something works, `text-3` when
 * all is quiet. It stands still: the list's orb only tells the most urgent state. Decoration:
 * no name for a screen reader (the words beside it say it).
 */
@Composable
internal fun ListOrb(size: Dp, tone: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val r = this.size.minDimension / 2
        val c = center
        drawCircle(Brush.radialGradient(listOf(tone.copy(alpha = GLOW), tone.copy(alpha = 0f)), c, r), r, c)
        ring(c, r * OUTER, OUTER_DOTS, r * OUTER_DOT, tone, phase = 0f, strong = OUTER_ALPHA)
        ring(c, r * INNER, INNER_DOTS, r * INNER_DOT, tone, phase = 0.5f, strong = INNER_ALPHA)
        drawCircle(tone.copy(alpha = CORE_ALPHA), r * CORE, c)
    }
}

/** [count] dots on a circle of [radius], their size and strength varying gently around it. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.ring(
    c: Offset, radius: Float, count: Int, dot: Float, tone: Color, phase: Float, strong: Float,
) {
    for (i in 0 until count) {
        val angle = 2 * PI * (i + phase) / count
        val wave = ((sin(i * WAVE_A) + sin(i * WAVE_B)) / 4 + 0.5).toFloat()
        val at = Offset(c.x + (radius * cos(angle)).toFloat(), c.y + (radius * sin(angle)).toFloat())
        drawCircle(tone.copy(alpha = strong * (MIN_STRENGTH + (1 - MIN_STRENGTH) * wave)), dot * (MIN_SIZE + (1 - MIN_SIZE) * wave), at)
    }
}

// The mockup's drawing, as fractions of the orb's radius (its SVG is 100 across, the ring at 35.5).
private const val GLOW = 0.28f
private const val OUTER = 0.71f
private const val OUTER_DOTS = 22
private const val OUTER_DOT = 0.085f
private const val OUTER_ALPHA = 0.9f
private const val INNER = 0.42f
private const val INNER_DOTS = 12
private const val INNER_DOT = 0.07f
private const val INNER_ALPHA = 0.55f
private const val CORE = 0.12f
private const val CORE_ALPHA = 0.35f
private const val MIN_STRENGTH = 0.45f
private const val MIN_SIZE = 0.7f
private const val WAVE_A = 1.7
private const val WAVE_B = 0.9
