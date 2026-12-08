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
package dev.androidagent.runtime.desktop

import java.io.File
import java.util.Locale

/**
 * The environments of the engine processes Mike starts on a computer. Windows treats environment names that differ
 * only in letter case as one name, so every rule here matches names in any spelling, and a result never holds two
 * names that differ only in case.
 */
object DesktopEnvironment {
    /**
     * The environment of Mike's Codex process: [inherited] with `CODEX_SANDBOX` removed and `NO_COLOR=1`, in any
     * spelling. When [codexHome] is not null, `CODEX_HOME` is its absolute path. [codexHome] null: the user's own
     * Codex home, whatever their environment says (a `CODEX_HOME` there is kept). Nothing else changes, except that
     * names in [inherited] that differ only in case are kept once (the all-capitals spelling, else the first).
     */
    fun codex(inherited: Map<String, String>, codexHome: File?): Map<String, String> {
        val result = singleSpelling(inherited)
        result.keys.removeAll { it.equals(CODEX_SANDBOX, ignoreCase = true) }
        put(result, NO_COLOR, "1")
        if (codexHome != null) put(result, CODEX_HOME, codexHome.absolutePath)
        return result
    }

    /** Sets [name] to [value], replacing the name in any spelling. */
    private fun put(environment: MutableMap<String, String>, name: String, value: String) {
        environment.keys.removeAll { it.equals(name, ignoreCase = true) }
        environment[name] = value
    }

    /** [environment] with one entry per name ignoring case: the all-capitals spelling when there is one, else the first. */
    private fun singleSpelling(environment: Map<String, String>): LinkedHashMap<String, String> {
        val chosen = LinkedHashMap<String, String>()
        for (name in environment.keys) {
            val key = name.uppercase(Locale.ROOT)
            val earlier = chosen[key]
            if (earlier == null || (name == key && earlier != key)) chosen[key] = name
        }
        val result = LinkedHashMap<String, String>()
        for (name in environment.keys) if (chosen[name.uppercase(Locale.ROOT)] == name) result[name] = environment.getValue(name)
        return result
    }

    private const val CODEX_SANDBOX = "CODEX_SANDBOX"
    private const val CODEX_HOME = "CODEX_HOME"
    private const val NO_COLOR = "NO_COLOR"
}
