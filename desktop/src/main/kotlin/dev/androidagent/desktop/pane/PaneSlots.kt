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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.DrawerButton
import dev.androidagent.desktop.app.FoldedPaneChips
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.app.SurfaceStub
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/**
 * The pane header (DESIGN §4.2): title, place line, run pill, Stop, side-area toggle, ⋯. [chat]
 * is null until the chat's state arrives. It must also draw, at its start, the shell's
 * `DrawerButton` (a narrow window's list button) and, in the focused pane, `FoldedPaneChips`
 * (the panes folded away, DESIGN §3.3), as this stub does: `ShellLayoutTest` clicks them.
 */
@Composable
fun PaneHeader(summary: ChatSummary, chat: ChatState?, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("PaneHeader", PaneTags.header(paneIndex), modifier.fillMaxWidth().height(MikeDimens.paneHeader)) {
        Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalAlignment = Alignment.CenterVertically) {
            DrawerButton(paneIndex = paneIndex, client = client, ui = ui)
            FoldedPaneChips(paneIndex = paneIndex, client = client, ui = ui)
        }
    }
}

/**
 * The states of a pane under its header: loading (while [chat] is null), gone, compacting, the
 * folder gone, the helper banners, the find bar. Draws nothing in the usual state.
 */
@Composable
fun PaneState(summary: ChatSummary, chat: ChatState?, pane: PaneModel, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("PaneState", PaneTags.state(summary.id), modifier.fillMaxWidth().height(MikeDimens.chip))
}

/** The pane menu ([Surface.PaneMenu]) through the overlay layer. Called whenever a surface is open; draws only its own. */
@Composable
fun PaneSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    if (open is Surface.PaneMenu) {
        SurfaceStub("PaneSurfaces", PaneTags.paneSurfaces, ShellTags.pane(open.pane), ui::closeSurface, modifier)
    }
}
