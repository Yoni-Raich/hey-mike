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

import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** The shape of `DesktopClaudeHost.startChat`: chat id, working folder, files by name, environment, arguments. */
internal typealias ClaudeStartChat =
    suspend (String, String, Map<String, String>, Map<String, String>, (Map<String, String>) -> List<String>) -> Process

/**
 * What a Claude chat at ASK adds to the engine's own start: one more file in Mike's chat folder ([FILE]) and
 * `--settings <that file>` after the engine's arguments.
 *
 * At ASK Claude Code runs `acceptEdits`, which accepts file edits and a few file commands (`cp`, `mv`, `sed`, ...) in
 * the project folder without asking. Claude Code itself still asks before writes to its protected paths (`.claude`,
 * `.git`, ...), but not before a write to `.mcp.json`, nor to Codex's `.codex` or `.agents`; and `claude -p` runs a
 * project's hooks and connects its `.mcp.json` servers at the next start without asking. These `permissions.ask`
 * rules make each such write come to Mike as a `can_use_tool` request, so the user sees a card first. Ask rules
 * are checked before the permission mode, and lists in `--settings` merge with the user's own settings files, so
 * nothing of the user's is replaced and no file of theirs is written.
 *
 * At FULL (`bypassPermissions`) nothing is added: an ask rule would ask even there. A start whose level cannot be
 * read from its arguments is taken as ASK.
 */
internal object ClaudeAskSettings {
    /** The file's name in Mike's chat folder (`DesktopPaths.claudeChat`). */
    const val FILE = "ask-settings.json"

    private const val MODE_FLAG = "--permission-mode"
    private const val SETTINGS_FLAG = "--settings"

    /** The names an engine loads as settings or runs from a project folder, as rule patterns. */
    private val SETTINGS_FILES = listOf(".mcp.json", ".claude", ".codex", ".agents")

    /**
     * `Edit(...)` covers Claude Code's Edit, Write and NotebookEdit tools; in an ask rule a bare name, or a folder
     * name followed by a slash and two stars, matches at any depth under the working folder. `Bash(...)` and `PowerShell(...)` catch a shell command that
     * names one of them (the `cp`, `mv`, `sed` and redirections `acceptEdits` would accept).
     */
    val RULES: List<String> = buildList {
        add("Edit(.mcp.json)")
        add("Edit(.claude/**)")
        add("Edit(.codex/**)")
        add("Edit(.agents/**)")
        for (shell in listOf("Bash", "PowerShell")) {
            for (name in SETTINGS_FILES) add("$shell(*$name*)")
        }
    }

    /** `{"permissions":{"ask":[...]}}` and nothing else. */
    val TEXT: String = buildJsonObject {
        put("permissions", buildJsonObject {
            put("ask", buildJsonArray { RULES.forEach { add(it) } })
        })
    }.toString()

    /** [start] with [FILE] written for every chat and passed with `--settings` unless the chat runs `bypassPermissions`. */
    fun wrap(start: ClaudeStartChat): ClaudeStartChat = { chatId, cwd, files, env, args ->
        start(chatId, cwd, files + (FILE to TEXT), env) { paths ->
            val built = args(paths)
            if (isFullAccess(built)) built else built + listOf(SETTINGS_FLAG, paths.getValue(FILE))
        }
    }

    /** True only when the last `--permission-mode` names [DesktopClaudeComputer.BYPASS]. */
    private fun isFullAccess(args: List<String>): Boolean {
        val at = args.lastIndexOf(MODE_FLAG)
        return at >= 0 && args.getOrNull(at + 1) == DesktopClaudeComputer.BYPASS
    }
}
