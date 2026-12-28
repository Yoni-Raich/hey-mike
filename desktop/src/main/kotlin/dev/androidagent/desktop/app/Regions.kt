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


package dev.androidagent.desktop.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.components.tooltip
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import java.awt.Cursor
import kotlin.math.floor
import kotlin.math.roundToInt

/** The width classes of DESIGN §3.3, of the window's width in dp (so after the zoom). */
enum class WidthClass { WIDE, MEDIUM, NARROW }

/** Where the chat list is: beside the panes, hidden by Ctrl+B, or a drawer over them (narrow). */
enum class ListMode { DOCKED, HIDDEN, DRAWER }

/** Where the side area is: closed, beside the panes, or a sheet over them from the end edge. */
enum class SideMode { CLOSED, DOCKED, OVERLAY }

/**
 * How the shell lays out the window now (DESIGN §3.2, §3.3), made by [ShellLayout.of] from the
 * window's width and [AppState]. A slot reads it through [LocalShellLayout]: the pane header
 * needs [listMode] and [folded] for `DrawerButton` and `FoldedPaneChips`.
 *
 * - [visiblePanes]: the indexes of `AppState.panes` shown side by side, in order; the focused
 *   pane is always among them. [folded]: the others, shown as chips in the focused pane's header.
 * - [listWidth], [sideWidth]: the docked widths; a drawer is [DRAWER] wide.
 */
@Immutable
data class ShellLayout(
    val width: Dp,
    val widthClass: WidthClass,
    val listMode: ListMode,
    val listWidth: Dp,
    val sideMode: SideMode,
    val sideWidth: Dp,
    val visiblePanes: List<Int>,
    val folded: List<Int>,
) {
    companion object {
        val WIDE_FROM = 1280.dp
        val MEDIUM_FROM = 900.dp
        val PANE_MIN = 480.dp
        val DRAWER = 320.dp
        val SPLITTER_HIT = 8.dp
        const val KEY_STEP = 8

        val Default = ShellLayout(
            1440.dp, WidthClass.WIDE, ListMode.DOCKED, UiPrefs.DEFAULT_LIST_WIDTH.dp, SideMode.CLOSED,
            UiPrefs.DEFAULT_SIDE_WIDTH.dp, emptyList(), emptyList(),
        )

        /**
         * The layout of a window [width] wide. The shrink order of §3.3: the side area becomes an
         * overlay when the panes would not get 480 each beside it (and always below 1280); then
         * the panes that do not get 480 each fold into chips; then, below 900, the list becomes a
         * drawer and one pane fills the window. Growing gives the same arrangement back; nothing
         * is closed.
         */
        fun of(
            width: Dp,
            panes: Int,
            focusedPane: Int,
            listVisible: Boolean,
            listWidth: Int,
            sideOpen: Boolean,
            sideWidth: Int,
        ): ShellLayout {
            val widthClass = when {
                width >= WIDE_FROM -> WidthClass.WIDE
                width >= MEDIUM_FROM -> WidthClass.MEDIUM
                else -> WidthClass.NARROW
            }
            val list = listWidth.coerceIn(UiPrefs.LIST_WIDTHS).dp
            val side = sideWidth.coerceIn(UiPrefs.SIDE_WIDTHS).dp
            val listMode = when {
                widthClass == WidthClass.NARROW -> ListMode.DRAWER
                !listVisible -> ListMode.HIDDEN
                width - list < PANE_MIN -> ListMode.DRAWER
                else -> ListMode.DOCKED
            }
            val free = width - if (listMode == ListMode.DOCKED) list else 0.dp
            val wanted = panes.coerceAtLeast(1)
            val sideMode = when {
                !sideOpen -> SideMode.CLOSED
                widthClass == WidthClass.WIDE && free - side >= PANE_MIN * wanted -> SideMode.DOCKED
                else -> SideMode.OVERLAY
            }
            val room = free - if (sideMode == SideMode.DOCKED) side else 0.dp
            val capacity = if (widthClass == WidthClass.NARROW) 1 else floor(room / PANE_MIN).toInt().coerceIn(1, UiPrefs.MAX_PANES)
            val shown = minOf(capacity, panes)
            val focus = focusedPane.coerceIn(0, (panes - 1).coerceAtLeast(0))
            val start = (focus - (shown - 1)).coerceIn(0, (panes - shown).coerceAtLeast(0))
            val visible = (start until start + shown).toList()
            return ShellLayout(width, widthClass, listMode, list, sideMode, side, visible, (0 until panes).filterNot { it in visible })
        }
    }
}

/** The layout the shell is drawing now; [ShellLayout.Default] outside the shell. */
val LocalShellLayout = staticCompositionLocalOf { ShellLayout.Default }

/**
 * A slot's stand-in until its task fills it: [name] in `text-3` on `surface`, in a box with a
 * hairline, so a picture shows where the slot sits and how big it is. [tag] is the slot's root
 * tag, which the real slot keeps. [content] goes under the name. Deleted when every slot is filled.
 */
@Composable
fun SlotStub(name: String, tag: String?, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit = {}) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.radius8)
    Column(
        modifier
            .then(if (tag != null) Modifier.testTag(tag) else Modifier)
            .padding(MikeDimens.space2)
            .clip(shape)
            .background(colors.surface)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space4),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        BasicText(name, style = MikeType.caption.copy(color = colors.text3))
        content()
    }
}

/**
 * A surface slot's stand-in: a [SlotStub] beside the node tagged [anchorTag] through the overlay
 * layer, or, with no anchor, a dialog titled [name]. [onDismiss] closes it (Esc, outside click).
 */
