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

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7, filled by task B2). Each signature is fixed: the shell calls
 * it. A slot reads the node through its parameters, sends through `client.perform` with a fresh
 * `env.newId()`, and keeps what is only on the screen in `AppState`.
 */

/** The foot of the list (DESIGN §4.1): account and usage, Settings, the update pill. Below [dev.androidagent.desktop.list.ChatList]. */
@Composable
fun ListFooter(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    Footer(node, client, ui, env, modifier)
}

/** The usage popover ([Surface.UsagePopover]) and the restart dialog through the overlay layer. Called whenever a surface is open; draws only its own. */
@Composable
fun StatusSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    when {
        open == Surface.UsagePopover -> UsagePopover(node, client, ui, env)
        open is Surface.Dialog && open.kind == RestartForUpdateDialog -> RestartDialog(node, client, ui, env)
    }
}

/**
 * The whole window while the node is not `READY` (ruling 12): starting, failed with its problem,
 * or a phase this version does not know. Nothing else of the shell is drawn.
 */
@Composable
fun NodePhaseScreen(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    PhaseScreen(node, client, ui, env, modifier)
}

/** The chat area when no pane is open (DESIGN §8, W10). */
@Composable
fun NoChatScreen(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    NoChat(node, client, ui, env, modifier)
}

/** A notice in the pane above the messages when [chat]'s engine cannot run it (signed out, runtime missing). Draws nothing when all is well. */
@Composable
fun EngineNotice(node: NodeState, chat: ChatState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    EngineNoticeBlock(node, chat, client, env, modifier)
}
