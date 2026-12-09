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

package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.env.AppControl
import dev.androidagent.node.NodeState

/**
 * Quit from the tray or the close button (DESIGN §7): with no chat working, `control.quit()` at once; else the window
 * comes up with plan 2D's quit dialog. Task E12 fills the second branch; until then every request quits at once.
 *
 * @param showWindow brings the window up and to the front.
 */
class QuitFlow(private val control: AppControl, private val ui: AppState, private val showWindow: () -> Unit) {
    /** Called on the UI thread. */
    fun requestQuit(state: NodeState) {
        control.quit()
    }
}
