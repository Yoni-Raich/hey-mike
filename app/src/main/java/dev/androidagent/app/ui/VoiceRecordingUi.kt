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
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.uilogic.HoldMove
import dev.androidagent.uilogic.HoldProgress
import dev.androidagent.uilogic.LOCK_DP
import dev.androidagent.uilogic.LOCK_FROM_DP
import dev.androidagent.uilogic.Recording
import dev.androidagent.uilogic.RecordingMeter
import dev.androidagent.uilogic.holdProgress
import kotlin.math.PI
import kotlin.math.sin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

// A voice message is recorded as in a messenger: hold the voice button and let
// go to send, slide up to go on without the finger, slide over the field to
// delete. Tapping the button is still a live conversation.
//
// The sizes and times of the motion are measured from a screen recording of
// WhatsApp at 60 frames a second, and given here in dp and milliseconds.

/** How a hold ended, for as long as its last motion is on the screen. */
internal enum class HoldEnd { SENT, LOCKED, DELETED }

/** The finger on the voice button, from the long press until it lets go, locks or deletes. */
@Stable
internal class HoldState {
    /** The finger is on the button, whether or not it records yet. */
    var down = false
    var holding by mutableStateOf(false)
        private set
    /** Where the finger is, and after the end where it was. */
    var progress by mutableStateOf(HoldProgress())
    var ended by mutableStateOf<HoldEnd?>(null)
        private set
    /** Counts holds that were too short, to show the hint again each time. */
    var tooShort by mutableIntStateOf(0)

    fun begin() { settle(); holding = true }
    /** With no [how] the touch was taken away, and nothing moves. */
    fun end(how: HoldEnd?) { holding = false; ended = how; if (how == null) progress = HoldProgress() }
    /** The last motion is over. */
    fun settle() { ended = null; progress = HoldProgress() }

    /** The button shrinks back to its place, drawn by [HeldMicrophone]. */
    val leaving: Boolean get() = ended == HoldEnd.SENT || ended == HoldEnd.DELETED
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
                                hold.end(HoldEnd.SENT)
                                if (!act.release()) hold.tooShort++
                                break
                            }
                            val moved = window(change.position) - from
                            val at = with(density) { holdProgress(moved.x.toDp().value, moved.y.toDp().value, rtl) }
                            hold.progress = at
                            at.move?.let { move ->
                                hold.end(if (move == HoldMove.LOCK) HoldEnd.LOCKED else HoldEnd.DELETED)
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (move == HoldMove.LOCK) act.lock() else act.cancel()
                            }
                        } else if (!change.pressed) break
                    }
                } finally {
                    hold.down = false
                    // The system took the touch away: nothing is sent that the user did not let go of.
                    if (hold.holding) { hold.end(null); act.interrupt() }
                }
            }
        }
}

/** The long press on the voice button. With no finger on it, as from TalkBack, the recording goes on by itself. */
internal fun beginHold(hold: HoldState, controls: RecordingControls) {
    if (!controls.start()) return
    if (hold.down) hold.begin() else controls.lock()
}

/**
 * A recording has to start while the first word is still coming, so the voice
 * button waits less for a long press than other buttons. A longer wait that was
 * chosen in Android's accessibility settings is kept.
 */
@Composable
internal fun QuickHold(content: @Composable () -> Unit) {
    val usual = LocalViewConfiguration.current
    val short = remember(usual) {
        object : ViewConfiguration by usual {
            override val longPressTimeoutMillis = usual.longPressTimeoutMillis.let { if (it <= USUAL_PRESS_MS) minOf(it, QUICK_PRESS_MS) else it }
        }
    }
    CompositionLocalProvider(LocalViewConfiguration provides short, content = content)
}

