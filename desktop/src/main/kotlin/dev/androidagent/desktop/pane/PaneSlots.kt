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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.language
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task B4). Each signature is fixed: the shell calls it. `act` in the
 * brief is the three parameters `client`, `ui`, `env`; the bodies make [PaneActions] from them.
 */

/**
 * The pane header (DESIGN §4.2): title, place line, run pill, Stop, side-area toggle, split, ⋯.
 * [chat] is null until the chat's state arrives. It draws, at its start, the shell's
 * `DrawerButton` (a narrow window's list button) and, in the focused pane, `FoldedPaneChips`
 * (the panes folded away, DESIGN §3.3): `ShellLayoutTest` clicks them. It takes the pane keys the
 * key router offers (Ctrl+., Ctrl+F, F3, Shift+F3, F2). See [HeaderView].
 */
@Composable
fun PaneHeader(summary: ChatSummary, chat: ChatState?, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    HeaderView(summary, chat, pane, paneIndex, client, ui, env, modifier.testTag(PaneTags.header(paneIndex)))
}

/**
 * The states of a pane under its header, in this order: gone (P25), else loading while [chat]
 * is null or being read (P24), else: not started (N03), the parent banner of a helper chat and
 * the helper cards of a parent (P29), the folder gone block (P32), the compacting banner (P30).
 * The find bar (P28) floats over the messages at the pane's top end, taking no room. Draws
 * nothing in the usual state. It is drawn above the messages that follow it (`zIndex`), so the
 * find bar lies over them.
 *
 * Wiring (task N03 of the side area): the branch `summary.blank` below draws a minimal
 * "Not started" today; it is where `BlankChatPane` of the `side` group goes.
 */
@Composable
fun PaneState(summary: ChatSummary, chat: ChatState?, pane: PaneModel, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val actions = remember(client, ui, env) { PaneActions(client, ui, env) }
    val paneIndex = ui.panes.indexOf(pane)
    Column(modifier.fillMaxWidth().zIndex(1f).testTag(PaneTags.state(summary.id))) {
        when {
            chat?.gone == true -> GoneState(summary.id)
            chat == null || chat.loading -> LoadingLines(summary.id)
            else -> ReadyStates(summary, chat, client, ui, env, actions)
        }
        val find = pane.find
        if (find != null && paneIndex >= 0 && chat != null && !chat.gone) {
            // No room of its own: the bar hangs below this line, over the messages (mockup 14 `.find`).
            Box(Modifier.fillMaxWidth().height(0.dp).wrapContentHeight(Alignment.Top, unbounded = true)) {
                FindBar(
                    find, chat.messages, pane, paneIndex, actions,
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = MikeDimens.space8, end = MikeDimens.space16),
                )
            }
        }
    }
}

@Composable
private fun ReadyStates(summary: ChatSummary, chat: ChatState, client: NodeClient, ui: AppState, env: AppEnvironment, actions: PaneActions) {
    if (summary.blank) {
        // N03: the side group's BlankChatPane replaces this line when the slots are wired together.
        BlankState(summary.id)
    }
    val parentId = summary.parentChatId
    if (parentId != null) {
        val node by client.state.collectAsState()
        ParentBanner(summary, node.chats.firstOrNull { it.id == parentId }, actions)
    }
    if (chat.helpers.isNotEmpty()) HelperCards(chat.helpers, actions)
    if (summary.folder?.missing == true || chat.composer.blocked == ComposerBlock.FOLDER_MISSING) {
        FolderGoneCard(summary, chat, actions)
    }
    val since = chat.compactingSince
    if (since != null) {
        val now = rememberNow(env, ticking = true)
        val formats = remember(env, ui.prefs) { Formats(env.language(ui.prefs), env.zone) }
        CompactingBanner(summary.id, formats.elapsed(now - since))
    }
}

/** The pane menu ([Surface.PaneMenu]) through the overlay layer, under its ⋯ button. Called whenever a surface is open; draws only its own. */
@Composable
fun PaneSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    if (ui.surface !is Surface.PaneMenu) return
    val actions = remember(client, ui, env) { PaneActions(client, ui, env) }
    PaneMenus(node, ui, actions)
}
