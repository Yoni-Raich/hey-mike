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

import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.VoiceState

// Voice mode takes over the whole screen instead of living in the composer.
// One transition drives every moving part, each with its own delay: the chat
// lifts and blurs away, the top bar fades, the composer sinks, the voice
// button's disc flies to the middle and grows into the sphere, and then the
// status, the live caption and the controls rise in. Ending voice plays the
// same choreography backwards into the voice button.

/** The app's own easing: leaves fast, lands slowly, never overshoots. */
internal val Emphasized = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private val ControlOutline = MikeColors.lineRaised
private val MutedFill = MikeColors.text
private val MutedInk = MikeColors.onPrimary

/**
 * How far each moving part is into view: 1 is fully shown. Chat parts are
 * shown outside voice mode, voice parts inside it. [flight] is the sphere's
 * linear 0..1 trip from the voice button to the stage.
 */
@Stable
internal class VoiceModeMotion(
    val shown: Boolean,
    val flight: State<Float>,
    val chat: State<Float>,
    val topBar: State<Float>,
    val composer: State<Float>,
    val header: State<Float>,
    val status: State<Float>,
    val caption: State<Float>,
    val mute: State<Float>,
    val end: State<Float>,
    /** Centre of the composer's voice button, in root coordinates. */
    val dock: MutableState<Offset>,
)

/** Voice mode is on screen from the first connect until the user ends it. */
internal fun voiceModeShown(voice: VoiceState): Boolean = voice.active && voice.phase != VoicePhase.STOPPING

/**
 * Voice as the voice screen draws it. A power-button press puts the screen up
 * while the runtime and the chat are still being prepared, before the call
 * exists, so that wait reads as a connecting call.
 */
internal fun AgentUiState.shownVoice(): VoiceState =
    voiceSummon?.takeIf { !voiceState.active }?.let { VoiceState(VoicePhase.STARTING, it) } ?: voiceState

@Composable
internal fun rememberVoiceModeMotion(shown: Boolean): VoiceModeMotion {
    // Starts hidden even when the first frame is already in voice mode: a press
    // that cold-starts the app must still play the way in.
    val visibility = remember { MutableTransitionState(false) }
    visibility.targetState = shown
    val transition = updateTransition(visibility, label = "voice-mode")
    val dock = remember { mutableStateOf(Offset.Unspecified) }
    return VoiceModeMotion(
        shown = shown,
        flight = transition.animateFloat(
            transitionSpec = { tween(if (targetState) 1000 else 850, easing = LinearEasing) },
            label = "voice-flight",
        ) { voice -> if (voice) 1f else 0f },
        chat = transition.part(inVoice = false, show = 250, hide = 0, duration = 560, label = "voice-chat"),
        topBar = transition.part(inVoice = false, show = 380, hide = 40, duration = 420, label = "voice-top-bar"),
        composer = transition.part(inVoice = false, show = 180, hide = 60, duration = 620, label = "voice-composer"),
        header = transition.part(inVoice = true, show = 260, hide = 0, duration = 380, label = "voice-header"),
        status = transition.part(inVoice = true, show = 560, hide = 0, duration = 480, label = "voice-status"),
        caption = transition.part(inVoice = true, show = 640, hide = 0, duration = 560, label = "voice-caption"),
        mute = transition.part(inVoice = true, show = 720, hide = 30, duration = 560, label = "voice-mute"),
        end = transition.part(inVoice = true, show = 790, hide = 0, duration = 560, label = "voice-end"),
        dock = dock,
    )
}

/** One part's visibility; [show] and [hide] are its delays in each direction. */
@Composable
private fun Transition<Boolean>.part(
    inVoice: Boolean,
    show: Int,
    hide: Int,
    duration: Int,
    label: String,
): State<Float> = animateFloat(
    transitionSpec = { tween(duration, delayMillis = if (targetState == inVoice) show else hide, easing = Emphasized) },
    label = label,
) { voice -> if (voice == inVoice) 1f else 0f }

/**
 * Moves a part with its [visible] progress, read at draw time so the
 * choreography never recomposes the chat. A hidden part sits [lift] away,
 * scaled to [scaleFrom] and, on Android 12+, blurred by [blur].
 */
