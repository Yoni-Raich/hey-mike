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

package dev.androidagent.engineclaude

import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `endProcess` ends one chat's `claude` process and leaves the others running. */
class ClaudeEndProcessTest {
    private val home = Files.createTempDirectory("claude-home").toFile()
    private val workspace = File(Files.createTempDirectory("claude-ws").toFile(), "פרויקט שלי").apply { mkdirs() }
    private val host = FakeHost(home)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val events = CopyOnWriteArrayList<EngineEvent>()
    private val engine = ClaudeCodeEngine(host, FakeToolServers()).also { engine ->
        scope.launch(start = CoroutineStart.UNDISPATCHED) { engine.events.collect { events += it } }
    }

    @After fun tearDown() {
        runBlocking { runCatching { withTimeout(10_000) { engine.close() } } }
        scope.cancel()
        home.deleteRecursively()
        workspace.parentFile.deleteRecursively()
    }

    private suspend fun begin(): Pair<String, String> {
        val id = engine.openSession(workspace, null, "sonnet", emptyList())
        return id to engine.startTurn(id, "hello", emptyList(), null, null, DeviceCapabilities(), null)
    }

    @Test fun endProcessEndsOnlyThatChatsProcess() = runBlocking {
        val (threadOfA, turnOfA) = begin()
        val (threadOfB, turnOfB) = begin()
        val (a, b) = host.chats()
        assertEquals(threadOfA, a.after("--session-id"))
        assertEquals(threadOfB, b.after("--session-id"))
        assertTrue(a.isAlive && b.isAlive)

        engine.endProcess(threadOfA)

        assertFalse(a.isAlive)
        assertTrue(a.forced)
        assertTrue(b.isAlive)
        // A's turn ends as interrupted; B's goes on.
        val deadline = System.currentTimeMillis() + 5_000
        while (events.none { it is EngineEvent.TurnFinished && it.turnId == turnOfA } && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
        assertEquals("interrupted", events.filterIsInstance<EngineEvent.TurnFinished>().single { it.turnId == turnOfA }.status)
        assertTrue(events.none { it is EngineEvent.TurnFinished && it.turnId == turnOfB })
        assertEquals(0, host.stopAllCalls)
    }

    @Test fun endProcessOfAnUnknownThreadDoesNothing() = runBlocking {
        begin()
        val chat = host.chats().single()
        engine.endProcess("no-such-thread")
        assertTrue(chat.isAlive)
        assertEquals(0, host.stopAllCalls)
    }
}
