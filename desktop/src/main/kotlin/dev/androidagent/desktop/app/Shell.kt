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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import dev.androidagent.desktop.attention.chatTitle
import dev.androidagent.desktop.chips.ChipSurfaces
import dev.androidagent.desktop.chips.ComposerChips
import dev.androidagent.desktop.components.ToastStack
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.composer.Composer
import dev.androidagent.desktop.composer.FileDrop
import dev.androidagent.desktop.composer.PaneDropZone
import dev.androidagent.desktop.composer.fileDropTarget
import dev.androidagent.desktop.dock.Dock
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.list.ChatList
import dev.androidagent.desktop.list.Rail
import dev.androidagent.desktop.list.ListSurfaces
import dev.androidagent.desktop.messages.MessageList
import dev.androidagent.desktop.overlays.Dialogs
import dev.androidagent.desktop.overlays.KeyMapSheet
import dev.androidagent.desktop.overlays.Palette
import dev.androidagent.desktop.pane.PaneHeader
import dev.androidagent.desktop.pane.PaneState
import dev.androidagent.desktop.pane.PaneSurfaces
import dev.androidagent.desktop.side.NewChatPicker
import dev.androidagent.desktop.side.SideArea
import dev.androidagent.desktop.status.EngineNotice
import dev.androidagent.desktop.status.engineNoticeReplacesComposer
import dev.androidagent.desktop.status.ListFooter
import dev.androidagent.desktop.status.NoChatScreen
import dev.androidagent.desktop.status.StatusSurfaces
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/** The shell's own test tags (task A7). Regions carry them as overlay anchors too, so a surface stub can sit beside one. */
object ShellTags {
    /** The chat list region, docked or in the drawer. */
    const val list = "shell:list"

    /** The drawer of a narrow window, and the scrim beside it. */
    const val drawer = "shell:drawer"
    const val drawerScrim = "shell:drawerScrim"

    /** The chat area: the panes, or no chat. */
    const val chatArea = "shell:chatArea"

    /** The pane at [paneIndex] of `AppState.panes`, while it is shown. */
    fun pane(paneIndex: Int): String = "shell:pane:$paneIndex"

    /** The side area region, docked or laid over the panes, and the overlay that holds it then. */
    const val side = "shell:side"
    const val sideOverlay = "shell:sideOverlay"

    /** The splitters at the list's edge, at the side area's edge, and before the pane at [paneIndex]. */
    const val listSplitter = "shell:splitter:list"
    const val sideSplitter = "shell:splitter:side"
    fun paneSplitter(paneIndex: Int): String = "shell:splitter:pane:$paneIndex"
}

/**
 * The main window (DESIGN §3): the list, the chat area with 1 to 3 panes, the side area, laid out
 * by [ShellLayout.of] from the window's width, with splitters, the drawer and the side sheet of
 * the narrow and medium widths, and the toasts at the bottom centre of the chat area (§4.8).
 */
