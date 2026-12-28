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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuDivider
import dev.androidagent.desktop.components.MenuEntry
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/**
 * The row menu (DESIGN §4.1, mockup 04-C), for [chat]:
 * Open · Open in new pane · | · Rename · Pin or Unpin · Mark unread (Mark read when unread) ·
 * Open folder in Explorer (a folder chat) · Copy chat ID · Stop (a working chat) · | · Delete.
 *
 * - Stop shows while the chat is in progress, and works only when the chat's composer says it
 *   may ([state]'s `canStop`, constraints: what the user may do comes from `ComposerState`).
 * - Delete is disabled while the chat is in progress, with the reason as its tooltip (the node
 *   refuses it then, `BUSY`).
 * - Open in new pane is disabled with its reason when three panes are open and none shows it.
 * - Open folder in Explorer is disabled, saying so, when the folder is missing.
 */
internal fun rowMenuItems(chat: ChatSummary, state: ChatState?, ui: AppState, actions: ListActions, strings: MikeStrings): List<MenuEntry> {
    val s = strings.list
    val core = strings.core
    val id = chat.id
    val items = mutableListOf<MenuEntry>(
        MenuItem(core.open, onClick = { actions.open(id) }, key = "Enter"),
        MenuItem(
            core.openInNewPane,
            onClick = { actions.openInNewPane(id) },
            key = "Ctrl Enter",
            enabled = ui.paneOf(id) >= 0 || ui.canOpenPane,
            reason = s.threePanesOpen,
        ),
        MenuDivider,
        MenuItem(core.rename, onClick = { actions.startRename(id) }, key = "F2", icon = MikeIcons.edit),
        MenuItem(if (chat.pinned) s.unpin else core.pin, onClick = { actions.togglePin(id) }, key = "P", icon = MikeIcons.pin),
        MenuItem(if (chat.unread) s.markRead else s.markUnread, onClick = { actions.toggleUnread(id) }, key = "U"),
    )
    val folder = chat.folder
    if (folder != null) {
        items += MenuItem(
            core.openFolderInExplorer,
            onClick = { actions.showInFolder(id) },
            icon = MikeIcons.folder,
            enabled = !folder.missing,
            reason = s.folderMissing,
        )
    }
    items += MenuItem(core.copyChatId, onClick = { actions.copyId(id) }, icon = MikeIcons.copy)
    if (chat.inProgress) {
        items += MenuItem(core.stop, onClick = { actions.stop(id) }, icon = MikeIcons.stop, enabled = state?.composer?.canStop == true)
    }
    items += MenuDivider
    items += MenuItem(
        core.delete,
        onClick = { actions.delete(id) },
        key = "Del",
        icon = MikeIcons.delete,
        danger = true,
        enabled = !chat.inProgress,
        reason = s.deleteWhileWorking,
    )
    return items
}

/** The list menu (⋯ in the header, mockup 04-B): Group by project and Show helpers, checked when on; Mark all read. */
internal fun listMenuItems(chats: List<ChatSummary>, ui: AppState, actions: ListActions, strings: MikeStrings): List<MenuEntry> {
    val s = strings.list
    val grouped = ui.prefs.groupProjects(chats)
    return listOf(
        MenuItem(s.groupByProject, onClick = {
            ui.prefs = ui.prefs.copy(groupByProject = !grouped, preferDates = grouped)
        }, checked = grouped),
        MenuItem(s.showHelpers, onClick = { ui.prefs = ui.prefs.copy(showHelpers = !ui.prefs.showHelpers) }, checked = ui.prefs.showHelpers),
        MenuDivider,
        MenuItem(s.markAllRead, onClick = { actions.markAllRead() }, enabled = chats.any { it.unread }),
    )
}

/**
 * What [ListSurfaces] draws for the open surface: the row menu beside its row, the list menu
 * under its button, the projects menu under its chip. A row menu whose chat is gone draws
 * nothing (the shell closes it, `AppState.chatGone`).
 */
@Composable
internal fun ListMenus(node: NodeState, ui: AppState, actions: ListActions) {
    val strings = LocalStrings.current
    when (val open = ui.surface) {
        is Surface.RowMenu -> {
            val chat = node.chats.firstOrNull { it.id == open.chatId } ?: return
            val flow = remember(chat.id) { actions.client.chat(chat.id) }
            val state by flow.collectAsState()
            Anchored(ListTags.chatRow(chat.id), ui::closeSurface) {
                Menu(rowMenuItems(chat, state, ui, actions, strings), ui::closeSurface, tag = ListTags.rowMenu)
            }
        }
        Surface.ListMenu -> Anchored(ListTags.listMenuButton, ui::closeSurface) {
            Menu(listMenuItems(node.chats, ui, actions, strings), ui::closeSurface, tag = ListTags.listMenu)
        }
        Surface.ProjectsMenu -> {
            val view = ui.listView
            Anchored(ListTags.filterProjects, ui::closeSurface) {
                Menu(projectsMenuItems(node.chats, view.filter, strings, node.sharedProjects, node.recentFolders) { view.filter = it }, ui::closeSurface, tag = ListTags.projectsMenu)
            }
        }
        else -> Unit
    }
}
