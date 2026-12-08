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


package dev.androidagent.desktop.status

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.app.SurfaceStub
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/** The foot of the list (DESIGN §4.1): account and usage, Settings, the update pill. Below [dev.androidagent.desktop.list.ChatList]. */
@Composable
fun ListFooter(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("ListFooter", StatusTags.listFooter, modifier.fillMaxWidth().height(MikeDimens.listFooter))
}

/** The usage popover ([Surface.UsagePopover]) through the overlay layer. Called whenever a surface is open; draws only its own. */
@Composable
fun StatusSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    if (ui.surface == Surface.UsagePopover) {
        SurfaceStub("StatusSurfaces", StatusTags.statusSurfaces, ShellTags.list, ui::closeSurface, modifier)
    }
}

/**
 * The whole window while the node is not `READY` (ruling 12): starting, failed with its problem,
 * or a phase this version does not know. Nothing else of the shell is drawn.
 */
@Composable
fun NodePhaseScreen(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("NodePhaseScreen", StatusTags.nodePhaseScreen, modifier.fillMaxSize())
}

/** The chat area when no pane is open (DESIGN §8, W10). */
@Composable
fun NoChatScreen(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("NoChatScreen", StatusTags.noChatScreen, modifier.fillMaxSize())
}

/** A notice in the pane above the messages when [chat]'s engine cannot run it (signed out, runtime missing). Draws nothing when all is well. */
@Composable
fun EngineNotice(node: NodeState, chat: ChatState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("EngineNotice", StatusTags.engineNotice(chat.chatId), modifier.fillMaxWidth().height(MikeDimens.chip))
}