internal fun Modifier.voiceStage(
    visible: State<Float>,
    lift: Dp = 0.dp,
    scaleFrom: Float = 1f,
    blur: Dp = 0.dp,
): Modifier = graphicsLayer {
    val shown = visible.value
    alpha = shown
    translationY = (1f - shown) * lift.toPx()
    val scale = scaleFrom + (1f - scaleFrom) * shown
    scaleX = scale
    scaleY = scale
    if (blur > 0.dp && Build.VERSION.SDK_INT >= 31) {
        val radius = (1f - shown) * blur.toPx()
        renderEffect = if (radius > 0.5f) BlurEffect(radius, radius) else null
    }
}

/** The voice-mode screen, drawn over the chat while voice is on or still animating out. */
@Composable
internal fun VoiceModeLayer(
    motion: VoiceModeMotion,
    state: AgentUiState,
    actions: AgentUiActions,
    voiceLevel: () -> Float,
) {
    val onScreen by remember(motion.flight) { derivedStateOf { motion.flight.value > 0f } }
    if (!motion.shown && !onScreen) return
    var origin by remember { mutableStateOf(Offset.Zero) }
    var stage by remember { mutableStateOf(Rect.Zero) }
    var layer by remember { mutableStateOf(IntSize.Zero) }
    val voice = state.shownVoice()
    val live = motion.shown && voiceModeShown(voice)
    // Decided once per entry: a power-button press flies in from the button's
    // edge, and every exit still lands in the composer's voice button.
    val fromPowerButton = remember(motion.shown) { motion.shown && state.voiceSummon != null }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { origin = it.positionInRoot() }
            .onSizeChanged { layer = it }
            // The chat underneath is not reachable while voice mode is up.
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            },
    ) {
        VoiceSphere(
            modifier = Modifier.matchParentSize(),
            flight = motion.flight,
            shown = motion.shown,
            phase = voice.phase,
            muted = state.voiceMuted,
            level = voiceLevel,
            dock = {
                if (fromPowerButton) powerButtonDock(layer)
                else motion.dock.value.let { if (it.isSpecified) it - origin else it }
            },
            fromEdge = fromPowerButton,
            stage = { stage.translate(-origin) },
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            VoiceHeader(state.activeSessionTitle, Modifier.voiceStage(motion.header, lift = 6.dp))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .onGloballyPositioned { stage = it.boundsInRoot() },
            )
            // The chat's approval card is under this screen, so a request made
            // during a voice conversation is answered here: by tapping, or by
            // saying "yes" or "no".
            state.runState.pendingApproval?.let { approval ->
                ApprovalCard(
                    approval = approval,
                    onApproval = actions.onApproval,
                    onApproveAlways = actions.onApproveAlways,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            state.runState.pendingQuestion?.let { question ->
                QuestionCard(
                    question = question,
                    onAnswer = actions.onAnswerQuestion,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
            }
            state.runState.pendingPanel?.let { panel ->
                AgentPanelCard(
                    panel = panel,
                    state = state,
                    actions = actions,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
            VoiceStatus(voice, state.voiceMuted, Modifier.voiceStage(motion.status, lift = 10.dp))
            // The chat's own agent works while the voice goes on listening.
            if (motion.shown && state.voiceBridged && chatRunView(state).ownRun) Box(Modifier.padding(horizontal = 20.dp)) {
                RunStatusRow(state.runState, showStop = true, onStop = actions.onVoiceWorkStop)
            }
            if (motion.shown) {
                VoiceChildAgents(state, actions)
                VoiceChildUpdateControl(state.voiceChildUpdates, live && state.voiceState.active, actions.onVoiceChildUpdatesToggle)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    TextButton(onClick = actions.onBrowseVoiceChats) { Text("Browse chats") }
                }
            }
            VoiceCaption(
                transcript = state.voiceTranscript,
                role = state.voiceTranscriptRole,
                modifier = Modifier.voiceStage(motion.caption, lift = 14.dp, blur = 6.dp),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(96.dp)
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VoiceMuteButton(
                    muted = state.voiceMuted,
                    // Nothing to mute until the call exists.
                    enabled = live && state.voiceState.active,
                    onClick = actions.onVoiceMuteToggle,
                    modifier = Modifier.voiceStage(motion.mute, lift = 28.dp, scaleFrom = 0.9f),
                )
                EndVoiceButton(
                    enabled = live,
                    // Hanging up on a bridged call leaves the work going; it has its own Stop above.
                    onClick = if (state.voiceBridged) actions.onVoiceToggle else actions.onStop,
                    modifier = Modifier.voiceStage(motion.end, lift = 28.dp, scaleFrom = 0.9f),
                )
            }
        }
    }
}

@Composable
internal fun VoiceChildUpdateControl(updates: dev.androidagent.core.VoiceChildUpdateState, enabled: Boolean, toggle: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        if (updates.pendingChildren > 0) Text("${updates.pendingChildren} child updates waiting",
            style = MaterialTheme.typography.labelSmall, color = MikeColors.text2)
        TextButton(onClick = toggle, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (updates.paused) "Resume child updates" else "Pause child updates")
        }
        if (updates.paused) Text("Updates paused · Call and child work stay active",
            style = MaterialTheme.typography.labelSmall, color = MikeColors.text2, textAlign = TextAlign.Center)
    }
}