/** What stands in the place of the field while the button is held, and while it fades after that. */
@Composable
internal fun RecordingStrip(meter: StateFlow<RecordingMeter>, hold: HoldState, modifier: Modifier = Modifier) {
    val end = if (LocalLayoutDirection.current == LayoutDirection.Rtl) -1 else 1
    val live = hold.ended == null
    val age = remember { Animatable(0f) }
    LaunchedEffect(Unit) { age.animateTo(STRIP_MS, tween(STRIP_MS.toInt(), easing = LinearEasing)) }
    var width by remember { mutableIntStateOf(0) }
    Row(
        modifier
            .then(
                if (live) Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite; contentDescription = "Recording a voice message" }
                else Modifier.clearAndSetSemantics {},
            )
            .clipToBounds()
            .onSizeChanged { width = it.width }
            .padding(start = 12.dp, end = HINT_END),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Mic, contentDescription = null, Modifier.size(24.dp).then(blinking(live)), tint = MikeColors.failed)
        Spacer(Modifier.width(8.dp))
        // From the button to the far end.
        RecordingTime(
            meter, MikeType.titleLg.copy(fontWeight = FontWeight.Normal), MikeColors.text2, live,
            Modifier.graphicsLayer {
                val come = part(age.value, 40f, 120f)
                translationX = end * (1f - come) * width * 0.7f
                alpha = if (width == 0) 0f else come.coerceAtMost(0.5f) * 2
            },
        )
        Row(
            Modifier.weight(1f).graphicsLayer {
                val come = part(age.value, 90f, 130f)
                translationX = end * ((1f - come) * 110.dp.toPx() - hold.progress.cancel * 48.dp.toPx())
                alpha = come * (1f - 0.8f * hold.progress.cancel)
            }.then(shimmering()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null, Modifier.size(20.dp), tint = MikeColors.text2)
            Text("Slide to cancel", style = MikeType.body, color = MikeColors.text2, maxLines = 1, softWrap = false)
        }
    }
}

/**
 * The button under the finger, grown, with the lock above it. It shrinks into
 * the finger's way up to the lock, and back to its place when the finger lets
 * go. Drawn over the composer's end corner, where the button is; it takes no
 * touch and no room.
 */
@Composable
internal fun BoxScope.HeldMicrophone(hold: HoldState, held: Boolean, button: Boolean) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val end = if (rtl) -1 else 1
    // Not read while drawing: the last frame would show the held button again.
    val leaving = hold.leaving
    val age = remember { Animatable(0f) }
    val size = remember { Animatable(RESTING) }
    // The way back from the side, after deleting.
    val aside = remember { Animatable(1f) }
    val locked = remember { Animatable(0f) }
    LaunchedEffect(hold.ended) {
        when (hold.ended) {
            null -> {
                aside.snapTo(1f); locked.snapTo(0f); age.snapTo(0f)
                launch { size.animateTo(1f, spring(dampingRatio = 0.7f, stiffness = 1100f)) }
                age.animateTo(PILL_MS, tween(PILL_MS.toInt(), easing = LinearEasing))
            }
            HoldEnd.LOCKED -> {
                locked.animateTo(1f, tween(200, delayMillis = 80))
                delay(500)
                locked.animateTo(2f, tween(120))
                hold.settle()
            }
            HoldEnd.SENT, HoldEnd.DELETED -> {
                launch { aside.animateTo(0f, tween(150)) }
                size.snapTo(RESTING * 1.22f)
                size.animateTo(RESTING, keyframes {
                    durationMillis = 380
                    RESTING * 1.22f at 64
                    RESTING at 130
                    RESTING * 0.86f at 230
                })
                hold.settle()
            }
        }
    }
    Box(Modifier.matchParentSize().clearAndSetSemantics {}) {
        // A point: the middle of the resting button, 28 dp from both edges.
        // Absolute: Compose does not mirror an offset of something without a width.
        Box(Modifier.align(Alignment.BottomEnd).absoluteOffset(x = -BUTTON_MIDDLE * end, y = -BUTTON_MIDDLE).size(0.dp)) {
            if (!leaving) LockPill(hold, age, locked)
            if (held && hold.ended != HoldEnd.LOCKED || leaving && button) Box(
                Modifier.about(HELD, { HELD }, { HELD / 2 }).graphicsLayer {
                    val up = hold.progress.lock
                    val side = hold.progress.cancel * aside.value
                    translationX = -end * side * 40.dp.toPx()
                    translationY = -up * RISE.toPx()
                    scaleX = (1f - up) * (1f - 0.35f * side)
                    scaleY = scaleX
                },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.matchParentSize().graphicsLayer { scaleX = size.value; scaleY = size.value }.background(MikeColors.voice, CircleShape))
                val grown = { ((size.value - RESTING) / (1f - RESTING)) }
                Icon(
                    Icons.Filled.Mic, contentDescription = null,
                    Modifier.size(36.dp).graphicsLayer { scaleX = 0.67f + 0.33f * grown(); scaleY = scaleX; alpha = if (leaving) (grown() * 6f).coerceIn(0f, 1f) else 1f },
                    tint = MikeColors.primary,
                )
                // The button's own sign comes back as it settles.
                if (leaving) Icon(
                    Icons.Filled.GraphicEq, contentDescription = null,
                    Modifier.size(24.dp).graphicsLayer { alpha = 1f - (grown() * 6f).coerceIn(0f, 1f) }, tint = MikeColors.primary,
                )
            }
        }
    }
}

