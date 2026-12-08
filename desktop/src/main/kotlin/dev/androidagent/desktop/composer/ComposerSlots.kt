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


package dev.androidagent.desktop.composer

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.node.ChatState
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/**
 * The composer (DESIGN §4.2): attachments, the field, Steer or Queue, Stop, Send, and [chips]
 * (the shell passes [dev.androidagent.desktop.chips.ComposerChips]). The text lives in
 * `pane.composer`. Its field carries [ComposerTags.field]: a letter typed there is the field's,
 * never a key command (`KeyRouterTest`).
 */
@Composable
fun Composer(node: NodeState, chat: ChatState, pane: PaneModel, paneIndex: Int, chips: @Composable () -> Unit, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("Composer", ComposerTags.composer(paneIndex), modifier.fillMaxWidth()) {
        MikeTextField(
            value = pane.composer,
            onValueChange = { pane.composer = it },
            placeholder = LocalStrings.current.core.send,
            modifier = Modifier.fillMaxWidth().testTag(ComposerTags.field(paneIndex)),
        )
        chips()
    }
}
