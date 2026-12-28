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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.text.CoreStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.ChatStatus

/**
 * The status glyph of a chat (DESIGN §4.1, the mockup's 16-unit drawings): a shape, a colour
 * and a name for a screen reader, so colour is never the only signal.
 *
 * | Status | Glyph |
 * |---|---|
 * | NEEDS_APPROVAL | `needs` filled circle with `!`, pulsing 2 s three times |
 * | NEEDS_ANSWER | `needs` filled circle with `?` |
 * | NEEDS_PANEL | `needs` filled circle with three bars |
 * | LIMIT_REACHED | `needs` clock |
 * | STOP_UNCONFIRMED | `needs` ring with `?` |
 * | QUEUE_HELD | `needs` pause bars |
 * | FAILED, [unread] | `failed` triangle with `!`; seen: nothing |
 * | STARTING | `working` arc, still (the Working arc, standing) |
 * | WORKING | `working` arc, a turn each 1.2 s |
 * | STOPPING | `needs` arc, turning |
 * | WAITING_FOR_RESET | `working` clock |
 * | DONE, [unread] | `done` dot 8; seen: nothing |
 * | STOPPED | `text-3` square 8 |
 * | IDLE | nothing |
 * | UNKNOWN | a plain `text-3` dot, named "Unknown status" |
 *
 * "Nothing" keeps the 16 square empty, so rows line up, and has no name: the row's second line
 * says it. Every status has a name in both languages ([glyphName]); the drawn ones expose it as
 * their content description. With reduced motion nothing pulses or turns: the arc stands still.
 * The turning angle is read only in the draw scope, so a working glyph redraws each frame but
 * never recomposes.
 */
@Composable
fun StatusGlyph(status: ChatStatus, modifier: Modifier = Modifier, unread: Boolean = true, size: Dp = MikeDimens.glyph) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.core
    val reduced = LocalReducedMotion.current
    val shape = glyphShape(status, unread)
    if (shape == null) {
        Box(modifier.size(size))
        return
    }
    val name = glyphName(status, strings)
    val turning = (status == ChatStatus.WORKING || status == ChatStatus.STOPPING) && !reduced
    val angle: State<Float>? = if (turning) {
        val transition = rememberInfiniteTransition(label = "arc")
        transition.animateFloat(0f, FULL_TURN, infiniteRepeatable(tween(MikeMotion.arcTurn, easing = LinearEasing), RepeatMode.Restart), label = "arc")
    } else {
        null
    }
    val pulse = remember(status) { Animatable(1f) }
    LaunchedEffect(status, reduced) {
        if (status != ChatStatus.NEEDS_APPROVAL || reduced) return@LaunchedEffect
        repeat(MikeMotion.pulseRuns) {
            pulse.animateTo(MikeMotion.pulseLowAlpha, tween(MikeMotion.pulse / 2))
            pulse.animateTo(1f, tween(MikeMotion.pulse / 2))
        }
    }
    Canvas(
        modifier
            .size(size)
            .graphicsLayer { alpha = pulse.value }
            .semantics {
                contentDescription = name
                role = Role.Image
            },
    ) {
        val unit = this.size.width / VIEW_BOX
        drawGlyph(shape, colors, unit, angle?.value ?: 0f)
    }
}

private enum class GlyphShape { BANG, QUESTION, PANEL, CLOCK_NEEDS, RING_QUESTION, PAUSE, TRIANGLE, ARC_WORKING, ARC_NEEDS, CLOCK_WORKING, DOT, SQUARE, PLAIN_DOT }

/** Whether [status] draws anything; an idle or seen chat has no glyph. */
internal fun hasGlyph(status: ChatStatus, unread: Boolean): Boolean = glyphShape(status, unread) != null

private fun glyphShape(status: ChatStatus, unread: Boolean): GlyphShape? = when (status) {
    ChatStatus.NEEDS_APPROVAL -> GlyphShape.BANG
    ChatStatus.NEEDS_ANSWER -> GlyphShape.QUESTION
    ChatStatus.NEEDS_PANEL -> GlyphShape.PANEL
    ChatStatus.LIMIT_REACHED -> GlyphShape.CLOCK_NEEDS
    ChatStatus.STOP_UNCONFIRMED -> GlyphShape.RING_QUESTION
    ChatStatus.QUEUE_HELD -> GlyphShape.PAUSE
    ChatStatus.FAILED -> if (unread) GlyphShape.TRIANGLE else null
    ChatStatus.STARTING -> GlyphShape.ARC_WORKING
    ChatStatus.WORKING -> GlyphShape.ARC_WORKING
    ChatStatus.STOPPING -> GlyphShape.ARC_NEEDS
    ChatStatus.WAITING_FOR_RESET -> GlyphShape.CLOCK_WORKING
    ChatStatus.DONE -> if (unread) GlyphShape.DOT else null
    ChatStatus.STOPPED -> GlyphShape.SQUARE
    ChatStatus.IDLE -> null
    ChatStatus.UNKNOWN -> GlyphShape.PLAIN_DOT
}

/** The name of [status] for a screen reader, in the language of [s]; the neutral one for UNKNOWN. */
internal fun glyphName(status: ChatStatus, s: CoreStrings): String = when (status) {
    ChatStatus.NEEDS_APPROVAL -> s.glyphNeedsApproval
    ChatStatus.NEEDS_ANSWER -> s.glyphQuestionWaiting
    ChatStatus.NEEDS_PANEL -> s.glyphPanelWaiting
    ChatStatus.LIMIT_REACHED -> s.glyphLimitReached
    ChatStatus.STOP_UNCONFIRMED -> s.stopNotConfirmed
    ChatStatus.QUEUE_HELD -> s.glyphQueueHeld
    ChatStatus.FAILED -> s.failed
    ChatStatus.STARTING -> s.starting
    ChatStatus.WORKING -> s.working
    ChatStatus.STOPPING -> s.stopping
    ChatStatus.WAITING_FOR_RESET -> s.glyphWaitingForReset
    ChatStatus.DONE -> s.glyphDoneUnread
    ChatStatus.STOPPED -> s.stopped
    ChatStatus.IDLE -> s.glyphIdle
    ChatStatus.UNKNOWN -> s.glyphUnknown
}

