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
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import java.util.Locale

/** One entry of a [Menu]: an item, a divider or a section header. */
sealed interface MenuEntry

/**
 * One row of a [Menu] (mockup `.mi`).
 *
 * - [key]: the key that runs it, drawn as a [KeyCap] at the end edge (`F2`, `Del`).
 * - [icon]: drawn at the start edge, 16. [checked]: true draws a check there instead, false
 *   leaves the place empty so the texts line up; null is an item that is not a choice. A checked
 *   item says on or off to a screen reader.
 * - [enabled]: false draws it faded; a click does nothing and the keyboard skips it, unless it
 *   has a [reason]: then the keyboard stops on it, the reason shows as its tooltip and is its
 *   state description, and Enter still does nothing.
 * - [danger]: `failed` text, for Delete.
 * - [note]: a short text at the end edge in `text-3` (a count, `62% left`).
 * - [detail]: a second line under the text in `text-3` (the model menu's descriptions).
 *
 * Texts are plain: the menu isolates each in its own direction.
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
    val reason: String? = null,
) : MenuEntry {
    internal val reachable: Boolean get() = enabled || reason != null
}

/** A 1 dp `line-raised` divider between groups of a [Menu] (mockup `.msep`). */
data object MenuDivider : MenuEntry

/** A section header inside a [Menu] (mockup `.mh`: `Engine`, `Model`). */
class MenuHeader(val text: String) : MenuEntry

/**
 * A menu (mockup `.menu`): `raised`, radius 12, padding 6, at least 200 wide, as wide as its
 * longest item. Put it in [Anchored]: `Anchored(anchor, close) { Menu(items, close) }`.
 *
 * - **Height:** at most [maxHeight]; unspecified, the window's height less the layer's margins.
 *   Taller content scrolls, with the thin scrollbar on the end edge, and the focused row is
 *   always scrolled into view.
 * - **Keys:** Down and Up move over the reachable items and wrap; Home and End go to the first
 *   and the last; a letter (Latin or Hebrew) goes to the next item that starts with it; Enter or
 *   Space runs the focused item; Esc and Tab close the menu. Running an item calls its
 *   `onClick`, then [onDismiss].
 * - **One highlight:** the focused row has the `tint`; the pointer moving over a row moves the
 *   focus, and so the highlight, there, and the keyboard goes on from there.
 * - It opens with the focus on the first checked enabled item, else the first enabled one.
 * - **Tags:** the menu is [tag], its items `ComponentTags.menuItem(i, tag)`, counting only items.
 */
@Composable
fun Menu(
    items: List<MenuEntry>,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeight: Dp = Dp.Unspecified,
    tag: String = ComponentTags.menu,
) {
    val rows = items.filterIsInstance<MenuItem>()
    val requesters = remember(rows.size) { List(rows.size) { FocusRequester() } }
    var focused by remember { mutableIntStateOf(-1) }
    val reachable = rows.indices.filter { rows[it].reachable }

    fun move(to: Int?) {
        if (to != null && to in requesters.indices) requesters[to].requestFocus()
    }

    LaunchedEffect(Unit) {
        move(rows.indices.firstOrNull { rows[it].enabled && rows[it].checked == true } ?: rows.indices.firstOrNull { rows[it].enabled } ?: reachable.firstOrNull())
    }

    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        if (event.key == Key.Escape || event.key == Key.Tab) {
            onDismiss()
            return true
        }
        if (reachable.isEmpty()) return false
        val at = reachable.indexOf(focused)
        when (event.key) {
            Key.DirectionDown -> move(reachable[if (at < 0) 0 else (at + 1) % reachable.size])
            Key.DirectionUp -> move(reachable[if (at <= 0) reachable.size - 1 else at - 1])
            Key.MoveHome -> move(reachable.first())
            Key.MoveEnd -> move(reachable.last())
            else -> {
                if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) return false
                val letter = typedLetter(event) ?: return false
                val order = reachable.drop(at + 1) + reachable.take(at + 1)
                val next = order.firstOrNull { startsWith(rows[it].text, letter) } ?: return true
                move(next)
            }
        }
        return true
    }

    val leadingSlot = rows.any { it.icon != null || it.checked != null }
    ScrollArea(
        modifier
            .testTag(tag)
            .widthIn(min = MikeDimens.menuMinWidth)
            .width(IntrinsicSize.Max)
            .then(if (maxHeight != Dp.Unspecified) Modifier.heightIn(max = maxHeight) else Modifier)
            .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius))
            .onKeyEvent(::handle),
    ) {
        Column(Modifier.fillMaxWidth().padding(MikeDimens.menuPadding)) {
            var row = 0
            for (entry in items) {
                when (entry) {
                    is MenuDivider -> Divider(Modifier.padding(vertical = MikeDimens.menuPadding, horizontal = MikeDimens.space4), onRaised = true)
                    is MenuHeader -> SectionHeader(entry.text, Modifier.padding(horizontal = MikeDimens.menuItemPaddingHorizontal))
                    is MenuItem -> {
                        val index = row++
                        MenuRow(
                            item = entry,
                            leadingSlot = leadingSlot,
                            requester = requesters[index],
                            modifier = Modifier
                                .testTag(ComponentTags.menuItem(index, tag))
                                .onFocusChanged { if (it.isFocused) focused = index },
                            run = {
                                entry.onClick()
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(item: MenuItem, leadingSlot: Boolean, requester: FocusRequester, modifier: Modifier, run: () -> Unit) {
    val colors = LocalMikeColors.current
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val ink = if (item.danger) colors.failed else colors.text
    val explain = !item.enabled && item.reason != null
    // The pointer moving over a row moves the focus there: one highlight, which the keyboard moves on from.
    LaunchedEffect(hovered) { if (hovered && item.reachable) requester.requestFocus() }
    Row(
        modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = MikeDimens.menuItem)
            .then(if (explain) Modifier.tooltip(item.reason!!) else Modifier)
            .focusRequester(requester)
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .alpha(if (item.enabled) 1f else MikeColors.disabledAlpha)
            .then(if (explain) Modifier.semantics { stateDescription = item.reason!! }.focusable() else Modifier)
            .clickable(source, indication = null, enabled = item.enabled, role = Role.Button, onClick = run)
            .semantics { item.checked?.let { toggleableState = ToggleableState(it) } }
            .background(if (focused) colors.tint else Color.Transparent, shape)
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
            Label(item.text, MikeType.menuItem, ink)
            if (item.detail != null) Label(item.detail, MikeType.caption, colors.text3, maxLines = 2)
        }
        if (item.note != null || item.key != null) Spacer(Modifier.width(MikeDimens.space4))
        if (item.note != null) Label(item.note, MikeType.caption, colors.text3)
        if (item.key != null) KeyCap(item.key)
    }
}

/** The letter a key event types: its character (Latin, Hebrew, any script), or the Latin letter or digit of its key. */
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

/** Direction isolates and marks (LRI, RLI, FSI, PDI, LRM, RLM), which a label may start with. */
private val directionMarks = Regex("[\u2066-\u2069\u200E\u200F]")

/** True when [text] starts with [letter], ignoring case and direction marks. */
internal fun startsWith(text: String, letter: Char): Boolean {
    val first = text.replace(directionMarks, "").trimStart().firstOrNull() ?: return false
    return first.lowercase(Locale.ROOT) == letter.lowercase(Locale.ROOT)
}
