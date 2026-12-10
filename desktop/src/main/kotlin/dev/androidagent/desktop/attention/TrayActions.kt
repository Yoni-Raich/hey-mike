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

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.QuitDialog
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.ShellLayout
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.node.NodeState

/**
 * What a tray item ([TrayModel.items]) does in the window, for plan 2E's tray. Call [run] on the
 * UI thread, as every change of [ui]. [clock] is `AppEnvironment.clock`. [showWindow] brings the
 * window up and to the front; [quit] ends the app. `Pause notifications for 1 hour` and `Resume
 * notifications` change the preferences (`NotificationPrefs.pausedUntil`), which the planner reads. Nothing here sends an intent by itself: `Stop all…` opens the same confirmation
 * as Ctrl+Shift+., and `Quit Mike` with chats working opens the same question as Ctrl+Q; their
 * buttons act.
 */
class TrayActions(private val ui: AppState, private val clock: () -> Long, private val showWindow: () -> Unit, private val quit: () -> Unit) {
    fun run(item: TrayItem, node: NodeState) {
        when (item) {
            is TrayItem.Chat -> {
                showWindow()
                ui.screen = Screen.Main
                ui.drawerOpen = false
                ui.openChat(item.chatId)
            }
            is TrayItem.Action -> when (item.action) {
                TrayAction.OPEN -> showWindow()
                TrayAction.NEW_CHAT -> {
                    showWindow()
                    ui.screen = Screen.Main
                    ui.open(Surface.NewChat)
                }
                TrayAction.STOP_ALL -> {
                    showWindow()
                    ui.open(Surface.Dialog(StopAllDialog))
                }
                TrayAction.PAUSE_NOTIFICATIONS -> {
                    val notifications = ui.prefs.notifications
                    ui.prefs = ui.prefs.copy(notifications = notifications.copy(pausedUntil = clock() + PAUSE_MILLIS))
                }
                TrayAction.RESUME_NOTIFICATIONS -> {
                    val notifications = ui.prefs.notifications
                    ui.prefs = ui.prefs.copy(notifications = notifications.copy(pausedUntil = null))
                }
                TrayAction.SETTINGS -> {
                    showWindow()
                    ui.screen = Screen.Settings()
                }
                TrayAction.QUIT -> if (node.chats.any { it.inProgress }) {
                    showWindow()
                    ui.open(Surface.Dialog(QuitDialog))
                } else {
                    quit()
                }
            }
            is TrayItem.Header, TrayItem.Separator -> Unit
        }
    }
}

/**
 * The chats the user can see now: those of the panes [layout] shows side by side (not the
 * folded ones), while the main screen is up. The planner's `visibleChats`.
 */
fun visibleChats(ui: AppState, layout: ShellLayout): Set<String> {
    if (ui.screen != Screen.Main) return emptySet()
    return layout.visiblePanes.mapNotNullTo(LinkedHashSet()) { ui.panes.getOrNull(it)?.chatId }
}

/** `Pause notifications for 1 hour` (DESIGN §7). */
const val PAUSE_MILLIS = 60 * 60 * 1000L