/** The way up to the lock. It closes in on the lock as the finger comes, and is a round badge when it is there. */
@Composable
private fun LockPill(hold: HoldState, age: Animatable<Float, *>, locked: Animatable<Float, *>) {
    val turn = if (moving()) rememberInfiniteTransition(label = "lock").animateFloat(0f, 1f, infiniteRepeatable(tween(1_100, easing = LinearEasing)), label = "lock-turn") else null
    val shut by remember(turn, hold) { derivedStateOf { hold.ended == HoldEnd.LOCKED || hold.progress.lock >= 0.85f || (turn?.value ?: 0f) >= 0.5f } }
    val height = { lerp(PILL, BADGE, hold.progress.lock) }
    Box(
        Modifier
            .about(BADGE, height) { PILL_TOP + PILL_RISE * hold.progress.lock }
            // Apart from the fading below, which would cut the grown badge off at its old edge.
            .graphicsLayer { scaleX = 1f + 0.06f * locked.value.coerceAtMost(1f); scaleY = scaleX }
            .graphicsLayer {
                alpha = part(age.value, 20f, 110f, LinearEasing) * (1f - hold.progress.cancel) * (2f - locked.value).coerceAtMost(1f)
                shadowElevation = 3.dp.toPx()
                shape = CircleShape
            }
            .background(MikeColors.surface, CircleShape),
        contentAlignment = Alignment.TopCenter,
    ) {
        // Both come up from behind the button, the sign to go up a little later.
        Icon(
            if (shut) ShutLock else OpenLock, contentDescription = null,
            Modifier.padding(top = 16.dp).size(24.dp).graphicsLayer { translationY = (1f - part(age.value, 0f, 300f, Rising)) * 120.dp.toPx() },
            tint = lerp(MikeColors.primary, MikeColors.accent, locked.value.coerceAtMost(1f)),
        )
        Icon(
            Icons.Filled.KeyboardArrowUp, contentDescription = null,
            // Its middle is 31 dp below the lock's.
            Modifier.padding(top = 51.dp).requiredSize(16.dp).graphicsLayer {
                translationY = (1f - part(age.value, 70f, 300f, Rising)) * 89.dp.toPx() + sin((turn?.value ?: 0f) * 2 * PI.toFloat()) * 2.dp.toPx()
                alpha = (1f - hold.progress.lock / 0.68f).coerceIn(0f, 1f)
            },
            tint = MikeColors.text2,
        )
    }
}

/** Puts a thing around a point: in its middle across, with its [top] above it. */
private fun Modifier.about(width: Dp, height: () -> Dp, top: () -> Dp) = layout { measurable, _ ->
    val placeable = measurable.measure(Constraints.fixed(width.roundToPx(), height().roundToPx()))
    layout(0, 0) { placeable.place(-placeable.width / 2, -top().roundToPx()) }
}

/** How far a motion is, from 0 to 1, that starts [after] and takes [lasts] milliseconds. */
private fun part(age: Float, after: Float, lasts: Float, easing: Easing = LinearOutSlowInEasing) = easing.transform(((age - after) / lasts).coerceIn(0f, 1f))

@Composable
private fun moving() = remember { ValueAnimator.areAnimatorsEnabled() }

/** On for half a second, off for half a second, softly. */
@Composable
private fun blinking(on: Boolean): Modifier {
    if (!on || !moving()) return Modifier
    val alpha = rememberInfiniteTransition(label = "recording").animateFloat(
        0f, 0f,
        infiniteRepeatable(keyframes { durationMillis = 1_000; 1f at 100; 1f at 500; 0f at 600 }, initialStartOffset = StartOffset(240)),
        label = "recording-sign",
    )
    return Modifier.graphicsLayer { this.alpha = alpha.value }
}

