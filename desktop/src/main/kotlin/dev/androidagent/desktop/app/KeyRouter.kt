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

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.list.listedChats
import dev.androidagent.desktop.settings.settingsModel
import dev.androidagent.desktop.theme.MikeScales
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import kotlin.math.roundToInt

/**
 * The shell's own [KeyRouter], with the live layout and the regions' focus, for a group that runs
 * a command as if its key were pressed (the palette: Show or hide the chat list, Next region).
 * Null outside [MikeApp].
 */
val LocalKeyRouter = staticCompositionLocalOf<KeyRouter?> { null }

/** A region of the window that F6 moves between (DESIGN §6). */
sealed interface Region {
    data object List : Region
    data class Pane(val index: Int) : Region
    data object Side : Region
}

/**
 * The focus of the regions: one [FocusRequester] each, the region that holds the focus now
 * ([current], kept by the regions' own focus listeners), and a [pending] request that the shell
 * carries out once the region is on the screen (a pane that was just opened is not there yet).
 */
@Stable
class RegionFocus {
    val list = FocusRequester()
    val side = FocusRequester()
    private val panes = HashMap<Int, FocusRequester>()

    var current: Region? by mutableStateOf(null)
    var pending: Region? by mutableStateOf(null)

    /**
     * True while nothing at all in the window has the focus (a dialog and a menu count): the control that had it went
     * away, as Stop does when the run ends. Keys reach the app only through a focused control, so with nobody holding
     * the focus every shortcut is dead; the shell then gives it back to the pane.
     */
    var lost: Boolean by mutableStateOf(false)

    /**
     * The way Tab or Shift+Tab just went, for a few frames; null otherwise. Tab on the last control leaves nothing with
     * the focus. That is no lost control: the focus goes on to the first one, else Tab could never leave a pane.
     * A region itself is a stop for F6 and for opening a chat only: Tab goes past it, to its first control.
     */
    var tabbed: FocusDirection? by mutableStateOf(null)

    fun pane(index: Int): FocusRequester = panes.getOrPut(index) { FocusRequester() }

    /** Moves the focus to [region] now; false when it is not on the screen. */
    fun focus(region: Region): Boolean = runCatching {
        when (region) {
            Region.List -> list
            is Region.Pane -> pane(region.index)
            Region.Side -> side
        }.requestFocus()
        true
    }.getOrDefault(false)

    /** The regions F6 visits in [layout], in order: the list, the panes shown, the side area; hidden ones are left out. */
    fun order(layout: ShellLayout, ui: AppState): List<Region> = buildList {
        if (layout.listMode == ListMode.DOCKED || (layout.listMode == ListMode.DRAWER && ui.drawerOpen)) add(Region.List)
        layout.visiblePanes.forEach { add(Region.Pane(it)) }
        if (layout.sideMode != SideMode.CLOSED) add(Region.Side)
    }
}

/**
 * Turns a key into a [Command] through `AppState.keyMap` and runs the commands that belong to the
 * shell (DESIGN §6, Global). A command that belongs to a group (the pane keys, a new chat in a
 * folder, quitting with nothing working) is offered to it through [AppState.offer].
 *
 * Only the global and pane scopes are looked up here, where the focus is: [KeyScope.PANE] when it
 * is in a pane, [KeyScope.GLOBAL] elsewhere. Their keys all hold Ctrl or are function keys, so a
 * letter typed in a text field is never taken. The list, composer, messages and card keys belong
 * to those groups, which look them up in their own scope. While the node is not ready or first
 * run shows, only the zoom keys work.
 */
class KeyRouter(private val client: NodeClient, private val ui: AppState, private val env: AppEnvironment) {
    /** The layout drawn now; the shell sets it. */
    var layout: ShellLayout = ShellLayout.Default

    /** The regions' focus; the shell sets it. */
    var regions: RegionFocus? = null

    /** For `onPreviewKeyEvent` around the whole window: true when the key was used. */
    fun handle(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        // Settings → Keyboard waits for a key: every chord goes to it, a shell chord too (B11).
        if (ui.screen is Screen.Settings && ui.settingsModel().capturing != null) return false
        if (!mainReachable()) {
            val command = ui.keyMap.commandFor(event, KeyScope.GLOBAL) ?: return false
            return if (command in zoom) run(command) else false
        }
        val scope = if (regions?.current is Region.Pane) KeyScope.PANE else KeyScope.GLOBAL
        val command = ui.keyMap.commandFor(event, scope) ?: return false
        return run(command)
    }

