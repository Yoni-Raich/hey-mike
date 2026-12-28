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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.pulse.PulseIcon

/**
 * One choice of [Tabs] or a [SegmentedControl]: its [text] (plain; the component isolates it in
 * its own direction), an optional [icon] of 16, whether it can be chosen, and the [reason] it
 * cannot. A disabled choice with a reason keeps the keyboard focus, shows the reason as its
 * tooltip on hover and on keyboard focus, and says it as its state description (DESIGN §5.2:
 * Steer shown disabled "with the reason in its tooltip").
 */
class Choice(val text: String, val icon: PulseIcon? = null, val enabled: Boolean = true, val reason: String? = null) {
    internal val reachable: Boolean get() = enabled || reason != null
}

/**
 * A row of tabs (mockup `.tabs`, the side area): 44 high, 18 apart, padding 16/8, a `line` under
 * the row; a tab is 13 Medium `text-3`, the [selected] one `text` with a 2 `accent` underline.
 * Each tab has the Tab role and says whether it is selected. Keys: Left and Right (mirrored in
 * right-to-left), Home and End select and focus the next enabled tab; a disabled tab with a
 * reason is reached and focused but not selected. Tags: [tag], each tab `ComponentTags.tab(i, tag)`.
 */
@Composable
fun Tabs(
    choices: List<Choice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tag: String = ComponentTags.tabs,
) {
    val colors = LocalMikeColors.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val requesters = remember(choices.size) { List(choices.size) { FocusRequester() } }
    val reachable = choices.indices.filter { choices[it].reachable }
    var current by remember { mutableIntStateOf(-1) }
    fun go(index: Int) {
        if (index !in choices.indices) return
        if (choices[index].enabled) onSelect(index)
        requesters[index].requestFocus()
    }
    Row(
        modifier
            .testTag(tag)
            .fillMaxWidth()
            .height(MikeDimens.sideTabs)
            .drawBehind {
                val y = size.height - MikeDimens.border.toPx() / 2
                drawLine(colors.line, Offset(0f, y), Offset(size.width, y), MikeDimens.border.toPx())
            }
            .padding(start = MikeDimens.tabsPaddingStart, end = MikeDimens.tabsPaddingEnd)
            .selectableGroup()
            .onKeyEvent {
                if (it.type != KeyEventType.KeyDown || reachable.isEmpty()) return@onKeyEvent false
                val forward = if (rtl) Key.DirectionLeft else Key.DirectionRight
                val back = if (rtl) Key.DirectionRight else Key.DirectionLeft
                val at = reachable.indexOf(if (current >= 0) current else selected).coerceAtLeast(0)
                when (it.key) {
                    forward -> go(reachable[(at + 1) % reachable.size])
                    back -> go(reachable[(at - 1 + reachable.size) % reachable.size])
                    Key.MoveHome -> go(reachable.first())
                    Key.MoveEnd -> go(reachable.last())
                    else -> return@onKeyEvent false
                }
                true
            },
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.sideTabGap),
    ) {
        choices.forEachIndexed { index, choice ->
            val on = index == selected
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .testTag(ComponentTags.tab(index, tag))
                    .fillMaxHeight()
                    .alpha(if (choice.enabled) 1f else MikeColors.disabledAlpha)
                    .focusRequester(requesters[index])
                    .onFocusChanged { if (it.hasFocus) current = index }
                    .control(
                        RoundedCornerShape(MikeDimens.radius6), choice.enabled,
                        Modifier.selectable(on, source, null, choice.enabled, Role.Tab) { onSelect(index) },
                        reason = choice.reason,
                    )
                    .drawBehind {
                        if (on) {
                            val y = size.height - MikeDimens.tabUnderline.toPx() / 2
                            drawLine(colors.accent, Offset(0f, y), Offset(size.width, y), MikeDimens.tabUnderline.toPx())
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Label(choice.text, MikeType.label, if (on) colors.text else colors.text3)
            }
        }
    }
}

/**
 * A segmented switch (mockup `.seg`: Steer / Queue, the theme setting, effort): a `bubble`
 * ground, padding 2, radius 12; each segment 28 high, radius 10, 12.5 Medium `text-2`; the
 * [selected] one `primary` with `on-primary`; a disabled one `text-faint`, and with a reason it
 * keeps the focus and shows the reason (see [Choice]). Each segment is a radio button to a
 * screen reader. Tags: [tag], each segment `ComponentTags.segment(i, tag)`. The colour changes in
 * 180 ms, at once with reduced motion.
 */
@Composable
fun SegmentedControl(
    choices: List<Choice>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    tag: String = ComponentTags.segments,
) {
    val colors = LocalMikeColors.current
    val reduced = LocalReducedMotion.current
    Row(
        modifier
            .testTag(tag)
            .background(colors.bubble, RoundedCornerShape(MikeDimens.segmentGroupRadius))
            .padding(MikeDimens.segmentGroupPadding)
            .selectableGroup(),
    ) {
        choices.forEachIndexed { index, choice ->
            val on = index == selected
            val shape = RoundedCornerShape(MikeDimens.segmentRadius)
            val source = remember { MutableInteractionSource() }
            val primary by primaryFill(source)
            val fill by animateColorAsState(
                if (on) primary else Color.Transparent,
                tween(MikeMotion.duration(MikeMotion.segment, reduced), easing = MikeMotion.standard),
            )
            val wash by washColor(source, base = Color.Transparent)
            val ink = when {
                !choice.enabled -> colors.textFaint
                on -> colors.onPrimary
                else -> colors.text2
            }
            Row(
                Modifier
                    .testTag(ComponentTags.segment(index, tag))
                    .height(MikeDimens.segment)
                    .control(
                        shape, choice.enabled,
                        Modifier.selectable(on, source, null, choice.enabled, Role.RadioButton) { onSelect(index) },
                        reason = choice.reason,
                    )
                    .background(fill, shape)
                    .background(if (on || !choice.enabled) Color.Transparent else wash, shape)
                    .padding(start = MikeDimens.segmentPaddingStart, end = MikeDimens.segmentPaddingEnd),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                if (choice.icon != null) MikeIcon(choice.icon, contentDescription = null, tint = ink, onFill = on && choice.enabled, modifier = Modifier.size(MikeDimens.iconRow))
                Label(choice.text, MikeType.labelSm, ink)
            }
        }
    }
}
