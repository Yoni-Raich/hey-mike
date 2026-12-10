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

package dev.androidagent.desktopapp.node

import dev.androidagent.node.local.EngineSettingsFolders
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.util.TreeMap

/**
 * Every place the engines of this computer read their own settings from, for `NodePlatform.engineSettings`: the
 * node refuses a project folder that is, lies in or holds one of them. Only paths are built here; nothing is read,
 * listed or created.
 *
 * - [EngineSettingsFolders.standard] for each home the engines may use (Java's `user.home` and `USERPROFILE`, which
 *   Claude Code and Codex read on Windows): `CODEX_HOME`, `CLAUDE_CONFIG_DIR`, `<home>\.codex`, `<home>\.claude`,
 *   `<home>\.claude.json`. The chat host of Codex runs on the user's own Codex home, so these cover it.
 * - `<home>\.agents`: Codex reads the user's skills from `$HOME/.agents/skills`.
 * - Mike's own Codex home and its saved sign-ins (`DesktopPaths.codexHome`, `codexAccounts`): the account host runs
 *   Codex there, and they lie outside the store's folder that the node already protects.
 * - `<ProgramFiles>\ClaudeCode`: Claude Code's managed settings and managed `CLAUDE.md` on Windows.
 */
object DesktopEngineSettings {
    fun folders(environment: Map<String, String>, userHome: String?, paths: DesktopPaths): List<File> {
        // One name per variable whatever its letter case, as Windows has it.
        val env = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER).apply { putAll(environment) }
        val homes = listOfNotNull(userHome, env["USERPROFILE"])
            .filter { it.isNotBlank() }
            .map(::File)
            .filter { it.isAbsolute }
            .distinct()
        return buildList {
            addAll(EngineSettingsFolders.standard(env, null))
            for (home in homes) {
                addAll(EngineSettingsFolders.standard(emptyMap(), home))
                add(File(home, AGENTS))
            }
            add(paths.codexHome)
            add(paths.codexAccounts)
            env["ProgramFiles"]?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute }?.let { add(File(it, CLAUDE_MANAGED)) }
        }.distinct()
    }

    private const val AGENTS = ".agents"
    private const val CLAUDE_MANAGED = "ClaudeCode"
}
