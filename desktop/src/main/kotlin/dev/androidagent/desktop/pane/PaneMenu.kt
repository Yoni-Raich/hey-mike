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

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuDivider
import dev.androidagent.desktop.components.MenuEntry
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.dock.LimitPlanDialog
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/**
 * The pane menu (⋯ in the header, DESIGN §4.2, the brief's list):
 * Rename · Pin or Unpin · Open in new pane · Find in chat · | · Compact · Usage limit plan · Open folder in Explorer
 * (a folder chat) · Copy chat ID · | · Delete.
 *
 * - Open in new pane opens the palette whose pick opens beside this pane (Ctrl+\); disabled,
 *   saying why, when three panes are open.
 * - Compact works only while the composer allows it (`canCompact`).
 * - Open folder in Explorer is disabled, saying so, when the folder is gone.
 * - Delete is disabled while the chat is in progress, with the reason (the node refuses it then).
 * - Open terminal here is plan 2E's (DESIGN §4.2 lists it; the terminal is not in this plan).
 */
internal fun paneMenuItems(summary: ChatSummary, chat: ChatState?, pane: PaneModel, ui: AppState, actions: PaneActions, strings: MikeStrings): List<MenuEntry> {
    val s = strings.pane
    val core = strings.core
    val items = mutableListOf<MenuEntry>(
        MenuItem(core.rename, onClick = { actions.startRename(pane, summary) }, key = "F2", icon = MikeIcons.edit),
        MenuItem(if (summary.pinned) s.unpin else core.pin, onClick = { actions.togglePin(summary) }, icon = MikeIcons.pin),
        MenuItem(core.openInNewPane, onClick = { actions.openBeside() }, key = "Ctrl \\", enabled = ui.canOpenPane, reason = s.threePanesOpen),
        MenuItem(s.find, onClick = { actions.openFind(pane) }, key = "Ctrl F", icon = MikeIcons.search),
        MenuDivider,
        MenuItem(s.compact, onClick = { actions.compact(chat) }, enabled = chat?.composer?.canCompact == true),
        MenuItem(s.limitPlan, onClick = { ui.open(Surface.Dialog(LimitPlanDialog(summary.id))) }, icon = MikeIcons.clock),
    )
    val folder = summary.folder
    if (folder != null) {
        items += MenuItem(
            core.openFolderInExplorer,
            onClick = { actions.showInFolder(summary) },
            icon = MikeIcons.folder,
            enabled = !folder.missing,
            reason = s.folderIsGone,
        )
    }
    items += MenuItem(core.copyChatId, onClick = { actions.copyId(summary.id) }, icon = MikeIcons.copy)
    items += MenuDivider
    items += MenuItem(
        core.delete,
        onClick = { actions.delete(summary.id) },
        icon = MikeIcons.delete,
        danger = true,
        enabled = !summary.inProgress,
        reason = s.deleteWhileWorking,
    )
    return items
}

/**
 * The open pane menu, under its ⋯ button. A menu whose pane or chat is gone draws nothing (the
 * shell closes the surface with the pane).
 */
@Composable
internal fun PaneMenus(node: NodeState, ui: AppState, actions: PaneActions) {
    val open = ui.surface as? Surface.PaneMenu ?: return
    val pane = ui.panes.getOrNull(open.pane) ?: return
    val summary = node.chats.firstOrNull { it.id == pane.chatId } ?: return
    val strings = LocalStrings.current
    val flow = remember(pane.chatId) { actions.client.chat(pane.chatId) }
    val chat by flow.collectAsState()
    Anchored(PaneTags.menuButton(open.pane), ui::closeSurface) {
        Menu(paneMenuItems(summary, chat, pane, ui, actions, strings), ui::closeSurface, tag = PaneTags.menu)
    }
}
