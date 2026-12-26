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

package dev.androidagent.uilogic

import dev.androidagent.core.ChatMessage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutgoingMessagesTest {
    private fun message(id: String, text: String, role: String = "user", at: Long = 10) = ChatMessage(id, "chat", role, text, at)
    private fun sent(id: String, text: String, handedOver: Boolean = false) =
        OutgoingMessage(id, "chat", text, sentAt = 10, handedOver = handedOver)

    @Test fun showsASendUnderTheChatAtOnce() {
        val shown = withOutgoing(listOf(message("a", "Hi")), listOf(sent("out", "Next")), "chat")
        assertEquals(listOf("a", "out"), shown.map { it.id })
        assertEquals("user", shown.last().role)
    }

    @Test fun keepsASendOutOfOtherChats() {
        val stored = listOf(message("a", "Hi"))
        assertEquals(stored, withOutgoing(stored, listOf(sent("out", "Next")), "other"))
        val outgoing = listOf(sent("out", "Next"))
        assertEquals(outgoing, settleOutgoing(outgoing, "other", listOf(message("b", "Next"))))
    }

    @Test fun theStoredCopyTakesTheRowOver() {
        val stored = listOf(message("a", "Hi"), message("b", "Next"))
        val settled = settleOutgoing(listOf(sent("out", "Next")), "chat", stored)
        assertEquals(stored, withOutgoing(stored, settled, "chat"))
        assertEquals(mapOf("b" to "out"), outgoingKeys(settled))
        // Later updates of the chat change nothing.
        assertEquals(settled, settleOutgoing(settled, "chat", stored + message("c", "Next")))
    }

    @Test fun theRowCacheFollowsASendFromTheTapToItsReply() {
        val before = listOf(message("a", "Hi"), message("r", "Hello", "assistant"))
        val stored = before + message("b", "Next")
        val out = listOf(sent("out", "Next"))
        val settled = settleOutgoing(out, "chat", stored)
        val steps = listOf(
            withOutgoing(before, out, "chat"),
            withOutgoing(stored, settled, "chat"),
            withOutgoing(stored + message("s", "On", "assistant"), settled, "chat"),
            withOutgoing(stored + message("s", "On it", "assistant"), settled, "chat"),
            // A message sent into the run stands under the reply until it is stored.
            withOutgoing(stored + message("s", "On it", "assistant"), settled + sent("more", "Also this"), "chat"),
        )
        val view = ChatRunView(ownRun = true, busy = true, statusLine = true)
        val cache = ChatRowCache()
        steps.forEach { messages -> assertEquals(chatListRows(messages, view), cache.project(messages, view)) }
    }

    @Test fun aChangedMessageStandsAloneFromTheTap() {
        val before = listOf(message("a", "Hi"), message("r", "Hello", "assistant"), message("b", "Next"), message("s", "On it", "assistant"))
        val out = listOf(sent("out", "Other").copy(replaces = "b"))
        val shown = withOutgoing(before, out, "chat")
        assertEquals(listOf("a", "r", "out"), shown.map { it.id })
        // Cut in the store too now, then answered.
        val stored = before.take(2) + message("n", "Other")
        val settled = settleOutgoing(out, "chat", stored)
        assertEquals(stored, withOutgoing(stored, settled, "chat"))
        val view = ChatRunView(ownRun = true, busy = true, statusLine = true)
        val cache = ChatRowCache()
        listOf(before, shown, stored, stored + message("t", "Yes", "assistant")).forEach { messages ->
            assertEquals(chatListRows(messages, view), cache.project(messages, view))
        }
        // Refused before anything was cut: the chat is whole again, with the reason under it.
        val refused = before + message("e", "Run failed", role = "system")
        assertEquals(refused, withOutgoing(refused, settleOutgoing(out.map { it.copy(handedOver = true) }, "chat", refused), "chat"))
    }

    @Test fun theSameWordsSentTwiceStayTwoRows() {
        val outgoing = listOf(sent("one", "yes"), sent("two", "yes"))
        val old = message("old", "yes", at = 9)
        val first = settleOutgoing(outgoing, "chat", listOf(old, message("n1", "yes")))
        assertEquals(listOf("n1", null), first.map { it.messageId })
        val both = settleOutgoing(first, "chat", listOf(old, message("n1", "yes"), message("n2", "yes")))
        assertEquals(mapOf("n1" to "one", "n2" to "two"), outgoingKeys(both))
    }

    @Test fun matchesAPromptThatNamesItsFiles() {
        val stored = message("b", "Read it\n\nAttached files on this computer:\nC:/a.pdf")
        assertEquals("b", settleOutgoing(listOf(sent("out", "Read it")), "chat", listOf(stored)).single().messageId)
        val other = message("b", "Read it all")
        assertTrue(settleOutgoing(listOf(sent("out", "Read it")), "chat", listOf(other)).single().pending)
    }

    @Test fun anErrorEndsOnlyASendThatWasHandedOver() {
        val failed = listOf(message("s", "Run failed", role = "system"))
        assertTrue(settleOutgoing(listOf(sent("out", "Next", handedOver = true)), "chat", failed).isEmpty())
        assertEquals(1, settleOutgoing(listOf(sent("out", "Next")), "chat", failed).size)
        val older = listOf(message("s", "Run failed", role = "system", at = 9))
        assertEquals(1, settleOutgoing(listOf(sent("out", "Next", handedOver = true)), "chat", older).size)
    }

    @Test fun aSlowRunIsWaitedForAsLongAsItRuns() = runBlocking {
        var checks = 0
        val end = awaitSent({ checks < 5000 }, { false }, { true }, 8) { checks++ }
        assertEquals(SentEnd.STORED, end)
        assertEquals(5000, checks)
    }

    @Test fun aQueuedSendLeavesTheBubbleToTheQueue() = runBlocking {
        assertEquals(SentEnd.QUEUED, awaitSent({ true }, { true }, { false }, 8) {})
    }

    @Test fun theWaitEndsOnceNothingRuns() = runBlocking {
        var pauses = 0
        val end = awaitSent({ true }, { false }, { pauses in 3..5 }, 8) { pauses++ }
        assertEquals(SentEnd.IDLE, end)
        // Three idle checks, three running ones that reset the count, then nine idle.
        assertEquals(14, pauses)
    }
}
