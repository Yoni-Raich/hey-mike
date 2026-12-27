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

import android.animation.ValueAnimator
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.uilogic.HoldMove
import dev.androidagent.uilogic.HoldProgress
import dev.androidagent.uilogic.LOCK_DP
import dev.androidagent.uilogic.Recording
import dev.androidagent.uilogic.RecordingMeter
import dev.androidagent.uilogic.holdProgress
import kotlinx.coroutines.flow.StateFlow

// A voice message is recorded as in a messenger: hold the voice button and let
// go to send, slide up to go on without the finger, slide over the field to
// delete. Tapping the button is still a live conversation.

/** The finger on the voice button, from the long press until it lets go, locks or deletes. */
@Stable
internal class HoldState {
    /** The finger is on the button, whether or not it records yet. */
    var down = false
    var holding by mutableStateOf(false)
    var progress by mutableStateOf(HoldProgress())
    /** Counts holds that were too short, to show the hint again each time. */
    var tooShort by mutableIntStateOf(0)

    fun end() { holding = false; progress = HoldProgress() }
}

/**
 * Follows the finger of a hold. Before the button's own click handling, so that
 * letting go after a recording is not a tap too.
 */
@Composable
internal fun Modifier.followHold(hold: HoldState, controls: RecordingControls): Modifier {
    val density by rememberUpdatedState(LocalDensity.current)
    val rtl by rememberUpdatedState(LocalLayoutDirection.current == LayoutDirection.Rtl)
    val haptics by rememberUpdatedState(LocalHapticFeedback.current)
    val act by rememberUpdatedState(controls)
    // The button moves when the keyboard closes; the finger did not.
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun window(at: Offset) = place[0]?.takeIf { it.isAttached }?.localToWindow(at) ?: at
    return this
        .onGloballyPositioned { place[0] = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                val from = window(down.position)
                hold.down = true
                try {
                    while (true) {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        if (hold.holding) {
                            // A touch that the system takes away comes as an up that is used already.
                            if (!change.pressed && change.isConsumed) break
                            change.consume()
                            if (!change.pressed) {
                                hold.end()
                                if (!act.release()) hold.tooShort++
                                break
                            }
                            val moved = window(change.position) - from
                            val at = with(density) { holdProgress(moved.x.toDp().value, moved.y.toDp().value, rtl) }
                            hold.progress = at
                            at.move?.let { move ->
                                hold.end()
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (move == HoldMove.LOCK) act.lock() else act.cancel()
                            }
                        } else if (!change.pressed) break
                    }
                } finally {
                    hold.down = false
                    // The system took the touch away: nothing is sent that the user did not let go of.
                    if (hold.holding) { hold.end(); act.interrupt() }
                }
            }
        }
}

/** The long press on the voice button. With no finger on it, as from TalkBack, the recording goes on by itself. */
internal fun beginHold(hold: HoldState, controls: RecordingControls) {
    if (!controls.start()) return
    if (hold.down) hold.holding = true else controls.lock()
}

/** What stands in the place of the field while the button is held. */
@Composable
internal fun RecordingStrip(meter: StateFlow<RecordingMeter>, hold: HoldState, modifier: Modifier = Modifier) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Row(
        modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite; contentDescription = "Recording a voice message" }.padding(start = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RecordingDot(blinking = true)
        Spacer(Modifier.width(10.dp))
        RecordingTime(meter)
        Row(
            Modifier.weight(1f).graphicsLayer {
                translationX = (if (rtl) 1 else -1) * hold.progress.cancel * 48.dp.toPx()
                alpha = 1f - 0.8f * hold.progress.cancel
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, Modifier.size(20.dp), tint = MikeColors.text2)
            Text("Slide to cancel", style = MikeType.body, color = MikeColors.text2, maxLines = 1)
        }
    }
}

/**
 * The button under the finger, grown, with the lock above it. Drawn over the
 * composer's end corner, where the button is; it takes no touch and no room.
 */
@Composable
internal fun BoxScope.HeldMicrophone(meter: StateFlow<RecordingMeter>, hold: HoldState) {
    val reading by meter.collectAsState()
    val loud by animateFloatAsState((reading.levels.lastOrNull() ?: 0) / 100f, tween(120), label = "held-microphone")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.matchParentSize().clearAndSetSemantics {}) {
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                // The button's middle is 28 dp from both edges.
                .offset(x = HELD / 2 - BUTTON_MIDDLE, y = HELD / 2 - BUTTON_MIDDLE)
                .wrapContentSize(Alignment.BottomEnd, unbounded = true)
                .requiredSize(HELD),
            contentAlignment = Alignment.Center,
        ) {
            LockPill(hold)
            Box(
                Modifier
                    .graphicsLayer {
                        translationX = (if (rtl) 1 else -1) * hold.progress.cancel * 40.dp.toPx()
                        translationY = -hold.progress.lock * LOCK_DP.dp.toPx() * 0.6f
                        scaleX = 1f - 0.35f * hold.progress.cancel
                        scaleY = scaleX
                    }
                    .requiredSize(HELD),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.requiredSize(HELD).scale(1f + 0.35f * loud).background(MikeColors.voice.copy(alpha = 0.28f), CircleShape))
                Box(Modifier.requiredSize(HELD).background(MikeColors.voice, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Mic, contentDescription = null, Modifier.size(32.dp), tint = MikeColors.primary)
                }
            }
        }
    }
}