/** A light that runs over the words towards the way to go. */
@Composable
private fun shimmering(): Modifier {
    if (!moving()) return Modifier
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val at = rememberInfiniteTransition(label = "hint").animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearEasing)), label = "hint-light")
    return Modifier.drawWithContent {
        drawContext.canvas.saveLayer(size.toRect(), Paint())
        drawContent()
        val wide = size.width * 0.4f
        val run = (size.width + 2 * wide) * at.value - wide
        val middle = if (rtl) run else size.width - run
        drawRect(
            Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black, Color.Black.copy(alpha = 0.55f)), middle - wide, middle + wide),
            blendMode = BlendMode.DstIn,
        )
        drawContext.canvas.restore()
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
    Column(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                contentDescription = when {
                    recording.full -> "Recording stopped: ${FULL}"
                    recording.running -> "Recording a voice message"
                    else -> "Recording paused"
                }
            },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RecordingTime(controls.meter, MikeType.bodyLg, MikeColors.text, live = true)
            LiveWaveform(controls.meter, if (recording.running) MikeColors.text else MikeColors.text3, Modifier.weight(1f).height(32.dp))
        }
        if (recording.full) Text(FULL, Modifier.padding(horizontal = 14.dp), style = MikeType.caption, color = MikeColors.text2)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val come = remember { Animatable(0f) }
            LaunchedEffect(Unit) { come.animateTo(1f, tween(200)) }
            IconButton(onClick = controls::cancel, Modifier.graphicsLayer { alpha = come.value }) {
                Box(Modifier.size(40.dp).background(MikeColors.failedBg, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete recording", tint = MikeColors.failed)
                }
            }
            FilledTonalButton(
                onClick = if (recording.running) controls::pause else controls::resume,
                Modifier.weight(1f).height(40.dp),
                enabled = !recording.full,
                shape = MikeShapes.full,
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = MikeColors.raised, contentColor = MikeColors.text),
            ) {
                Icon(if (recording.running) Icons.Filled.Pause else Icons.Filled.Mic, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (recording.running) "Pause" else "Continue", style = MikeType.label, maxLines = 1)
            }
            VoiceRoundButton(Icons.AutoMirrored.Filled.Send, "Send voice message", onClick = controls::send)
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

/** While it is not [live] any more, the time that was reached stays. */
@Composable
private fun RecordingTime(meter: StateFlow<RecordingMeter>, style: TextStyle, color: Color, live: Boolean, modifier: Modifier = Modifier) {
    val reading by meter.collectAsState()
    var millis by remember { mutableLongStateOf(reading.millis) }
    LaunchedEffect(reading, live) { if (live) millis = reading.millis }
    // Read out once, as "recording", and not every second.
    Text(videoLength(millis), modifier.clearAndSetSemantics {}, style = style.copy(fontFeatureSettings = "tnum"), color = color, maxLines = 1, softWrap = false)
}

/** The last readings of the microphone. It grows from the time outward, and runs once the row is full. */
@Composable
private fun LiveWaveform(meter: StateFlow<RecordingMeter>, color: Color, modifier: Modifier) {
    val reading by meter.collectAsState()
    Canvas(modifier) {
        val step = 5.dp.toPx()
        val wide = 3.dp.toPx()
        val rtl = layoutDirection == LayoutDirection.Rtl
        reading.levels.takeLast((size.width / step).toInt()).forEachIndexed { at, level ->
            bar(if (rtl) size.width - at * step - wide else at * step, wide, level, color)
        }
    }
}

/** One bar of a waveform, around the middle: a dot for silence. */
internal fun DrawScope.bar(x: Float, width: Float, level: Int, color: Color) {
    val height = width + (size.height - width) * level / 100f
    drawRoundRect(color, Offset(x, (size.height - height) / 2), Size(width, height), CornerRadius(width / 2))
}

private val ShutLock = padlock("M8 11 V7.5 a4 4 0 0 1 8 0 V11")
private val OpenLock = padlock("M8 11 V5.5 a4 4 0 0 1 8 0 v1")

/** Two that differ in the [bow] only, so that one turns into the other. */
private fun padlock(bow: String) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    .addPath(addPathNodes("M6 10 H18 a2 2 0 0 1 2 2 V20 a2 2 0 0 1 -2 2 H6 a2 2 0 0 1 -2 -2 V12 a2 2 0 0 1 2 -2 z"), fill = SolidColor(Color.Black))
    .addPath(addPathNodes(bow), stroke = SolidColor(Color.Black), strokeLineWidth = 2.2f)
    .build()

private const val FULL = "20 minutes is the longest a voice message can be."
private val HELD = 88.dp
/** The resting button is a circle of 40 dp. */
private const val RESTING = 40f / 88f
private val BUTTON_MIDDLE = 28.dp
/** The words end a little before the grown button. */
private val HINT_END = 34.dp
/** The button's middle goes up with the finger. */
private val RISE = (LOCK_DP - LOCK_FROM_DP).dp
private val PILL = 173.dp
private val PILL_TOP = 151.dp
private val PILL_RISE = 112.dp
private val BADGE = 56.dp
private const val PILL_MS = 400f
private const val STRIP_MS = 260f
private const val QUICK_PRESS_MS = 220L
private const val USUAL_PRESS_MS = 500L
private val Rising = CubicBezierEasing(0.25f, 0.4f, 0.3f, 1f)