// The mockup's drawings are on a 16-unit square; these are in those units.
private const val VIEW_BOX = 16f
private const val FULL_TURN = 360f
private const val CENTRE = 8f
private const val FILLED_R = 7f
private const val RING_R = 6.2f
private const val RING_W = 1.8f
private const val ARC_R = 6f
private const val ARC_W = 2f
private const val DOT_R = 4f
private const val PLAIN_DOT_R = 3f
private const val MARK_W = 1.8f

private fun DrawScope.drawGlyph(shape: GlyphShape, c: MikeColors, u: Float, angle: Float) {
    val centre = Offset(CENTRE * u, CENTRE * u)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun line(color: Color, from: Offset, to: Offset, width: Float = MARK_W) =
        drawLine(color, from, to, strokeWidth = width * u, cap = StrokeCap.Round)
    // The mark inside a filled shape takes the canvas colour: dark on amber in the dark theme,
    // white on the deeper amber of the light one.
    val mark = c.canvas
    when (shape) {
        GlyphShape.BANG -> {
            drawCircle(c.needs, FILLED_R * u, centre)
            line(mark, p(8f, 4.2f), p(8f, 8.8f))
            drawCircle(mark, 1.05f * u, p(8f, 11.4f))
        }
        GlyphShape.QUESTION -> {
            drawCircle(c.needs, FILLED_R * u, centre)
            question(mark, u)
        }
        GlyphShape.PANEL -> {
            drawCircle(c.needs, FILLED_R * u, centre)
            for (y in listOf(5.6f, 8f, 10.4f)) line(mark, p(5f, y), p(11f, y), 1.4f)
        }
        GlyphShape.CLOCK_NEEDS, GlyphShape.CLOCK_WORKING -> {
            val color = if (shape == GlyphShape.CLOCK_NEEDS) c.needs else c.working
            drawCircle(color, RING_R * u, centre, style = Stroke(RING_W * u))
            val hands = Path().apply {
                moveTo(8f * u, 4.8f * u)
                lineTo(8f * u, 8f * u)
                lineTo(10.2f * u, 9.4f * u)
            }
            drawPath(hands, color, style = Stroke(RING_W * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        GlyphShape.RING_QUESTION -> {
            drawCircle(c.needs, RING_R * u, centre, style = Stroke(RING_W * u))
            question(c.needs, u)
        }
        GlyphShape.PAUSE -> {
            line(c.needs, p(5.5f, 3.5f), p(5.5f, 12.5f), 2.4f)
            line(c.needs, p(10.5f, 3.5f), p(10.5f, 12.5f), 2.4f)
        }
        GlyphShape.TRIANGLE -> {
            val triangle = Path().apply {
                moveTo(8f * u, 1.6f * u)
                lineTo(15f * u, 14.2f * u)
                lineTo(1f * u, 14.2f * u)
                close()
            }
            drawPath(triangle, c.failed)
            drawPath(triangle, c.failed, style = Stroke(1.2f * u, join = StrokeJoin.Round))
            line(mark, p(8f, 6.2f), p(8f, 9.8f), 1.6f)
            drawCircle(mark, 0.95f * u, p(8f, 12f))
        }
        GlyphShape.ARC_WORKING, GlyphShape.ARC_NEEDS -> {
            val color = if (shape == GlyphShape.ARC_WORKING) c.working else c.needs
            drawCircle(color.copy(alpha = MikeColors.arcTrackAlpha), ARC_R * u, centre, style = Stroke(ARC_W * u))
            rotate(angle, centre) {
                drawArc(
                    color, startAngle = -90f, sweepAngle = 90f, useCenter = false,
                    topLeft = p(CENTRE - ARC_R, CENTRE - ARC_R), size = Size(2 * ARC_R * u, 2 * ARC_R * u),
                    style = Stroke(ARC_W * u, cap = StrokeCap.Round),
                )
            }
        }
        GlyphShape.DOT -> drawCircle(c.done, DOT_R * u, centre)
        GlyphShape.SQUARE -> drawRoundRect(
            c.text3, topLeft = p(4f, 4f), size = Size(8f * u, 8f * u),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(1.5f * u),
        )
        GlyphShape.PLAIN_DOT -> drawCircle(c.text3, PLAIN_DOT_R * u, centre)
    }
}

/** A `?` drawn with strokes, centred on the 16 square. */
private fun DrawScope.question(color: Color, u: Float) {
    val hook = Path().apply {
        moveTo(5.9f * u, 6.2f * u)
        cubicTo(5.9f * u, 4.6f * u, 7f * u, 3.9f * u, 8.1f * u, 3.9f * u)
        cubicTo(9.3f * u, 3.9f * u, 10.2f * u, 4.7f * u, 10.2f * u, 5.9f * u)
        cubicTo(10.2f * u, 7.4f * u, 8.1f * u, 7.6f * u, 8.1f * u, 9.3f * u)
    }
    drawPath(hook, color, style = Stroke(1.6f * u, cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawCircle(color, 0.95f * u, Offset(8.1f * u, 11.9f * u))
}
