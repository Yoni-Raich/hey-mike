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

package dev.androidagent.overlay

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mike's live sphere, for every surface that shows it small: how it moves and how it is drawn.
 *
 * It is on screen for as long as a task runs, so what one frame costs is battery. The points are
 * drawn in a few batches by depth, not one by one, and callers ask for a frame every
 * [FRAME_MS] and not at the display's own rate.
 */
class OrbPainter(private val count: Int = 220) {
    private val points = FloatArray(count * 3).also { points ->
        for (index in 0 until count) {
            val y = 1f - index / (count - 1f) * 2f
            val radius = sqrt(1f - y * y)
            val angle = index * 2.399963f
            points[index * 3] = cos(angle) * radius
            points[index * 3 + 1] = y
            points[index * 3 + 2] = sin(angle) * radius
        }
    }
    private val bands = FloatArray(BANDS)
    private val batches = Array(BATCHES) { FloatArray(count * 2) }
    private val sizes = IntArray(BATCHES)
    private val dots = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private var seconds = 0f
    private var level = 0.2f
    private var spin = 0f

    /** Moves the sphere on by [dt] seconds towards [target], how hard it churns (0 calm, 1 busy). */
    fun step(dt: Float, target: Float) {
        seconds += dt
        level += (target - level) * approach(dt, if (target > level) 20f else 6f)
        for (band in 0 until BANDS) {
            val shape = exp(-((band - 3.4f) / 3f).pow(2))
            val flutter = 0.5f + 0.5f * sin(seconds * (4.3f + band * 1.7f) + band * 2.1f) *
                sin(seconds * (2.9f + band * 0.9f) + band)
            val goal = level * shape * (0.4f + 0.6f * flutter)
            bands[band] += (goal - bands[band]) * approach(dt, if (goal > bands[band]) 24f else 8f)
        }
        spin += dt * (0.35f + 0.9f * level)
    }

    fun draw(canvas: Canvas, width: Float, height: Float, color: Int) {
        val size = min(width, height)
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val opacity = Color.alpha(color) / 255f
        glow.shader = RadialGradient(
            cx, cy, size * 0.5f,
            ColorUtils.setAlphaComponent(color, alpha((0.2f + 0.3f * level) * opacity)), ColorUtils.setAlphaComponent(color, 0),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, size * 0.5f, glow)
        place(cx, cy, size * 0.33f)
        val unit = size / 40f
        // Back to front, so the near points stay on top.
        for (batch in 0 until BATCHES) {
            if (sizes[batch] == 0) continue
            val depth = (batch + 0.5f) / BATCHES
            val tint = ColorUtils.blendARGB(color, Color.WHITE, (level * 0.6f * depth).coerceIn(0f, 1f))
            dots.color = ColorUtils.setAlphaComponent(tint, alpha((0.1f + 0.9f * depth * depth) * opacity))
            dots.strokeWidth = 2f * (0.35f + 0.75f * depth) * unit * (1f + 0.3f * level)
            canvas.drawPoints(batches[batch], 0, sizes[batch], dots)
        }
    }

    /** Turns and tilts every point, and puts it in the batch of its depth. */
    private fun place(cx: Float, cy: Float, radius: Float) {
        sizes.fill(0)
        val cosY = cos(spin)
        val sinY = sin(spin)
        val cosX = cos(TILT)
        val sinX = sin(TILT)
        for (index in 0 until count) {
            val x = points[index * 3]
            val y = points[index * 3 + 1]
            val z = points[index * 3 + 2]
            val band = band(1f - abs(y))
            val wobble = sin(3.1f * x + seconds * 1.9f) * sin(2.7f * y - seconds * 1.3f) * sin(3.3f * z + seconds * 2.2f)
            val push = 1f + 0.06f * wobble * (0.4f + level) + 0.3f * band * (0.55f + 0.45f * wobble)
            val px = x * push
            val py = y * push
            val pz = z * push
            val turnedX = px * cosY + pz * sinY
            val turnedZ = -px * sinY + pz * cosY
            val tiltedY = py * cosX - turnedZ * sinX
            val tiltedZ = py * sinX + turnedZ * cosX
            val perspective = 2.6f / (2.6f - tiltedZ)
            val batch = (((tiltedZ + 1f) / 2f) * BATCHES).toInt().coerceIn(0, BATCHES - 1)
            val at = sizes[batch]
            batches[batch][at] = cx + turnedX * radius * perspective
            batches[batch][at + 1] = cy + tiltedY * radius * perspective
            sizes[batch] = at + 2
        }
    }

    private fun band(position: Float): Float {
        val at = position.coerceIn(0f, 1f) * (BANDS - 1)
        val low = at.toInt().coerceAtMost(BANDS - 1)
        val high = min(BANDS - 1, low + 1)
        return bands[low] + (bands[high] - bands[low]) * (at - low)
    }

    private fun alpha(fraction: Float): Int = (fraction.coerceIn(0f, 1f) * 255).toInt()

    private fun approach(dt: Float, rate: Float): Float = 1f - exp(-dt * rate)

    companion object {
        /** The wait between two frames: at most 30 a second, whatever the display runs at. */
        const val FRAME_MS = 33L

        private const val BANDS = 8
        private const val BATCHES = 12

        // Tilt towards the viewer, so the poles read as a globe rather than a disc.
        private const val TILT = 0.38f
    }
}
