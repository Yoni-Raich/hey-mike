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


package dev.androidagent.desktop.chips

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.PaneModel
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

/** The chips under the composer's field (DESIGN §4.2): model and effort, permission, plan mode, folder. */
@Composable
fun ComposerChips(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("ComposerChips", ChipsTags.chips(paneIndex), modifier.fillMaxWidth().height(MikeDimens.chip))
}

/**
 * The model, permission and slash menus ([Surface.ModelMenu], [Surface.PermissionMenu],
 * [Surface.SlashMenu]) through the overlay layer. Called whenever a surface is open; draws only its own.
 */
@Composable
fun ChipSurfaces(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val open = ui.surface
    if (open is Surface.ModelMenu || open is Surface.PermissionMenu || open is Surface.SlashMenu) {
        SurfaceStub("ChipSurfaces", ChipsTags.chipSurfaces, ShellTags.pane((open as Surface.PaneSurface).pane), ui::closeSurface, modifier)
    }
}
