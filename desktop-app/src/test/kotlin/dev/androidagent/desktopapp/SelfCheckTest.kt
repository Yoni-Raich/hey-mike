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


package dev.androidagent.desktopapp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SelfCheckTest {
    @Test
    fun `every check passes on the test runtime and nothing is left outside the out folder`() {
        // Under the module's build folder: the native libraries the check unpacks stay loaded until the JVM ends.
        val folder = File("build/tmp/self-check-test/מייק בדיקה").absoluteFile
        folder.deleteRecursively()
        val out = File(folder, "self check.txt")

        val passed = SelfCheck.run(out)

        val lines = out.readLines(Charsets.UTF_8)
        assertTrue(lines.joinToString("\n"), passed)
        assertEquals(SelfCheck.names, lines.map { it.removePrefix("PASS ").substringBefore(':') })
        assertTrue(lines.all { it.startsWith("PASS ") })
        val left = folder.listFiles()!!.map { it.name }.toSet() - setOf("self check.txt", "self-check-native")
        assertEquals("only the out file and the native folder are left", emptySet<String>(), left)
    }
}
