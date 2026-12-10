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
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopPathsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test
    fun `every folder is under the root`() {
        val root = File(temp.root, "מייק root")
        val paths = DesktopPaths(root)
        fun assertUnder(expected: String, actual: File) {
            val parts = expected.split('/')
            assertEquals(Paths.get(parts.first(), *parts.drop(1).toTypedArray()), root.toPath().relativize(actual.toPath()))
        }
        assertEquals(root, paths.root)
        assertUnder("node", paths.node)
        assertUnder("node/scratch/codex", paths.codexScratch)
        assertUnder("node/scratch/claude", paths.claudeScratch)
        assertUnder("node/claude-chats/a-1", paths.claudeChat("a-1"))
        assertUnder("codex-home", paths.codexHome)
        assertUnder("codex-accounts", paths.codexAccounts)
        assertUnder("runtime/codex", paths.codexRuntime)
        assertUnder("logs", paths.logs)
        assertTrue("creates nothing by itself", !root.exists())
    }

    @Test
    fun `a relative root is refused`() {
        assertThrows(IllegalArgumentException::class.java) { DesktopPaths(File("relative", "root")) }
    }

    @Test
    fun `the user's root is LOCALAPPDATA HeyMike`() {
        // A drive path is only absolute on Windows; elsewhere the same layout under "/".
        val windows = File.separatorChar == '\\'
        val local = if (windows) "C:\\Users\\x\\AppData\\Local" else "/Users/x/AppData/Local"
        val tempDir = if (windows) "C:\\Users\\x\\AppData\\Local\\Temp" else "/Users/x/AppData/Local/Temp"
        val root = DesktopPaths.forUser(mapOf("LOCALAPPDATA" to local), tempDir = tempDir).root
        assertEquals(File(local, "HeyMike"), root)
        assertTrue(root.path.endsWith(File("Local", "HeyMike").path))
    }

    @Test
    fun `a root inside the temp folder is refused`() {
        val tmp = temp.root
        assertThrows(IllegalStateException::class.java) {
            DesktopPaths.forUser(mapOf("LOCALAPPDATA" to tmp.path), tempDir = tmp.path)
        }
        assertThrows(IllegalStateException::class.java) {
            DesktopPaths.forUser(mapOf("LOCALAPPDATA" to tmp.path), tempDir = tmp.path.uppercase())
        }
        assertThrows(IllegalStateException::class.java) {
            DesktopPaths.forUser(mapOf("LOCALAPPDATA" to tmp.path), tempDir = tmp.path + File.separator)
        }
        assertThrows(IllegalStateException::class.java) {
            DesktopPaths.forUser(mapOf("LOCALAPPDATA" to tmp.path + File.separator), tempDir = tmp.path.lowercase())
        }
    }

    @Test
    fun `no LOCALAPPDATA is refused`() {
        assertThrows(IllegalStateException::class.java) { DesktopPaths.forUser(emptyMap()) }
    }

    @Test
    fun `chat ids`() {
        assertEquals("0f8fad5b-d9cb-469f-a165-70867728950e", DesktopPaths.requireChatId("0f8fad5b-d9cb-469f-a165-70867728950e"))
        assertEquals("a_b-1", DesktopPaths.requireChatId("a_b-1"))
        val deviceNames = listOf("con", "NUL", "com1", "Lpt9", "PRN", "aux", "aux.txt")
        for (bad in listOf("", "..", "a/b", "a\\b", "a b", "-a", "a".repeat(65), "con:") + deviceNames) {
            val error = assertThrows(IllegalArgumentException::class.java) { DesktopPaths.requireChatId(bad) }
            assertEquals("Unexpected chat id", error.message)
        }
        assertEquals("a".repeat(64), DesktopPaths.requireChatId("a".repeat(64)))
        // Only the exact device names: longer ids that start with one are fine.
        for (good in listOf("con1", "nul-chat", "com10", "console")) assertEquals(good, DesktopPaths.requireChatId(good))
        assertThrows(IllegalArgumentException::class.java) { DesktopPaths(temp.root).claudeChat("..") }
    }

    @Test
    fun `file names Windows would rewrite or treat as a device are refused`() {
        val refused = listOf("...", "x.", "x ", "NUL", "nul.txt", "COM1.json", "Com1.json", "", ".", "..", "a/b", "a\\b", "x".repeat(65))
        for (bad in refused) {
            val error = assertThrows(bad, IllegalArgumentException::class.java) { DesktopPaths.requireFileName(bad) }
            assertEquals("Unexpected file name", error.message)
        }
    }

    @Test
    fun `plain file names are kept`() {
        for (good in listOf("settings.json", "a.b.c", "nullable.txt", "com10.json", ".mcp.json", "mcp.json", "x".repeat(64))) {
            assertEquals(good, DesktopPaths.requireFileName(good))
        }
    }
}
