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

package dev.androidagent.desktop.env

import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.ThemeMode
import java.io.File
import java.time.ZoneId
import java.util.UUID

/**
 * Everything the app takes from the machine, in one place (ruling 14), so a test or a picture
 * gives fakes. Every time and every "x minutes ago" comes from [clock] and [zone]; every intent
 * id from [newId]. These three defaults are the only place main code reads the system clock,
 * the system time zone or makes a random id.
 *
 * [tempDir] is a folder the app may write scratch files into (a pasted picture before it is
 * staged, say); it is the caller's, and the app never deletes it.
 */
class AppEnvironment(
    val clock: () -> Long = System::currentTimeMillis,
    val zone: ZoneId = ZoneId.systemDefault(),
    val newId: () -> String = { UUID.randomUUID().toString() },
    val platform: Platform,
    val look: SystemLook,
    val notifier: Notifier,
    val prefs: UiPrefsStore,
    val tempDir: File,
    /** What the product around the UI does for it (quit, logs, diagnostics, a terminal sign-in). */
    val control: AppControl = AppControl.None,
) {
    @Volatile var manageChatSync: (() -> Unit)? = null
    @Volatile var requestPhoneChat: ((String) -> Boolean)? = null
    @Volatile var pairedPhone: kotlinx.coroutines.flow.StateFlow<Boolean>? = null
    @Volatile var syncHealth: kotlinx.coroutines.flow.StateFlow<dev.androidagent.problems.SyncHealth>? = null
    @Volatile var toggleLiveLink: ((peerId: String, enabled: Boolean) -> Unit)? = null
    @Volatile var reconnectPeer: ((peerId: String) -> Unit)? = null
    @Volatile var usePhoneCodex: (suspend (String) -> String)? = null
    @Volatile var changeAccess: ((peerId: String) -> Unit)? = null
    @Volatile var unpairPeer: ((peerId: String) -> Unit)? = null
    @Volatile var stopRemoteWork: ((peerId: String) -> Unit)? = null
}

/** The colours to draw: the theme chosen in [prefs], else the system's light or dark, read now. */
fun AppEnvironment.themeMode(prefs: UiPrefs): ThemeMode = when (prefs.theme) {
    ThemeChoice.DARK -> ThemeMode.DARK
    ThemeChoice.LIGHT -> ThemeMode.LIGHT
    ThemeChoice.SYSTEM -> if (look.dark.value) ThemeMode.DARK else ThemeMode.LIGHT
}
