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
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Every test runs the Windows search over folders and empty files under a temporary folder, with a made-up
 * environment and a fake version, so it runs on Linux too. No real `claude` is looked for or started here.
 */
class ClaudeLocatorTest {
    @get:Rule val temp = TemporaryFolder()

    private fun folder(vararg names: String): File = names.fold(temp.root) { parent, name -> File(parent, name) }.apply { mkdirs() }

    private fun file(folder: File, name: String): File = File(folder, name).apply { writeText("") }

    /** The real path, as the locator gives it. */
    private fun real(file: File): File = file.toPath().toRealPath().toFile()

    private fun locator(env: Map<String, String>, version: (File) -> String? = { "2.1.337" }) =
        ClaudeLocator(env = { env }, windows = true, version = version)

    private fun npmExe(folder: File): File =
        File(File(File(File(File(folder, "node_modules"), "@anthropic-ai"), "claude-code"), "bin"), "claude.exe")

    private fun path(vararg folders: File): String = folders.joinToString(";") { it.path }

    @Test
    fun `claude exe on PATH wins`() {
        val first = folder("first")
        val second = folder("second")
        val a = file(first, "claude.exe")
        val b = file(second, "claude.exe")
        val profile = folder("profile")
        val local = file(folder("profile", ".local", "bin"), "claude.exe")
        val candidates = locator(mapOf("PATH" to path(second, first), "USERPROFILE" to profile.path)).candidates()
        assertEquals(listOf(real(b), real(a), real(local)), candidates)
    }

    @Test
    fun `PATH in another spelling is read`() {
        val bin = folder("bin")
        val exe = file(bin, "claude.exe")
        assertEquals(listOf(real(exe)), locator(mapOf("Path" to bin.path)).candidates())
    }

    @Test
    fun `a cmd is never a candidate`() {
        val bin = folder("bin")
        file(bin, "claude.cmd")
        file(bin, "claude.ps1")
        file(bin, "claude.bat")
        assertEquals(emptyList<File>(), locator(mapOf("PATH" to bin.path)).candidates())
    }

    @Test
    fun `an npm shim leads to its exe`() {
        val npm = folder("npm")
        file(npm, "claude.cmd")
        val exe = npmExe(npm).apply { parentFile.mkdirs(); writeText("") }
        assertEquals(listOf(real(exe)), locator(mapOf("PATH" to npm.path)).candidates())
    }

    @Test
    fun `a WinGet shim leads to its exe`() {
        val links = folder("WinGet", "Links")
        file(links, "claude.cmd")
        val exe = file(folder("WinGet", "Packages", "Anthropic.ClaudeCode_Microsoft.Winget.Source_8wekyb3d8bbwe"), "claude.exe")
        assertEquals(listOf(real(exe)), locator(mapOf("PATH" to links.path)).candidates())
    }

    @Test
    fun `the known folders are tried after PATH`() {
        val bin = folder("bin")
        val onPath = file(bin, "claude.exe")
        val profile = folder("profile")
        val local = file(folder("profile", ".local", "bin"), "claude.exe")
        val appData = folder("appdata")
        val npm = npmExe(File(appData, "npm")).apply { parentFile.mkdirs(); writeText("") }
        val env = mapOf("PATH" to bin.path, "USERPROFILE" to profile.path, "APPDATA" to appData.path)
        assertEquals(listOf(real(onPath), real(local), real(npm)), locator(env).candidates())
        // In any spelling.
        val spelled = mapOf("UserProfile" to profile.path, "AppData" to appData.path)
        assertEquals(listOf(real(local), real(npm)), locator(spelled).candidates())
    }

    @Test
    fun `the same file reached twice is one candidate`() {
        val bin = folder("bin")
        val exe = file(bin, "claude.exe")
        val env = mapOf("PATH" to path(bin, bin, File(bin, ".")))
        assertEquals(listOf(real(exe)), locator(env).candidates())
    }

    @Test
    fun `a link is followed to the real file`() {
        val target = file(folder("real"), "claude.exe")
        val bin = folder("links")
        val link = File(bin, "claude.exe")
        val made = runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess
        assumeTrue("this system refuses to make a link", made)
        assertEquals(listOf(real(target)), locator(mapOf("PATH" to bin.path)).candidates())
        // A link whose real file is not an exe is dropped.
        val other = folder("other")
        val script = file(folder("scripts"), "claude.js")
        assumeTrue(runCatching { Files.createSymbolicLink(File(other, "claude.exe").toPath(), script.toPath()) }.isSuccess)
        assertEquals(emptyList<File>(), locator(mapOf("PATH" to other.path)).candidates())
    }

    @Test
    fun `locate takes the first candidate whose version reads`() {
        val first = folder("first")
        val second = folder("second")
        val a = file(first, "claude.exe")
        val b = file(second, "claude.exe")
        val asked = mutableListOf<File>()
        val located = locator(mapOf("PATH" to path(first, second))) { executable ->
            asked += executable
            if (executable == real(a)) null else "2.1.337"
        }.locate()
        assertEquals(ClaudeInstall(real(b), "2.1.337"), located)
        assertEquals(listOf(real(a), real(b)), asked)
    }

    @Test
    fun `nothing found is null`() {
        assertNull(locator(emptyMap()).locate())
        assertNull(locator(mapOf("PATH" to "")).locate())
        assertNull(locator(mapOf("PATH" to folder("empty").path)).locate())
        assertNull(locator(mapOf("PATH" to File(temp.root, "missing").path)).locate())
        // Found, but no version reads.
        val bin = folder("bin")
        file(bin, "claude.exe")
        assertNull(locator(mapOf("PATH" to bin.path)) { null }.locate())
    }

    @Test
    fun `a relative PATH folder is never searched`() {
        assertEquals(emptyList<File>(), locator(mapOf("PATH" to ".;bin")).candidates())
    }

    @Test
    fun `version text is parsed`() {
        assertEquals("2.1.337", ClaudeLocator.parseVersion("2.1.337 (Claude Code)"))
        assertEquals("2.1.337", ClaudeLocator.parseVersion("claude 2.1.337\n"))
        assertNull(ClaudeLocator.parseVersion("hello"))
        assertNull(ClaudeLocator.parseVersion("2.1"))
    }

    @Test
    fun `other systems look for an executable claude`() {
        assumeTrue("needs the POSIX executable bit", !EngineProcesses.isWindows)
        val bin = folder("bin")
        val exe = file(bin, "claude")
        val notExecutable = folder("plain").let { file(it, "claude") }
        exe.setExecutable(true)
        notExecutable.setExecutable(false)
        val home = folder("home")
        val local = file(folder("home", ".local", "bin"), "claude").apply { setExecutable(true) }
        val env = mapOf("PATH" to "${notExecutable.parentFile.path}:${bin.path}", "HOME" to home.path)
        assertEquals(listOf(real(exe), real(local)), ClaudeLocator(env = { env }, windows = false) { "2.1.337" }.candidates())
    }
}
