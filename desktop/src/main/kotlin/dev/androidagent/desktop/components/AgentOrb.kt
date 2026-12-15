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

package dev.androidagent.desktop.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeMotion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private const val ORB_POINTS = 220
private const val ORB_BANDS = 8

// Tilt towards the viewer, so the poles read as a globe rather than a disc.
private const val ORB_TILT = 0.38f

private class OrbMotion {
    var seconds = 0f
    var level = 0.2f
    var spin = 0f
    val bands = FloatArray(ORB_BANDS)

    fun step(dt: Float, target: Float) {
        seconds += dt
        level += (target - level) * (1f - exp(-dt * if (target > level) 20f else 6f))
        for (band in 0 until ORB_BANDS) {
            val shape = exp(-((band - 3.4f) / 3f).pow(2))
            val flutter = 0.5f + 0.5f * sin(seconds * (4.3f + band * 1.7f) + band * 2.1f) *
                sin(seconds * (2.9f + band * 0.9f) + band)
            val goal = level * shape * (0.4f + 0.6f * flutter)
            bands[band] += (goal - bands[band]) * (1f - exp(-dt * if (goal > bands[band]) 24f else 8f))
        }
        spin += dt * (0.35f + 0.9f * level)
    }

    fun band(position: Float): Float {
        val at = position.coerceIn(0f, 1f) * (ORB_BANDS - 1)
        val low = at.toInt().coerceAtMost(ORB_BANDS - 1)
        val high = min(ORB_BANDS - 1, low + 1)
        return bands[low] + (bands[high] - bands[low]) * (at - low)
    }
}

/** The phone's 220-point sphere. Only the drawing layer reads the frame clock. */
@Composable
internal fun AgentOrb(
    tone: Color,
    modifier: Modifier = Modifier,
    activity: Float = 0.08f,
    running: Boolean = false,
    settleMillis: Int = MikeMotion.orbSettle,
) {
    val reduced = LocalReducedMotion.current
    val color by animateColorAsState(
        tone, tween(MikeMotion.duration(400, reduced)), label = "agent-orb-color",
    )
    val level by rememberUpdatedState(activity)
    val motion = remember { OrbMotion() }
    val frame = remember { mutableLongStateOf(0L) }
    LaunchedEffect(reduced, running, settleMillis) {
        if (reduced) return@LaunchedEffect
        var previous = 0L
        var elapsed = 0f
        while (running || elapsed < settleMillis / 1000f) {
            withInfiniteAnimationFrameNanos { now ->
                val dt = if (previous == 0L) 0.016f else (now - previous).coerceIn(0L, 50_000_000L) / 1_000_000_000f
                previous = now
                elapsed += dt
                motion.step(dt, level)
                frame.longValue = now
            }
        }
    }

    Canvas(modifier.graphicsLayer { }) {
        frame.longValue
        val tint = color
        val size = min(size.width, size.height)
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val radius = size * 0.33f
        drawCircle(
            Brush.radialGradient(
                0f to tint.copy(alpha = 0.2f + 0.3f * motion.level),
                1f to Color.Transparent,
                center = center,
                radius = size * 0.5f,
            ),
            radius = size * 0.5f,
            center = center,
        )
        val cosY = cos(motion.spin)
        val sinY = sin(motion.spin)
        val cosX = cos(ORB_TILT)
        val sinX = sin(ORB_TILT)
        val unit = size / 40f
        for (index in 0 until ORB_POINTS) {
            val x = points[index * 3]
            val y = points[index * 3 + 1]
            val z = points[index * 3 + 2]
            val band = motion.band(1f - abs(y))
            val wobble = sin(3.1f * x + motion.seconds * 1.9f) * sin(2.7f * y - motion.seconds * 1.3f) *
                sin(3.3f * z + motion.seconds * 2.2f)
            val push = 1f + 0.06f * wobble * (0.4f + motion.level) + 0.3f * band * (0.55f + 0.45f * wobble)
            val px = x * push
            val py = y * push
            val pz = z * push
            val turnedX = px * cosY + pz * sinY
            val turnedZ = -px * sinY + pz * cosY
            val tiltedY = py * cosX - turnedZ * sinX
            val tiltedZ = py * sinX + turnedZ * cosX
            val perspective = 2.6f / (2.6f - tiltedZ)
            val depth = ((tiltedZ + 1f) / 2f).coerceIn(0f, 1f)
            drawCircle(
                color = lerp(tint, Color.White, (motion.level * 0.6f * depth).coerceIn(0f, 1f))
                    .copy(alpha = (0.1f + 0.9f * depth * depth).coerceIn(0f, 1f)),
                radius = (0.35f + 0.75f * depth) * unit * (1f + 0.3f * motion.level),
                center = Offset(center.x + turnedX * radius * perspective, center.y + tiltedY * radius * perspective),
            )
        }
    }
}

// The mesh is immutable and shared by every pane.
private val points = FloatArray(ORB_POINTS * 3).also { points ->
    for (index in 0 until ORB_POINTS) {
        val y = 1f - index / (ORB_POINTS - 1f) * 2f
        val radius = sqrt(1f - y * y)
        val angle = index * 2.399963f
        points[index * 3] = cos(angle) * radius
        points[index * 3 + 1] = y
        points[index * 3 + 2] = sin(angle) * radius
    }
}
