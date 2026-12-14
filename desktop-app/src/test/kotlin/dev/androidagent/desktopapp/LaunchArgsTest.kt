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
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.File

class LaunchArgsTest {
    /** An absolute folder on whatever system runs the test, with a space and Hebrew letters. */
    private val hebrewRoot = File(File(System.getProperty("java.io.tmpdir")).absoluteFile, "מייק בדיקה/שורש")

    @Test
    fun `no arguments`() {
        assertEquals(LaunchArgs(), LaunchArgs.parse(emptyArray()))
    }

    @Test
    fun `--background`() {
        assertEquals(LaunchArgs(background = true), LaunchArgs.parse(arrayOf("--background")))
    }

    @Test
    fun `--root with an absolute Hebrew path with spaces`() {
        val parsed = LaunchArgs.parse(arrayOf("--root", hebrewRoot.path, "--background"))
        assertEquals(LaunchArgs(background = true, root = hebrewRoot), parsed)
    }

    @Test
    fun `a relative --root is refused`() {
        assertThrows(IllegalArgumentException::class.java) { LaunchArgs.parse(arrayOf("--root", "qa root")) }
    }

    @Test
    fun `--root with no value is refused`() {
        assertThrows(IllegalArgumentException::class.java) { LaunchArgs.parse(arrayOf("--root")) }
        assertThrows(IllegalArgumentException::class.java) { LaunchArgs.parse(arrayOf("--root", "--background")) }
        assertThrows(IllegalArgumentException::class.java) { LaunchArgs.parse(arrayOf("--root", "")) }
    }

    @Test
    fun `--self-check file`() {
        val out = File(hebrewRoot, "self-check.txt")
        assertEquals(LaunchArgs(selfCheck = out), LaunchArgs.parse(arrayOf("--self-check", out.path)))
        assertThrows(IllegalArgumentException::class.java) { LaunchArgs.parse(arrayOf("--self-check")) }
    }

    @Test
    fun `unknown arguments and a file path Windows passes are ignored`() {
        val parsed = LaunchArgs.parse(
            arrayOf("--verbose", "-psn_0_12345", """C:\Users\someone\Desktop\notes file.txt""", "--background", "/x"),
        )
        assertEquals(LaunchArgs(background = true), parsed)
    }
}
