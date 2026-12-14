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



package dev.androidagent.desktop.firstrun

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.LaunchedEffect
import dev.androidagent.desktop.theme.LocalReducedMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Sizes of mockup 11 that the theme has no token for ("Wanted in shared code" of task B10).

/** DESIGN §4.5: the first-run column is 560 wide. */
internal val COLUMN_WIDTH = MikeDimens.firstRunColumn

/** DESIGN §4.5: the welcome orb is 120. */
internal val ORB_SIZE = 120.dp

/** Mockup 11: a dot of the step line is 6, the current one a 20 wide pill. */
private val STEP_DOT = 6.dp
private val STEP_DOT_CURRENT = 20.dp

/** Mockup 11: the step line sits 28 under the step; the nearest step of the scale. */
private val STEP_LINE_GAP = MikeDimens.space24

/** The text of a node, a path or a code: English from the node, read left to right in either window (constraints). */
internal val NodeText = TextDirection.Ltr

/**
 * One step of first run: a column at most [COLUMN_WIDTH] wide, centred on the `canvas` and
 * scrolling when the window is too short (a 640 window, 200 % zoom), with the step line under
 * it. The column is tagged [tag].
 */
@Composable
internal fun StepFrame(step: FirstRunStep, tag: String, content: @Composable ColumnScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val height = maxHeight
        ScrollArea(Modifier.fillMaxSize()) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = height).padding(MikeDimens.space16),
                contentAlignment = Alignment.Center,
            ) {
                Column(Modifier.widthIn(max = COLUMN_WIDTH).fillMaxWidth().testTag(tag)) {
                    content()
                    StepLine(step, Modifier.align(Alignment.CenterHorizontally).padding(top = STEP_LINE_GAP))
                }
            }
        }
    }
}

/** The title of a step (title-lg, a heading) and the line under it in `text-2`. */
@Composable
internal fun StepTitle(title: String, hint: String?) {
    val colors = LocalMikeColors.current
    Text(title, Modifier.fillMaxWidth().semantics { heading() }, style = MikeType.titleLg, color = colors.text)
    if (hint != null) {
        Text(
            hint,
            Modifier.fillMaxWidth().padding(top = MikeDimens.space4, bottom = MikeDimens.space16),
            style = MikeType.body,
            color = colors.text2,
        )
    }
}

/**
 * The four dots under every step (mockup 11): the current one a 20×6 `accent` pill, the others
 * 6×6 in `line-strong`. In Hebrew they run right to left with the window. To a screen reader it
 * is one line, `Step 2 of 4`.
 */
@Composable
internal fun StepLine(step: FirstRunStep, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val steps = FirstRunStep.entries
    val name = LocalStrings.current.firstRun.stepOf(step.ordinal + 1, steps.size)
    Row(
        modifier.testTag(FirstRunTags.stepLine).clearAndSetSemantics { contentDescription = name },
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (each in steps) {
            val current = each == step
            Box(
                Modifier
                    .testTag(FirstRunTags.stepDot(each.ordinal))
                    .size(if (current) STEP_DOT_CURRENT else STEP_DOT, STEP_DOT)
                    .background(if (current) colors.accent else colors.lineStrong, MikeDimens.radiusFull),
            )
        }
    }
}

/**
 * The buttons under a step, at its end edge (mockup 11): `Back` with its arrow (which points
 * right in Hebrew), then [actions] (the step's own, the primary one last).
 */
@Composable
internal fun StepFooter(onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = MikeDimens.space16),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8, Alignment.End),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            QuietButton(LocalStrings.current.firstRun.back, onBack, Modifier.testTag(FirstRunTags.back), icon = MikeIcons.back)
        }
        actions()
    }
}

/**
 * A statement with a checkbox, on its own `surface` block (mockup 11, the consent and the two
 * choices of the first place): the whole block is the target, a checkbox to a screen reader with
 * [text] as its name. The box is the theme's checkbox (18, radius 4): a `line-strong` border, or
 * `accent` with an `on-accent` check. [text] is a paragraph of several lines in its own
 * direction. The shared `Checkbox` keeps its text to one line, so this is its own
 * ("Wanted in shared code").
 */
