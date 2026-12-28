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

package dev.androidagent.pulse

/** The two colours of an icon. Each app gives them its own values, for its own theme. */
enum class PulseTone { INK, ACCENT }

/** One part of an icon, in SVG path terms on the 24 by 24 grid. Later parts are drawn on top. */
sealed interface PulseShape {
    val tone: PulseTone

    /** A stroke with round ends and joins. */
    data class Line(val path: String, override val tone: PulseTone, val width: Float) : PulseShape

    data class Fill(val path: String, override val tone: PulseTone, val evenOdd: Boolean) : PulseShape

    data class Dot(val x: Float, val y: Float, val radius: Float, override val tone: PulseTone) : PulseShape
}

/**
 * One icon, without a UI toolkit: the phone and Windows use different builds of Compose, so each
 * app turns the same drawing into its own picture. [autoMirror] flips it in a right-to-left layout.
 */
data class PulseIcon(val name: String, val autoMirror: Boolean, val shapes: List<PulseShape>)

internal fun pulse(name: String, autoMirror: Boolean = false, draw: PulsePen.() -> Unit) =
    PulseIcon(name, autoMirror, PulsePen().apply(draw).shapes.toList())

internal class PulsePen {
    val ink = PulseTone.INK
    val accent = PulseTone.ACCENT
    val shapes = mutableListOf<PulseShape>()

    fun line(data: String, color: PulseTone = ink, width: Float = 1.85f) {
        shapes += PulseShape.Line(data, color, width)
    }

    fun fill(data: String, color: PulseTone = ink, evenOdd: Boolean = false) {
        shapes += PulseShape.Fill(data, color, evenOdd)
    }

    fun dot(x: Float, y: Float, radius: Float, color: PulseTone = accent) {
        shapes += PulseShape.Dot(x, y, radius, color)
    }
}
