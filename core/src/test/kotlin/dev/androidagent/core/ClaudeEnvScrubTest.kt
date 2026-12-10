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
package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeEnvScrubTest {
    private val tokenKeys = listOf(
        "ANTHROPIC_API_KEY",
        "ANTHROPIC_AUTH_TOKEN",
        "ANTHROPIC_BASE_URL",
        "CLAUDE_CODE_OAUTH_TOKEN",
        "CLAUDE_CODE_USE_BEDROCK",
        "CLAUDE_CODE_USE_VERTEX",
        "CLAUDE_CODE_USE_FOUNDRY",
    )

    @Test
    fun `scrub list matches the compliance rule`() {
        tokenKeys.forEach { assertTrue(it, ClaudeEnvScrub.isScrubbed(it)) }
        assertTrue(ClaudeEnvScrub.isScrubbed("anthropic_api_key"))
        assertTrue(ClaudeEnvScrub.isScrubbed("ANTHROPIC_CUSTOM_HEADERS"))
        assertTrue(ClaudeEnvScrub.isScrubbed("CLAUDE_CODE_ENTRYPOINT"))
        assertTrue(ClaudeEnvScrub.isScrubbed("CLAUDE_CODE_OAUTH_REFRESH_TOKEN"))
        assertTrue(ClaudeEnvScrub.isScrubbed("CLAUDE_CODE_OAUTH_SCOPES"))
        assertTrue(ClaudeEnvScrub.isScrubbed("claude_code_oauth_refresh_token"))
        assertTrue(ClaudeEnvScrub.isScrubbed("CLAUDE_CODE_PROVIDER_MANAGED_BY_HOST"))
        assertTrue(ClaudeEnvScrub.isScrubbed("Claude_Code_Simple"))
        listOf("PATH", "HOME", "MCP_TIMEOUT", "ENABLE_TOOL_SEARCH", "CLAUDE_CONFIG_DIR").forEach {
            assertFalse(it, ClaudeEnvScrub.isScrubbed(it))
        }
    }

    @Test
    fun `the names and prefixes`() {
        assertEquals(
            setOf(
                "ANTHROPIC_API_KEY",
                "ANTHROPIC_AUTH_TOKEN",
                "ANTHROPIC_BASE_URL",
                "ANTHROPIC_CUSTOM_HEADERS",
                "CLAUDE_CODE_OAUTH_TOKEN",
                "CLAUDE_CODE_OAUTH_REFRESH_TOKEN",
                "CLAUDE_CODE_OAUTH_SCOPES",
                "CLAUDE_CODE_ENTRYPOINT",
                "CLAUDE_CODE_PROVIDER_MANAGED_BY_HOST",
                "CLAUDE_CODE_SIMPLE",
            ),
            ClaudeEnvScrub.SCRUBBED_KEYS,
        )
        assertEquals(listOf("ANTHROPIC_", "CLAUDE_CODE_USE_"), ClaudeEnvScrub.SCRUBBED_PREFIXES)
    }
}
