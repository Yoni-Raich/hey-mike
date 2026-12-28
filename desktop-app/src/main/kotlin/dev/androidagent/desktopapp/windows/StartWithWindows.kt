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
package dev.androidagent.desktopapp.windows

import java.io.File

/**
 * The value `HeyMike` under `HKCU\…\Run` (plan ruling 14): on, it holds `"<Mike.exe>" --background`; off, it is
 * removed. Only that one value is ever written or removed. [launcher] is the installed `Mike.exe`, or null when Mike
 * does not run from an installed launcher.
 */
class StartWithWindows(private val registry: UserRegistry, private val launcher: () -> File?) {
    /** Mike runs from an installed launcher, so there is a program for the value to name. */
    val installed: Boolean get() = launcher() != null

    /** The value exists and names this launcher (letter case ignored). False when anything cannot be read. */
    fun isOn(): Boolean {
        val exe = launcher() ?: return false
        val value = runCatching { registry.readString(KEY, VALUE) }.getOrNull() ?: return false
        val named = namedExe(value) ?: return false
        return named.equals(exe.absolutePath, ignoreCase = true)
    }

    /** False when there is no launcher (not installed) or the write failed. Never touches another value. */
    fun set(on: Boolean): Boolean {
        val exe = launcher() ?: return false
        return try {
            if (on) registry.writeString(KEY, VALUE, command(exe)) else registry.delete(KEY, VALUE)
            true
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        const val KEY = "Software\\Microsoft\\Windows\\CurrentVersion\\Run"
        const val VALUE = "HeyMike"

        /** `"<absolute exe>" --background`. A path holding `"` (impossible on Windows) is refused. */
        fun command(exe: File): String {
            val path = exe.absolutePath
            require('"' !in path) { "A launcher path cannot hold a double quote." }
            return "\"" + path + "\" --background"
        }

        /** The program a Run value starts: the quoted first part, else the text up to the first space. */
        private fun namedExe(value: String): String? {
            val text = value.trim()
            if (text.isEmpty()) return null
            if (text.startsWith('"')) {
                val end = text.indexOf('"', 1)
                return if (end > 1) text.substring(1, end) else null
            }
            return text.substringBefore(' ')
        }
    }
}
