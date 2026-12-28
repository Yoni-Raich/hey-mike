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

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.RunPhase
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.HelperStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ChatListProjectorTest {
    @Test fun phoneHintsNeverWriteLocalPinsOrFolderBindings() {
        val chat = ChatSummary("a", "Example", "pc", dev.androidagent.node.Engine.CODEX, 1L, 1L)
        val local = chat.copy(id = "b", pinned = true, pinOrder = 8L)
        val base = listOf(chat, local)
        val hints = dev.androidagent.core.PhoneLibrary(mapOf(
            "a" to dev.androidagent.core.LibraryHint(true, "one", "Work"),
            "b" to dev.androidagent.core.LibraryHint(false, "two", "Other"),
        ))
        val projected = withLibrary(base, hints)
        assertTrue(projected.first().phonePinned)
        assertFalse(projected.first().pinned)
        assertEquals("Work", projected.first().phoneProjectName)
        assertEquals(null, projected.first().folder)
        assertTrue(projected.last().pinned)
        assertEquals(8L, projected.last().pinOrder)
        assertSame(base, withLibrary(base, dev.androidagent.core.PhoneLibrary()))
        val library = hints.copy(projects = mapOf("one" to dev.androidagent.core.LibraryProject("WORK", true, true)))
        val grouped = withLibrary(base, library).first()
        assertEquals(sharedProjects(library).single().name, grouped.phoneProjectName)
        assertTrue(grouped.phoneProjectHere)
    }

    private fun chats(vararg facts: ChatFacts): Map<String, ChatFacts> = facts.associateBy { it.session.id }

    /** A projector over [source], and every list it emitted, collected from the start. */
    private fun TestScope.projector(source: MutableStateFlow<Map<String, ChatFacts>>): Pair<ChatListProjector, List<List<ChatSummary>>> {
        val projector = ChatListProjector(backgroundScope, source)
        val seen = mutableListOf<List<ChatSummary>>()
        backgroundScope.launch { projector.chats.collect { seen += it } }
        runCurrent()
        return projector to seen
    }

    @Test
    fun `200 changes that touch only streamed text emit nothing new`() = runTest {
        val running = chatFacts("a").copy(run = live(RunPhase.THINKING))
        val source = MutableStateFlow(chats(running, chatFacts("b", updatedAt = 900)))
        val (projector, seen) = projector(source)
        val before = projector.chats.value
        assertEquals(ChatStatus.WORKING, before.first { it.id == "a" }.status)
        val emitted = seen.size
        val built = projector.built
        assertEquals(2, built)
        repeat(200) { piece ->
            // A new map and a new RunState each time; only the run's text moves.
            source.value = chats(running.copy(run = running.run!!.copy(status = "Writing… piece $piece")), chatFacts("b", updatedAt = 900))
            runCurrent()
        }
        assertSame(before, projector.chats.value)
        assertEquals(emitted, seen.size)
        // Not only equal: no summary was even rebuilt.
        assertEquals(built, projector.built)

        // A change the list shows does come through.
        source.value = chats(running.copy(run = live(RunPhase.TOOL, tool = "shell")), chatFacts("b", updatedAt = 900))
        runCurrent()
        assertNotSame(before, projector.chats.value)
        assertEquals("shell", projector.chats.value.first { it.id == "a" }.statusDetail)
        assertEquals(built + 1, projector.built)
    }

    @Test
    fun `a change in one chat leaves every other summary the same instance (===)`() = runTest {
        val ids = (1..20).map { "chat-$it" }
        val source = MutableStateFlow(chats(*ids.mapIndexed { i, id -> chatFacts(id, updatedAt = 1_000L + i) }.toTypedArray()))
        val (projector, _) = projector(source)
        val before = projector.chats.value.associateBy { it.id }

        source.value = source.value + ("chat-7" to source.value.getValue("chat-7").copy(meta = ChatMeta(markedUnread = true)))
        runCurrent()
        val after = projector.chats.value.associateBy { it.id }
        for (id in ids) {
            if (id == "chat-7") {
                assertNotSame(before.getValue(id), after.getValue(id))
                assertTrue(after.getValue(id).unread)
            } else {
                assertSame(id, before.getValue(id), after.getValue(id))
            }
        }
    }

    @Test
    fun `the order is latest activity first, and a pinned chat's order does not depend on it`() = runTest {
        val old = chatFacts("old", updatedAt = 100).copy(meta = ChatMeta(pinned = true, pinOrder = 3))
        val middle = chatFacts("middle", updatedAt = 500)
        val new = chatFacts("new", updatedAt = 900).copy(meta = ChatMeta(pinned = true, pinOrder = 1))
        val source = MutableStateFlow(chats(old, middle, new))
        val (projector, _) = projector(source)
        assertEquals(listOf("new", "middle", "old"), projector.chats.value.map { it.id })

        // New activity moves a pinned chat in the list; its pin order stays.
        source.value = chats(old.copy(session = old.session.copy(updatedAt = 1_500)), middle, new)
        runCurrent()
        assertEquals(listOf("old", "new", "middle"), projector.chats.value.map { it.id })
        assertEquals(3L, projector.chats.value.first { it.id == "old" }.pinOrder)
        assertEquals(1L, projector.chats.value.first { it.id == "new" }.pinOrder)

        // Pinning moves nothing in the list.
        source.value = chats(old.copy(session = old.session.copy(updatedAt = 1_500)), middle.copy(meta = ChatMeta(pinned = true, pinOrder = 2)), new)
        runCurrent()
        assertEquals(listOf("old", "new", "middle"), projector.chats.value.map { it.id })
    }

    @Test
    fun `a removed chat leaves the list`() = runTest {
        val source = MutableStateFlow(chats(chatFacts("a", updatedAt = 1), chatFacts("b", updatedAt = 2)))
        val (projector, _) = projector(source)
        val b = projector.chats.value.first { it.id == "b" }
        source.value = chats(chatFacts("b", updatedAt = 2))
        runCurrent()
        assertEquals(listOf("b"), projector.chats.value.map { it.id })
        assertSame(b, projector.chats.value.single())
        source.value = emptyMap()
        runCurrent()
        assertTrue(projector.chats.value.isEmpty())
    }

    @Test
    fun `a helper's need shows on its parent, from the helper chat's own card`() = runTest {
        val parent = chatFacts("parent", updatedAt = 10).copy(
            run = live(RunPhase.THINKING),
            helpers = listOf(helper(HelperStatus.WAITING_FOR_USER, chatId = "child", parent = "parent")),
        )
        val child = chatFacts("child", updatedAt = 20).copy(
            session = chatFacts("child").session.copy(parentSessionId = "parent"),
            run = live(RunPhase.THINKING),
            cards = Cards(approval = APPROVAL),
        )
        val source = MutableStateFlow(chats(parent, child))
        val (projector, _) = projector(source)
        val shown = projector.chats.value.associateBy { it.id }
        assertEquals(ChatStatus.NEEDS_APPROVAL, shown.getValue("child").status)
        assertFalse(shown.getValue("child").fromHelper)
        assertEquals(ChatStatus.NEEDS_APPROVAL, shown.getValue("parent").status)
        assertTrue(shown.getValue("parent").fromHelper)
        assertEquals("parent", shown.getValue("child").parentChatId)
        assertEquals(NODE_ID, shown.getValue("parent").homeNodeId)
    }
}
