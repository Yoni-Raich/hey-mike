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


package dev.androidagent.desktop.messages

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.components.AgentOrb
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.pane.rememberNow
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.RunStage
import dev.androidagent.uilogic.ActivityKind
import dev.androidagent.uilogic.ActivityStep
import dev.androidagent.uilogic.StepState

/** The longest step label before it is shortened in the middle, so a command's head always shows (DESIGN §5.10). */
private const val STEP_MAX = 120

/** The most of a step's output its tooltip holds; the side area has all of it. */
private const val TOOLTIP_MAX = 600

/**
 * The steps of one run (DESIGN §4.2, ruling 11), drawn as the phone draws them: a bordered box, a
 * header that says what was done and how much of it failed, and one line per step with the icon of
 * its kind beside a rule. Finished, it is closed until opened; live, its dot pulses and it shows
 * the newest four, with a count of the ones before them. A click on the header, or Ctrl+E, opens
 * and closes it ([PaneModel.expanded] holds the open ones); a click on a step selects it in the
 * side area's Activity tab, which holds its whole output.
 */
@Composable
internal fun ActivityGroup(row: Row.Activity, pane: PaneModel, ui: AppState, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val reduced = LocalReducedMotion.current
    val open = row.id in pane.expanded
    val shape = RoundedCornerShape(MikeDimens.radius16)
    val shown = when {
        open -> row.steps
        row.live -> row.steps.takeLast(LIVE_STEPS)
        else -> emptyList()
    }
    val header = remember(row) { headerOf(row) }
    val expandedNow = open || row.live
    val turn by animateFloatAsState(if (expandedNow) 180f else 0f, tween(MikeMotion.duration(180, reduced)), label = "group-chevron")
    Column(
        modifier
            .testTag(MessagesTags.group(row.id))
            .fillMaxWidth()
            .clip(shape)
            .border(MikeDimens.border, colors.line, shape)
            .animateContentSize(tween(MikeMotion.duration(240, reduced))),
    ) {
        val source = remember { MutableInteractionSource() }
        val wash by washColor(source, Color.Transparent)
        Row(
            Modifier
                .testTag(MessagesTags.groupHeader(row.id))
                .fillMaxWidth()
                .height(MikeDimens.activityHeader)
                .focusRing(shape)
                .clickable(source, indication = null, role = Role.Button) { toggle(pane, row.id) }
                .semantics { stateDescription = if (expandedNow) strings.messages.stepsShown else strings.messages.stepsHidden }
                .background(wash)
                .padding(horizontal = MikeDimens.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            Box(Modifier.size(MikeDimens.iconRow), contentAlignment = Alignment.Center) {
                if (row.live) {
                    PulsingDot(colors.accent)
                } else {
                    Icon(MikeIcons.computer, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
                }
            }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                LineText(header?.text ?: strings.core.steps(row.steps.size), colors.text2, Modifier.weight(1f, fill = false))
                header?.failed?.let { LineText("· $it", colors.failed) }
            }
            Icon(
                MikeIcons.expand, contentDescription = null, tint = colors.text3,
                modifier = Modifier.size(MikeDimens.iconRow).graphicsLayer { rotationZ = turn },
            )
        }
        if (shown.isNotEmpty()) {
            Column(Modifier.padding(start = MikeDimens.space20, end = MikeDimens.space8, bottom = MikeDimens.space8)) {
                val earlier = row.steps.size - shown.size
                if (earlier > 0) {
                    Text(
                        strings.messages.earlierSteps(earlier),
                        modifier = Modifier.testTag(MessagesTags.earlier(row.id)).padding(start = MikeDimens.space12, bottom = MikeDimens.space4),
                        style = MikeType.caption,
                        color = colors.text3,
                    )
                }
                for (message in shown) {
                    Step(message, stepOf(message, row.live), selected = ui.side.selectedStep == message.id) { select(ui, message.id) }
                }
            }
        }
    }
}

/** The dot of a live group (the phone's): 8, breathing; still with reduced motion. */
@Composable
private fun PulsingDot(color: Color) {
    val alpha = if (LocalReducedMotion.current) {
        null
    } else {
        rememberInfiniteTransition(label = "live-dot").animateFloat(
            1f, 0.35f, infiniteRepeatable(tween(PULSE_MILLIS), RepeatMode.Reverse), label = "live-dot-alpha",
        )
    }
    Box(Modifier.size(MikeDimens.space8).graphicsLayer { this.alpha = alpha?.value ?: 1f }.background(color, MikeDimens.radiusFull))
}

private const val PULSE_MILLIS = 900

/** Open or close the group [id] of [pane]. */
internal fun toggle(pane: PaneModel, id: String) {
    if (!pane.expanded.remove(id)) pane.expanded += id
}

/** Show the step [id] in full: the side area opens on its Activity tab with the step selected. */
internal fun select(ui: AppState, id: String) {
    ui.side.selectedStep = id
    ui.side.tab = SideTab.ACTIVITY
    ui.side.open = true
}

/**
 * One step: 30 high, beside a rule, the icon of its kind (the arc while it runs, a warning when it
 * failed) and what it did on one line; `tint` when selected.
 */
@Composable
private fun Step(message: ChatMessageView, step: ActivityStep, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val failed = step.state == StepState.FAILED
    val running = step.state == StepState.RUNNING
    val ink = when {
        failed -> colors.failed
        running -> colors.text
        else -> colors.text2
    }
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, if (selected) colors.tint else Color.Transparent)
    Row(
        Modifier
            .testTag(MessagesTags.step(message.id))
            .fillMaxWidth()
            .heightIn(min = MikeDimens.activityStep)
            .drawRule()
            .tooltip(if (step.detail.isEmpty()) step.label else step.detail.take(TOOLTIP_MAX))
            .focusRing(RoundedCornerShape(MikeDimens.radius8))
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .background(wash)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        if (running) {
            Spinner()
        } else {
            Icon(
                if (failed) MikeIcons.warning else iconOf(step.kind), contentDescription = null,
                tint = if (failed) colors.failed else colors.text3, modifier = Modifier.size(MikeDimens.iconRow),
            )
        }
        LineText(Bidi.middle(step.label, STEP_MAX), ink, Modifier.weight(1f), semantic = step.label)
    }
}