@Composable
internal fun Shell(
    node: NodeState,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    router: KeyRouter,
    regions: RegionFocus,
    windowWidthPx: Int,
) {
    val colors = LocalMikeColors.current
    // The window's width in this theme's dp, so after the zoom. Read here, not from a
    // BoxWithConstraints, whose dp width does not follow a change of the zoom alone.
    val maxWidth = with(LocalDensity.current) { windowWidthPx.toDp() }
    Box(Modifier.fillMaxSize().background(colors.canvas)) {
        val layout = ShellLayout.of(maxWidth, ui.panes.size, ui.focusedPane, ui.listVisible, ui.list.width, ui.side.open, ui.side.width)
        SideEffect { router.layout = layout }
        LaunchedEffect(Unit) {
            // Focus rule 1: the focused pane at start.
            if (regions.current == null && regions.pending == null) regions.pending = if (ui.panes.isEmpty()) Region.List else Region.Pane(ui.focusedPane)
        }
        LaunchedEffect(ui.opened) {
            // Focus rule 2: opening a chat, from anywhere, focuses its pane, and so its composer.
            // The pane of the chat opened, not the focused one: a surface that closed in the same
            // frame may have given the focus back to another pane already (task W, A10).
            if (ui.opened == 0L || ui.panes.isEmpty()) return@LaunchedEffect
            val index = ui.openedChat?.let(ui::paneOf)?.takeIf { it >= 0 } ?: ui.focusedPane
            ui.focusedPane = index
            regions.pending = Region.Pane(index)
        }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(regions.lost, windowFocused) {
            if (!regions.lost || !windowFocused || regions.tabbed != null) return@LaunchedEffect
            // A move from one control to another passes through no focus at all; wait until it has settled.
            repeat(FIELD_FRAMES) { withFrameNanos { } }
            if (regions.pending == null) regions.pending = if (ui.panes.isEmpty()) Region.List else Region.Pane(ui.focusedPane)
        }
        LaunchedEffect(regions.pending, layout) {
            val wanted = regions.pending ?: return@LaunchedEffect
            if (regions.focus(wanted)) regions.pending = null
        }
        LaunchedEffect(layout.listMode) {
            if (layout.listMode != ListMode.DRAWER) ui.drawerOpen = false
        }
        CompositionLocalProvider(LocalShellLayout provides layout) {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val ltr = if (rtl) -1 else 1
            val strings = LocalStrings.current.shell
            Row(Modifier.fillMaxSize()) {
                if (layout.listMode == ListMode.DOCKED) {
                    ListRegion(node, client, ui, env, regions, Modifier.width(layout.listWidth).fillMaxHeight())
                    Splitter(
                        ShellTags.listSplitter, strings.listWidth, ui.list.width, UiPrefs.LIST_WIDTHS, grows = ltr,
                        onChange = { ui.list.width = it }, onReset = { ui.list.width = UiPrefs.DEFAULT_LIST_WIDTH },
                    )
                }
                val area = maxWidth - (if (layout.listMode == ListMode.DOCKED) layout.listWidth else 0.dp) -
                    (if (layout.sideMode == SideMode.DOCKED) layout.sideWidth else 0.dp)
                ChatArea(node, client, ui, env, regions, layout, area.value, Modifier.weight(1f).fillMaxHeight())
                if (layout.sideMode == SideMode.DOCKED) {
                    Splitter(
                        ShellTags.sideSplitter, strings.sideAreaWidth, ui.side.width, UiPrefs.SIDE_WIDTHS, grows = -ltr,
                        onChange = { ui.side.width = it }, onReset = { ui.side.width = UiPrefs.DEFAULT_SIDE_WIDTH },
                    )
                    SideRegion(node, client, ui, env, regions, Modifier.width(layout.sideWidth).fillMaxHeight())
                }
            }
            if (layout.sideMode == SideMode.OVERLAY) {
                // Medium and narrow: a sheet from the end edge with a shadow (§3.3); Esc closes it (KeyRouter).
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .testTag(ShellTags.sideOverlay)
                        .width(min(layout.sideWidth, maxWidth))
                        .fillMaxHeight()
                        .shadow(16.dp),
                ) {
                    SideRegion(node, client, ui, env, regions, Modifier.fillMaxSize())
                }
            }
            if (layout.listMode == ListMode.DRAWER && ui.drawerOpen) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .testTag(ShellTags.drawerScrim)
                        .semantics { contentDescription = strings.closeChatList }
                        .background(colors.scrim)
                        .pointerInput(Unit) { detectTapGestures { ui.drawerOpen = false } },
                )
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .testTag(ShellTags.drawer)
                        .width(min(ShellLayout.DRAWER, maxWidth))
                        .fillMaxHeight()
                        .shadow(16.dp),
                ) {
                    ListRegion(node, client, ui, env, regions, Modifier.fillMaxSize())
                }
            }
        }
    }
}

/** The list region: the [Rail], then [ChatList] above [ListFooter] on the sidebar colour. */
@Composable
private fun ListRegion(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, regions: RegionFocus, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.shell.chatList
    Row(
        modifier
            .overlayAnchor(ShellTags.list)
            .semantics { contentDescription = label }
            .focusRequester(regions.list)
            .onFocusChanged { if (it.hasFocus) regions.current = Region.List else if (regions.current == Region.List) regions.current = null }
            .focusProperties { canFocus = regions.tabbed == null }
            .focusable()
            .background(colors.sidebar),
    ) {
        Rail(node, ui, env)
        Column(Modifier.weight(1f).fillMaxHeight()) {
            ChatList(node, client, ui, env, Modifier.weight(1f))
            ListFooter(node, client, ui, env)
        }
    }
}

