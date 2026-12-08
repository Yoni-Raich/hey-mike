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

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.app.SurfaceStub
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/**
 * The chat list (DESIGN §4.1): header, filters, sections and rows. The shell gives it the list
 * region, docked or in the drawer, above [dev.androidagent.desktop.status.ListFooter]. Its rows
 * are drawn in the order of [listedChats]. Root tag [ListTags.chatList].
 */
@Composable
fun ChatList(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("ChatList", ListTags.chatList, modifier.fillMaxSize())
}

/**
 * The list's surfaces, drawn through the overlay layer: the row menu ([Surface.RowMenu]) and the
 * list menu ([Surface.ListMenu]), and the dialogs of kinds this group defines. The shell calls it
 * whenever any surface is open; it draws only its own.
 */
@Composable
fun ListSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    if (open is Surface.RowMenu || open == Surface.ListMenu) {
        SurfaceStub("ListSurfaces", ListTags.listSurfaces, ShellTags.list, ui::closeSurface, modifier)
    }
}

/**
 * The top-level chats in the order the list draws them (DESIGN §4.1): Needs you, oldest request
 * first; Working, most recently started first; Pinned by pin order; then the rest, latest activity
 * first. Helpers are not listed. The shell uses it for Ctrl+1…9, Ctrl+PageDown and Ctrl+PageUp,
 * so the list must draw its rows in this order; task B1 may refine it (filters, grouping by
 * project) here, in this one function.
 */
fun listedChats(node: NodeState, ui: AppState): List<ChatSummary> {
    val top = node.chats.filter { it.parentChatId == null }
    val needsYou = top.filter { it.needsYou }.sortedBy { it.statusSince ?: Long.MAX_VALUE }
    val working = top.filter { !it.needsYou && it.inProgress }.sortedByDescending { it.statusSince ?: Long.MIN_VALUE }
    val pinned = top.filter { !it.needsYou && !it.inProgress && it.pinned }.sortedBy { it.pinOrder }
    val rest = top.filter { !it.needsYou && !it.inProgress && !it.pinned }.sortedByDescending { it.lastActivityAt }
    return needsYou + working + pinned + rest
}
