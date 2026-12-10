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
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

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

    /** A link (a symbolic link, or on Windows a junction) at [link] to [target]; false when neither can be made here. */
    private fun makeLink(link: File, target: File): Boolean {
        try {
            Files.createSymbolicLink(link.toPath(), target.toPath())
            return true
        } catch (_: Exception) {
            // No right to make symbolic links: a junction needs none.
        }
        if (!System.getProperty("os.name").startsWith("Windows")) return false
        val done = ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start()
        done.inputStream.readAllBytes()
        return done.waitFor() == 0
    }

    @Test
    fun `a self-check-store that is a link to another folder never empties that folder`() {
        val folder = File("build/tmp/self-check-test/מייק קישור").absoluteFile
        folder.deleteRecursively()
        val victim = File(folder, "victim folder")
        victim.mkdirs()
        val precious = File(victim, "precious.txt").also { it.writeText("keep") }
        val out = File(folder, "out/self check.txt")
        out.parentFile.mkdirs()
        assumeTrue("no link can be made here", makeLink(File(out.parentFile, "self-check-store"), victim))

        val passed = SelfCheck.run(out)

        assertTrue(out.readText(), passed)
        assertTrue("the linked folder was emptied", precious.isFile && precious.readText() == "keep")
    }
}