/** The chat area: the panes shown side by side with splitters between them, or [NoChatScreen]; the toasts over it. */
@Composable
private fun ChatArea(
    node: NodeState,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    regions: RegionFocus,
    layout: ShellLayout,
    area: Float,
    modifier: Modifier,
) {
    Box(modifier.overlayAnchor(ShellTags.chatArea)) {
        if (ui.panes.isEmpty()) {
            NoChatScreen(node, client, ui, env)
            // A narrow window with no chat open keeps its way to the list (DESIGN §3.3), where a pane header holds it (task C4).
            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .height(MikeDimens.paneHeader)
                    .padding(start = MikeDimens.paneHeaderPaddingStart),
                contentAlignment = Alignment.CenterStart,
            ) {
                DrawerButton(paneIndex = null, client = client, ui = ui)
            }
        } else {
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val strings = LocalStrings.current.shell
            val shown = layout.visiblePanes.filter { it in ui.panes.indices }
            Row(Modifier.fillMaxSize()) {
                shown.forEachIndexed { k, index ->
                    if (k > 0) {
                        val before = shown[k - 1]
                        val total = shown.sumOf { ui.panes[it].weight.toDouble() }.toFloat()
                        fun widthOf(i: Int) = area * ui.panes[i].weight / total
                        val pair = widthOf(before) + widthOf(index)
                        val min = ShellLayout.PANE_MIN.value.toInt()
                        Splitter(
                            ShellTags.paneSplitter(index), strings.paneWidth, widthOf(before).toInt(),
                            min..(pair.toInt() - min).coerceAtLeast(min), grows = if (rtl) -1 else 1,
                            onChange = { left ->
                                // Weights become widths in dp: the two panes share their sum, the others keep theirs.
                                for (i in shown) ui.panes[i].weight = widthOf(i)
                                ui.panes[before].weight = left.toFloat()
                                ui.panes[index].weight = pair - left
                            },
                            onReset = { for (i in shown) ui.panes[i].weight = 1f },
                        )
                    }
                    // Keyed by index: the region keeps its node, and the focus, when its pane shows another chat.
                    key(index) {
                        PaneRegion(index, node, client, ui, env, regions, focusLine = shown.size > 1, Modifier.weight(ui.panes[index].weight).fillMaxHeight())
                    }
                }
            }
        }
        ToastStack(ui.toasts, onAction = { it.onAction?.invoke(); ui.toasts.remove(it) }, Modifier.matchParentSize(), onExpire = { ui.toasts.remove(it) })
    }
}

/**
 * One pane (DESIGN §4.2): [PaneHeader], [PaneState], then, once the chat's state is here,
 * [EngineNotice], [MessageList], [Dock] and [Composer] with [ComposerChips]. A click anywhere in
 * it focuses it; the focused one has a 2 dp accent line on top when panes stand side by side.
 */
