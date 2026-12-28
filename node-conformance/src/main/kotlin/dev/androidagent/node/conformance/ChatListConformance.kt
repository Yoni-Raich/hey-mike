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

package dev.androidagent.node.conformance

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MovePin
import dev.androidagent.node.PinChat
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RunStage
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.Submit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The chat list: making, closing, naming, pinning, reading and deleting chats. Spec: "State", "Rules that move from the UI into the node". */
abstract class ChatListConformance : NodeConformance() {
    @Test
    fun `a new chat is blank, idle and first in the list`() = nodeTest { h ->
        val older = h.newChat()
        h.advance(5)
        val newer = h.newChat()

        assertEquals(newer, h.node.state.value.chats.first().id)
        assertEquals(listOf(newer, older), h.node.state.value.chats.map { it.id })
        val chat = h.chat(newer)
        val summary = chat.summary!!
        assertTrue(summary.blank)
        assertEquals(ChatStatus.IDLE, summary.status)
        assertFalse(summary.unread)
        assertEquals(RunStage.IDLE, chat.run.stage)
        assertNull(chat.run.result)
        assertTrue(chat.messages.isEmpty())
        assertTrue(chat.queued.isEmpty())
        assertTrue(chat.composer.canSubmit)
        assertTrue(chat.composer.canChangeFolder)
        assertEquals(setOf(Delivery.SEND), chat.composer.choices)
    }

    @Test
    fun `CreateChat answers the new chat's id, and the same intent id sent twice makes one chat`() = nodeTest { h ->
        val intent = CreateChat(id())
        val first = h.accepted(intent).value
        val again = h.node.perform(intent)

        assertNotNull(first)
        assertEquals(IntentResult.Accepted(intent.id, first), again)
        assertEquals(listOf(first), h.node.state.value.chats.map { it.id })
        assertFalse(h.chat(first!!).gone)
    }

    @Test
    fun `closing a blank chat removes it, closing a started chat keeps it`() = nodeTest { h ->
        val blank = h.newChat()
        h.accepted(CloseBlankChat(id(), blank))
        assertTrue(h.chat(blank).gone)
        assertNull(h.listed(blank))

        // A UI sends this when it leaves a chat; for a chat that is no longer blank it is accepted and changes nothing.
        val started = h.newChat()
        h.accepted(Submit(id(), started, "Hello"))
        h.quiet()
        val before = h.chat(started)
        val listBefore = h.node.state.value.chats
        h.accepted(CloseBlankChat(id(), started))
        h.quiet()
        val kept = h.chat(started)
        assertFalse(kept.gone)
        assertEquals(before, kept)
        assertEquals(listBefore, h.node.state.value.chats)
        assertEquals(listOf("Hello"), kept.userTexts())
    }

    @Test
    fun `rename shows at once and clears titlePending`() = nodeTest { h ->
        val chatId = h.newChat()
        // The first message is what a node makes a title from; the user's name must win over it.
        h.accepted(Submit(id(), chatId, "Plan a weekend in Haifa"))
        h.accepted(RenameChat(id(), chatId, "Haifa trip"))

        assertEquals("Haifa trip", h.listed(chatId)!!.title)
        assertFalse(h.listed(chatId)!!.titlePending)
        assertEquals("Haifa trip", h.chat(chatId).summary!!.title)
        h.quiet()
        assertEquals("Haifa trip", h.listed(chatId)!!.title)
        assertFalse(h.listed(chatId)!!.titlePending)
    }