/**
 * Where the power button sits: the right edge, about a third of the way down.
 * No API reports it, and most phones put it there.
 */
private fun powerButtonDock(size: IntSize): Offset = Offset(size.width.toFloat(), size.height * 0.3f)

// Lines up with the chat top bar's title so the title seems to stay put while
// the connection pill below it gives way to "Voice conversation".
@Composable
private fun VoiceHeader(title: String?, modifier: Modifier) {
    Column(modifier.fillMaxWidth().height(64.dp).padding(start = 52.dp, end = 16.dp)) {
        Text(
            text = title?.takeIf { it.isNotBlank() } ?: "Hey Mike",
            style = MaterialTheme.typography.titleMedium,
            // Without an explicit colour the title inherits dark content
            // colour and disappears on the voice screen's dark background.
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.heightIn(min = 40.dp), contentAlignment = Alignment.CenterStart) {
            Text(
                text = "Voice conversation",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun VoiceStatus(voice: VoiceState, muted: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val silenced = muted && voice.phase == VoicePhase.LISTENING
    val dot by animateColorAsState(
        targetValue = when (voice.phase) {
            VoicePhase.STARTING, VoicePhase.SPEAKING -> VoiceBlue
            VoicePhase.LISTENING -> if (muted) scheme.error else VoiceTeal
            else -> scheme.onSurfaceVariant
        },
        animationSpec = tween(durationMillis = 400),
        label = "voice-status-dot",
    )
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).background(dot, CircleShape))
        Text(
            text = if (silenced) "Microphone off" else voice.message,
            style = MikeType.body,
            letterSpacing = 0.26.sp,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun VoiceCaption(transcript: String, role: String?, modifier: Modifier) {
    val text = captionTail(transcript.trim())
    val codex = role.equals("assistant", ignoreCase = true)
    Column(
        modifier
            .fillMaxWidth()
            // Room for three lines at the text size in use, so the sphere above never moves.
            .height(150.dp * LocalDensity.current.fontScale.coerceAtLeast(1f))
            .padding(start = 32.dp, end = 32.dp, top = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (text.isNotEmpty()) {
            Text(
                text = if (codex) "MIKE" else "YOU",
                style = MikeType.caption,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.1.sp,
                color = if (codex) VoiceBlue else VoiceTeal,
            )
            Text(
                text = text,
                style = MikeType.titleLg.copy(fontWeight = FontWeight.Normal),
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The end of a live transcript, so the words being spoken are the ones on screen. */
internal fun captionTail(text: String, limit: Int = 120): String {
    if (text.length <= limit) return text
    val cut = text.length - limit
    val space = text.indexOf(' ', cut)
    val start = if (space in cut until text.length - 1) space + 1 else cut
    return "…" + text.substring(start)
}

@Composable
private fun VoiceMuteButton(muted: Boolean, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val fill by animateColorAsState(if (muted) MutedFill else scheme.surface, tween(durationMillis = 220), label = "voice-mute-fill")
    val ink by animateColorAsState(if (muted) MutedInk else scheme.onSurface, tween(durationMillis = 220), label = "voice-mute-ink")
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(56.dp)
            .semantics { contentDescription = if (muted) "Unmute microphone" else "Mute microphone" },
        shape = CircleShape,
        color = fill,
        contentColor = ink,
        border = BorderStroke(1.dp, if (muted) MutedFill else ControlOutline),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(if (muted) Icons.Outlined.MicOff else Icons.Outlined.Mic, contentDescription = null)
        }
    }
}

@Composable
private fun EndVoiceButton(enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .height(56.dp)
            .semantics { contentDescription = "End voice conversation" },
        shape = MikeShapes.sheet,
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
    ) {
        Row(
            Modifier.padding(start = 20.dp, end = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Stop, contentDescription = null, modifier = Modifier.size(20.dp))
            Text("End voice", style = MikeType.bodyLg, fontWeight = FontWeight.SemiBold)
        }
    }
}
