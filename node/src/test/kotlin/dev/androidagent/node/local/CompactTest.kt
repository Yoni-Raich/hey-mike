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


package dev.androidagent.node.local

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.CompactResult
import dev.androidagent.core.EngineKind
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.Compact
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `Compact` (task 11). */
@OptIn(ExperimentalCoroutinesApi::class)
class CompactTest : RunNodeTest() {
    /** A chat on [kind] that ran one turn, so it has a thread. */
    private suspend fun LocalNodeHarness.ranOnce(kind: EngineKind, chatId: String): String {
        running(kind, chatId, ScriptedRun.build { reply("Hello back") }, text = "Hello")
        quiet()
        assertNotNull(chat(chatId).engineThreadId)
        return chatId
    }

    @Test
    fun `compact on a chat with no thread is NOT_READY`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "no-thread")
        assertEquals(RefusalCode.NOT_READY, h.refusal(Compact(id(), chatId)))
        val chat = h.chat(chatId)
        assertNull(chat.compactingSince)
        assertTrue(chat.composer.canSubmit)
        assertTrue(h.codex.compacts.isEmpty())
    }

    @Test
    fun `compact on a running chat is BUSY`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "running")
        assertEquals(RefusalCode.BUSY, h.refusal(Compact(id(), chatId)))
        assertNull(h.chat(chatId).compactingSince)
    }

    @Test
    fun `during compact the composer is blocked and Submit is NOT_READY`() = runTest {
        val h = harness()
        val chatId = h.ranOnce(EngineKind.CODEX, "blocked")
        h.advance(7_000)
        h.accepted(Compact(id(), chatId))
        val compacting = h.chat(chatId)
        assertEquals(h.now(), compacting.compactingSince)
        assertEquals(ComposerBlock.COMPACTING, compacting.composer.blocked)
        assertFalse(compacting.composer.canSubmit)
        assertEquals(RefusalCode.NOT_READY, h.refusal(Submit(id(), chatId, "Not now")))
        assertNull(h.chat(chatId).user("Not now"))
        h.quiet()
    }

    @Test
    fun `after it a note says what happened and compactingSince is null`() = runTest {
        val h = harness()
        val chatId = h.ranOnce(EngineKind.CLAUDE, "compacted")
        val thread = h.chat(chatId).engineThreadId!!
        h.accepted(Compact(id(), chatId))
        h.quiet()

        val after = h.chat(chatId)
        assertNull(after.compactingSince)
        assertNull(after.composer.blocked)
        assertTrue(after.composer.canSubmit)
        assertEquals(listOf(thread), h.claude.compacts)
        // The thread was opened again for the chat, with its level, before the compact.
        val reopened = h.claude.opened.last()
        assertEquals(thread, reopened.threadId)
        assertEquals(chatId, reopened.chat!!.sessionId)
        // Core stamps its own messages with the wall clock, the node with its clock: the note is found by its role.
        val note = after.messages.single { it.role == MessageRole.NOTE }
        assertTrue(note.text, note.text.startsWith("Chat compacted"))
        assertEquals(listOf("Hello"), after.userTexts())
    }

    @Test
    fun `a failing compact appends the failure and unblocks`() = runTest {
        val h = harness(wrap = { fake -> failingCompact(fake, "Compaction is not available for this thread.") })
        val chatId = h.ranOnce(EngineKind.CODEX, "fails")
        h.accepted(Compact(id(), chatId))
        h.quiet()
        val after = h.chat(chatId)
        assertNull(after.compactingSince)
        assertTrue(after.composer.canSubmit)
        assertEquals("Compaction failed: Compaction is not available for this thread.", after.messages.single { it.role == MessageRole.NOTE }.text)
    }

    @Test
    fun `a failure that names a path is not shown`() = runTest {
        val h = harness(wrap = { fake -> failingCompact(fake, "Could not read C:\\Users\\someone\\.codex\\auth.json") })
        val chatId = h.ranOnce(EngineKind.CODEX, "path")
        h.accepted(Compact(id(), chatId))
        h.quiet()
        val note = h.chat(chatId).messages.single { it.role == MessageRole.NOTE }.text
        assertEquals("Compaction failed: The engine did not confirm it.", note)
    }

    @Test
    fun `a second Compact changes nothing`() = runTest {
        val h = harness()
        val chatId = h.ranOnce(EngineKind.CODEX, "twice")
        h.accepted(Compact(id(), chatId))
        val since = h.chat(chatId).compactingSince
        assertNotNull(since)
        h.advance(10)
        h.accepted(Compact(id(), chatId))
        assertEquals(since, h.chat(chatId).compactingSince)
        h.quiet()
        assertEquals(1, h.codex.compacts.size)
        assertEquals(1, h.chat(chatId).messages.count { it.role == MessageRole.NOTE && it.text.startsWith("Chat compacted") })
    }

    private fun failingCompact(fake: FakeAgentEngine, message: String): AgentEngine =
        if (fake.kind != EngineKind.CODEX) fake else object : AgentEngine by fake {
            override suspend fun compact(threadId: String): CompactResult? = throw IllegalStateException(message)
        }
}