@Composable
internal fun TickRow(checked: Boolean, onCheckedChange: (Boolean) -> Unit, text: String, tag: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    val box = RoundedCornerShape(MikeDimens.checkboxRadius)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = Color.Transparent)
    Row(
        modifier
            .testTag(tag)
            .fillMaxWidth()
            .control(shape, true, Modifier.toggleable(checked, source, null, true, Role.Checkbox, onCheckedChange))
            .background(colors.surface, shape)
            .background(wash, shape)
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .padding(top = MikeDimens.border)
                .size(MikeDimens.radio)
                .background(if (checked) colors.accent else Color.Transparent, box)
                .border(MikeDimens.radioBorder, if (checked) colors.accent else colors.lineStrong, box),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) Icon(MikeIcons.check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(MikeDimens.menuCheck))
        }
        Text(text, Modifier.weight(1f), style = MikeType.body, color = colors.text)
    }
}

/** The colours of a [StatusTag]. */
internal enum class TagTone { NEUTRAL, WORKING, DONE, NEEDS, FAILED }

/**
 * The tag at the end of an engine card's header (mockup `.tag`): caption 12/16 in a pill, the
 * status colour on its own ground (`done` on `done-bg`, …); neutral is `text-2` on the `tint`.
 */
@Composable
internal fun StatusTag(text: String, tone: TagTone, tag: String) {
    val colors = LocalMikeColors.current
    val (ink, ground) = when (tone) {
        TagTone.NEUTRAL -> colors.text2 to colors.tint
        TagTone.WORKING -> colors.working to colors.workingBg
        TagTone.DONE -> colors.done to colors.doneBg
        TagTone.NEEDS -> colors.needs to colors.needsBg
        TagTone.FAILED -> colors.failed to colors.failedBg
    }
    Text(
        text,
        Modifier
            .testTag(tag)
            .background(ground, MikeDimens.radiusFull)
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space2),
        style = MikeType.caption,
        color = ink,
        maxLines = 1,
    )
}

/** How an action of an engine card is drawn. */
internal enum class ActionKind { PRIMARY, SECONDARY, QUIET }

/**
 * One button of an engine card. A card's buttons are a list, so a later plan adds one by adding
 * an entry (plan 2E: `Open a terminal to sign in` on Claude's card).
 */
internal data class CardAction(
    val label: String,
    val tag: String,
    val run: () -> Unit,
    val icon: ImageVector? = null,
    val kind: ActionKind = ActionKind.SECONDARY,
    val enabled: Boolean = true,
)

/** A card's buttons, small, in a row that wraps when the card is narrow or zoomed. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CardActions(actions: List<CardAction>, modifier: Modifier = Modifier) {
    if (actions.isEmpty()) return
    FlowRow(
        modifier.fillMaxWidth().padding(top = MikeDimens.space12),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        for (action in actions) CardButton(action)
    }
}

@Composable
internal fun CardButton(action: CardAction) {
    val modifier = Modifier.testTag(action.tag)
    when (action.kind) {
        ActionKind.PRIMARY -> PrimaryButton(action.label, action.run, modifier, enabled = action.enabled, icon = action.icon, small = true)
        ActionKind.SECONDARY -> SecondaryButton(action.label, action.run, modifier, enabled = action.enabled, icon = action.icon, small = true)
        ActionKind.QUIET -> QuietButton(action.label, action.run, modifier, enabled = action.enabled, icon = action.icon, small = true)
    }
}

/** A thin bar (4 high, `line` track, `accent` fill) for a runtime being prepared; null [progress] draws the track alone. */
@Composable
internal fun ProgressBar(progress: Float?, tag: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val share = (progress ?: 0f).coerceIn(0f, 1f)
    Box(modifier.testTag(tag).fillMaxWidth().height(MikeDimens.space4).background(colors.line, MikeDimens.radiusFull)) {
        if (share > 0f) Box(Modifier.fillMaxWidth(share).height(MikeDimens.space4).background(colors.accent, MikeDimens.radiusFull))
    }
}

