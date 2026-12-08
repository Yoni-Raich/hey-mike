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

import dev.androidagent.engineclaude.ClaudeCodeVersion
import dev.androidagent.enginecodex.CodexEngine
import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The real binaries, run only with `-Dmike.live=true` on Windows. The root is `runtime-desktop/build/live`, not a
 * temp folder: Codex refuses a home under `%TEMP%`. Delete that folder after a run.
 *
 * Nothing here signs in, sends a prompt, or touches the user's own Codex: every host is built with Mike's own home
 * under the live root, which has no sign-in.
 */
class LiveBinariesTest {
    private val paths = DesktopPaths(File("build/live").absoluteFile)

    private fun say(line: String) = println("[live] $line")

    /**
     * The real pin, download, unpack and check, measured on the way. The check's environment is recorded to prove
     * that its `CODEX_HOME` is the installer's own `check-home`, never the user's.
     */
    private suspend fun installMeasured(): CodexPackageInstaller {
        var archiveBytes = -1L
        var versionText: String? = null
        var versionMillis = -1L
        var checkHome: String? = null
        val installer = CodexPackageInstaller(
            paths.codexRuntime,
            CodexPackagePin.WINDOWS,
            CodexPackagePin.hostArch(),
            unpack = { archive, into ->
                archiveBytes = archive.length()
                CodexPackageInstaller.tarUnpack(archive, into, System.getenv())
            },
            check = { executable, environment ->
                checkHome = environment["CODEX_HOME"]
                val begin = System.nanoTime()
                CodexPackageInstaller.versionOf(executable, environment).also {
                    versionMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin)
                    versionText = it
                }
            },
        )
        assertEquals(CodexPackageInstaller(paths.codexRuntime).executable, installer.executable)
        if (installer.isInstalled()) {
            say("already installed: ${installer.executable.path}")
            return installer
        }
        val begin = System.nanoTime()
        val executable = installer.ensureInstalled()
        val millis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin)
        say("arch ${CodexPackagePin.hostArch()}, url ${CodexPackagePin.WINDOWS.url(CodexPackagePin.hostArch())}")
        say("download $archiveBytes bytes; install took $millis ms")
        say("version text: $versionText; --version took $versionMillis ms")
        say("check CODEX_HOME: $checkHome")
        assertEquals(File(paths.codexRuntime, "check-home").absolutePath, checkHome)
        assertFalse(File(paths.codexRuntime, "check-home").exists())
        say("installed: ${executable.path} (${executable.length()} bytes)")
        assertTrue(versionText.orEmpty(), versionText.orEmpty().contains(CodexPackagePin.WINDOWS.version))
        return installer
    }

    @Test(timeout = 900_000)
    fun `the pinned Codex installs and answers`() = runBlocking {
        assumeTrue(System.getProperty("mike.live") == "true")
        assumeTrue(EngineProcesses.isWindows)
        val installer = installMeasured()
        assertTrue(installer.executable.isFile)
        assertEquals(listOf(CodexPackagePin.WINDOWS.version), paths.codexRuntime.list()!!.filter { it != "install.lock" })
    }

    @Test(timeout = 900_000)
    fun `a signed-out app-server starts and stops`() = runBlocking {
        assumeTrue(System.getProperty("mike.live") == "true")
        assumeTrue(EngineProcesses.isWindows)
        val installer = installMeasured()
        // Never codexHome = null here: that would run on the user's own Codex home.
        val host = DesktopCodexHost(paths, installer, codexHome = paths.codexHome)
        val engine = CodexEngine(host, diagnosticSink = { say("app-server: $it") })
        val begin = System.nanoTime()
        try {
            engine.connect()
            say("connected in ${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin)} ms; status ${host.status.value}")
            val account = engine.account()
            say("account: signedIn=${account.signedIn}, label=${account.label}")
            assertFalse(account.signedIn)
        } finally {
            engine.close()
        }
        say("status after close: ${host.status.value}")
        val command = installer.executable.canonicalPath.lowercase(Locale.ROOT)
        fun alive() = ProcessHandle.allProcesses().toList()
            .filter { it.info().command().orElse("").lowercase(Locale.ROOT) == command }
            .map { it.pid() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (alive().isNotEmpty() && System.nanoTime() < deadline) Thread.sleep(100)
        val left = alive()
        say("app-server processes alive after close: $left")
        assertEquals(emptyList<Long>(), left)
    }

    /**
     * Finds the user's own Claude Code and runs `claude.exe --version`, once, and nothing else: no `auth` command,
     * no chat, no prompt, no update. Nothing of the user's Claude configuration is read.
     */
    @Test(timeout = 120_000)
    fun `the user's claude is found and answers its version`() {
        assumeTrue(System.getProperty("mike.live") == "true")
        assumeTrue(EngineProcesses.isWindows)
        val install = ClaudeLocator().locate()
        say("claude: ${install?.executable?.path}, version ${install?.version}")
        assertTrue("no Claude Code found on this computer", install != null)
        assertTrue(install!!.executable.path, install.executable.name.lowercase(Locale.ROOT).endsWith(".exe"))
        assertTrue(install.version, ClaudeCodeVersion.isAtLeast(install.version))
    }
}
