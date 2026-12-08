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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType

/**
 * A row of tabs (mockup `.tabs`, the side area): 44 high, 18 apart, padding 16/8, a `line` under
 * the row; a tab is 13 Medium `text-3`, the [selected] one `text` with a 2 `accent` underline.
 * Each tab has the Tab role and says whether it is selected. Keys: Left and Right (mirrored in
 * right-to-left), Home and End select and focus the next tab. Tags: `ComponentTags.tab(i)`.
 */
@Composable
fun Tabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val requesters = remember(labels.size) { List(labels.size) { FocusRequester() } }
    fun go(index: Int) {
        if (index !in labels.indices) return
        onSelect(index)
        requesters[index].requestFocus()
    }
    Row(
        modifier
            .fillMaxWidth()
            .height(MikeDimens.sideTabs)
            .drawBehind {
                val y = size.height - MikeDimens.border.toPx() / 2
                drawLine(colors.line, Offset(0f, y), Offset(size.width, y), MikeDimens.border.toPx())
            }
            .padding(start = MikeDimens.tabsPaddingStart, end = MikeDimens.tabsPaddingEnd)
            .selectableGroup()
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown || labels.isEmpty()) return@onKeyEvent false
                val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight
                val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
                when (it.key) {
                    forward -> go((selected + 1) % labels.size)
                    back -> go((selected - 1 + labels.size) % labels.size)
                    Key.MoveHome -> go(0)
                    Key.MoveEnd -> go(labels.size - 1)
                    else -> return@onKeyEvent false
                }
                true
            },
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.sideTabGap),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .testTag(ComponentTags.tab(index))
                    .fillMaxHeight()
                    .focusRequester(requesters[index])
                    .control(RoundedCornerShape(MikeDimens.radius6), true, Modifier.selectable(on, source, null, true, Role.Tab) { onSelect(index) })
                    .drawBehind {
                        if (on) {
                            val y = size.height - MikeDimens.tabUnderline.toPx() / 2
                            drawLine(colors.accent, Offset(0f, y), Offset(size.width, y), MikeDimens.tabUnderline.toPx())
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = MikeType.label, color = if (on) colors.text else colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** One segment of a [SegmentedControl]: its [text], an optional [icon] of 16, and whether it can be chosen. */
class SegmentOption(val text: String, val icon: ImageVector? = null, val enabled: Boolean = true)

/**
 * A segmented switch (mockup `.seg`: Steer / Queue, the theme setting, effort): a `bubble`
 * ground, padding 2, radius 12; each segment 28 high, radius 10, 12.5 Medium `text-2`; the
 * [selected] one `primary` with `on-primary`; a disabled one `text-faint`. Each segment is a
 * radio button to a screen reader. Tags: `ComponentTags.segment(i)`. The colour changes in 180
 * ms, at once with reduced motion.
 */
@Composable
fun SegmentedControl(
    options: List<SegmentOption>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val reduced = LocalReducedMotion.current
    Row(
        modifier
            .background(colors.bubble, RoundedCornerShape(MikeDimens.segmentGroupRadius))
            .padding(MikeDimens.segmentGroupPadding)
            .selectableGroup(),
    ) {
        options.forEachIndexed { index, option ->
            val on = index == selected
            val shape = RoundedCornerShape(MikeDimens.segmentRadius)
            val source = remember { MutableInteractionSource() }
            val fill by animateColorAsState(
                if (on) colors.primary else Color.Transparent,
                tween(MikeMotion.duration(MikeMotion.segment, reduced), easing = MikeMotion.standard),
            )
            val wash by washColor(source, base = Color.Transparent)
            val ink = when {
                !option.enabled -> colors.textFaint
                on -> colors.onPrimary
                else -> colors.text2
            }
            Row(
                Modifier
                    .testTag(ComponentTags.segment(index))
                    .height(MikeDimens.segment)
                    .control(shape, option.enabled, Modifier.selectable(on, source, null, option.enabled, Role.RadioButton) { onSelect(index) })
                    .background(fill, shape)
                    .background(if (on) Color.Transparent else wash, shape)
                    .padding(start = MikeDimens.segmentPaddingStart, end = MikeDimens.segmentPaddingEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                if (option.icon != null) Icon(option.icon, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
                Text(option.text, style = MikeType.labelSm, color = ink, maxLines = 1)
            }
        }
    }
}
