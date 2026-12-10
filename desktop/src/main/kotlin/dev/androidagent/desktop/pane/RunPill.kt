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


package dev.androidagent.desktop.pane

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import kotlinx.coroutines.delay

/** The colours of a run pill: `working` on `working-bg`, `needs` on `needs-bg`, or plain for a stage this build does not know. */
enum class PillTone { WORKING, NEEDS, NEUTRAL }

/** What the run pill shows: [text], its [tone], and the glyph drawn before it ([glyph], as the list draws that status). */
data class Pill(val text: String, val tone: PillTone, val glyph: ChatStatus)

/**
 * The run pill of [run] at [now] (DESIGN §4.2, ruling 10), or null when no run is live. The
 * run's own card comes first: an approval `Waiting for approval`, a question `Asks you`, a
 * panel `Waiting for your answer`; then a stop that was not confirmed, then the stage:
 * `Starting…`, `Working · 3:12` counted from `startedAt` (only `Working` without it),
 * `Stopping…`. A stage this build does not know is a neutral pill with no time. Pure: [now]
 * comes from `AppEnvironment.clock`.
 */
fun runPill(run: RunView, now: Long, core: CoreStrings, pane: PaneStrings, formats: Formats): Pill? {
    if (!run.active) return null
    return when {
        run.approval != null -> Pill(core.waitingForApproval, PillTone.NEEDS, ChatStatus.NEEDS_APPROVAL)
        run.question != null -> Pill(core.asksYou, PillTone.NEEDS, ChatStatus.NEEDS_ANSWER)
        run.panel != null -> Pill(core.waitingForYourAnswer, PillTone.NEEDS, ChatStatus.NEEDS_PANEL)
        run.stopConfirmed == false -> Pill(core.stopNotConfirmed, PillTone.NEEDS, ChatStatus.STOP_UNCONFIRMED)
        else -> when (run.stage) {
            RunStage.STARTING -> Pill(core.starting, PillTone.WORKING, ChatStatus.STARTING)
            RunStage.THINKING, RunStage.TOOL, RunStage.CONTROLLING -> {
                val started = run.startedAt
                val text = if (started == null) core.working else pane.working(formats.elapsed(now - started))
                Pill(text, PillTone.WORKING, ChatStatus.WORKING)
            }
            RunStage.STOPPING -> Pill(core.stopping, PillTone.NEEDS, ChatStatus.STOPPING)
            // IDLE and ERROR are not live; UNKNOWN is, and draws plain.
            RunStage.IDLE, RunStage.ERROR, RunStage.UNKNOWN -> Pill(pane.inProgress, PillTone.NEUTRAL, ChatStatus.UNKNOWN)
        }
    }
}

/**
 * The time on [env]'s clock, read again each second while [ticking]: a pill or a banner that
 * counts reads it, so the count moves with the injected clock and never with the wall clock.
 */
@Composable
internal fun rememberNow(env: AppEnvironment, ticking: Boolean): Long {
    var now by remember { mutableLongStateOf(env.clock()) }
    LaunchedEffect(env, ticking) {
        now = env.clock()
        while (ticking) {
            delay(TICK_MILLIS - (env.clock().mod(TICK_MILLIS)).coerceIn(0, TICK_MILLIS - 1))
            now = env.clock()
        }
    }
    return now
}

private const val TICK_MILLIS = 1_000L

/**
 * The pill (mockup `.pill`): 28 high, radius 14, padding 6/10, a 14 glyph and 12.5 Medium text,
 * one line. A click opens the Activity tab. Polite to a screen reader (DESIGN §12).
 */
@Composable
internal fun RunPillView(pill: Pill, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.pane.showActivity
    val (ink, fill) = pillColors(pill.tone, colors)
    val shape = RoundedCornerShape(MikeDimens.runPill / 2)
    Row(
        modifier
            .height(MikeDimens.runPill)
            .focusRing(shape)
            .clip(shape)
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
            .clearAndSetSemantics {
                text = AnnotatedString(pill.text)
                contentDescription = pill.text
                role = Role.Button
                liveRegion = LiveRegionMode.Polite
                onClick(label) { onClick(); true }
            }
            .background(fill)
            .padding(start = MikeDimens.gapIconText, end = MikeDimens.buttonSmallPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        StatusGlyph(pill.glyph, size = PILL_GLYPH)
        Label(pill.text, MikeType.labelSm, ink)
    }
}

/** The hint of the first Esc (DESIGN §5.4), drawn where the pill is, in `needs`. */
@Composable
internal fun EscHint(text: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.runPill / 2)
    Row(
        modifier
            .height(MikeDimens.runPill)
            .clip(shape)
            .clearAndSetSemantics {
                this.text = AnnotatedString(text)
                liveRegion = LiveRegionMode.Assertive
            }
            .background(colors.needsBg)
            .padding(horizontal = MikeDimens.buttonSmallPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(text, MikeType.labelSm, colors.needs)
    }
}

private fun pillColors(tone: PillTone, colors: MikeColors): Pair<Color, Color> = when (tone) {
    PillTone.WORKING -> colors.working to colors.workingBg
    PillTone.NEEDS -> colors.needs to colors.needsBg
    PillTone.NEUTRAL -> colors.text2 to colors.tint
}

/** DESIGN §4.2: a mini orb of 14 before the pill's text. */
private val PILL_GLYPH = MikeDimens.runPillGlyph
