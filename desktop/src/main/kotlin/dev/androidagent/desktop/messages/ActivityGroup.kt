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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.platform.LocalLayoutDirection
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.MessageState

/** The longest step label before it is shortened in the middle, so a command's head always shows (DESIGN §5.10). */
private const val STEP_MAX = 120

/**
 * The steps of one run (DESIGN §4.2, ruling 11): a bordered box, a 36 header `N steps` with a
 * chevron, one 30 line per step. Finished, it is closed until opened; live, it shows the newest
 * four and the line of what runs now. A click on the header, or Ctrl+E, opens and closes it
 * ([PaneModel.expanded] holds the open ones); a click on a step selects it in the side area's
 * Activity tab.
 */
@Composable
internal fun ActivityGroup(row: Row.Activity, pane: PaneModel, ui: AppState, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val open = row.id in pane.expanded
    val shape = RoundedCornerShape(MikeDimens.radius12)
    val shown = when {
        open -> row.steps
        row.live -> row.steps.takeLast(LIVE_STEPS)
        else -> emptyList()
    }
    Column(
        modifier
            .testTag(MessagesTags.group(row.id))
            .fillMaxWidth()
            .clip(shape)
            .border(MikeDimens.border, colors.line, shape),
    ) {
        val source = remember { MutableInteractionSource() }
        val wash by washColor(source, Color.Transparent)
        val expandedNow = open || row.live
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
            Icon(
                if (expandedNow) MikeIcons.expand else MikeIcons.chevronEnd, contentDescription = null,
                tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow),
            )
            LineText(strings.core.steps(row.steps.size), colors.text2, Modifier.weight(1f))
        }
        for (step in shown) {
            Step(step, selected = ui.side.selectedStep == step.id, running = false) { select(ui, step.id) }
        }
        val running = row.running
        if (row.live && running != null) RunningLine(running, Modifier.drawTopLine())
    }
}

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

/** One step (mockup `.step`): 30 high, a 16 icon, its text on one line, `failed` when it failed, `tint` when selected. */
@Composable
private fun Step(step: ChatMessageView, selected: Boolean, running: Boolean, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val failed = step.state == MessageState.FAILED || step.state == MessageState.ERROR
    val ink = when {
        failed -> colors.failed
        running -> colors.working
        else -> colors.text2
    }
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, if (selected) colors.tint else Color.Transparent)
    val label = Bidi.middle(step.text.lineSequence().firstOrNull().orEmpty(), STEP_MAX)
    Row(
        Modifier
            .testTag(MessagesTags.step(step.id))
            .fillMaxWidth()
            .heightIn(min = MikeDimens.activityStep)
            .drawTopLine()
            .tooltip(step.text)
            .focusRing(RoundedCornerShape(MikeDimens.radius8))
            .clickable(source, indication = null, role = Role.Button, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .background(wash)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Icon(if (failed) MikeIcons.warning else MikeIcons.tool, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
        LineText(label, ink, Modifier.weight(1f), semantic = step.text)
    }
}

/** The line of what runs now (mockup `.step.running`): the working arc and `Running …` in `working`. */
@Composable
internal fun RunningLine(text: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.messages.running(Bidi.middle(text, STEP_MAX))
    Row(
        modifier
            .testTag(MessagesTags.running)
            .semantics(mergeDescendants = true) { }
            .fillMaxWidth()
            .heightIn(min = MikeDimens.activityStep)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Spinner()
        LineText(label, colors.working, Modifier.weight(1f), semantic = LocalStrings.current.messages.running(text))
    }
}

/** `Thinking…` with the working arc (DESIGN §4.2, the phone's run line): only while the stage is THINKING. */
@Composable
internal fun ThinkingLine(modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    Row(
        modifier.testTag(MessagesTags.thinking).semantics(mergeDescendants = true) { }.heightIn(min = MikeDimens.activityStep),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Spinner()
        LineText(LocalStrings.current.messages.thinking, colors.text2)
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
        Bidi.auto(text, LocalStrings.current.language),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(Bidi.safe(semantic)) },
        style = MikeType.label.copy(fontWeight = MikeType.body.fontWeight, textAlign = start),
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** A 1 dp `line` along the top edge, between the lines of a group (mockup `.step` border-top). */
@Composable
private fun Modifier.drawTopLine(): Modifier {
    val line = LocalMikeColors.current.line
    return drawBehind { drawRect(line, size = Size(size.width, MikeDimens.border.toPx())) }
}