/**
 * The orb of the welcome step (DESIGN §4.5, mockup 11): a sphere of `accent` dots in a soft glow,
 * [ORB_SIZE] across. It turns once, slowly, about its upright axis when the step shows, and then
 * holds still (DESIGN §10: the orb settles); with reduced motion it is still from the start, as
 * every picture draws it (task C4).
 */
@Composable
internal fun Orb(modifier: Modifier = Modifier) {
    val accent = LocalMikeColors.current.accent
    val dots = remember { orbDots() }
    val reduced = LocalReducedMotion.current
    val turn = remember { Animatable(0f) }
    LaunchedEffect(reduced) {
        if (!reduced) turn.animateTo(TWO_PI, tween(ORB_TURN_MILLIS, easing = FastOutSlowInEasing))
    }
    Canvas(modifier.size(ORB_SIZE).clearAndSetSemantics { }) {
        val r = size.minDimension / 2
        val centre = Offset(size.width / 2, size.height / 2)
        drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = ORB_GLOW), accent.copy(alpha = 0f)), centre, r), r, centre)
        val a = turn.value
        val c = cos(a)
        val sn = sin(a)
        val turned = if (a == 0f) dots else dots.map { OrbDot(it.x * c + it.z * sn, it.y, -it.x * sn + it.z * c) }.sortedBy { it.z }
        for (dot in turned) {
            val depth = (dot.z + 1f) / 2f
            drawCircle(
                accent.copy(alpha = ORB_DOT_MIN_ALPHA + (1f - ORB_DOT_MIN_ALPHA) * depth),
                radius = r * (ORB_DOT_MIN + (ORB_DOT_MAX - ORB_DOT_MIN) * depth),
                center = Offset(centre.x + dot.x * r * ORB_RADIUS, centre.y + dot.y * r * ORB_RADIUS),
            )
        }
    }
}

/** One slow turn of the orb, then it holds still. */
internal const val ORB_TURN_MILLIS = 6_000
private const val TWO_PI = (2 * PI).toFloat()

private class OrbDot(val x: Float, val y: Float, val z: Float)

/** Points spread evenly on a sphere (a golden-angle spiral), tilted, back to front. */
private fun orbDots(): List<OrbDot> {
    val golden = PI * (3 - sqrt(5.0))
    val tilt = ORB_TILT
    return (0 until ORB_DOTS).map { i ->
        val y = 1 - 2 * (i + 0.5) / ORB_DOTS
        val ring = sqrt(1 - y * y)
        val angle = golden * i
        val x = cos(angle) * ring
        val z = sin(angle) * ring
        // Tilt towards the viewer, so the top shows.
        val ty = y * cos(tilt) - z * sin(tilt)
        val tz = y * sin(tilt) + z * cos(tilt)
        OrbDot(x.toFloat(), (-ty).toFloat(), tz.toFloat())
    }.sortedBy { it.z }
}

private const val ORB_DOTS = 96
private const val ORB_TILT = 0.35
private const val ORB_RADIUS = 0.72f
private const val ORB_GLOW = 0.28f
private const val ORB_DOT_MIN = 0.018f
private const val ORB_DOT_MAX = 0.05f
private const val ORB_DOT_MIN_ALPHA = 0.14f

/** A one-line text of the node or a path, left to right in either window. */
@Composable
internal fun NodeLine(text: String, tag: String, modifier: Modifier = Modifier, color: Color? = null) {
    val colors = LocalMikeColors.current
    Text(
        text,
        modifier.testTag(tag),
        style = MikeType.body.copy(textDirection = NodeText),
        color = color ?: colors.text,
    )
}

/** A centred paragraph. */
@Composable
internal fun Centred(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth(), style = style, color = color, textAlign = TextAlign.Center)
}

/** A gap, for the few places the column needs one. */
@Composable
internal fun Gap(height: Dp) = Spacer(Modifier.height(height))
