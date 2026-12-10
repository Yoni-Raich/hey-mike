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

import dev.androidagent.core.RuntimeStatus
import dev.androidagent.engineclaude.ClaudeComputer

/**
 * This computer, for the Claude Code engine that runs the user's own `claude` here.
 *
 * [instructionsNow] is read on every access, so a new node name reaches the next chat process. A chat at ASK runs
 * `acceptEdits` and asks the user before other tools and, through [ClaudeAskSettings] (which `DesktopEngines` puts
 * around [start]), before a write to a file an engine loads as settings from the project folder; a chat at FULL runs
 * `bypassPermissions` and does not ask.
 */
class DesktopClaudeComputer(
    private val instructionsNow: () -> String,
    private val status: () -> RuntimeStatus,
    private val start: suspend (
        chatId: String,
        cwd: String,
        files: Map<String, String>,
        env: Map<String, String>,
        args: (Map<String, String>) -> List<String>,
    ) -> Process,
) : ClaudeComputer {
    override val instructions: String get() = instructionsNow()
    override val permissionMode: String = ACCEPT_EDITS
    override val askUser: Boolean = true

    override fun permissionMode(fullAccess: Boolean): String = if (fullAccess) BYPASS else ACCEPT_EDITS
    override fun askUser(fullAccess: Boolean): Boolean = !fullAccess

    override val notReady: String get() = status().message.ifBlank { NOT_READY }

    override suspend fun startChat(
        chatId: String,
        cwd: String,
        files: Map<String, String>,
        env: Map<String, String>,
        args: (paths: Map<String, String>) -> List<String>,
    ): Process = start(chatId, cwd, files, env, args)

    internal companion object {
        const val ACCEPT_EDITS = "acceptEdits"
        const val BYPASS = "bypassPermissions"
        const val NOT_READY = "Claude Code is not ready on this computer."
    }
}
