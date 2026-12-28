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
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopClaudeComputerTest {
    private var status = RuntimeStatus(RuntimePhase.READY, "Claude Code 2.1.300")
    private var name = "first"
    private val calls = mutableListOf<List<Any>>()
    private val process: Process = ProcessHandleFreeProcess()

    private val computer = DesktopClaudeComputer(
        instructionsNow = { "You are on $name." },
        status = { status },
        start = { chatId, cwd, files, env, args ->
            calls += listOf(chatId, cwd, files, env, args)
            process
        },
    )

    @Test fun `ASK is acceptEdits and asks, FULL is bypassPermissions and does not`() {
        assertEquals("acceptEdits", computer.permissionMode)
        assertTrue(computer.askUser)
        assertEquals("acceptEdits", computer.permissionMode(fullAccess = false))
        assertTrue(computer.askUser(fullAccess = false))
        assertEquals("bypassPermissions", computer.permissionMode(fullAccess = true))
        assertFalse(computer.askUser(fullAccess = true))
    }

    @Test fun `instructions are read on each access`() {
        assertEquals("You are on first.", computer.instructions)
        name = "second"
        assertEquals("You are on second.", computer.instructions)
    }

    @Test fun `notReady is the host's message, or the fallback when blank`() {
        status = RuntimeStatus(RuntimePhase.MISSING, "Claude Code is not installed on this computer.")
        assertEquals("Claude Code is not installed on this computer.", computer.notReady)
        status = RuntimeStatus(RuntimePhase.ERROR, "  ")
        assertEquals("Claude Code is not ready on this computer.", computer.notReady)
    }

    @Test fun `startChat passes every argument through`() = runTest {
        val files = mapOf("system.md" to "text")
        val env = mapOf("A" to "1")
        val args: (Map<String, String>) -> List<String> = { listOf("--x") }
        val started = computer.startChat("chat-1", "C:\\פרויקט one", files, env, args)
        assertSame(process, started)
        assertEquals(1, calls.size)
        val call = calls.single()
        assertEquals("chat-1", call[0])
        assertEquals("C:\\פרויקט one", call[1])
        assertSame(files, call[2])
        assertSame(env, call[3])
        assertSame(args, call[4])
    }
}

/** A Process that is never started: only its identity matters here. */
private class ProcessHandleFreeProcess : Process() {
    override fun getOutputStream() = java.io.OutputStream.nullOutputStream()
    override fun getInputStream() = java.io.InputStream.nullInputStream()
    override fun getErrorStream() = java.io.InputStream.nullInputStream()
    override fun waitFor() = 0
    override fun exitValue() = 0
    override fun destroy() = Unit
}
