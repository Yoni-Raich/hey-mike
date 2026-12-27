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


package dev.androidagent.desktop.pane

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.FindModel
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.composer.cancelEdit
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.side.sideScreen
import dev.androidagent.desktop.side.stopIntent
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Compact
import dev.androidagent.node.HelperView
import dev.androidagent.node.PinChat
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.StopChat
import java.util.WeakHashMap

/**
 * What only the pane's screen knows beyond [PaneModel]: the title being renamed in the header,
 * and the find bar's focus. Snapshot state (ruling 4), so a picture or a test sets it with no
 * clicks: `pane.screen.renaming = true`. One per [PaneModel], made on first use ([screen]).
 *
 * It lives beside the pane model because this task may not add fields to `PaneModel`; the
 * report asks for them there ("Wanted in shared code").
 */
@Stable
class PaneScreen {
    /** The header's title is a field holding [renameText]. */
    var renaming: Boolean by mutableStateOf(false)
    var renameText: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** Goes up each time the find bar's field should take the focus (Ctrl+F, the menu's Find). */
    var findFocus: Long by mutableLongStateOf(0L)

    /**
     * Where the focus was before the find bar took it, given back when the bar closes. Not
     * snapshot state: the UI thread writes and reads it, in the same frame's handlers.
     */
    internal var findReturn: FocusTargetModifierNode? = null
}

private val screens = WeakHashMap<PaneModel, PaneScreen>()

/** The [PaneScreen] of this pane; one per [PaneModel], made on first use. Guarded by its own lock. */
val PaneModel.screen: PaneScreen
    get() = synchronized(screens) { screens.getOrPut(this) { PaneScreen() } }

/**
 * What the pane header and the pane's states do. Every intent gets a fresh id from [env] and is
 * sent through [client]; the node's answer comes back through the state flow, never read here
 * right after. Nothing is sent for a chat that is gone. Call on the UI thread.
 */
class PaneActions(val client: NodeClient, val ui: AppState, val env: AppEnvironment) {
    private val app = AppActions(client, ui, env)

    private fun exists(chatId: String): Boolean = client.state.value.chats.any { it.id == chatId }

    /**
     * Stop (the header's button, Ctrl+.): one `StopChat`, only while [chat]'s composer says it
     * may (`canStop`, never the run view). False when nothing was sent.
     */
    fun stop(chat: ChatState?): Boolean {
        if (chat == null || chat.gone || !chat.composer.canStop || !exists(chat.chatId)) return false
        client.perform(StopChat(env.newId(), chat.chatId))
        return true
    }

    /**
     * Esc in a pane (DESIGN §5.4): with no surface open, an empty composer and a chat that may be
     * stopped, the first Esc arms the stop (`PaneModel.escArmedAt`, which shows "Press Esc again
     * to stop"); a second within [ESC_WINDOW_MILLIS] sends `StopChat`. True when the Esc was
     * used; false when it is not for the stop, so the caller lets it go on (and an armed stop is
     * forgotten). While an earlier message is edited, Esc leaves the edit first. The composer calls this for `Command.STOP_BY_ESCAPE`.
     */
    fun escape(pane: PaneModel, chat: ChatState?): Boolean {
        val edit = pane.editing
        if (ui.surface == null && edit != null && !edit.sending) {
            pane.escArmedAt = null
            cancelEdit(pane)
            return true
        }
        val stoppable = ui.surface == null && pane.composer.text.isEmpty() &&
            chat != null && !chat.gone && chat.composer.canStop && exists(chat.chatId)
        if (!stoppable) {
            pane.escArmedAt = null
            return false
        }
        val now = env.clock()
        if (escArmed(pane, now)) {
            pane.escArmedAt = null
            stop(chat)
        } else {
            pane.escArmedAt = now
        }
        return true
    }

    /** For an `onKeyEvent`: a plain Esc key press goes to [escape]. */
    fun handleEscape(event: KeyEvent, pane: PaneModel, chat: ChatState?): Boolean {
        if (event.type != KeyEventType.KeyDown || event.key != Key.Escape) return false
        if (event.isCtrlPressed || event.isAltPressed || event.isShiftPressed) return false
        return escape(pane, chat)
    }

    /** The first Esc was pressed less than [ESC_WINDOW_MILLIS] before [now]. */
    fun escArmed(pane: PaneModel, now: Long = env.clock()): Boolean {
        val at = pane.escArmedAt ?: return false
        return now - at in 0 until ESC_WINDOW_MILLIS
    }

    /** Rename in place (F2, a double click, the menu): the title becomes a field holding it, all selected. */
    fun startRename(pane: PaneModel, summary: ChatSummary) {
        if (!exists(summary.id)) return
        if ((ui.surface as? Surface.PaneMenu) != null) ui.closeSurface()
        pane.screen.renameText = TextFieldValue(summary.title, TextRange(0, summary.title.length))
        pane.screen.renaming = true
    }

