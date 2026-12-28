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
package dev.androidagent.desktopapp.update

import dev.androidagent.desktopapp.windows.PowerShell
import dev.androidagent.desktopapp.windows.PowerShellTest
import dev.androidagent.desktopapp.windows.WinApi
import dev.androidagent.runtime.desktop.EngineProcesses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MsiInstallTest {
    @get:Rule val tmp = TemporaryFolder()

    // Windows paths as text, so the expectations hold on Linux too (CI runs this class on Ubuntu).
    private val msi = File("C:\\Users\\u\\AppData\\Local\\HeyMike\\updates\\hey-mike-desktop-0.18.0.msi")
    private val launcher = File("C:\\Users\\u\\AppData\\Local\\Mike\\Mike.exe")
    private val msiexec = File(WinApi.systemDirectory(), "msiexec.exe").path
    private val hash = "0123456789abcdef".repeat(4)

    @Test
    fun `the script waits for the pid, runs msiexec with the quoted msi, passive and norestart, waits, then starts the relaunch`() {
        val lines = MsiInstall.script(msi, 4242, launcher, hash).lines()
        assertEquals(
            listOf(
                "try { \$mike = Get-Process -Id 4242 -ErrorAction Stop; \$mike.WaitForExit() } catch { }",
                "try { if ((Get-FileHash -LiteralPath ${PowerShell.quote(msi.path)} -Algorithm SHA256).Hash -eq '$hash') { " +
                    "\$info = New-Object System.Diagnostics.ProcessStartInfo; " +
                    "\$info.FileName = ${PowerShell.quote(msiexec)}; " +
                    "\$info.Arguments = ${PowerShell.quote("/i \"${msi.path}\" /passive /norestart")}; " +
                    "\$info.UseShellExecute = \$true; " +
                    "\$msiexec = [System.Diagnostics.Process]::Start(\$info); \$msiexec.WaitForExit() } } catch { }",
                "\$again = New-Object System.Diagnostics.ProcessStartInfo; " +
                    "\$again.FileName = ${PowerShell.quote(launcher.path)}; " +
                    "\$again.WorkingDirectory = ${PowerShell.quote("C:\\Users\\u\\AppData\\Local\\Mike")}; " +
                    "\$again.UseShellExecute = \$true; " +
                    "[void][System.Diagnostics.Process]::Start(\$again)",
            ),
            lines,
        )
    }

    @Test
    fun `the relaunch keeps --root when Mike was started with one, and never adds --background`() {
        val root = File("C:\\Users\\מייק u\\qa root [1]")
        val script = MsiInstall.script(msi, 4242, launcher, hash, root)
        assertTrue(script.contains("\$again.Arguments = ${PowerShell.quote("--root \"${root.path}\"")}; "))
        assertFalse(script.contains("--background"))
        assertFalse(MsiInstall.script(msi, 4242, launcher, hash).contains("\$again.Arguments"))
        assertThrows(IllegalArgumentException::class.java) { MsiInstall.script(msi, 4242, launcher, hash, File("C:\\a\"b")) }
        assertThrows(IllegalArgumentException::class.java) { MsiInstall.script(msi, 4242, launcher, hash, File("rel")) }
    }

    @Test
    fun `no relaunch line when null`() {
        val script = MsiInstall.script(msi, 4242, null, hash)
        assertEquals(2, script.lines().size)
        assertFalse(script.contains("\$again"))
        assertTrue(script.contains("/passive /norestart"))
    }

    @Test
    fun `a path with Hebrew, spaces and a quote survives quote()`() {
        val tricky = File("C:\\Users\\מייק ' ’ \$x `y ;z & %APPDATA% [1]\\updates\\hey-mike-desktop-0.18.0.msi")
        val again = File("C:\\Program Files\\מייק ' ’ [a]\\Mike.exe")
        val script = MsiInstall.script(tricky, 7, again, hash)
        assertTrue(script.contains("\$info.Arguments = ${PowerShell.quote("/i \"${tricky.path}\" /passive /norestart")};"))
        assertTrue(script.contains("\$again.FileName = ${PowerShell.quote(again.path)};"))
        assertTrue(script.contains("Get-FileHash -LiteralPath ${PowerShell.quote(tricky.path)} -Algorithm SHA256"))
        assertTrue(script.contains("''") && script.contains("’’"))
        // A path that holds " would end msiexec's own quoting: refused, as Windows never names a file so.
        assertThrows(IllegalArgumentException::class.java) { MsiInstall.script(File("C:\\a\"b\\x.msi"), 7, null, hash) }
        assertThrows(IllegalArgumentException::class.java) { MsiInstall.script(File("x.msi"), 7, null, hash) }
        assertThrows(IllegalArgumentException::class.java) { MsiInstall.script(msi, 0, null, hash) }
        // The hash goes into the script as text: only 64 hex digits are taken.
        for (bad in listOf("", hash.dropLast(1), hash + "0", hash.dropLast(1) + "'", hash.dropLast(1) + "g")) {
            assertThrows(bad, IllegalArgumentException::class.java) { MsiInstall.script(msi, 7, null, bad) }
        }
        assertTrue(MsiInstall.script(msi, 7, null, hash.uppercase()).contains("-eq '$hash'"))
    }

    /** Real Windows PowerShell parses the script (it runs nothing): every path is one single-quoted constant. */
    @Test
    fun `PowerShell reads the paths of the script as data`() {
        assumeTrue(EngineProcesses.isWindows)
        val tricky = File("C:\\Users\\מייק ${PowerShellTest.TRICKY} [1]\\updates\\hey-mike-desktop-0.18.0.msi")
        val again = File("C:\\Program Files\\מייק ${PowerShellTest.TRICKY} [a]\\Mike.exe")
        val script = MsiInstall.script(tricky, 99, again, hash)
        val out = File(tmp.root, "parsed.txt")
        val parse = """
            §tokens = §null; §errors = §null
            §ast = [System.Management.Automation.Language.Parser]::ParseInput(${PowerShell.quote(script)}, [ref]§tokens, [ref]§errors)
            §commands = @(§ast.FindAll({ param(§n) §n -is [System.Management.Automation.Language.CommandAst] }, §true))
            §expandable = @(§ast.FindAll({ param(§n) §n -is [System.Management.Automation.Language.ExpandableStringExpressionAst] }, §true))
            §quoted = @(§ast.FindAll({ param(§n) §n -is [System.Management.Automation.Language.StringConstantExpressionAst] -and §n.StringConstantType -eq 'SingleQuoted' }, §true))
            §lines = New-Object System.Collections.Generic.List[string]
            §lines.Add([string]§errors.Count)
            §lines.Add([string]§expandable.Count)
            foreach (§c in §commands) { §lines.Add(§c.GetCommandName()) }
            foreach (§q in §quoted) { §lines.Add(§q.Value) }
            Set-Content -LiteralPath ${PowerShell.quote(out.path)} -Value §lines -Encoding UTF8
        """.trimIndent().replace('§', '$')
        PowerShellTest.run(parse)
        assertEquals(
            listOf(
                "0", "0", "Get-Process", "Get-FileHash", "New-Object", "New-Object",
                tricky.path, hash, msiexec, "/i \"${tricky.path}\" /passive /norestart", again.path, again.parentFile.path,
            ),
            PowerShellTest.readUtf8(out).split("\r\n"),
        )
    }

    /**
     * The production script with harmless stand-ins, run hidden for real: copies of `cmd.exe` in place of msiexec and
     * of Mike, each only making an empty marker file. The installer sits in a folder holding spaces, quotes, `$`, a
     * backtick, `;`, `&`, `%APPDATA%`, `[1]` and Hebrew. A file that matches its hash runs the stand-in msiexec, then
     * Mike; a file changed after its hash was taken never runs it, and Mike is still started again.
     */
    @Test
    fun `the script runs msiexec only when the file still matches, and starts Mike again either way`() {
        assumeTrue(EngineProcesses.isWindows)
        val folder = File(tmp.root, "updates [1] ${PowerShellTest.TRICKY}").apply { mkdirs() }
        val installer = File(folder, "hey-mike-desktop-0.18.0.msi").apply { writeBytes(ByteArray(4_096) { it.toByte() }) }
        val bin = File(tmp.root, "bin").apply { mkdirs() }
        val standIn = File(bin, "stand-in.exe")
        File(WinApi.systemDirectory(), "cmd.exe").copyTo(standIn)
        val marks = File(tmp.root, "marks").apply { mkdirs() }
        val ended = ProcessBuilder(standIn.path, "/c", "exit").start().apply { waitFor() }.pid()

        fun runWith(expected: String, tag: String): Pair<File, File> {
            val ran = File(marks, "msiexec-$tag.txt")
            val again = File(marks, "again-$tag.txt")
            val script = MsiInstall.build(
                installer, ended, standIn, expected,
                program = standIn, arguments = "/c type nul > \"${ran.path}\"",
                relaunchArguments = "/c type nul > \"${again.path}\"", hidden = true,
            )
            // The production script is this same builder with msiexec, its arguments, no relaunch arguments, shown.
            assertEquals(
                MsiInstall.script(installer, ended, standIn, expected),
                MsiInstall.build(
                    installer, ended, standIn, expected, File(msiexec), "/i \"${installer.path}\" /passive /norestart",
                    relaunchArguments = "", hidden = false,
                ),
            )
            PowerShellTest.run(script)
            val deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
            while (!again.exists() && System.nanoTime() < deadline) Thread.sleep(50)
            return ran to again
        }

        val (ran, again) = runWith(DesktopUpdater.sha256Of(installer), "match")
        assertTrue("the stand-in msiexec ran", ran.exists())
        assertTrue("Mike was started again", again.exists())

        val (ranChanged, againChanged) = runWith(ReleaseServer.sha256(byteArrayOf(1, 2, 3)), "changed")
        assertFalse("a changed file never reaches msiexec", ranChanged.exists())
        assertTrue("Mike was started again", againChanged.exists())
    }
}
