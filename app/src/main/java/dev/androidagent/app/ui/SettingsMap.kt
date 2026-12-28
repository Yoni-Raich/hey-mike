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

package dev.androidagent.app.ui
import androidx.compose.ui.graphics.vector.ImageVector
import dev.androidagent.core.SetupChecklist
import dev.androidagent.core.SetupImportance
import dev.androidagent.core.SetupItem
import dev.androidagent.core.SetupRow
import dev.androidagent.core.SetupState

/**
 * The pages of Settings. The hub lists what a person wants to do; the two pages
 * with several things of one kind, permissions and connections, list those. A
 * page with no [parent] is reached from the hub.
 *
 * MODEL and SEND_APPROVALS have no page of their own: a panel shows them alone.
 */
internal enum class SettingsRoute(val title: String, val icon: ImageVector, val parent: SettingsRoute? = null) {
    ACCOUNT("Accounts and usage", PulseIcons.Key),
    MEMORY("Memory", PulseIcons.Brain),
    AUTOMATIONS("Standing rules", PulseIcons.Schedule),

    PERMISSIONS("Permissions", PulseIcons.Phone),
    SCREEN_CONTROL("See and tap the screen", PulseIcons.Visibility, PERMISSIONS),
    FLOATING_CONTROL("Floating Stop button", PulseIcons.FloatingWindow, PERMISSIONS),
    NOTIFICATIONS("Show progress", PulseIcons.Notifications, PERMISSIONS),
    WIRELESS_ADB("Run commands and install apps", PulseIcons.Wifi, PERMISSIONS),
    RULE_ACCESS("Read notifications for rules", PulseIcons.Schedule, PERMISSIONS),
    MICROPHONE("Hear you", PulseIcons.Mic, PERMISSIONS),
    INSTALL_UPDATES("Install app updates", PulseIcons.Download, PERMISSIONS),
    ASSISTANT("Power button assistant", PulseIcons.Assistant, PERMISSIONS),

    PRIVACY("Privacy and approvals", PulseIcons.Shield),

    CONNECTIONS("Connections", PulseIcons.Link),
    ACCOUNT_CONNECTIONS("Account connections", PulseIcons.Key, CONNECTIONS),
    CONNECTED_APPS("Connected apps", PulseIcons.Phone, CONNECTIONS),
    JEV("Jev", PulseIcons.Bolt, CONNECTIONS),

    ABOUT("About and updates", PulseIcons.Info),
    PROBLEMS("Problems", PulseIcons.Error),

    MODEL("Model", PulseIcons.Tune),
    SEND_APPROVALS("Ask before sending", PulseIcons.Shield),
}

/** The page where [this] is fixed. */
internal fun SetupItem.route(): SettingsRoute = when (this) {
    SetupItem.RUNTIME -> SettingsRoute.ABOUT
    SetupItem.ACCOUNT -> SettingsRoute.ACCOUNT
    SetupItem.SCREEN_CONTROL -> SettingsRoute.SCREEN_CONTROL
    SetupItem.FLOATING_CONTROL -> SettingsRoute.FLOATING_CONTROL
    SetupItem.WIRELESS_ADB -> SettingsRoute.WIRELESS_ADB
    SetupItem.NOTIFICATIONS -> SettingsRoute.NOTIFICATIONS
    SetupItem.INSTALL_UPDATES -> SettingsRoute.INSTALL_UPDATES
    SetupItem.MICROPHONE -> SettingsRoute.MICROPHONE
}

/** What is missing, in the words of the thing itself: the engine has no page named after it. */
internal fun SetupItem.missing(): String = when (this) {
    SetupItem.RUNTIME -> "The engine on this phone"
    SetupItem.ACCOUNT -> "An account"
    else -> route().title
}

/** The permissions on one row of the hub: what still blocks Mike first, then how many extras are off. */
internal fun permissionsSummary(rows: List<SetupRow>): Pair<SetupState?, String> {
    val mine = rows.filter { it.item.route().parent == SettingsRoute.PERMISSIONS }
    val open = mine.filter { it.importance == SetupImportance.REQUIRED && it.state != SetupState.DONE }
    val needed = SetupChecklist.outstanding(mine)
    val extras = mine.count { it.importance != SetupImportance.REQUIRED && it.state != SetupState.DONE }
    return when {
        needed > 0 -> {
            val state = if (open.any { it.state == SetupState.BLOCKED }) SetupState.BLOCKED else SetupState.PENDING
            state to if (needed == 1) "1 thing Mike needs is off" else "$needed things Mike needs are off"
        }
        extras > 0 -> null to "Mike can use the phone · $extras optional off"
        else -> null to "Everything is on"
    }
}
