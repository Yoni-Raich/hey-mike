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

/** The usage popover ([Surface.UsagePopover]) through the overlay layer. Called whenever a surface is open; draws only its own. The restart dialog is the overlays group's `RestartToUpdateDialog`. */
@Composable
fun StatusSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    if (ui.surface == Surface.UsagePopover) UsagePopover(node, client, ui, env)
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

/**
 * A notice in the pane when [chat]'s engine cannot run it (signed out, runtime missing), above the
 * messages; the signed-out card stands in the composer's place instead ([engineNoticeReplacesComposer]).
 * Draws nothing when all is well.
 */
@Composable
fun EngineNotice(node: NodeState, chat: ChatState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    EngineNoticeBlock(node, chat, client, env, modifier)
}

/**
 * The chat's engine is signed out (DESIGN §8): the shell hides the composer and draws [EngineNotice]
 * in its place, so the card and the composer never say the same thing twice.
 */
fun engineNoticeReplacesComposer(node: NodeState, chat: ChatState): Boolean = noticeFor(node, chat) is Notice.SignedOut
