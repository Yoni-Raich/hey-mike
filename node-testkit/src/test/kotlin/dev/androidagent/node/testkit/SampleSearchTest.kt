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

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatHit
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleSearchTest {
    private fun installed(): ScriptedNode = SampleNodes.edgeCases().also { SampleSearch.install(it) }

    private suspend fun ScriptedNode.search(text: String, limit: Int = 20): List<ChatHit> {
        val result = ask(Query.SearchChats(text, limit))
        assertTrue("$result", result is QueryResult.Chats)
        return (result as QueryResult.Chats).hits
    }

    @Test
    fun `a word of a title finds that chat`() = runTest {
        val node = installed()
        val hits = node.search("INBOX")
        val hit = hits.single { it.chatId == SampleIds.STOPPED }
        assertEquals("Sort the inbox rules", hit.title)
        assertNull(hit.messageId)
    }

    @Test
    fun `a word of a message finds its chat and says where`() = runTest {
        val node = installed()
        val hit = node.search("newsletters").single()
        assertEquals(SampleIds.STOPPED, hit.chatId)
        assertEquals("${SampleIds.STOPPED}-m1", hit.messageId)
        assertNotNull(hit.snippet)
        assertTrue(hit.snippet!!, "newsletters" in hit.snippet!!)
        // A limit is kept.
        assertTrue(node.search("the").size > 1)
        assertEquals(1, node.search("the", limit = 1).size)
    }

    @Test
    fun `Hebrew is found`() = runTest {
        val node = installed()
        val inTitle = node.search("טיול משפחתי").single()
        assertEquals(SampleIds.QUESTION, inTitle.chatId)
        assertNull(inTitle.messageId)
        val inMessage = node.search("שלושה ימים")
        assertEquals(SampleIds.QUESTION, inMessage.single().chatId)
        assertEquals("${SampleIds.QUESTION}-m1", inMessage.single().messageId)
    }

    @Test
    fun `no match is an empty result, not an error`() = runTest {
        val node = installed()
        assertEquals(emptyList<ChatHit>(), node.search("zebra crossing quartz"))
        assertEquals(emptyList<ChatHit>(), node.search(""))
    }

    @Test
    fun `a node without install still answers with no hits`() = runTest {
        val node = SampleNodes.edgeCases()
        assertEquals(emptyList<ChatHit>(), node.search("inbox"))
    }
}
