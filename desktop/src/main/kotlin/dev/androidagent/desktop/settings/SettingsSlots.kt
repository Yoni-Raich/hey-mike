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


package dev.androidagent.desktop.settings

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.node.NodeState

/**
 * The brief's name for a page of Settings: the type is `SettingsSection` of task A6 (the nine
 * pages of ruling 13), and this name stands for it.
 */
typealias SettingsTab = SettingsSection

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/** Settings (DESIGN §4.6), the whole window while `ui.screen` is `Screen.Settings`, on [page]. Esc goes back to the chats (the shell). */
@Composable
fun SettingsScreen(node: NodeState, page: SettingsTab, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    SlotStub("SettingsScreen: " + page.name, SettingsTags.settingsScreen, modifier.fillMaxSize())
}
