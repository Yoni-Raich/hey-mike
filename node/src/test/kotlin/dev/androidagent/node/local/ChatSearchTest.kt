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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.node.ChatHit
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class ChatSearchTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    /** A chat [id] titled [title], holding [messages], last active at [at]. */
    private suspend fun LocalNodeHarness.chat(id: String, title: String, at: Long, vararg messages: String) {
        // After start-up: it removes the blank chats it finds, and this one is blank until its messages are in.
        quiet()
        store.createSession(EngineKind.CODEX, id)
        store.rename(id, title)
        messages.forEachIndexed { n, text -> store.append(ChatMessage("$id-m$n", id, "user", text, createdAt = at + n)) }
    }

    private suspend fun LocalNodeHarness.search(text: String, limit: Int = 20): List<ChatHit> {
        quiet()
        return (node.ask(Query.SearchChats(text, limit)) as QueryResult.Chats).hits
    }

    @Test
    fun `a title match comes before a message match`() = runTest {
        val h = harness()
        // The message match is the newer chat, and still comes second.
        h.chat("in-message", "Groceries", 5_000, "remember the budget for March")
        h.chat("in-title", "Budget plan", 1_000, "nothing here")
        val hits = h.search("budget")
        assertEquals(listOf("in-title", "in-message"), hits.map { it.chatId })
        assertEquals(ChatHit("in-title", "Budget plan"), hits[0])
        assertNull(hits[0].messageId)
        assertEquals("in-message-m0", hits[1].messageId)
        assertEquals("Groceries", hits[1].title)
        assertEquals("remember the budget for March", hits[1].snippet)
    }

    @Test
    fun `the match ignores letter case`() = runTest {
        val h = harness()
        h.chat("c1", "Chat", 1_000, "The QUICK brown fox")
        h.chat("c2", "שיחה על תקציב", 2_000, "שלום")
        assertEquals(listOf("c1"), h.search("quick").map { it.chatId })
        assertEquals(listOf("c1"), h.search("Quick Brown").map { it.chatId })
        assertEquals(listOf("c2"), h.search("תקציב").map { it.chatId })
    }

    @Test
    fun `the snippet is at most 160 characters and holds the match`() = runTest {
        val h = harness()
        val long = "a".repeat(400) + " NEEDLE in\nthe middle " + "b".repeat(400)
        h.chat("c1", "Chat", 1_000, long)
        h.chat("c2", "Chat", 2_000, "needle" + "c".repeat(300))
        h.chat("c3", "Chat", 3_000, "d".repeat(300) + "needle")
        for (hit in h.search("needle")) {
            val snippet = hit.snippet!!
            assertTrue("${hit.chatId}: ${snippet.length}", snippet.length <= 160)
            assertTrue(hit.chatId, snippet.contains("needle", ignoreCase = true))
            assertTrue("a snippet is one line", '\n' !in snippet)
        }
        assertEquals(3, h.search("needle").size)
    }

    @Test
    fun `limit 3 gives 3`() = runTest {
        val h = harness()
        for (n in 1..6) h.chat("c$n", if (n % 2 == 0) "Topic $n" else "Other", n * 1_000L, "about the topic")
        assertEquals(3, h.search("topic", limit = 3).size)
        // The limit is clamped to 1..100.
        assertEquals(1, h.search("topic", limit = 0).size)
        assertEquals(6, h.search("topic", limit = 1_000).size)
    }

    @Test
    fun `blank text gives nothing`() = runTest {
        val h = harness()
        h.chat("c1", "Anything", 1_000, "   ")
        assertEquals(emptyList<ChatHit>(), h.search(""))
        assertEquals(emptyList<ChatHit>(), h.search("   "))
    }

    @Test
    fun `a deleted chat is never a hit`() = runTest {
        val h = harness()
        h.chat("kept", "Plans", 1_000, "trip")
        h.chat("gone", "Plans too", 2_000, "trip")
        h.store.deleteSession("gone")
        assertEquals(listOf("kept"), h.search("plans").map { it.chatId })
        assertEquals(listOf("kept"), h.search("trip").map { it.chatId })
    }
}
