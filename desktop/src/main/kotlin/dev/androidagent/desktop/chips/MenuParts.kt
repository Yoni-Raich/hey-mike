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

import dev.androidagent.desktop.theme.LocalStrings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType

/** Where a menu row draws its check (mockup 07: the end edge in the model menu, the start edge in the permission menu). */
internal enum class CheckAt { START, END, NONE }

/**
 * One row of this group's menus (mockup `.mi`): min 34, padding 6/10, radius 8, gap 10, 13.5
 * text with a 12/16 `text-3` second line (`.mi small`). [on] is the chosen row (selected to a
 * screen reader); a check marks it at [checkAt]. [tinted] gives the `tint` fill (`.mi.on`), by
 * default on the chosen row; the model menu tints the engine it shows instead. Hover and press
 * wash it; the keyboard focus draws the ring. [enabled] false fades it, and with a [reason] the
 * keyboard still stops on it and the reason is its tooltip. [title] may carry marked letters.
 */
@Composable
internal fun MenuRow(
    title: AnnotatedString,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    detailColor: Color? = null,
    titleColor: Color? = null,
    on: Boolean = false,
    tinted: Boolean = on,
    checkAt: CheckAt = CheckAt.END,
    enabled: Boolean = true,
    reason: String? = null,
    requester: FocusRequester? = null,
    onFocused: () -> Unit = {},
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (tinted) colors.tint else Color.Transparent)
    val ink = titleColor ?: colors.text
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MikeDimens.menuItem)
            .alpha(if (enabled) 1f else MikeColors.disabledAlpha)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged { if (it.isFocused || it.hasFocus) onFocused() }
            .control(shape, enabled, Modifier.clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick), reason = reason)
            .semantics { if (on) selected = true }
            .background(wash, shape)
            .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        if (checkAt == CheckAt.START) CheckSlot(on, ink)
        if (leading != null) Box(Modifier.size(MikeDimens.iconRow), contentAlignment = Alignment.Center) { leading() }
        Column(Modifier.weight(1f)) {
            Text(
                AnnotatedString(Bidi.auto(title.text, LocalStrings.current.language), title.spanStyles.map { it.copy(start = it.start + Bidi.LEAD, end = it.end + Bidi.LEAD) }),
                style = MikeType.menuItem, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (detail != null) Label(detail, MikeType.caption, detailColor ?: colors.text3, maxLines = 2)
        }
        trailing?.invoke(this)
        if (checkAt == CheckAt.END) CheckSlot(on, ink)
    }
}

/** A row's check, or the empty place of one so the texts line up (mockup `.mi` 14 slot). */
@Composable
private fun CheckSlot(on: Boolean, ink: Color) {
    Box(Modifier.size(MikeDimens.menuCheck), contentAlignment = Alignment.Center) {
        if (on) Icon(MikeIcons.check, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.menuCheck))
    }
}

/** A section header inside a menu (mockup `.mh`): overline 11/16, `text-3`, padding 8/10/4. */
@Composable
internal fun MenuSection(text: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val language = dev.androidagent.desktop.theme.LocalStrings.current.language
    Label(
        MikeType.overlineText(text, language), MikeType.overline, colors.text3,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = MikeDimens.menuItemPaddingHorizontal, end = MikeDimens.menuItemPaddingHorizontal, top = MikeDimens.space8, bottom = MikeDimens.space4),
    )
}

/** A 1 dp divider between groups of a menu (mockup `.msep`: margin 6/4). */
@Composable
internal fun MenuGap(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(vertical = MikeDimens.menuPadding, horizontal = MikeDimens.space4)
            .fillMaxWidth()
            .height(MikeDimens.border)
            .background(LocalMikeColors.current.lineRaised),
    )
}

/** [text] as a title with [match] marked: the matched letters in `accent` and SemiBold (the slash menu). */
internal fun marked(text: String, match: IntRange?, accent: Color): AnnotatedString {
    if (match == null || match.isEmpty() || match.last >= text.length) return AnnotatedString(text)
    return AnnotatedString.Builder(text).apply {
        addStyle(androidx.compose.ui.text.SpanStyle(color = accent, fontWeight = androidx.compose.ui.text.font.FontWeight.W600), match.first, match.last + 1)
    }.toAnnotatedString()
}
