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
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType

/**
 * An on/off switch (mockup settings rows): a 36x20 track, `accent` when on and `line-strong`
 * when off, with a 16 `canvas` knob at the end edge when on (mirrored in right-to-left).
 * [small] is the 30x18 one of a menu row. [label] is its accessible name, usually the row's
 * title; the switch says on or off by itself. The knob slides in 180 ms, at once with reduced
 * motion.
 */
@Composable
fun Toggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    small: Boolean = false,
) {
    val colors = LocalMikeColors.current
    val reduced = LocalReducedMotion.current
    val width = if (small) MikeDimens.toggleSmallWidth else MikeDimens.toggleWidth
    val height = if (small) MikeDimens.toggleSmallHeight else MikeDimens.toggleHeight
    val knob = if (small) MikeDimens.toggleSmallKnob else MikeDimens.toggleKnob
    val inset = (height - knob) / 2
    val shape = MikeDimens.radiusFull
    val spec = tween<Color>(MikeMotion.duration(MikeMotion.segment, reduced), easing = MikeMotion.standard)
    val track by animateColorAsState(if (checked) colors.accent else colors.lineStrong, spec)
    val start by animateDpAsState(
        if (checked) width - knob - inset else inset,
        tween(MikeMotion.duration(MikeMotion.segment, reduced), easing = MikeMotion.standard),
    )
    val source = remember { MutableInteractionSource() }
    Box(
        modifier
            .size(width, height)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .control(shape, enabled, Modifier.toggleable(checked, source, null, enabled, Role.Switch, onCheckedChange))
            .semantics { contentDescription = label }
            .background(track, shape),
    ) {
        Box(Modifier.offset(x = start, y = inset).size(knob).background(colors.canvas, shape))
    }
}

/**
 * A checkbox with its [text] (14/20) beside it; the whole row is the target. The box is 18,
 * radius 4: a 2 `line-strong` border when off, `accent` with an `on-accent` check when on. The
 * design draws no checkbox; this follows its radio (mockup 08). [text] is plain: the checkbox
 * isolates it in its own direction.
 */
@Composable
fun Checkbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = LocalMikeColors.current
    val boxShape = RoundedCornerShape(MikeDimens.checkboxRadius)
    val source = remember { MutableInteractionSource() }
    Row(
        modifier
            .defaultMinSize(minHeight = MikeDimens.minTarget)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .control(RoundedCornerShape(MikeDimens.radius6), enabled, Modifier.toggleable(checked, source, null, enabled, Role.Checkbox, onCheckedChange)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Box(
            Modifier
                .size(MikeDimens.radio)
                .background(if (checked) colors.accent else Color.Transparent, boxShape)
                .border(MikeDimens.radioBorder, if (checked) colors.accent else colors.lineStrong, boxShape),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) MikeIcon(MikeIcons.check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(MikeDimens.menuCheck))
        }
        Label(text, MikeType.body, colors.text)
    }
}

/**
 * One choice of a group (mockup `.opt` and the place picker of mockup 08): min 36 high, radius
 * 10, a `line` border; selected: `accent` border and the `tint` fill. An 18 radio at the start,
 * the [text] (14/20), a [detail] line under it in `text-3`, and a [note] at the end edge in
 * `text-3`. The whole row is the target and says selected or not. Texts are plain: the row
 * isolates each in its own direction. A disabled row with a [reason] keeps the keyboard focus and
 * shows the reason as its tooltip and its state description.
 */
@Composable
fun RadioRow(
    selected: Boolean,
    onClick: () -> Unit,
    text: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    note: String? = null,
    enabled: Boolean = true,
    reason: String? = null,
) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.optionRowRadius)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MikeDimens.optionRow)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .control(shape, enabled, Modifier.selectable(selected, source, null, enabled, Role.RadioButton, onClick), reason = reason)
            .background(wash, shape)
            .border(MikeDimens.border, if (selected) colors.accent else colors.line, shape)
            .padding(horizontal = MikeDimens.optionRowPaddingHorizontal, vertical = MikeDimens.optionRowPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        Box(
            Modifier
                .size(MikeDimens.radio)
                .border(MikeDimens.radioBorder, if (selected) colors.accent else colors.lineStrong, MikeDimens.radiusFull),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) Box(Modifier.size(MikeDimens.radioDot).background(colors.accent, MikeDimens.radiusFull))
        }
        Column(Modifier.weight(1f)) {
            Label(text, MikeType.body, colors.text, maxLines = 2)
            if (detail != null) Label(detail, MikeType.caption, colors.text3, maxLines = 2)
        }
        if (note != null) Label(note, MikeType.caption, colors.text3)
    }
}

/**
 * A choice from a short list, drawn as the design draws it in settings (mockup 12, Language): a
 * [Chip] with the chosen [options] entry and a down chevron, which opens a [Menu] of the options
 * below it with a check on the chosen one. [open] is the caller's state (ruling 4), changed
 * through [onOpenChange]; [anchorTag] names the chip for [Anchored] and must be unique while
 * open. [label] is its accessible name ("Language"); it says its value too. Its menu is tagged
 * [menuTag]. Inside a [DialogFrame] its menu opens above the dialog.
 */
@Composable
fun Select(
    label: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    open: Boolean,
    onOpenChange: (Boolean) -> Unit,
    anchorTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    menuTag: String = ComponentTags.menu,
) {
    val value = options.getOrNull(selected).orEmpty()
    Chip(
        text = value,
        onClick = { onOpenChange(!open) },
        modifier = modifier
            .overlayAnchor(anchorTag)
            .semantics {
                contentDescription = label
                stateDescription = value
                role = Role.DropdownList
            },
        selected = open,
        trailing = MikeIcons.expand,
        enabled = enabled,
    )
    if (open) {
        Anchored(anchorTag, onDismiss = { onOpenChange(false) }) {
            Menu(
                items = options.mapIndexed { index, option -> MenuItem(option, { onSelect(index) }, checked = index == selected) },
                onDismiss = { onOpenChange(false) },
                tag = menuTag,
            )
        }
    }
}
