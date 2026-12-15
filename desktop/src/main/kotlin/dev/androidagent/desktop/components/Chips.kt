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

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/** The two chips of the mockups. */
enum class ChipStyle {
    /** A composer or setting chip (`.chip`): `line-strong` outline; selected (its menu is open) gives the `tint` fill. */
    OUTLINED,

    /** A list filter (`.chipf`): `line` outline; selected gives the `selected` fill and no outline. */
    FILTER,
}

/** The colour of a chip's text and outline (`.chip.plan`, `.chip.full`, `.chip.lim`). */
enum class ChipTone { NEUTRAL, ACCENT, FULL, NEEDS }

/**
 * A chip (mockup `.chip`, `.chipf`): 28 high, radius 14, padding 10, 12.5 Medium, `text-2`, a
 * [leading] icon of 12 and a [trailing] one (`MikeIcons.expand` for a chip that opens a menu).
 * [onClick] null makes it a plain label that takes no focus. [selected] is said to a screen
 * reader. Put `Modifier.overlayAnchor(tag)` on it to open a menu below it. [text] is plain: the
 * chip isolates it in its own direction. A disabled chip with a [reason] keeps the keyboard
 * focus and shows the reason as its tooltip (see the buttons).
 */
@Composable
fun Chip(
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    selected: Boolean = false,
    trailing: ImageVector? = null,
    style: ChipStyle = ChipStyle.OUTLINED,
    tone: ChipTone = ChipTone.NEUTRAL,
    enabled: Boolean = true,
    reason: String? = null,
    interactionSource: MutableInteractionSource? = null,
) {
    val colors = LocalMikeColors.current
    val source = interactionSource ?: remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(MikeDimens.filterChipRadius)
    val toneInk = when (tone) {
        ChipTone.NEUTRAL -> null
        ChipTone.ACCENT -> colors.accent
        ChipTone.FULL -> colors.full
        ChipTone.NEEDS -> colors.needs
    }
    val fill = when {
        selected && style == ChipStyle.FILTER -> colors.selected
        selected -> colors.tint
        style == ChipStyle.FILTER -> Color.Transparent
        else -> colors.surface
    }
    val line = when {
        selected && style == ChipStyle.FILTER -> Color.Transparent
        toneInk != null -> toneInk
        style == ChipStyle.FILTER -> colors.line
        else -> colors.line
    }
    val ink = toneInk ?: if (selected) colors.text else colors.text2
    val wash by washColor(source, base = Color.Transparent)
    val action = if (onClick != null) {
        Modifier.control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick), reason = reason)
    } else {
        Modifier
    }
    Row(
        modifier
            .height(MikeDimens.chip)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .then(action)
            .semantics { if (selected) this.selected = true }
            .background(fill, shape)
            .background(if (onClick != null) wash else Color.Transparent, shape)
            .border(MikeDimens.border, line, shape)
            .padding(horizontal = MikeDimens.buttonSmallPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        if (leading != null) Icon(leading, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconChip))
        Label(text, MikeType.labelSm, ink)
        if (trailing != null) Icon(trailing, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconChip))
    }
}
