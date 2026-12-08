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


package dev.androidagent.desktop.side

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.app.SurfaceStub
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/**
 * The side area (DESIGN §4.3): Activity, Files, Details of the focused pane's chat. [chat] and
 * [pane] are null when no pane is open, [chat] also until the state arrives. The shell docks it
 * or lays it over the panes; its tab and width are in `ui.side`.
 */
@Composable
fun SideArea(node: NodeState, chat: ChatState?, pane: PaneModel?, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("SideArea", SideTags.sideArea, modifier.fillMaxSize())
}

/** New chat, the place picker (DESIGN §4.4), while `ui.surface` is `Surface.NewChat`. The shell calls it only then. */
@Composable
fun NewChatPicker(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SurfaceStub("NewChatPicker", SideTags.newChatPicker, null, ui::closeSurface, modifier)
}
