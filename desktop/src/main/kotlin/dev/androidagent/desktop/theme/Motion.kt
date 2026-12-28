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

package dev.androidagent.desktop.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing

/**
 * The durations (milliseconds) and easings of DESIGN §10.4. With reduced motion
 * (`LocalReducedMotion`), every transition is instant, the arc is still, the pulse is off.
 */
object MikeMotion {
    /** Hover, press. */
    const val hover = 120

    /** Segment switch, chip, colour. */
    const val segment = 180

    /** Menus and the palette coming in. */
    const val menuIn = 160

    /** Menus and the palette going out. */
    const val menuOut = 120

    /** Side area, drawer, overlay sheet. */
    const val sideArea = 240

    /** A row moving between sections. */
    const val rowMove = 240

    /** One turn of the working arc, linear. */
    const val arcTurn = 1200

    /** One needs-you pulse. */
    const val pulse = 2000

    /** The needs-you pulse runs this many times, then stays still. */
    const val pulseRuns = 3

    /** Mockup: the opacity the pulse falls to. */
    const val pulseLowAlpha = 0.55f

    /** The orb settles after this long idle. */
    const val orbSettle = 1500

    /** In-app toasts stay this long (DESIGN §4.8). */
    const val toast = 5000

    /** The pointer rests this long on a control before its tooltip shows. Not in the design. */
    const val tooltipDelay = 600

    val standard: Easing = FastOutSlowInEasing
    val decelerate: Easing = LinearOutSlowInEasing
    val accelerate: Easing = FastOutLinearInEasing
    val emphasized: Easing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val linear: Easing = LinearEasing

    /** [millis], or 0 when motion is reduced. */
    fun duration(millis: Int, reducedMotion: Boolean): Int = if (reducedMotion) 0 else millis
}
