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

package dev.androidagent.app.ui

import android.provider.Settings
import androidx.compose.ui.graphics.graphicsLayer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import dev.androidagent.core.RunPhase
import dev.androidagent.overlay.OrbPainter
import kotlinx.coroutines.delay

// The agent's live indicator in the chat: the voice-mode sphere shrunk to a
// few hundred points, the same one the floating controls show. It churns
// harder the busier the run is and takes the colour of its state: teal while
// working, blue while acting on the screen, amber while stopping, red on error.

private val OrbWorking = Color(0xFF83D9CA)
private val OrbControlling = Color(0xFF69A7FF)
private val OrbStopping = Color(0xFFF6B86A)
private val OrbError = Color(0xFFFFB4AB)
private val OrbIdle = Color(0xFF8F8F8F)

// How long a resting orb keeps moving before it holds still.
private const val ORB_SETTLE_SECONDS = 1.5f

@Composable
internal fun AgentOrb(
    modifier: Modifier = Modifier,
    phase: RunPhase = RunPhase.THINKING,
    controlling: Boolean = false,
    // At rest the top bar tints it by whether the agent can reach the phone.
    idleColor: Color = OrbIdle,
) {
    val color by animateColorAsState(
        when {
            phase == RunPhase.ERROR -> OrbError
            phase == RunPhase.STOPPING -> OrbStopping
            controlling || phase == RunPhase.CONTROLLING -> OrbControlling
            phase == RunPhase.IDLE -> idleColor
            else -> OrbWorking
        },
        tween(400),
        label = "agent-orb-color",
    )
    // How hard it churns: busiest while acting on the screen.
    val activity by rememberUpdatedState(
        when {
            phase == RunPhase.ERROR || phase == RunPhase.IDLE -> 0.08f
            phase == RunPhase.STOPPING -> 0.2f
            controlling || phase == RunPhase.CONTROLLING -> 0.42f
            phase == RunPhase.TOOL -> 0.34f
            else -> 0.26f
        },
    )
    val painter = remember { OrbPainter() }
    val frame = remember { mutableLongStateOf(0L) }
    val moving = animationsEnabled()
    // At rest the orb settles and then stops asking for frames. The top bar shows it
    // all the time, and a frame loop there redrew the whole chat screen at the
    // display's refresh rate while nothing ran.
    val resting = phase == RunPhase.IDLE || phase == RunPhase.ERROR
    LaunchedEffect(moving, resting) {
        if (!moving) return@LaunchedEffect
        // Ends here where endless animations are off, as in a UI test.
        withInfiniteAnimationFrameNanos { }
        var previous = System.nanoTime()
        var settling = 0f
        while (!resting || settling < ORB_SETTLE_SECONDS) {
            // Not at the display's own rate: two orbs at 112 frames a second took 78% of a core for a whole run.
            // And not inside a frame: a value written there was drawn twice, in that frame and in the next.
            delay(OrbPainter.FRAME_MS)
            val now = System.nanoTime()
            val dt = (now - previous).coerceIn(0L, 50_000_000L) / 1_000_000_000f
            previous = now
            settling += dt
            painter.step(dt, activity)
            frame.longValue = now
        }
    }

    // Its own layer: a running orb redraws every frame, and without a layer each frame re-recorded the
    // whole chat screen around it (measured on a Nothing A059, ~9 ms of UI thread per frame).
    Canvas(modifier.graphicsLayer()) {
        frame.longValue
        drawIntoCanvas { painter.draw(it.nativeCanvas, size.width, size.height, color.toArgb()) }
    }
}

@Composable
internal fun animationsEnabled(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f) > 0f
    }
}