    /**
     * For `onKeyEvent` around the whole window, so it comes after the focused control had the key:
     * Esc closes the drawer, the side area laid over the panes (when the focus is in it), and
     * Settings.
     */
    fun handleUnhandled(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown || event.key != Key.Escape || !mainReachable()) return false
        return when {
            ui.drawerOpen -> {
                ui.drawerOpen = false
                regions?.pending = ui.focused?.let { Region.Pane(ui.focusedPane) }
                true
            }
            layout.sideMode == SideMode.OVERLAY && regions?.current == Region.Side -> {
                ui.side.open = false
                regions?.pending = ui.focused?.let { Region.Pane(ui.focusedPane) }
                true
            }
            ui.screen is Screen.Settings && ui.surface == null -> {
                ui.screen = Screen.Main
                true
            }
            else -> false
        }
    }

    /** Runs [command], or offers it to its group; true when either happened. */
    fun run(command: Command): Boolean {
        val node = client.state.value
        when (command) {
            Command.ZOOM_IN -> ui.prefs = ui.prefs.copy(zoom = zoomed(ui.prefs.zoom, +1))
            Command.ZOOM_OUT -> ui.prefs = ui.prefs.copy(zoom = zoomed(ui.prefs.zoom, -1))
            Command.ZOOM_RESET -> ui.prefs = ui.prefs.copy(zoom = 1f)
            Command.TOGGLE_LIST ->
                if (layout.listMode == ListMode.DRAWER) {
                    ui.drawerOpen = !ui.drawerOpen
                    if (ui.drawerOpen) regions?.pending = Region.List
                } else {
                    ui.listVisible = !ui.listVisible
                }
            Command.TOGGLE_SIDE -> ui.side.open = !ui.side.open
            Command.SIDE_ACTIVITY -> showSide(SideTab.ACTIVITY)
            Command.SIDE_FILES -> showSide(SideTab.FILES)
            Command.SIDE_DETAILS -> showSide(SideTab.DETAILS)
            Command.SIDE_SUBAGENTS -> showSide(SideTab.SUBAGENTS)
            Command.FOCUS_NEXT_REGION -> moveFocus(+1)
            Command.FOCUS_PREVIOUS_REGION -> moveFocus(-1)
            Command.CLOSE_PANE -> ui.closePane(ui.focusedPane)
            Command.NEXT_CHAT, Command.PREVIOUS_CHAT -> {
                val order = listedChats(node, ui)
                val at = order.indexOfFirst { it.id == ui.focused?.chatId }
                val next = if (command == Command.NEXT_CHAT) at + 1 else if (at < 0) 0 else at - 1
                order.getOrNull(next.coerceIn(0, (order.size - 1).coerceAtLeast(0)))?.let { open(it.id) }
            }
            Command.RECENT_NEXT -> ui.recent.getOrNull(1)?.let { open(it) }
            Command.RECENT_PREVIOUS -> ui.recent.takeIf { it.size > 1 }?.last()?.let { open(it) }
            Command.GO_TO_WAITING -> oldestRequest(node, ui)?.let { id ->
                open(id)
                ui.focusCardOf = id
            }
            Command.PALETTE -> ui.open(Surface.Palette())
            Command.OPEN_IN_NEW_PANE -> ui.open(Surface.Palette(newPane = true))
            Command.NEW_CHAT -> AppActions(client, ui, env).newChat()
            Command.KEY_MAP, Command.KEY_MAP_ALT -> ui.open(Surface.KeyMapSheet)
            // The page last viewed (B11), General the first time.
            Command.SETTINGS -> ui.screen = Screen.Settings(ui.settingsModel().lastPage)
            Command.STOP_ALL -> ui.open(Surface.Dialog(StopAllDialog))
            Command.QUIT -> if (node.chats.any { it.inProgress }) ui.open(Surface.Dialog(QuitDialog)) else ui.offer(command)
            else -> {
                val index = Command.openChat.indexOf(command)
                if (index >= 0) {
                    listedChats(node, ui).getOrNull(index)?.let { open(it.id) }
                } else {
                    // A pane key, or a global key whose work belongs to a group (a new chat in a folder).
                    ui.offer(command)
                }
            }
        }
        return true
    }

    private fun mainReachable(): Boolean {
        val node = client.state.value
        return node.phase == NodePhase.READY && node.consent.accepted && ui.screen !is Screen.FirstRun
    }

    private fun open(chatId: String) {
        ui.screen = Screen.Main
        ui.drawerOpen = false
        ui.openChat(chatId)
        regions?.pending = Region.Pane(ui.focusedPane)
    }

    /**
     * Ctrl+Shift+A (DESIGN §5.5): across all chats, the one whose own approval, question or panel
     * has waited longest (`statusSince`, the oldest first; the node's order between equals), a
     * subagent's own chat included; else the first chat of the list that needs the user.
     */
    private fun oldestRequest(node: NodeState, ui: AppState): String? {
        val asking = node.chats.withIndex()
            .filter { it.value.needsYou && !it.value.fromHelper && it.value.status in REQUESTS }
            .minWithOrNull(compareBy({ it.value.statusSince ?: Long.MAX_VALUE }, { it.index }))
        return (asking?.value ?: listedChats(node, ui).firstOrNull { it.needsYou })?.id
    }

    private fun showSide(tab: SideTab) {
        ui.side.open = true
        ui.side.tab = tab
    }

    private fun moveFocus(by: Int) {
        val focus = regions ?: return
        val order = focus.order(layout, ui)
        if (order.isEmpty()) return
        val at = order.indexOf(focus.current)
        val next = if (at < 0) (if (by > 0) 0 else order.size - 1) else (at + by).mod(order.size)
        // Now, and again through the shell once a closing surface (the palette) gave its focus back.
        focus.focus(order[next])
        focus.pending = order[next]
    }

    private companion object {
        val zoom = setOf(Command.ZOOM_IN, Command.ZOOM_OUT, Command.ZOOM_RESET)

        /** The statuses of a chat that waits on a card the user answers. */
        val REQUESTS = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)

        /** The zoom one 10 % step away, kept to 80 … 200 %. */
        fun zoomed(zoom: Float, steps: Int): Float =
            (((zoom * 10).roundToInt() + steps) / 10f).coerceIn(MikeScales)
    }
}
