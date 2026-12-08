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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopEnvironmentTest {
    @get:Rule val temp = TemporaryFolder()

    private fun namesLike(environment: Map<String, String>, name: String): List<String> =
        environment.keys.filter { it.equals(name, ignoreCase = true) }

    @Test
    fun `the user's environment passes through`() {
        val inherited = mapOf("Path" to "p", "CODEX_HOME" to "u", "OPENAI_X" to "1")
        assertEquals(inherited + ("NO_COLOR" to "1"), DesktopEnvironment.codex(inherited, null))
    }

    @Test
    fun `Mike's own home replaces the user's in any spelling`() {
        val home = File(temp.root, "h")
        val result = DesktopEnvironment.codex(mapOf("codex_home" to "u"), home)
        val names = namesLike(result, "CODEX_HOME")
        assertEquals(listOf("CODEX_HOME"), names)
        assertEquals(home.absolutePath, result["CODEX_HOME"])
    }

    @Test
    fun `CODEX_SANDBOX is removed in any spelling`() {
        val result = DesktopEnvironment.codex(mapOf("CODEX_SANDBOX" to "seatbelt", "Codex_Sandbox" to "x", "A" to "b"), null)
        assertEquals(emptyList<String>(), namesLike(result, "CODEX_SANDBOX"))
        assertEquals(mapOf("A" to "b", "NO_COLOR" to "1"), result)
    }

    @Test
    fun `names that differ only in case are kept once`() {
        // The all-capitals spelling wins; without one, the first spelling does.
        assertEquals(
            mapOf("PATH" to "b", "NO_COLOR" to "1"),
            DesktopEnvironment.codex(linkedMapOf("Path" to "a", "PATH" to "b"), null),
        )
        assertEquals(
            mapOf("path" to "a", "NO_COLOR" to "1"),
            DesktopEnvironment.codex(linkedMapOf("path" to "a", "Path" to "b"), null),
        )
    }

    @Test
    fun `NO_COLOR replaces another spelling`() {
        val result = DesktopEnvironment.codex(mapOf("No_Color" to "0"), null)
        assertEquals(listOf("NO_COLOR"), namesLike(result, "NO_COLOR"))
        assertEquals("1", result["NO_COLOR"])
    }

    // DesktopEnvironment.claude

    private val signInOverrides = mapOf(
        "ANTHROPIC_API_KEY" to "secret",
        "anthropic_auth_token" to "secret",
        "ANTHROPIC_BASE_URL" to "secret",
        "ANTHROPIC_MODEL" to "secret",
        "CLAUDE_CODE_OAUTH_TOKEN" to "secret",
        "CLAUDE_CODE_OAUTH_REFRESH_TOKEN" to "secret",
        "CLAUDE_CODE_OAUTH_SCOPES" to "secret",
        "CLAUDE_CODE_PROVIDER_MANAGED_BY_HOST" to "secret",
        "Claude_Code_Simple" to "secret",
        "CLAUDE_CODE_USE_BEDROCK" to "secret",
        "CLAUDE_CODE_ENTRYPOINT" to "secret",
    )

    private val insideASession = linkedMapOf(
        "CLAUDECODE" to "1",
        "CLAUDE_CODE_SESSION_ID" to "x",
        "CLAUDE_CODE_MESSAGING_TOKEN" to "t",
        "Claude_Code_ExecPath" to "p",
        "CLAUDE_CODE_GIT_BASH_PATH" to "g",
        "CLAUDE_CODE_MAX_OUTPUT_TOKENS" to "8000",
    )

    /** Every result of [DesktopEnvironment.claude] these tests made, for `never two spellings of one name`. */
    private fun claude(inherited: Map<String, String>, extraEnv: Map<String, String> = emptyMap()): Map<String, String> {
        val result = DesktopEnvironment.claude(inherited, extraEnv)
        assertSingleSpelling(result)
        return result
    }

    private fun assertSingleSpelling(environment: Map<String, String>) {
        val clashes = environment.keys.groupBy { it.uppercase() }.values.filter { it.size > 1 }
        assertEquals(emptyList<List<String>>(), clashes)
    }

    @Test
    fun `a normal start keeps the user's own settings`() {
        val inherited = mapOf(
            "CLAUDE_CODE_MAX_OUTPUT_TOKENS" to "8000",
            "CLAUDE_CODE_MAX_RETRIES" to "5",
            "HOME" to "h",
            "HTTPS_PROXY" to "p",
            "CLAUDE_CONFIG_DIR" to "c",
        )
        assertEquals(inherited + mapOf("DISABLE_AUTOUPDATER" to "1", "NO_COLOR" to "1"), claude(inherited))
    }

    @Test
    fun `the retries default`() {
        assertEquals(mapOf("DISABLE_AUTOUPDATER" to "1", "NO_COLOR" to "1", "CLAUDE_CODE_MAX_RETRIES" to "2"), claude(emptyMap()))
        // Any spelling of the user's own setting counts.
        val spelled = claude(mapOf("Claude_Code_Max_Retries" to "5"))
        assertEquals(listOf("Claude_Code_Max_Retries"), namesLike(spelled, "CLAUDE_CODE_MAX_RETRIES"))
        assertEquals("5", spelled["Claude_Code_Max_Retries"])
        // So does one the engine asks for.
        assertEquals("7", claude(emptyMap(), mapOf("CLAUDE_CODE_MAX_RETRIES" to "7"))["CLAUDE_CODE_MAX_RETRIES"])
    }

    @Test
    fun `sign-in overrides never reach the child`() {
        val fromInherited = claude(signInOverrides + ("PATH" to "p"))
        val fromExtra = claude(mapOf("PATH" to "p"), signInOverrides)
        val fromBoth = claude(signInOverrides, signInOverrides.mapKeys { it.key.lowercase() })
        for (result in listOf(fromInherited, fromExtra, fromBoth)) {
            for (name in signInOverrides.keys) assertEquals(name, emptyList<String>(), namesLike(result, name))
            assertTrue(result.values.none { it == "secret" })
        }
        assertEquals("p", fromInherited["PATH"])
    }

    @Test
    fun `started from inside a Claude Code session`() {
        val result = claude(insideASession + ("PATH" to "p"))
        assertEquals(
            mapOf(
                "CLAUDE_CODE_GIT_BASH_PATH" to "g",
                "PATH" to "p",
                "DISABLE_AUTOUPDATER" to "1",
                "NO_COLOR" to "1",
                "CLAUDE_CODE_MAX_RETRIES" to "2",
            ),
            result,
        )
        // CLAUDECODE in another spelling is the same name.
        val spelled = claude(mapOf("ClaudeCode" to "1", "CLAUDE_CODE_SESSION_ID" to "x"))
        assertEquals(emptyList<String>(), namesLike(spelled, "CLAUDECODE") + namesLike(spelled, "CLAUDE_CODE_SESSION_ID"))
    }

    @Test
    fun `what the engine asks for survives that`() {
        val extra = mapOf(
            "CLAUDE_CODE_DISABLE_1M_CONTEXT" to "1",
            "ENABLE_CLAUDEAI_MCP_SERVERS" to "true",
            "BROWSER" to "true",
            "MCP_TIMEOUT" to "30000",
        )
        val result = claude(insideASession, extra)
        extra.forEach { (name, value) -> assertEquals(name, value, result[name]) }
        assertEquals("g", result["CLAUDE_CODE_GIT_BASH_PATH"])
        assertEquals(null, result["CLAUDE_CODE_SESSION_ID"])
    }

    @Test
    fun `extraEnv replaces another spelling`() {
        val result = claude(mapOf("mcp_timeout" to "1"), mapOf("MCP_TIMEOUT" to "30000"))
        assertEquals(listOf("MCP_TIMEOUT"), namesLike(result, "MCP_TIMEOUT"))
        assertEquals("30000", result["MCP_TIMEOUT"])
    }

    @Test
    fun `never two spellings of one name`() {
        // Every test above checks its results through claude(); this one mixes spellings everywhere.
        val result = claude(
            linkedMapOf("Path" to "a", "PATH" to "b", "No_Color" to "0", "disable_autoupdater" to "0", "Home" to "h"),
            mapOf("Mcp_Timeout" to "1", "MCP_TIMEOUT" to "2"),
        )
        assertEquals(listOf("PATH"), namesLike(result, "PATH"))
        assertEquals("1", result["NO_COLOR"])
        assertEquals("1", result["DISABLE_AUTOUPDATER"])
        assertEquals(1, namesLike(result, "MCP_TIMEOUT").size)
    }

    @Test
    fun `the user's own places are never set, changed or removed`() {
        val inherited = mapOf(
            "HOME" to "h",
            "USERPROFILE" to "u",
            "APPDATA" to "a",
            "CLAUDE_CONFIG_DIR" to "c",
            "HTTPS_PROXY" to "p",
            "no_proxy" to "n",
        )
        val extra = mapOf(
            "Home" to "mike",
            "USERPROFILE" to "mike",
            "AppData" to "mike",
            "claude_config_dir" to "mike",
            "HTTP_PROXY" to "mike",
            "NO_PROXY" to "mike",
        )
        val result = claude(inherited, extra)
        assertEquals(inherited, result.filterKeys { it in inherited })
        assertEquals(inherited + mapOf("DISABLE_AUTOUPDATER" to "1", "NO_COLOR" to "1", "CLAUDE_CODE_MAX_RETRIES" to "2"), result)
        // Not set either when the user has none of them.
        assertEquals(mapOf("DISABLE_AUTOUPDATER" to "1", "NO_COLOR" to "1", "CLAUDE_CODE_MAX_RETRIES" to "2"), claude(emptyMap(), extra))
    }
}
