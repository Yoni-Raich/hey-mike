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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatRowsTest {
    private fun message(id: String, role: String, text: String = id) = ChatMessage(id, "s", role, text, 0L)

    @Test fun streamingReusesFinishedTurnsButRefreshesAllBlocksOfTheCurrentReply() {
        val cache = ChatRowCache()
        val live = ChatRunView(true, true, true)
        val start = listOf(message("u", "user"), message("a", "assistant"), message("t", "tool"),
            message("b", "assistant"), message("u2", "USER"), message("c", "assistant"),
            message("r", "remote_activity"))
        val before = cache.project(start, live)
        val stream = message("d", "assistant", " more ").copy(state = "streaming")
        val after = cache.project(start + stream, live)
        assertEquals(chatListRows(start + stream, live), after)
        for (index in 0..3) assertSame(before[index], after[index])
        assertEquals("c\n\nmore", (after[5] as MessageRow).copyText)
        assertEquals("c", (before[5] as MessageRow).copyText)
        assertTrue((before.last() as RemoteActivityRow).live)
    }

    @Test fun cachedRowsMatchFullFoldAcrossSyncEditsRunChangesAndRemovedTurns() {
        val cache = ChatRowCache()
        val only = message("a", "assistant")
        val hidden = message("empty", "assistant", " ").copy(state = "streaming")
        val prompt = message("u", "user")
        val first = listOf(only, hidden, message("t", "tool"), prompt)
        val second = first + listOf(message("b", "assistant"), message("r", "remote_activity"), hidden.copy(id = "end"))
        val edited = second.toMutableList()
        val views = listOf(ChatRunView(true, true, false), ChatRunView(true, false, false),
            ChatRunView(false, false, false))
        fun check(items: List<ChatMessage>) {
            for (view in views) assertEquals(chatListRows(items, view), cache.project(items, view))
        }
        check(first)
        check(second)
        check(edited + message("next", "user"))
        check(edited)
        edited[0] = only.copy(text = "corrected")
        check(edited)
        check(edited.drop(2))
        check(listOf(only, hidden))
        check(emptyList())
        check(second.map { it.copy(sessionId = "other") })
    }

    // Compare the two paths in the same JVM. Timing is diagnostic only.
    @Test fun longChatReplay() {
        val history = (0 until 1000).flatMap { i ->
            listOf(message("u$i", "user"), message("a$i", "assistant", "first block ".repeat(20)),
                message("t$i", "tool"), message("b$i", "assistant", "second block ".repeat(20)))
        } + message("last", "user")
        val live = ChatRunView(true, true, true)
        val cache = ChatRowCache()
        val full = mutableListOf<Long>()
        val cached = mutableListOf<Long>()
        repeat(120) { i ->
            val input = history + message("reply", "assistant", "word ".repeat(i + 1)).copy(state = "streaming")
            fun timed(samples: MutableList<Long>, fold: () -> List<ChatRow>): List<ChatRow> {
                val start = System.nanoTime()
                val result = fold()
                if (i >= 20) samples += System.nanoTime() - start
                return result
            }
            fun original() = timed(full) { chatListRows(input, live) }
            fun incremental() = timed(cached) { cache.project(input, live) }
            if (i % 2 == 0) assertEquals(original(), incremental()) else assertEquals(incremental(), original())
        }
        println("Median row preparation (ns): full=${full.sorted()[49]}, cached=${cached.sorted()[49]}")
    }

    @Test fun backToBackToolMessagesFoldIntoOneRow() {
        val rows = chatRows(
            listOf(
                message("u1", "user"),
                message("t1", "tool", "open_app: ok"),
                message("t2", "tool", "read_ui: {}"),
                message("t3", "tool", "tap: ok"),
                message("a1", "assistant"),
                message("t4", "tool", "read_ui: {}"),
            ),
            running = false,
        )
        assertEquals(listOf("u1", "actions-t1", "a1", "actions-t4"), rows.map { it.key })
        assertEquals(3, (rows[1] as ActionsRow).steps.size)
        assertFalse((rows[3] as ActionsRow).live)
    }

    @Test fun onlyATrailingGroupIsLive() {
        val messages = listOf(message("t1", "tool"), message("a1", "assistant"), message("t2", "tool"))
        val rows = chatRows(messages, running = true)
        assertFalse((rows[0] as ActionsRow).live)
        assertTrue((rows[2] as ActionsRow).live)
    }

    @Test fun systemMessagesStayOnTheirOwn() {
        val rows = chatRows(listOf(message("s1", "system"), message("t1", "tool")), running = false)
        assertTrue(rows[0] is MessageRow)
        assertTrue(rows[1] is ActionsRow)
    }

    @Test fun labelsCountTheActions() {
        assertEquals("1 action on your phone", actionsLabel(1, live = false))
        assertEquals("5 actions on your phone", actionsLabel(5, live = false))
        assertEquals("Working on your phone · 3", actionsLabel(3, live = true))
        assertEquals("Working on your phone", actionsLabel(0, live = true))
    }

    @Test fun toolsReadAsWhatHappened() {
        assertEquals("read_ui", toolNameOf(message("t", "tool", "read_ui: {\"nodes\":[]}")))
        assertEquals("Read the screen", toolStepLabel("read_ui"))
        assertEquals("Opened a link", toolStepLabel("open_intent"))
        assertEquals("Ran a workflow", toolStepLabel("run_workflow"))
        assertEquals("Ran a workflow", toolStepLabel("workflow_runner"))
        // A tool the map does not know still reads as words, not as its id.
        assertEquals("Remember capability", toolStepLabel("remember_capability"))
        assertEquals("Reading the screen", runStatusLabel("read ui"))
        assertEquals("Waiting for approval", runStatusLabel("Waiting for approval"))
    }

    @Test
    fun workflowSuggestionsAreOfferedOnlyAfterARunThatOperatedThePhone() {
        fun tool(id: String, name: String) = message(id, "tool", "$name: ok")
        fun reply(state: String = "complete") = ChatMessage("r", "s", "assistant", "Done", 0L, state)
        val ask = message("u", "user", "turn on wireless debugging")
        val operated = listOf(ask, tool("1", "open_app"), tool("2", "tap_node"), tool("3", "read_ui"),
            tool("4", "set_text"), tool("5", "tap"), reply())
        assertTrue(offersWorkflowSuggestion(operated, running = false))
        // Not while the run is going, and not before the reply is finished.
        assertFalse(offersWorkflowSuggestion(operated, running = true))
        assertFalse(offersWorkflowSuggestion(operated.dropLast(1) + reply("streaming"), running = false))
        // Reading the screen is not a sequence worth saving.
        val onlyLooked = listOf(ask, tool("1", "read_ui"), tool("2", "read_ui"), tool("3", "screenshot"),
            tool("4", "read_ui"), reply())
        assertFalse(offersWorkflowSuggestion(onlyLooked, running = false))
        // The answer to the suggestion itself does not offer another one.
        val suggested = operated + message("u2", "user", SUGGEST_WORKFLOWS_PROMPT) +
            (1..5).map { tool("s$it", "tap") } + reply()
        assertFalse(offersWorkflowSuggestion(suggested, running = false))
    }

    @Test fun aComputersStepsFoldIntoOneRowOfTheirOwn() {
        val rows = chatRows(
            listOf(
                message("u1", "user"),
                message("r1", "remote_activity", "Command execution\n\nls"),
                message("r2", "remote_activity", "Thinking\n\n"),
                message("r3", "remote_activity", "Command execution\n\ncat a"),
                message("a1", "assistant"),
            ),
            running = false,
        )
        assertEquals(listOf("u1", "remote-r1", "a1"), rows.map { it.key })
        assertEquals(3, (rows[1] as RemoteActivityRow).steps.size)
        assertFalse((rows[1] as RemoteActivityRow).live)
    }

    @Test fun whatRanOnThePhoneAndOnTheComputerNeverMerge() {
        val rows = chatRows(
            listOf(
                message("t1", "tool", "read_ui: ok"),
                message("r1", "remote_activity", "Command execution\n\nls"),
                message("r2", "remote_activity", "Command execution\n\ncat a"),
                message("t2", "tool", "tap: ok"),
            ),
            running = true,
        )
        assertEquals(listOf("actions-t1", "remote-r1", "actions-t2"), rows.map { it.key })
        assertFalse((rows[0] as ActionsRow).live)
        assertFalse((rows[1] as RemoteActivityRow).live)
        assertTrue((rows[2] as ActionsRow).live)
    }

    @Test fun onlyATrailingComputerGroupIsLive() {
        val messages = listOf(message("r1", "remote_activity"), message("a1", "assistant"), message("r2", "remote_activity"))
        val rows = chatRows(messages, running = true)
        assertFalse((rows[0] as RemoteActivityRow).live)
        assertTrue((rows[2] as RemoteActivityRow).live)
    }

    @Test fun aLongPressOnAnyAgentBlockCopiesItsWholeTurn() {
        val messages = listOf(
            message("u1", "user", "ask"),
            message("a1", "assistant", "first block"),
            message("r1", "remote_activity", "Command execution\n\nls"),
            message("a2", "assistant", "final block"),
            message("u2", "user", "again"),
            message("a3", "assistant", "reply"),
        )
        val copies = turnCopyTexts(messages)
        assertEquals(setOf("a1", "a2", "a3"), copies.keys)
        assertEquals("first block\n\nfinal block", copies["a1"])
        assertEquals("first block\n\nfinal block", copies["a2"])
        assertEquals("reply", copies["a3"])
        val rows = chatRows(messages, running = false).filterIsInstance<MessageRow>()
        assertEquals(listOf("a1", "a2", "a3"), rows.filter { it.copyText != null }.map { it.message.id })
    }

    @Test fun aReplyStillStreamingCopiesWhatIsThereSoFar() {
        val streaming = ChatMessage("a1", "s", "assistant", "partial", 0L, "streaming")
        assertEquals("partial", turnCopyTexts(listOf(message("u", "user"), streaming))["a1"])
    }

    @Test fun onlyTheLastTextBlockOfEachReplyGetsACopyShortcut() {
        val rows = chatRows(listOf(
            message("u1", "user", "ask"),
            message("a1", "assistant", "progress"),
            message("tool", "tool", "private tool output"),
            message("a2", "assistant", "answer"),
            message("u2", "user", "again"),
            message("a3", "assistant", "answer"),
            message("media", "assistant", ""),
        ), running = false).filterIsInstance<MessageRow>()
        assertEquals(listOf("a2", "a3"), rows.filter { it.showCopyAction }.map { it.message.id })
        assertEquals("progress\n\nanswer", rows.first { it.message.id == "a2" }.copyText)
    }

    @Test fun anActiveReplyDoesNotGetAFinishedCopyShortcut() {
        val messages = listOf(
            message("u1", "user", "first"),
            message("a1", "assistant", "done"),
            message("u2", "user", "second"),
            message("a2", "assistant", "working"),
        )
        assertEquals(listOf("a1"), chatRows(messages, running = true).filterIsInstance<MessageRow>()
            .filter { it.showCopyAction }.map { it.message.id })
        val streaming = ChatMessage("a3", "s", "assistant", "partial", 0L, "streaming")
        assertFalse(chatRows(listOf(streaming), running = false).filterIsInstance<MessageRow>().single().showCopyAction)
    }
}
