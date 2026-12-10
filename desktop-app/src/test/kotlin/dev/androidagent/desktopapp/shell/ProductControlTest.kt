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

package dev.androidagent.desktopapp.shell

import dev.androidagent.node.Engine
import dev.androidagent.runtime.desktop.DesktopPaths
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.ZoneId
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class ProductControlTest {
    private val root = TestRoots.make()
    private val folders = AppFolders(DesktopPaths(root))
    private val platform = ShellPlatform()
    private val opened: MutableList<Engine> = Collections.synchronizedList(mutableListOf())
    @Volatile private var claudeFound = true

    private fun control(lifecycle: Lifecycle = Lifecycle(exit = {}, halt = {}), closeWindow: () -> Unit = {}) = ProductControl(
        lifecycle = lifecycle,
        folders = folders,
        diagnostics = DiagnosticsBundle(
            folders.paths.logs, folders.diagnostics, System.getProperty("user.home"),
            { listOf("Mike 0.17.0") }, { 1_796_731_200_000L }, ZoneId.of("UTC"),
        ),
        terminal = { engine -> opened += engine; true },
        claudeFound = { claudeFound },
        platform = platform,
        closeWindow = closeWindow,
    )

    @Test
    fun `quit runs the lifecycle stop`() {
        val exited = CountDownLatch(1)
        val codes = Collections.synchronizedList(mutableListOf<Int>())
        val steps = Collections.synchronizedList(mutableListOf<String>())
        val lifecycle = Lifecycle(exit = { codes += it; exited.countDown() }, halt = { codes += -it; exited.countDown() })
        lifecycle.onStop("node") { steps += "node closed" }
        var windowClosed = 0
        val control = control(lifecycle) { windowClosed++ }
        control.quit()
        control.quit()
        assertTrue("the stop ended within 10 s", exited.await(10, TimeUnit.SECONDS))
        assertEquals(listOf("node closed"), steps)
        assertEquals(listOf(0), codes)
        assertEquals(1, windowClosed)
    }

    @Test
    fun `writeDiagnostics writes a bundle under diagnostics and returns its path a failure returns null`() = runTest {
        folders.paths.logs.mkdirs()
        File(folders.paths.logs, "mike-0.log").writeText("a line\n")
        val written = control().writeDiagnostics()
        assertNotNull(written)
        val path = File(written!!)
        assertEquals(folders.diagnostics, path.parentFile)
        assertTrue(path.isFile)
        assertEquals(folders.paths.logs.path, control().logsFolder)

        folders.diagnostics.deleteRecursively()
        folders.diagnostics.writeText("a file where the folder goes")
        assertNull(control().writeDiagnostics())
    }

    @Test
    fun `canSignInInTerminal is true for Claude only, when Claude Code is found`() {
        val control = control()
        assertTrue(control.canSignInInTerminal(Engine.CLAUDE))
        assertFalse(control.canSignInInTerminal(Engine.CODEX))
        assertFalse(control.canSignInInTerminal(Engine.ANTIGRAVITY))
        claudeFound = false
        assertFalse(control.canSignInInTerminal(Engine.CLAUDE))
    }

    @Test
    fun `signInInTerminal for Codex is false`() {
        val control = control()
        assertFalse(control.signInInTerminal(Engine.CODEX))
        assertEquals(emptyList<Engine>(), opened)
        assertTrue(control.signInInTerminal(Engine.CLAUDE))
        assertEquals(listOf(Engine.CLAUDE), opened)
        control.openLogsFolder()
        assertEquals("no log folder yet: nothing to open", emptyList<String>(), platform.shown)
        folders.paths.logs.mkdirs()
        control.openLogsFolder()
        assertEquals(listOf(folders.paths.logs.path), platform.shown)
    }
}
