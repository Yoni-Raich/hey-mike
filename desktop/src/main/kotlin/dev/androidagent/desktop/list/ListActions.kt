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

package dev.androidagent.desktop.list

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CreateChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.PinChat
import dev.androidagent.node.RenameChat
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StopChat
import java.util.WeakHashMap

/**
 * What only the list's screen knows beyond `AppState.list`: the filter chip that is on and the
 * row under the pointer. Snapshot state, like `AppState` (ruling 4), so a picture or a test sets
 * it with no clicks: `ui.listView.hovered = SampleIds.DONE`.
 *
 * It lives beside the window's [AppState] ([listView]) because this task may not add fields to
 * `AppState`; the report asks for them there ("Wanted in shared code").
 */
@Stable
class ListView {
    /** The filter chip that is on. */
    var filter: ListFilter by mutableStateOf(ListFilter.All)

    /** The projects the user closed, and those that show all their chats, by section id. */
    var closedProjects: Set<String> by mutableStateOf(emptySet())
    var openProjects: Set<String> by mutableStateOf(emptySet())

    /** The chat whose row is under the pointer, or null. The row's hover look and its buttons follow it. */
    var hovered: String? by mutableStateOf(null)
}

private val views = WeakHashMap<AppState, ListView>()

/** The [ListView] of this window's state; one per [AppState], made on first use. */
val AppState.listView: ListView
    get() = synchronized(views) { views.getOrPut(this) { ListView() } }

/**
 * What the list does, for the rows, the keys and the menus. Every intent gets a fresh id from
 * [env]; the node's answer comes back through the state flow, never read here right after.
 * Call on the UI thread.
 */
class ListActions(val client: NodeClient, val ui: AppState, val env: AppEnvironment) {
    private val app = AppActions(client, ui, env)

    private fun summary(chatId: String): ChatSummary? = client.state.value.chats.firstOrNull { it.id == chatId }

    /** Show the chat in the focused pane (or its own pane); the drawer closes. */
    fun open(chatId: String) {
        ui.openChat(chatId)
        ui.drawerOpen = false
    }

    /** Show the chat in a new pane (Ctrl+Enter, middle click); nothing when three panes are open and none shows it. */
    fun openInNewPane(chatId: String) {
        if (ui.paneOf(chatId) < 0 && !ui.canOpenPane) return
        ui.openChat(chatId, newPane = true)
        ui.drawerOpen = false
    }

    /** Rename in place (F2): the row's title becomes a field holding the title, all selected. */
    fun startRename(chatId: String) {
        val title = summary(chatId)?.title ?: return
        ui.closeSurface()
        ui.list.renaming = chatId
        ui.list.renameText = TextFieldValue(title, TextRange(0, title.length))
    }

    /**
     * Enter in the rename field: one `RenameChat` with the typed text, trimmed. An empty name, or
     * the title unchanged, only leaves.
     */
    fun commitRename() {
        val chatId = ui.list.renaming ?: return
        val text = ui.list.renameText.text.trim()
        leaveRename()
        val current = summary(chatId)?.title ?: return
        if (text.isNotEmpty() && text != current) client.perform(RenameChat(env.newId(), chatId, text))
    }

    /** Esc in the rename field: leave it; nothing is sent. */
    fun leaveRename() {
        ui.list.renaming = null
        ui.list.renameText = TextFieldValue("")
    }

    /** Pin an unpinned chat, unpin a pinned one (P). */
    fun togglePin(chatId: String) {
        val chat = summary(chatId) ?: return
        client.perform(PinChat(env.newId(), chatId, pinned = !chat.pinned))
    }

    /** Mark a read chat unread (U); an unread one is marked seen. */
    fun toggleUnread(chatId: String) {
        val chat = summary(chatId) ?: return
        client.perform(if (chat.unread) MarkSeen(env.newId(), chatId) else MarkUnread(env.newId(), chatId))
    }

    /** Ask before deleting (Del): the delete dialog. */
    fun delete(chatId: String) = app.deleteChat(chatId)

    fun stop(chatId: String) = client.perform(StopChat(env.newId(), chatId))

    /** `Resume` on a held row: the held queue runs, in order. */
    fun resume(chatId: String) = client.perform(ResumeQueue(env.newId(), chatId))

    fun showInFolder(chatId: String) {
        val folder = summary(chatId)?.folder ?: return
        if (!folder.missing) env.platform.showInFolder(folder.path)
    }

    fun copyId(chatId: String) = app.copy(chatId)

    fun markAllRead() = app.markAllRead()

    fun newChat() = app.newChat()

    /** A new chat that works in the project folder at [path], opened at once. */
    fun newChatIn(path: String) = client.perform(CreateChat(env.newId(), folder = path)) { result ->
        (result as? IntentResult.Accepted)?.value?.let(::open)
    }

    fun openRowMenu(chatId: String) = ui.open(Surface.RowMenu(chatId))

    /**
     * Files dropped on the row of [chatId] (DESIGN §4.1): they go to that chat's composer with
     * `StageFiles`, and the chat opens. [paths] are absolute paths on this machine.
     */
    fun onFilesDropped(chatId: String, paths: List<String>) {
        if (paths.isEmpty() || summary(chatId) == null) return
        client.perform(StageFiles(env.newId(), chatId, paths))
        open(chatId)
    }
}