@Composable
private fun LockPill(hold: HoldState) {
    Column(
        Modifier
            .wrapContentSize(unbounded = true)
            .offset(y = -(HELD / 2 + 60.dp))
            .graphicsLayer { alpha = 1f - hold.progress.cancel }
            .requiredWidth(44.dp)
            .background(MikeColors.raised, MikeShapes.full)
            .border(1.dp, MikeColors.lineStrong, MikeShapes.full)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val near = hold.progress.lock > 0.5f
        Icon(if (near) Icons.Outlined.Lock else Icons.Outlined.LockOpen, contentDescription = null, Modifier.size(20.dp), tint = if (near) MikeColors.primary else MikeColors.text2)
        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, Modifier.size(20.dp).graphicsLayer { translationY = -hold.progress.lock * 6.dp.toPx() }, tint = MikeColors.text2)
    }
}

/** A hold that was let go at once: what the button wants instead. */
@Composable
internal fun BoxScope.HoldHint() {
    Box(Modifier.matchParentSize()) {
        Surface(
            Modifier.align(Alignment.TopEnd).offset(y = (-48).dp).wrapContentSize(Alignment.TopEnd, unbounded = true)
                .semantics { liveRegion = LiveRegionMode.Polite },
            shape = MikeShapes.full, color = MikeColors.raised,
        ) { Text("Hold to record, release to send", Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MikeType.body, color = MikeColors.text, maxLines = 1) }
    }
}

/** A recording that goes on, or waits, without the finger: it takes the place of the whole field. */
@Composable
internal fun RecordingPanel(recording: Recording, controls: RecordingControls) {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(end = 12.dp).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = when {
                    recording.full -> "Recording stopped: ${FULL}"
                    recording.running -> "Recording a voice message"
                    else -> "Recording paused"
                }
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RecordingDot(blinking = recording.running)
            RecordingTime(controls.meter)
            LiveWaveform(controls.meter, if (recording.running) MikeColors.text else MikeColors.text3, Modifier.weight(1f).height(32.dp))
        }
        if (recording.full) Text(FULL, style = MikeType.caption, color = MikeColors.text2)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = controls::cancel, Modifier.offset(x = (-12).dp)) {
                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete recording", tint = MikeColors.failed)
            }
            FilledTonalButton(
                onClick = if (recording.running) controls::pause else controls::resume,
                Modifier.weight(1f).height(44.dp),
                enabled = !recording.full,
                shape = MikeShapes.full,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MikeColors.raised, contentColor = MikeColors.text),
            ) {
                Icon(if (recording.running) Icons.Filled.Pause else Icons.Filled.Mic, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (recording.running) "Pause" else "Continue", style = MikeType.label, maxLines = 1)
            }
            VoiceRoundButton(Icons.Filled.ArrowUpward, "Send voice message", onClick = controls::send)
        }
    }
}

/** A filled circle of the size of the composer's own button, in the colour of the voice. */
@Composable
internal fun VoiceRoundButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        Box(Modifier.size(40.dp).background(if (enabled) MikeColors.voice else MikeColors.lineRaised, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = if (enabled) MikeColors.primary else MikeColors.text3)
        }
    }
}

@Composable
private fun RecordingDot(blinking: Boolean) {
    val alpha = if (blinking && remember { ValueAnimator.areAnimatorsEnabled() }) {
        rememberInfiniteTransition(label = "recording").animateFloat(1f, 0.2f, infiniteRepeatable(tween(650), RepeatMode.Reverse), label = "recording-dot").value
    } else 1f
    Box(Modifier.size(10.dp).alpha(alpha).background(if (blinking) MikeColors.failed else MikeColors.text3, CircleShape))
}

@Composable
private fun RecordingTime(meter: StateFlow<RecordingMeter>) {
    val reading by meter.collectAsState()
    // Read out once, as "recording", and not every second.
    Text(videoLength(reading.millis), Modifier.clearAndSetSemantics {}, style = MikeType.bodyLg.copy(fontFeatureSettings = "tnum"), color = MikeColors.text, maxLines = 1)
}

/** The last readings of the microphone; the newest is at the end. */
@Composable
private fun LiveWaveform(meter: StateFlow<RecordingMeter>, color: Color, modifier: Modifier) {
    val reading by meter.collectAsState()
    Canvas(modifier) {
        val step = 5.dp.toPx()
        val count = (size.width / step).toInt()
        val levels = reading.levels.takeLast(count)
        for (at in 0 until count) {
            val level = levels.getOrNull(at - (count - levels.size)) ?: 0
            bar(size.width - (count - at) * step, 3.dp.toPx(), level, color)
        }
    }
}

/** One bar of a waveform, around the middle: a dot for silence. */
internal fun DrawScope.bar(x: Float, width: Float, level: Int, color: Color) {
    val height = width + (size.height - width) * level / 100f
    drawRoundRect(color, Offset(x, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
}

private const val FULL = "20 minutes is the longest a voice message can be."
private val HELD = 76.dp
private val BUTTON_MIDDLE = 28.dp
