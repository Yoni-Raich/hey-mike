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
}
