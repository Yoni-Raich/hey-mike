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
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.tray.TrayEntry
import dev.androidagent.desktopapp.tray.TrayPort
import dev.androidagent.node.NodeState
import kotlinx.coroutines.flow.StateFlow

/** What the tray's entries do in the window (task E12's interface; the shell implements it). Called on the UI thread. */
interface TrayActions {
    fun toggleWindow()
    fun showWindow()
    fun openChat(chatId: String)
    fun stopAll()
    fun pauseNotifications()
    fun resumeNotifications()
    fun openSettings()
    fun quit()
}

/**
 * The tray icon, its tooltip and its menu, rebuilt from `TrayModel(state, strings)` on every state. A stub with its
 * final signature: task E12 fills it. Until then nothing is shown in the tray.
 *
 * @param port the system tray.
 * @param lightTaskbar the taskbar is light, so the icon is drawn dark (`WindowsSystemLook.lightTaskbar`).
 * @param strings the UI's strings for the preferences in force (`env.strings(prefs)`).
 * @param actions what an entry does.
 * @param extraEntries `ProductOverrides.extraTrayEntries`, after the menu's own.
 */
class TrayBinding(
    private val port: TrayPort,
    private val lightTaskbar: StateFlow<Boolean>,
    private val strings: (UiPrefs) -> MikeStrings,
    private val actions: TrayActions,
    private val extraEntries: List<TrayEntry> = emptyList(),
) {
    /** Called on the UI thread for each node state. */
    fun update(state: NodeState, ui: AppState) = Unit

    /** Removes the icon; a step of the shutdown, so it must not wait on the UI thread. */
    fun close() = Unit
}
