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
package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ChatBranchTest {
    private val session = ChatSession("c", "t", 0, 0, engineThreadId = "now", engine = EngineKind.CODEX)
    private fun message(id: String, at: Long, role: String = "assistant") = ChatMessage(id, "c", role, id, at)
    private fun point(message: String, engine: EngineKind = EngineKind.CODEX, thread: String = "now") = TurnPoint(message, engine, thread, "p-$message")

    @Test fun `the latest point of the chat's own engine is used and later words are owed`() {
        val kept = listOf(message("a", 10), message("b", 20), message("c", 30), message("d", 40))
        val next = ChatBranch.continueAt(session, kept, listOf(point("a"), point("b"), point("c", EngineKind.CLAUDE, "other"), point("gone")), 50)
        assertEquals(ForkPoint("p-b", listOf("now")), next.fork)
        assertNull(next.engineThreadId)
        assertEquals(20L, next.catchUpFrom)
    }

    @Test fun `with a point the time is always kept so a turn that never started is owed`() {
        val next = ChatBranch.continueAt(session, listOf(message("a", 10), message("n", 20, "system")), listOf(point("a")), 50)
        assertEquals(10L, next.catchUpFrom)
    }

    @Test fun `without a point everything kept is owed`() {
        val next = ChatBranch.continueAt(session, listOf(message("a", 10)), emptyList(), 50)
        assertNull(next.fork)
        assertEquals(0L, next.catchUpFrom)
        assertNull(ChatBranch.continueAt(session, emptyList(), emptyList(), 50).catchUpFrom)
    }

    @Test fun `the thread the point was made in comes first and the current one is the spare`() {
        val next = ChatBranch.continueAt(session, listOf(message("a", 10)), listOf(point("a", thread = "old")), 50)
        assertEquals(listOf("old", "now"), next.fork!!.threads)
        // Cut again before the new thread had its first turn.
        val again = ChatBranch.continueAt(next, listOf(message("a", 10)), listOf(point("a", thread = "old")), 50)
        assertEquals(listOf("old", "now"), again.fork!!.threads)
    }

    @Test fun `words the engine had not been given yet stay owed`() {
        val next = ChatBranch.continueAt(session.copy(catchUpFrom = 5), listOf(message("synced", 8), message("a", 10)), listOf(point("a")), 50)
        assertEquals(5L, next.catchUpFrom)
        // No thread and no fork: that number belongs to a thread that never was.
        val fresh = session.copy(engineThreadId = null, catchUpFrom = 0)
        assertEquals(10L, ChatBranch.continueAt(fresh, listOf(message("a", 10)), listOf(point("a")), 50).catchUpFrom)
    }

    @Test fun `a parked thread that saw a removed message is let go`() {
        val parked = mapOf(EngineKind.CLAUDE to ParkedThread("early", 49), EngineKind.ANTIGRAVITY to ParkedThread("late", 50))
        val next = ChatBranch.continueAt(session.copy(parked = parked), listOf(message("a", 10)), emptyList(), 50)
        assertEquals(setOf(EngineKind.CLAUDE), next.parked.keys)
    }

    @Test fun `changing engine drops a fork that has not begun`() {
        val waiting = session.copy(engineThreadId = "half made", fork = ForkPoint("p", listOf("now")), catchUpFrom = 20)
        val next = EngineSwitch.switch(waiting, EngineKind.CLAUDE, 60)
        assertNull(next.fork)
        assertTrue(next.parked.isEmpty())
        assertEquals(0L, next.catchUpFrom)
    }

    @Test fun `a large file stays behind unless a message shows it and links are not followed`() {
        val root = Files.createTempDirectory("chat-copy").toFile()
        try {
            val from = File(root, "from").apply { mkdirs() }
            val outside = File(root, "outside").apply { mkdirs(); File(this, "secret").writeText("s") }
            File(from, "big.bin").writeBytes(ByteArray(20))
            File(from, "shown.bin").writeBytes(ByteArray(20))
            File(from, "sub").mkdirs()
            File(from, "sub/a").writeBytes(ByteArray(5))
            File(from, "sub/b").writeBytes(ByteArray(5))
            val linked = runCatching { Files.createSymbolicLink(File(from, "link").toPath(), outside.toPath()) }.isSuccess
            val to = File(root, "to")
            val left = ChatFolderCopy(maxFile = 10, maxTotal = 26).copy(from, to, setOf(File(from, "shown.bin").path))
            assertEquals(listOf("big.bin", "sub/b"), left)
            assertTrue(File(to, "shown.bin").exists() && File(to, "sub/a").exists())
            if (linked) assertFalse(File(to, "link").exists())
        } finally { root.deleteRecursively() }
    }
}
