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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.runtime.desktop.ClaudeLocator
import dev.androidagent.runtime.desktop.CodexPackageInstaller
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopHostsTest {
    private val setup = FakeHostsSetup()
    private val paths = setup.paths
    private val environment = mutableMapOf("PATH" to "C:\\Windows")
    private val inherited: () -> Map<String, String> = { environment }

    private class CodexCall(val paths: DesktopPaths, val installer: CodexPackageInstaller, val home: File?, val inherited: () -> Map<String, String>)
    private class ClaudeCall(val paths: DesktopPaths, val locator: ClaudeLocator, val inherited: () -> Map<String, String>)

    private val codexCalls = mutableListOf<CodexCall>()
    private val claudeCalls = mutableListOf<ClaudeCall>()
    private val codexFakes = mutableListOf<FakeRuntimeHost>()

    private fun hosts(): DesktopHosts = DesktopHosts.forWindows(
        paths,
        inherited,
        newCodexHost = { p, installer, home, env ->
            codexCalls += CodexCall(p, installer, home, env)
            FakeRuntimeHost(p.codexScratch).also { codexFakes += it }
        },
        newClaudeHost = { p, locator, env ->
            claudeCalls += ClaudeCall(p, locator, env)
            DesktopHosts.ClaudeParts(setup.claude, { _, _, _, _, _ -> error("no process") }, { setup.forgotten += it })
        },
    )

    @After fun cleanUp() = setup.delete()

    @Test fun `the Codex hosts get an environment without the Rust logging names, in any spelling, and Claude's is untouched`() {
        environment["rust_log"] = "trace"
        environment["RUST_BACKTRACE"] = "full"
        environment["Rust_Lib_Backtrace"] = "1"
        environment["CODEX_HOME"] = "D:\\somewhere"
        hosts()
        assertEquals(2, codexCalls.size)
        for (call in codexCalls) {
            val seen = call.inherited()
            assertEquals(setOf("PATH", "CODEX_HOME"), seen.keys)
        }
        assertTrue(claudeCalls.single().inherited().keys.containsAll(listOf("rust_log", "RUST_BACKTRACE")))
        // The status guard still sees the whole environment.
        assertTrue(inherited().containsKey("CODEX_HOME"))
    }

    @Test fun `the account host gets Mike's codex-home and the chat host none`() = runTest {
        val hosts = hosts()
        assertEquals(2, codexCalls.size)
        assertEquals(File(paths.root, "codex-home"), codexCalls[0].home)
        assertSame(paths.codexHome, codexCalls[0].home)
        assertNull(codexCalls[1].home)
        codexCalls.forEach { assertSame(paths, it.paths); assertEquals(inherited(), it.inherited()) }
        assertEquals(1, claudeCalls.size)
        assertSame(paths, claudeCalls.single().paths)
        assertSame(inherited, claudeCalls.single().inherited)

        // The account engine's host is the one made with Mike's home, the chat engine's the one made with none.
        hosts.codexAccount.prepare()
        assertEquals(1, codexFakes[0].prepares.get())
        assertEquals(0, codexFakes[1].prepares.get())
        hosts.codexChat.prepare()
        assertEquals(1, codexFakes[1].prepares.get())
        hosts.claudeForget("chat-1")
        assertEquals(listOf("chat-1"), setup.forgotten)
        // Building the hosts wrote nothing: no home, no runtime folder.
        assertFalse(paths.codexHome.exists())
        assertFalse(paths.codexRuntime.exists())
    }

    @Test fun `both Codex hosts share one installer on paths_codexRuntime`() {
        hosts()
        val installer = codexCalls[0].installer
        assertSame(installer, codexCalls[1].installer)
        assertTrue(installer.executable.absolutePath.startsWith(paths.codexRuntime.absolutePath + File.separator))
    }

    @Test fun `stopAll stops both Codex hosts and every Claude process, and a host that throws does not stop the others`() = runTest {
        val hosts = hosts()
        codexFakes[0].failStop = true
        hosts.stopAll()
        assertEquals(1, codexFakes[0].stops.get())
        assertEquals(1, codexFakes[1].stops.get())
        assertEquals(1, setup.claude.stopAlls.get())

        codexFakes[0].failStop = false
        codexFakes[1].failStop = true
        setup.claude.failStopAll = true
        hosts.stopAll()
        assertEquals(2, codexFakes[0].stops.get())
        assertEquals(2, codexFakes[1].stops.get())
        assertEquals(2, setup.claude.stopAlls.get())
    }

    @Test fun `a status that names an engine's config folder reaches the node as a plain sentence`() = runTest {
        val hosts = hosts()
        val chat = codexFakes[1]
        val userCodex = "C:\\Users\\someone\\.codex\\config.toml"
        chat.status.value = RuntimeStatus(RuntimePhase.ERROR, "Codex did not start: cannot read $userCodex", version = "0.1")
        assertEquals(RuntimeStatus(RuntimePhase.ERROR, "Codex is not ready on this computer.", version = "0.1"), hosts.codexChat.status.value)
        assertEquals("Codex is not ready on this computer.", hosts.codexChat.status.first().message)

        environment["codex_home"] = "D:\\My Codex"
        chat.status.value = RuntimeStatus(RuntimePhase.ERROR, "Codex did not start: d:/my codex/auth.json is locked")
        assertEquals("Codex is not ready on this computer.", hosts.codexChat.status.value.message)

        codexFakes[0].status.value = RuntimeStatus(RuntimePhase.ERROR, "Could not write ${File(paths.codexHome, "auth.json").path}")
        assertEquals("Codex is not ready on this computer.", hosts.codexAccount.status.value.message)

        environment["CLAUDE_CONFIG_DIR"] = "E:\\claude settings"
        setup.claude.status.value = RuntimeStatus(RuntimePhase.ERROR, "Claude Code failed in E:\\Claude Settings\\x")
        assertEquals("Claude Code is not ready on this computer.", hosts.claude.status.value.message)
        setup.claude.status.value = RuntimeStatus(RuntimePhase.ERROR, "see /home/someone/.claude/settings.json")
        assertEquals("Claude Code is not ready on this computer.", hosts.claude.status.value.message)

        // Text that names no such folder passes as it is.
        val plain = RuntimeStatus(RuntimePhase.PREPARING, "Downloading Codex", progress = 0.5f)
        chat.status.value = plain
        assertEquals(plain, hosts.codexChat.status.value)
        setup.claude.status.value = RuntimeStatus(RuntimePhase.READY, "Claude Code 2.1.300", version = "2.1.300")
        assertEquals("Claude Code 2.1.300", hosts.claude.status.value.message)
        setup.claude.status.value = RuntimeStatus(RuntimePhase.ERROR, "Claude Code 2.1.1 is too old. Run `claude update`.")
        assertEquals("Claude Code 2.1.1 is too old. Run `claude update`.", hosts.claude.status.value.message)
    }

    @Test fun `the real hosts are built without starting or writing anything`() {
        val hosts = DesktopHosts.forWindows(paths, inherited)
        assertEquals(RuntimePhase.MISSING, hosts.codexAccount.status.value.phase)
        assertEquals(RuntimePhase.MISSING, hosts.codexChat.status.value.phase)
        assertEquals(RuntimePhase.MISSING, hosts.claude.status.value.phase)
        assertEquals(paths.codexScratch, hosts.codexChat.homeDirectory)
        assertEquals(paths.claudeScratch, hosts.claude.homeDirectory)
        assertEquals(emptyList<String>(), setup.root.list()!!.toList())
    }
}
