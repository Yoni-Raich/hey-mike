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


package dev.androidagent.desktop.dock

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.ChatState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/** The dock above the composer (DESIGN §4.2): approval, question, panel, limit, queue. Draws nothing when none applies. */
@Composable
fun Dock(chat: ChatState, pane: PaneModel, paneIndex: Int, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("Dock", DockTags.dock(paneIndex), modifier.fillMaxWidth().height(MikeDimens.queueHeader))
}