    /** Enter (or the focus leaving): one `RenameChat` with the typed title, trimmed; an empty or unchanged one only leaves. */
    fun commitRename(pane: PaneModel) {
        val screen = pane.screen
        if (!screen.renaming) return
        val text = screen.renameText.text.trim()
        cancelRename(pane)
        val current = client.state.value.chats.firstOrNull { it.id == pane.chatId }?.title ?: return
        if (text.isNotEmpty() && text != current) client.perform(RenameChat(env.newId(), pane.chatId, text))
    }

    /** Esc in the rename field: leave it, nothing is sent. */
    fun cancelRename(pane: PaneModel) {
        pane.screen.renaming = false
        pane.screen.renameText = TextFieldValue("")
    }

    fun togglePin(summary: ChatSummary) {
        if (!exists(summary.id)) return
        client.perform(PinChat(env.newId(), summary.id, pinned = !summary.pinned))
    }

    /** `Compact`, while the composer allows it. */
    fun compact(chat: ChatState?) {
        if (chat == null || chat.gone || !chat.composer.canCompact || !exists(chat.chatId)) return
        client.perform(Compact(env.newId(), chat.chatId))
    }

    fun delete(chatId: String) {
        if (exists(chatId)) app.deleteChat(chatId)
    }

    fun copyId(chatId: String) = app.copy(chatId)

    fun showInFolder(summary: ChatSummary) {
        val folder = summary.folder ?: return
        if (!folder.missing) env.platform.showInFolder(folder.path)
    }

    /** The split button and the menu's Open in new pane: the palette, whose pick opens in a new pane (Ctrl+\). */
    fun openBeside() {
        if (ui.canOpenPane) ui.open(Surface.Palette(newPane = true))
    }

    /** The run pill: the side area's Activity tab. */
    fun showActivity() = showSide(SideTab.ACTIVITY)

    /** The place line's folder: the side area's Files tab. */
    fun showFiles() = showSide(SideTab.FILES)

    private fun showSide(tab: SideTab) {
        ui.side.open = true
        ui.side.tab = tab
    }

    /**
     * `Choose a new folder` (DESIGN §8): the folder dialog, then `SetChatFolder` with the folder
     * picked. Nothing when the dialog is closed with no choice, when the composer does not allow
     * a change (`canChangeFolder`), or when the chat is gone by then. Suspends for the dialog.
     */
    suspend fun chooseFolder(summary: ChatSummary, chat: ChatState?) {
        if (chat == null || chat.gone || !chat.composer.canChangeFolder) return
        val start = summary.folder?.path?.let(::parentOf)
        val picked = env.platform.pickFolder(start) ?: return
        if (!exists(summary.id)) return
        client.perform(SetChatFolder(env.newId(), summary.id, picked))
    }

    /** A subagent row's Stop: ends its own chat's run, or its wait for a usage limit. */
    fun stopHelper(helper: HelperView) {
        if (helper.chatId?.let(::exists) == true) helper.stopIntent(env.newId())?.let(client::perform)
    }

    /** `Show all`: the side area's Subagents tab, on this chat's. */
    fun showSubagents() {
        ui.sideScreen.allSubagents = false
        showSide(SideTab.SUBAGENTS)
    }

    /** Open the chat of [chatId] in this pane's place (a helper card, the parent banner). */
    fun open(chatId: String) {
        if (exists(chatId)) ui.openChat(chatId)
    }

    // ---- Find (DESIGN §5.9) ----

    /** Ctrl+F or the menu's Find: the bar opens (or stays) and its field takes the focus, its text all selected. */
    fun openFind(pane: PaneModel) {
        val find = pane.find ?: FindModel().also { pane.find = it }
        find.query = find.query.copy(selection = TextRange(0, find.query.text.length))
        pane.screen.findFocus++
    }

    /** F3 (+1) and Shift+F3 (-1): the next or previous of [count] matches, wrapping. */
    fun stepFind(pane: PaneModel, count: Int, by: Int) {
        val find = pane.find ?: return
        if (count <= 0) return
        find.current = (find.current.mod(count) + by).mod(count)
    }

    /** Esc or the bar's close: the bar goes, and the focus goes back to where it was. */
    fun closeFind(pane: PaneModel) {
        pane.find = null
        val back = pane.screen.findReturn
        pane.screen.findReturn = null
        if (back != null && back.node.isAttached) runCatching { back.requestFocus() }
    }

    companion object {
        /** Two Esc presses this close stop the chat (DESIGN §5.4). */
        const val ESC_WINDOW_MILLIS = 1_500L

        /** The folder holding [path] (either slash), or null for a root or a bare name. */
        internal fun parentOf(path: String): String? {
            val cut = path.trimEnd('\\', '/').lastIndexOfAny(charArrayOf('\\', '/'))
            return if (cut <= 0) null else path.substring(0, cut).let { if (it.endsWith(':')) "$it\\" else it }
        }
    }
}