private fun iconOf(kind: ActivityKind): ImageVector = when (kind) {
    ActivityKind.THINKING -> MikeIcons.memory
    ActivityKind.COMMAND -> MikeIcons.terminal
    ActivityKind.READ -> MikeIcons.file
    ActivityKind.FILES -> MikeIcons.edit
    ActivityKind.TOOL -> MikeIcons.tool
    ActivityKind.SEARCH -> MikeIcons.search
    ActivityKind.OTHER -> MikeIcons.more
}

/**
 * The run line (DESIGN §4.2, the phone's `RunStatusLine`): a mini orb, what happens now and, when
 * the start is known, how long the run has gone. It stays under the last message until the run ends.
 */
@Composable
internal fun RunLine(row: Row.Running, env: AppEnvironment, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val now = rememberNow(env, ticking = row.startedAt != null)
    val formats = remember(env.zone) { Formats(env.zone) }
    Row(
        modifier.testTag(MessagesTags.running).semantics(mergeDescendants = true) { }.heightIn(min = MikeDimens.space32),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        AgentOrb(
            if (row.stage == RunStage.CONTROLLING) colors.working else colors.accent,
            Modifier.size(MikeDimens.space24),
            activity = if (row.stage == RunStage.TOOL || row.stage == RunStage.CONTROLLING) 0.34f else 0.26f,
            running = true,
        )
        LineText(runLineText(row, strings.core, strings.messages, STEP_MAX), colors.text2, Modifier.weight(1f, fill = false), semantic = runLineText(row, strings.core, strings.messages))
        row.startedAt?.let { LineText(formats.elapsed(now - it), colors.text3) }
    }
}

/** What the run line says: the tool that runs, else the node's own words for what it does, else the stage. */
internal fun runLineText(row: Row.Running, core: CoreStrings, messages: MessagesStrings, max: Int = Int.MAX_VALUE): String {
    val tool = row.tool?.takeIf { it.isNotBlank() }
    val status = row.status.trim()
    return when {
        row.stage == RunStage.STARTING -> core.starting
        row.stage == RunStage.STOPPING -> core.stopping
        tool != null -> messages.running(Bidi.middle(tool, max))
        row.streaming -> messages.writing
        status.isEmpty() || status == "Ready" || status == "Thinking" -> messages.thinking
        else -> Bidi.middle(status, max)
    }
}

/** The working arc of the status glyphs, 16, turning (still with reduced motion). Its name is the line beside it. */
@Composable
private fun Spinner() {
    Box(Modifier.size(MikeDimens.iconRow).clearAndSetSemantics { }) {
        StatusGlyph(ChatStatus.WORKING, size = MikeDimens.iconRow)
    }
}

/**
 * A one-line label (DESIGN §5.10): its characters in their own direction, aligned to the
 * layout's start so lines scan down one edge; `label` 13/18 in [color]. [semantic] is what a
 * screen reader and a test read.
 */
@Composable
internal fun LineText(text: String, color: Color, modifier: Modifier = Modifier, semantic: String = text) {
    val start = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    Text(
        Bidi.auto(text),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(Bidi.safe(semantic)) },
        style = MikeType.label.copy(fontWeight = MikeType.body.fontWeight, textAlign = start),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A 1 dp `line` down the start edge, which joins the steps of a group. */
@Composable
private fun Modifier.drawRule(): Modifier {
    val line = LocalMikeColors.current.line
    return drawBehind {
        val width = MikeDimens.border.toPx()
        val x = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
        drawRect(line, topLeft = Offset(x, 0f), size = Size(width, size.height))
    }
}