@Composable
private fun PaneRegion(
    index: Int,
    node: NodeState,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
    regions: RegionFocus,
    focusLine: Boolean,
    modifier: Modifier,
) {
    val pane = ui.panes[index]
    val colors = LocalMikeColors.current
    val focused = index == ui.focusedPane
    val strings = LocalStrings.current
    val label = strings.shell.paneRegion(chatTitle(node.chats.firstOrNull { it.id == pane.chatId }?.title, strings, PANE_LABEL_MAX))
    // The region itself got the focus (F6, the start, a chat opened): it goes on to the composer's field (B2).
    var regionFocused by remember { mutableStateOf(false) }
    val drop = remember(client, env) { FileDrop(client, env) }
    Box(
        modifier
            .overlayAnchor(ShellTags.pane(index))
            .semantics { contentDescription = label }
            .pointerInput(index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    ui.focusedPane = index
                }
            }
            .focusRequester(regions.pane(index))
            .onFocusChanged {
                regionFocused = it.isFocused
                if (it.hasFocus) {
                    regions.current = Region.Pane(index)
                    ui.focusedPane = index
                } else if (regions.current == Region.Pane(index)) {
                    regions.current = null
                }
            }
            .focusProperties { canFocus = regions.tabbed == null }
            .focusable()
            .background(colors.canvas)
            .drawWithContent {
                drawContent()
                if (focused && focusLine) drawRect(colors.accent, Offset.Zero, Size(size.width, 2.dp.toPx()))
            }
            // Files dropped anywhere on the pane are staged on its chat (DESIGN §4.2, §5.8; B3).
            .fileDropTarget(onActive = { ui.panes.getOrNull(index)?.dropping = it }, onDrop = { paths -> ui.panes.getOrNull(index)?.let { drop.dropped(paths, it.chatId) } }),
    ) {
        Column(Modifier.fillMaxSize()) {
            // The content is keyed by the chat, so what a slot remembers (a scroll position) starts afresh for another chat.
            key(pane) {
                val summary = node.chats.firstOrNull { it.id == pane.chatId }
                val chat by remember { client.chat(pane.chatId) }.collectAsState()
                if (chat?.gone == true) LaunchedEffect(Unit) { ui.chatGone(pane.chatId) }
                if (summary != null) {
                    PaneHeader(summary, chat, pane, index, client, ui, env)
                    PaneState(summary, chat, pane, client, ui, env)
                }
                val ready: ChatState? = chat?.takeUnless { it.gone }
                // DESIGN §8: a chat whose engine is signed out shows the signed-out card in the composer's place.
                val composerShown = summary != null && ready != null && !engineNoticeReplacesComposer(node, ready)
                if (summary != null && ready != null) {
                    if (composerShown) EngineNotice(node, ready, client, ui, env)
                    MessageList(
                        ready, pane, index, client, ui, env,
                        Modifier.weight(1f).onFocusChanged { pane.noteFocus(PaneFocus.MESSAGES, it.hasFocus) },
                    )
                    Dock(ready, pane, index, client, ui, env, Modifier.onFocusChanged { pane.noteFocus(PaneFocus.DOCK, it.hasFocus) })
                    if (composerShown) {
                        Composer(node, ready, pane, index, chips = { ComposerChips(node, ready, pane, index, client, ui, env) }, client, ui, env)
                    } else {
                        // Where the composer was, with its bottom margin.
                        EngineNotice(node, ready, client, ui, env, Modifier.padding(bottom = MikeDimens.space16))
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                LaunchedEffect(regionFocused, composerShown) {
                    if (!regionFocused || !composerShown) return@LaunchedEffect
                    // The field is drawn inside the composer's BoxWithConstraints, so it is there only
                    // after the layout of this frame: try again for a few frames.
                    repeat(FIELD_FRAMES) {
                        if (pane.focusComposer()) return@LaunchedEffect
                        withFrameNanos { }
                    }
                }
            }
        }
        if (pane.dropping) PaneDropZone(index, Modifier.matchParentSize())
    }
}

/** The longest chat title a pane region's name holds. */
private const val PANE_LABEL_MAX = 64

/** Frames a pane region waits for its composer's field to be laid out before it hands the focus on. */
private const val FIELD_FRAMES = 4

/** The side area region: [SideArea] for the focused pane's chat. */
@Composable
private fun SideRegion(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, regions: RegionFocus, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val label = LocalStrings.current.shell.sideArea
    val pane = ui.focused
    val flow = remember(pane?.chatId) { pane?.let { client.chat(it.chatId) } }
    val chat = if (flow != null) flow.collectAsState().value else null
    Box(
        modifier
            .overlayAnchor(ShellTags.side)
            .semantics { contentDescription = label }
            .focusRequester(regions.side)
            .onFocusChanged { if (it.hasFocus) regions.current = Region.Side else if (regions.current == Region.Side) regions.current = null }
            .focusProperties { canFocus = regions.tabbed == null }
            .focusable()
            .background(colors.sidebar),
    ) {
        SideArea(node, chat, pane, client, ui, env, Modifier.fillMaxSize())
    }
}

/**
 * The open surface, drawn through the overlay layer by the group that owns it (ruling 3). The
 * palette, the key map and the new-chat picker are called only while open; the `…Surfaces` slots
 * and [Dialogs] whenever any surface is open, and each draws only its own kinds, so a group can
 * add a dialog kind in its own files.
 */
@Composable
internal fun ShellSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val open = ui.surface ?: return
    when (open) {
        is Surface.Palette -> Palette(node, client, ui, env)
        Surface.KeyMapSheet -> KeyMapSheet(client, ui, env)
        Surface.NewChat -> NewChatPicker(node, client, ui, env)
        else -> Unit
    }
    ListSurfaces(node, client, ui, env)
    StatusSurfaces(node, client, ui, env)
    PaneSurfaces(node, client, ui, env)
    ChipSurfaces(node, client, ui, env)
    Dialogs(node, client, ui, env)
}