@Composable
fun SurfaceStub(name: String, tag: String, anchorTag: String?, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    if (anchorTag != null) {
        Anchored(anchorTag, onDismiss) {
            SlotStub(name, tag, modifier.size(240.dp, 120.dp).raisedSurface(RoundedCornerShape(MikeDimens.menuRadius)))
        }
    } else {
        DialogFrame(name, onDismiss, DialogAction(LocalStrings.current.core.cancel, onDismiss), tag = tag) {
            SlotStub(name, null, modifier.height(120.dp))
        }
    }
}

/**
 * The list button of a narrow window (DESIGN §3.3): drawn by the pane header at its start, in
 * the first pane shown, while the list is a drawer; nothing otherwise. It opens the drawer and
 * shows how many top-level chats need the user. Tags [PaneTags.listButton], [PaneTags.listBadge].
 * With no pane open, [paneIndex] is null and the chat area draws it at its top start corner.
 */
@Composable
fun DrawerButton(paneIndex: Int?, client: NodeClient, ui: AppState, modifier: Modifier = Modifier) {
    val layout = LocalShellLayout.current
    if (layout.listMode != ListMode.DRAWER || layout.visiblePanes.firstOrNull() != paneIndex) return
    val node by client.state.collectAsState()
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val count = node.chats.count { it.needsYou && it.parentChatId == null }
    val shape = RoundedCornerShape(MikeDimens.buttonRadius)
    Row(
        modifier
            .testTag(PaneTags.listButton)
            .height(MikeDimens.button)
            .tooltip(strings.shell.showChatList)
            .focusRing(shape)
            .clip(shape)
            .clickable(role = Role.Button, onClickLabel = strings.shell.showChatList) { ui.drawerOpen = true }
            .semantics { contentDescription = strings.shell.showChatList }
            .padding(horizontal = MikeDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        MikeIcon(MikeIcons.menu, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
        if (count > 0) {
            BasicText(
                count.toString(),
                style = MikeType.caption.copy(color = colors.needs),
                modifier = Modifier
                    .testTag(PaneTags.listBadge)
                    .semantics { contentDescription = strings.core.needYou(count) }
                    .clip(RoundedCornerShape(MikeDimens.radius8))
                    .background(colors.needsBg)
                    .padding(horizontal = MikeDimens.space4),
            )
        }
    }
}

/**
 * The panes folded away (DESIGN §3.3, W07), one chip each with the chat's title, drawn by the
 * focused pane's header; nothing in another pane or when none is folded. A click shows that pane:
 * it takes the focus, and the shell shows it in place of one shown. Tags [PaneTags.chip].
 */
@Composable
fun FoldedPaneChips(paneIndex: Int, client: NodeClient, ui: AppState, modifier: Modifier = Modifier) {
    val layout = LocalShellLayout.current
    if (paneIndex != ui.focusedPane || layout.folded.isEmpty()) return
    val node by client.state.collectAsState()
    val strings = LocalStrings.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4), verticalAlignment = Alignment.CenterVertically) {
        for (index in layout.folded) {
            val pane = ui.panes.getOrNull(index) ?: continue
            val title = node.chats.firstOrNull { it.id == pane.chatId }?.title ?: continue
            Chip(
                text = title,
                onClick = { ui.focusedPane = index },
                modifier = Modifier.testTag(PaneTags.chip(index)).widthIn(max = 160.dp).tooltip(strings.shell.showPane(title)),
            )
        }
    }
}

/**
 * A splitter (DESIGN §3.2): a 1 dp line with an 8 dp hit area, taking no width of its own. It
 * changes [value] (dp) within [range]: by the mouse, where [grows] is +1 when moving right makes
 * the value larger and -1 when moving left does; by Left and Right, [ShellLayout.KEY_STEP] dp a
 * press, in the same visual direction; a double click calls [onReset].
 */
@Composable
internal fun Splitter(
    tag: String,
    label: String,
    value: Int,
    range: IntRange,
    grows: Int,
    onChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val reset by rememberUpdatedState(onReset)
    val bounds by rememberUpdatedState(range)
    var active by remember { mutableStateOf(false) }
    val cursor = remember { runCatching { PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)) }.getOrNull() }
    Box(modifier.width(0.dp).fillMaxHeight().zIndex(1f), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .requiredWidth(ShellLayout.SPLITTER_HIT)
                .fillMaxHeight()
                .testTag(tag)
                .then(if (cursor != null) Modifier.pointerHoverIcon(cursor) else Modifier)
                .semantics { contentDescription = label }
                .onFocusChanged { active = it.isFocused }
                .onKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed) return@onKeyEvent false
                    val step = when (event.key) {
                        Key.DirectionLeft -> -ShellLayout.KEY_STEP
                        Key.DirectionRight -> ShellLayout.KEY_STEP
                        else -> return@onKeyEvent false
                    }
                    change((current + grows * step).coerceIn(bounds))
                    true
                }
                .focusable(interactionSource = remember { MutableInteractionSource() })
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { reset() }) }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        val start = current
                        var moved = 0f
                        while (true) {
                            val event = awaitPointerEvent()
                            val pointer = event.changes.firstOrNull() ?: break
                            if (!pointer.pressed) break
                            val dx = pointer.positionChange().x
                            if (dx != 0f) {
                                moved += dx
                                pointer.consume()
                                change((start + grows * moved.toDp().value).roundToInt().coerceIn(bounds))
                            }
                        }
                    }
                }
                .drawBehind {
                    val x = size.width / 2
                    drawLine(
                        if (active) colors.lineFocus else colors.line,
                        Offset(x, 0f), Offset(x, size.height),
                        strokeWidth = (if (active) 2.dp else MikeDimens.border).toPx(),
                    )
                },
        )
    }
}
