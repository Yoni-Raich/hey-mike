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

import dev.androidagent.desktopapp.windows.StartWithWindows
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Keeps the `Run` value (`StartWithWindows`) in line with `UiPrefs.startWithWindows`. Only when Mike runs from an
 * installed launcher; with none it does nothing. "Off" removes the value only when it names this launcher, so a
 * second Mike (a test build on another root) never takes away the installed one's. Called off the UI thread (it
 * reads and writes the registry); calls must not overlap (the shell makes them from one coroutine).
 */
class StartWithWindowsSync(private val target: StartWithWindows, private val log: Logger) {
    /** At start and at each change of UiPrefs.startWithWindows: make the registry match; a failure is logged and leaves the preference as it is. */
    fun apply(want: Boolean) {
        try {
            if (!target.installed) return
            if (target.isOn() == want) return
            if (!target.set(want)) log.warning("Start with Windows could not be turned ${if (want) "on" else "off"}")
        } catch (e: Exception) {
            log.log(Level.WARNING, "Start with Windows could not be checked", e)
        }
    }
}
