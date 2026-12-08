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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import java.util.Locale

/**
 * One row of a [Menu] (mockup `.mi`).
 *
 * - [key]: the key that runs it, drawn as a [KeyCap] at the end edge (`F2`, `Del`).
 * - [icon]: drawn at the start edge, 16. [checked]: true draws a check there instead, false
 *   leaves the place empty so the texts line up; null is an item that is not a choice. A checked
 *   item says on or off to a screen reader.
 * - [enabled]: false draws it faded; the keyboard skips it and a click does nothing.
 * - [danger]: `failed` text, for Delete.
 * - [note]: a short text at the end edge in `text-3` (a count, `62% left`).
 * - [detail]: a second line under the text in `text-3` (the model menu's descriptions).
 * - [section]: items with the same section sit together; a new section starts with a divider
 *   and, when it is not blank, its header (`Engine`, `Model`).
 *
 * Texts are shown as given: pass data (a folder name, a model name) through `Bidi.auto`.
 */
class MenuItem(
    val text: String,
    val onClick: () -> Unit,
    val key: String? = null,
    val icon: ImageVector? = null,
    val enabled: Boolean = true,
    val danger: Boolean = false,
    val checked: Boolean? = null,
    val note: String? = null,
    val detail: String? = null,
    val section: String? = null,
)

/**
 * A menu (mockup `.menu`): `raised`, radius 12, padding 6, at least 200 wide, as wide as its
 * longest item. Put it in [Anchored]: `Anchored(tag, close) { Menu(items, close) }`.
 *
 * Keys: Down and Up move over the enabled items and wrap; Home and End go to the first and the
 * last; a letter goes to the next item that starts with it; Enter or Space runs the focused
 * item; Esc and Tab close it. Running an item calls its `onClick`, then [onDismiss]. It opens
 * with the focus on the first checked enabled item, else the first enabled one. Items carry the
 * tags `ComponentTags.menuItem(index)`.
 */
@Composable
fun Menu(items: List<MenuItem>, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val requesters = remember(items.size) { List(items.size) { FocusRequester() } }
    var focused by remember { mutableIntStateOf(-1) }
    val enabled = items.indices.filter { items[it].enabled }
    val leadingSlot = items.any { it.icon != null || it.checked != null }

    fun move(to: Int?) {
        if (to != null && to in requesters.indices) requesters[to].requestFocus()
    }

    LaunchedEffect(Unit) {
        move(enabled.firstOrNull { items[it].checked == true } ?: enabled.firstOrNull())
    }

    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (enabled.isEmpty()) return false
        val at = enabled.indexOf(focused)
        when (event.key) {
            Key.DirectionDown -> move(enabled[if (at < 0) 0 else (at + 1) % enabled.size])
            Key.DirectionUp -> move(enabled[if (at <= 0) enabled.size - 1 else at - 1])
            Key.MoveHome -> move(enabled.first())
            Key.MoveEnd -> move(enabled.last())
            Key.Escape, Key.Tab -> onDismiss()
            else -> {
                if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
                val letter = typedLetter(event) ?: return false
                val order = enabled.drop(at + 1) + enabled.take(at + 1)
                val next = order.firstOrNull { startsWith(items[it].text, letter) } ?: return true
                move(next)
            }
        }
        return true
    }

    Column(
        modifier
            .testTag(ComponentTags.menu)
            .widthIn(min = MikeDimens.menuMinWidth)
            .width(IntrinsicSize.Max)
            .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius))
            .padding(MikeDimens.menuPadding)
            .onKeyEvent(::handle),
    ) {
        var section: String? = null
        items.forEachIndexed { index, item ->
            if (index > 0 && item.section != section) {
                Box(
                    Modifier.fillMaxWidth().padding(vertical = MikeDimens.menuPadding, horizontal = MikeDimens.space4)
                        .height(MikeDimens.border).background(colors.line),
                )
            }
            if (item.section != section && !item.section.isNullOrBlank()) {
                SectionHeader(item.section, Modifier.padding(horizontal = MikeDimens.menuItemPaddingHorizontal))
            }
            section = item.section
            MenuRow(
                item = item,
                leadingSlot = leadingSlot,
                modifier = Modifier
                    .testTag(ComponentTags.menuItem(index))
                    .focusRequester(requesters[index])
                    .onFocusChanged { if (it.isFocused) focused = index },
                run = {
                    item.onClick()
                    onDismiss()
                },
            )
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, leadingSlot: Boolean, modifier: Modifier, run: () -> Unit) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var focused by remember { mutableIntStateOf(0) }
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val ink = if (item.danger) colors.failed else colors.text
    val lit = item.enabled && (hovered || focused == 1)
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MikeDimens.menuItem)
            .onFocusChanged { focused = if (it.isFocused) 1 else 0 }
            .alpha(if (item.enabled) 1f else MikeColors.disabledAlpha)
            .clickable(source, indication = null, enabled = item.enabled, role = Role.Button, onClick = run)
            .semantics { item.checked?.let { toggleableState = ToggleableState(it) } }
            .background(if (lit) colors.tint else Color.Transparent, shape)
            .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        if (leadingSlot) {
            Box(Modifier.size(MikeDimens.iconRow), contentAlignment = Alignment.Center) {
                when {
                    item.checked == true -> Icon(MikeIcons.check, null, tint = ink, modifier = Modifier.size(MikeDimens.menuCheck))
                    item.checked == null && item.icon != null -> Icon(item.icon, null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
                }
            }
        }
        Column(Modifier.weight(1f)) {
            Text(item.text, style = MikeType.menuItem, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.detail != null) {
                Text(item.detail, style = MikeType.caption, color = colors.text3, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (item.note != null || item.key != null) Spacer(Modifier.width(MikeDimens.space4))
        if (item.note != null) Text(item.note, style = MikeType.caption, color = colors.text3, maxLines = 1)
        if (item.key != null) KeyCap(item.key)
    }
}

/** The letter a key event types: its character, or the Latin letter or digit of its key. */
private fun typedLetter(event: KeyEvent): Char? {
    val code = event.utf16CodePoint
    if (code > 0 && Character.isLetterOrDigit(code)) return code.toChar()
    return keyLetters[event.key]
}

private val keyLetters: Map<Key, Char> = listOf(
    Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M,
    Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T, Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
).mapIndexed { i, key -> key to 'A' + i }.toMap() + listOf(
    Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine,
).mapIndexed { i, key -> key to '0' + i }.toMap()

private fun startsWith(text: String, letter: Char): Boolean {
    val first = text.replace(Regex("[⁦-⁩‎‏]"), "").trimStart().firstOrNull() ?: return false
    return first.lowercase(Locale.ROOT) == letter.lowercase(Locale.ROOT)
}