    @Test
    fun `pin orders are unique and MovePin puts a chat before another or last`() = nodeTest { h ->
        val a = h.newChat()
        val b = h.newChat()
        val c = h.newChat()
        for (chatId in listOf(a, b, c)) h.accepted(PinChat(id(), chatId, pinned = true))
        fun pinned() = h.node.state.value.chats.filter { it.pinned }.sortedBy { it.pinOrder }.map { it.id }
        fun ordersAreUnique() = h.node.state.value.chats.filter { it.pinned }.map { it.pinOrder }.let { it.size == it.toSet().size }

        assertEquals(setOf(a, b, c), pinned().toSet())
        assertTrue(ordersAreUnique())
        h.accepted(MovePin(id(), c, beforeChatId = a))
        assertEquals(pinned().indexOf(a) - 1, pinned().indexOf(c))
        assertTrue(ordersAreUnique())
        h.accepted(MovePin(id(), c, beforeChatId = null))
        assertEquals(c, pinned().last())
        h.accepted(MovePin(id(), a, beforeChatId = c))
        assertEquals(listOf(a, c), pinned().takeLast(2))
        assertTrue(ordersAreUnique())
        h.accepted(PinChat(id(), b, pinned = false))
        assertEquals(listOf(a, c), pinned())
    }

    @Test
    fun `a finished run makes the chat unread, MarkSeen clears it, MarkUnread sets it`() = nodeTest { h ->
        val chatId = h.newChat()
        h.accepted(Submit(id(), chatId, "What time is it?"))
        h.quiet()
        assertEquals(ChatStatus.DONE, h.chat(chatId).status())
        assertTrue(h.listed(chatId)!!.unread)

        h.accepted(MarkSeen(id(), chatId))
        assertFalse(h.listed(chatId)!!.unread)
        assertFalse(h.chat(chatId).summary!!.unread)
        h.accepted(MarkUnread(id(), chatId))
        assertTrue(h.listed(chatId)!!.unread)
        assertTrue(h.chat(chatId).summary!!.unread)
    }

    @Test
    fun `delete is BUSY while the chat runs and works after`() = nodeTest { h ->
        val chatId = h.newChat()
        h.start(chatId)
        assertEquals(RefusalCode.BUSY, h.refusal(DeleteChat(id(), chatId)))
        assertFalse(h.chat(chatId).gone)
        assertNotNull(h.listed(chatId))

        h.quiet()
        assertFalse(h.chat(chatId).run.active)
        h.accepted(DeleteChat(id(), chatId))
        assertTrue(h.chat(chatId).gone)
        assertNull(h.listed(chatId))
    }

    @Test
    fun `plan mode is per chat`() = nodeTest { h ->
        val a = h.newChat()
        val b = h.newChat()
        h.accepted(SetPlanMode(id(), a, on = true))
        assertTrue(h.chat(a).planMode)
        assertFalse(h.chat(b).planMode)
        h.accepted(SetPlanMode(id(), b, on = true))
        h.accepted(SetPlanMode(id(), a, on = false))
        assertFalse(h.chat(a).planMode)
        assertTrue(h.chat(b).planMode)
    }

    @Test
    fun `a draft comes back with a new version`() = nodeTest { h ->
        val chatId = h.newChat()
        val before = h.chat(chatId).draft

        // A refused message gives its text back as the draft: the node sets it, so its version moves.
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Keep this text", Delivery.STEER)))
        val restored = h.chat(chatId).draft
        assertEquals("Keep this text", restored.text)
        assertNotEquals(before.version, restored.version)

        // What the user typed since is theirs: saving it keeps the version, and a refusal does not overwrite it.
        h.accepted(SaveDraft(id(), chatId, "Something new"))
        val typed = h.chat(chatId).draft
        assertEquals("Something new", typed.text)
        assertEquals(restored.version, typed.version)
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Another text", Delivery.STEER)))
        assertEquals(typed, h.chat(chatId).draft)

        // The common flow: the UI saved the text, then sent it. That is not something new, so it comes back with a new version.
        h.accepted(SaveDraft(id(), chatId, "Send this"))
        val saved = h.chat(chatId).draft
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Send this", Delivery.STEER)))
        val back = h.chat(chatId).draft
        assertEquals("Send this", back.text)
        assertNotEquals(saved.version, back.version)
    }
}
