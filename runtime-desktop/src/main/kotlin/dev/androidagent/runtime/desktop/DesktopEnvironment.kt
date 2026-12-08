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

import dev.androidagent.core.ClaudeEnvScrub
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

    /**
     * The environment of the user's own `claude`, in this order:
     * 1. [inherited], each name once (as in [codex]);
     * 2. when it has `CLAUDECODE` (Mike was started from inside a Claude Code session), `CLAUDECODE` and every
     *    `CLAUDE_CODE_*` name are removed, except `CLAUDE_CODE_GIT_BASH_PATH`, the user's Git Bash on Windows;
     * 3. [extraEnv], each name replacing any other spelling of itself;
     * 4. `DISABLE_AUTOUPDATER=1` and `NO_COLOR=1`, and `CLAUDE_CODE_MAX_RETRIES=2` only when no spelling of it is
     *    set by now;
     * 5. every name [ClaudeEnvScrub.isScrubbed] matches is removed: no sign-in override reaches `claude`, from
     *    anywhere.
     *
     * `HOME`, `USERPROFILE`, `APPDATA`, `CLAUDE_CONFIG_DIR` and every `*_PROXY` name are never set, changed or
     * removed (an [extraEnv] entry for one of them is ignored): `claude` finds the user's own sign-in and
     * configuration exactly as in their terminal. No telemetry name is set. All names match in any spelling.
     */
    fun claude(inherited: Map<String, String>, extraEnv: Map<String, String>): Map<String, String> {
        val result = singleSpelling(inherited)
        if (result.keys.any { it.equals(CLAUDECODE, ignoreCase = true) }) {
            result.keys.removeAll { name ->
                name.equals(CLAUDECODE, ignoreCase = true) ||
                    (name.uppercase(Locale.ROOT).startsWith(CLAUDE_CODE_PREFIX) && !name.equals(GIT_BASH_PATH, ignoreCase = true))
            }
        }
        for ((name, value) in extraEnv) if (!isUsersOwn(name)) put(result, name, value)
        put(result, DISABLE_AUTOUPDATER, "1")
        put(result, NO_COLOR, "1")
        if (result.keys.none { it.equals(MAX_RETRIES, ignoreCase = true) }) result[MAX_RETRIES] = "2"
        result.keys.removeAll { ClaudeEnvScrub.isScrubbed(it) }
        return result
    }

    /** The names that say where the user's own home, settings, sign-in and network are: Mike never sets them. */
    private fun isUsersOwn(name: String): Boolean {
        val upper = name.uppercase(Locale.ROOT)
        return upper in USERS_OWN || upper.endsWith(PROXY_SUFFIX)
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
    private const val CLAUDECODE = "CLAUDECODE"
    private const val CLAUDE_CODE_PREFIX = "CLAUDE_CODE_"

    /** The Windows Git Bash setting, documented at code.claude.com/docs/en/env-vars. */
    private const val GIT_BASH_PATH = "CLAUDE_CODE_GIT_BASH_PATH"
    private const val DISABLE_AUTOUPDATER = "DISABLE_AUTOUPDATER"
    private const val MAX_RETRIES = "CLAUDE_CODE_MAX_RETRIES"
    private val USERS_OWN = setOf("HOME", "USERPROFILE", "APPDATA", "CLAUDE_CONFIG_DIR")
    private const val PROXY_SUFFIX = "_PROXY"
}
