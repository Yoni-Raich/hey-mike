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

import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.engineclaude.McpToolServer
import dev.androidagent.engineclaude.McpToolServerFactory
import kotlinx.serialization.json.JsonObject

/**
 * The desktop's Claude Code runs with a [DesktopClaudeComputer], so Mike's tools travel over the process's own stdin
 * and stdout. No loopback tool server is ever made; asking for one is a bug.
 */
object NoToolServers : McpToolServerFactory {
    override fun create(
        serverName: String,
        tools: () -> List<ToolDefinition>,
        call: suspend (name: String, arguments: JsonObject) -> ToolResult,
    ): McpToolServer = throw IllegalStateException("The desktop's Claude Code takes Mike's tools over stdio.")
}
