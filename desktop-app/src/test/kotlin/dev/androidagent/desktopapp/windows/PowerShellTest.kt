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
package dev.androidagent.desktopapp.windows

import dev.androidagent.runtime.desktop.EngineProcesses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.TimeUnit

class PowerShellTest {
    @Test
    fun `encode decodes back to the script with Hebrew`() {
        val script = "Set-Content -LiteralPath 'C:\\מייק\\a b.txt' -Value 'שלום' # ' ’ \$x `y ;z & %APPDATA% \"q\""
        val encoded = PowerShell.encode(script)
        assertEquals(script, String(Base64.getDecoder().decode(encoded), Charsets.UTF_16LE))
        assertTrue(encoded.all { it.isLetterOrDigit() && it.code < 128 || it in "+/=" })
    }

    @Test
    fun `quote doubles single quotes`() {
        assertEquals("'it''s'", PowerShell.quote("it's"))
        assertEquals("''", PowerShell.quote(""))
        assertEquals("'''a'''", PowerShell.quote("'a'"))
        // PowerShell also ends a single-quoted string at the typographic quotes U+2018, U+2019, U+201A, U+201B.
        assertEquals("'a\u2018\u2018b\u2019\u2019c\u201A\u201Ad\u201B\u201Be'", PowerShell.quote("a\u2018b\u2019c\u201Ad\u201Be"))
        assertEquals("'\$x `y ;z & %APPDATA% \"q\" שלום'", PowerShell.quote("\$x `y ;z & %APPDATA% \"q\" שלום"))
    }

    @Test
    fun `the command has the flags in order and no script text in clear`() {
        val script = "Start-Process -FilePath 'C:\\a b\\claude.exe' # שלום"
        val command = PowerShell.command(script)
        assertEquals(
            listOf(
                PowerShell.executable.path, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden",
                "-EncodedCommand", PowerShell.encode(script),
            ),
            command,
        )
        for (argument in command.drop(1)) {
            assertFalse(argument, argument.contains("Start-Process") || argument.contains("claude") || argument.contains(" "))
        }
    }

    @Test
    fun `the executable is under the system directory`() {
        assumeTrue(EngineProcesses.isWindows)
        val system = WinApi.systemDirectory()
        assertTrue(system.isAbsolute && system.isDirectory)
        assertEquals(File(File(File(system, "WindowsPowerShell"), "v1.0"), "powershell.exe"), PowerShell.executable)
        assertTrue(PowerShell.executable.isFile)
    }

    @Test
    fun `a real script writes a file with a Hebrew name`() {
        assumeTrue(EngineProcesses.isWindows)
        val folder = Files.createTempDirectory("mike ps ").toFile()
        try {
            val file = File(File(folder, TRICKY).apply { mkdirs() }, "שלום $TRICKY.txt")
            run("Set-Content -LiteralPath ${PowerShell.quote(file.path)} -Value 'שלום' -Encoding UTF8")
            assertEquals("שלום", readUtf8(file))
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `quoted text with quotes, dollars, backticks, semicolons and Hebrew comes back as itself`() {
        assumeTrue(EngineProcesses.isWindows)
        val folder = Files.createTempDirectory("mike ps ").toFile()
        try {
            val file = File(folder, "out.txt")
            val text = "$TRICKY \"q\" \$(Remove-Item x) \u2018y\u2019 \$env:USERPROFILE"
            run("Set-Content -LiteralPath ${PowerShell.quote(file.path)} -Value ${PowerShell.quote(text)} -Encoding UTF8")
            assertEquals(text, readUtf8(file))
        } finally {
            folder.deleteRecursively()
        }
    }

    companion object {
        /** Characters a file name on Windows may hold that a shell or PowerShell would read as code. */
        const val TRICKY = "a b ' ’ \$x `y ;z & %APPDATA% שלום"

        /** Runs [script] through [PowerShell.start] with this process's environment; at most 10 s. */
        fun run(script: String) {
            val process = PowerShell.start(script, System.getenv())
            assertTrue("PowerShell did not finish within 10 s", process.waitFor(10, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
        }

        /** [file] as UTF-8 without a byte-order mark and without the line end PowerShell adds. */
        fun readUtf8(file: File): String = file.readText(Charsets.UTF_8).removePrefix("\uFEFF").removeSuffix("\r\n")
    }
}
