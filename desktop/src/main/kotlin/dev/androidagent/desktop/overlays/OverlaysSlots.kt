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


package dev.androidagent.desktop.overlays

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task B12). Each signature is fixed: the shell calls it. `act` in the
 * brief is the three parameters `client`, `ui`, `env`.
 */

/**
 * The command palette (DESIGN §4.7), while `ui.surface` is a `Surface.Palette`. The shell calls it
 * only then. Drawn through the overlay layer; [modifier] is not used (the surface places itself).
 */
@Composable
fun Palette(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    val palette = ui.surface as? Surface.Palette ?: return
    PaletteSurface(node, client, ui, env, palette)
}

/** The keyboard map (F1), while `ui.surface` is `Surface.KeyMapSheet`. The shell calls it only then. */
@Composable
fun KeyMapSheet(client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    if (ui.surface != Surface.KeyMapSheet) return
    KeyMapSurface(ui)
}

/**
 * The shell's dialogs (DESIGN §4.8): `DeleteChatDialog`, `StopAllDialog`, `QuitDialog`, and this
 * group's [RestartToUpdateDialog]. Called whenever a surface is open; draws only these kinds.
 */
@Composable
fun Dialogs(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    OverlayDialogs(node, client, ui, env)
}
