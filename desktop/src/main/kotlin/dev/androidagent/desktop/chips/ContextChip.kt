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

package dev.androidagent.desktop.chips

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.stateDescription
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * The context chip (DESIGN §4.2, mockup 01 `Context 38%`): a ring that fills clockwise with the
 * share of the context window used, and the percent (`94%`). `text-2` while calm, `needs` from
 * 80 % and `failed` from 95 %, outline included. Its tooltip, also on keyboard focus, gives the
 * counts (`241k of 258k`); a screen reader hears both. It opens nothing: Compact is the pane
 * menu's and the `/compact` command's.
 */
@Composable
internal fun ContextChip(percent: Int, counts: String, paneIndex: Int, strings: ChipsStrings, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.filterChipRadius)
    val level = contextLevel(percent)
    val ink = when (level) {
        ContextLevel.CALM -> colors.text2
        ContextLevel.CAUTION -> colors.needs
        ContextLevel.FULL -> colors.failed
    }
    val line = if (level == ContextLevel.CALM) colors.lineStrong else ink
    val shown = "$percent%"
    Row(
        modifier
            .testTag(ChipsTags.contextChip(paneIndex))
            .height(MikeDimens.chip)
            .tooltip(counts)
            .focusRing(shape)
            .clearAndSetSemantics {
                contentDescription = strings.context(shown)
                stateDescription = counts
            }
            .focusable()
            .border(MikeDimens.border, line, shape)
            .padding(horizontal = MikeDimens.buttonSmallPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
    ) {
        Ring(percent / 100f, ink, track = colors.line)
        Label(shown, MikeType.labelSm, ink)
    }
}

/** A ring, 12 unless [modifier] sizes it: the [track] all round, [ink] over [fraction] of it from the top, clockwise. */
@Composable
internal fun Ring(fraction: Float, ink: Color, track: Color, modifier: Modifier = Modifier.size(MikeDimens.iconChip)) {
    Canvas(modifier) {
        val stroke = MikeDimens.space2.toPx()
        val inset = stroke / 2
        val arc = Size(size.width - stroke, size.height - stroke)
        drawArc(track, 0f, 360f, useCenter = false, topLeft = Offset(inset, inset), size = arc, style = Stroke(stroke))
        if (fraction > 0f) {
            drawArc(ink, -90f, 360f * fraction.coerceIn(0f, 1f), useCenter = false, topLeft = Offset(inset, inset), size = arc, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}
