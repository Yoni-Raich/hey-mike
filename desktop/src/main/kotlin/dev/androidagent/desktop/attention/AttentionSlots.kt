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


package dev.androidagent.desktop.attention

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.NodeState

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/** The window title (DESIGN §3.1): `Mike` when nothing waits, `Mike — 2 need you` when something does. */
fun windowTitle(node: NodeState, strings: MikeStrings): String = strings.core.appName

/** What a notification says and when (DESIGN §7), as pure logic (ruling 14). Task B13 gives it its members. */
class NotificationPlanner

/** The tray icon's state and menu (DESIGN §7), as a model; showing it is plan 2E. Task B13 gives it its members. */
class TrayModel

/** The live regions a screen reader hears (DESIGN §12): new needs, finished turns. Draws nothing visible. */
@Composable
fun Announcer(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment, modifier: Modifier = Modifier) {
    Box(modifier.testTag(AttentionTags.announcer))
}
