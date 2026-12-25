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


package dev.androidagent.desktop.messages

import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.ChatState
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowsTest {
    private val edge = SampleNodes.edgeCases()

    private fun sample(id: String): ChatState = runBlocking { edge.chat(id).first() }

    @Test
    fun `tool messages between two messages form one group`() {
        val chat = chat(user(1), tool(2), tool(3), tool(4), reply(5), tool(6), user(7))
        val rows = messageRows(chat)
        assertEquals(listOf("m1", "group:m2", "m5", "group:m6", "m7"), rows.map { it.key })
        val first = rows[1] as Row.Activity
        assertEquals(listOf("m2", "m3", "m4"), first.steps.map { it.id })
        assertFalse(first.live)
        assertEquals(listOf("m6"), (rows[3] as Row.Activity).steps.map { it.id })
    }

    @Test
    fun `a group at the end of a live run is live`() {
        val live = RunView(stage = RunStage.TOOL, runId = "r", status = "Running tests", tool = "npm test", startedAt = 1)
        val rows = messageRows(chat(user(1), tool(2), tool(3), run = live))
        val group = rows.last() as Row.Activity
        assertTrue(group.live)
        assertEquals("npm test", group.running)

        // Not at the end: not live.
        val earlier = messageRows(chat(user(1), tool(2), reply(3), run = live)).first { it is Row.Activity } as Row.Activity
        assertFalse(earlier.live)
        // The run ended: not live.
        val ended = messageRows(chat(user(1), tool(2), run = RunView(result = RunResult.COMPLETED))).last() as Row.Activity
        assertFalse(ended.live)
        // The sample that works on a tool ends with a live group.
        val working = messageRows(sample(SampleIds.WORKING)).last() as Row.Activity
        assertTrue(working.live)
    }

    @Test
    fun `a stopped run says so once`() {
        val stored = reply(2).copy(text = "Stopped.", state = MessageState.INTERRUPTED)
        assertEquals(listOf("m1", Row.Stopped.key), messageRows(chat(user(1), stored, run = RunView(result = RunResult.STOPPED))).map { it.key })
        // Opened again later, with no result to go by, the stored word stays.
        assertEquals(listOf("m1", "m2"), messageRows(chat(user(1), stored)).map { it.key })
    }

    @Test
    fun `each role and each state maps to its row kind`() {
        val roles = messageRows(sample(SampleIds.EDGE_ROLES)).filterIsInstance<Row.Message>().map { it.message.role to it.kind }
        assertEquals(
            listOf(
                MessageRole.USER to MessageKind.USER,
                MessageRole.SYSTEM to MessageKind.NOTE,
                MessageRole.REMOTE_ACTIVITY to MessageKind.ROLE_LINE,
                MessageRole.SUBAGENT to MessageKind.ROLE_LINE,
                "timeline_marker" to MessageKind.PLAIN,
                MessageRole.ASSISTANT to MessageKind.REPLY,
            ),
            roles,
        )
        val states = messageRows(sample(SampleIds.EDGE_MESSAGE_STATES)).filterIsInstance<Row.Message>().map { it.message.state to it.kind }
        assertEquals(
            listOf(
                MessageState.COMPLETE to MessageKind.USER,
                MessageState.ERROR to MessageKind.FAILED,
                MessageState.FAILED to MessageKind.FAILED,
                MessageState.EXPIRED_AFTER_TAPS to MessageKind.EXPIRED,
                "archived_by_newer_node" to MessageKind.PLAIN,
            ),
            states,
        )
        assertEquals(MessageKind.NOTE, kindOf(message(1, MessageRole.NOTE, "You denied: Run a command")))
        assertEquals(MessageKind.STREAMING, kindOf(message(1, MessageRole.ASSISTANT, "Half", MessageState.STREAMING)))
        assertEquals(MessageKind.INTERRUPTED, kindOf(message(1, MessageRole.ASSISTANT, "Half", MessageState.INTERRUPTED)))
        assertEquals(MessageKind.EXPIRED, kindOf(message(1, MessageRole.ASSISTANT, "Pick one", MessageState.EXPIRED)))
        assertEquals(MessageKind.INTERRUPTED, messageRows(sample(SampleIds.QUEUE_HELD)).filterIsInstance<Row.Message>()[1].kind)
        assertEquals(MessageKind.EXPIRED, messageRows(sample(SampleIds.DONE)).filterIsInstance<Row.Message>()[1].kind)
    }

    @Test
    fun `an unknown role and an unknown state give a plain row and no crash`() {
        val rows = messageRows(chat(message(1, "a_role_from_tomorrow", "Hello"), message(2, MessageRole.ASSISTANT, "Hi", "a_state_from_tomorrow")))
        assertEquals(listOf(MessageKind.PLAIN, MessageKind.PLAIN), rows.map { (it as Row.Message).kind })
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() {
        // An unknown stage counts as live (the contract's rule) but adds no thinking or running line.
        val unknownStage = messageRows(chat(user(1), tool(2), run = RunView(stage = RunStage.UNKNOWN, status = "Doing something new", tool = "x")))
        assertEquals(listOf("m1", "group:m2"), unknownStage.map { it.key })
        assertNull((unknownStage.last() as Row.Activity).running)
        // An unknown result adds no block.
        val unknownResult = messageRows(chat(user(1), reply(2), run = RunView(result = RunResult.UNKNOWN, failure = "x")))
        assertEquals(listOf("m1", "m2"), unknownResult.map { it.key })
        // A file of an unknown root is still a message's attachment, drawn as a chip.
        val file = FileRef("c", FileRoot.UNKNOWN, "a.txt", "a.txt", 3)
        assertEquals(MessageKind.USER, kindOf(user(1).copy(attachments = listOf(file))))
        assertEquals(MessageKind.PLAIN, kindOf(message(1, "", "")))
    }

    @Test
    fun `a failed run adds one error block after the last row, an uncertain run one uncertain block, a stopped run the stopped note`() {
        val failed = messageRows(sample(SampleIds.FAILED))
        assertEquals(1, failed.count { it is Row.TurnFailed })
        val block = failed.last() as Row.TurnFailed
        assertEquals("The engine stopped answering. Try again.", block.problem.said)
        assertEquals("The engine stopped answering. Try again.", block.problem.detail)
        // The run's own failure row is the block, not a second telling of it.
        val run = RunView(stage = RunStage.ERROR, result = RunResult.FAILED, failure = "Broke")
        val told = messageRows(chat(user(1), message(2, MessageRole.SYSTEM, "Broke at C:/raw", MessageState.ERROR), run = run))
        assertEquals(listOf("m1", "failed"), told.map { it.key })
        assertEquals("Broke at C:/raw", (told.last() as Row.TurnFailed).problem.detail)

        val uncertain = messageRows(sample(SampleIds.EDGE_UNCERTAIN))
        assertEquals(1, uncertain.count { it is Row.Uncertain })
        assertTrue(uncertain.last() is Row.Uncertain)

        val stopped = messageRows(sample(SampleIds.STOPPED))
        assertEquals(Row.Stopped, stopped.last())
        assertEquals(1, stopped.count { it == Row.Stopped })

        // A limit stop is the dock's limit card, not an error block.
        assertTrue(messageRows(sample(SampleIds.LIMIT)).none { it is Row.TurnFailed })
        // A completed run adds nothing.
        assertTrue(messageRows(sample(SampleIds.IDLE)).all { it is Row.Message })
    }

    @Test
    fun `Retry is present when the last user message has no attachment and absent when it has`() {
        val failedRun = RunView(stage = RunStage.ERROR, result = RunResult.FAILED, failure = "Broke")
        val plain = messageRows(chat(user(1), reply(2), user(3), run = failedRun)).last() as Row.TurnFailed
        assertEquals("Message 3", plain.retryText)
        val file = FileRef("c", FileRoot.CHAT, "a.txt", "a.txt", 3)
        val attached = messageRows(chat(user(1), user(3).copy(attachments = listOf(file)), run = failedRun)).last() as Row.TurnFailed
        assertNull(attached.retryText)
        assertEquals("Message 1", (messageRows(chat(user(1), run = failedRun)).last() as Row.TurnFailed).retryText)
    }

    @Test
    fun `thinking shows while the stage is thinking and nothing streams or waits`() {
        val thinking = RunView(stage = RunStage.THINKING, status = "Thinking", startedAt = 1)
        assertEquals(Row.Thinking, messageRows(chat(user(1), run = thinking)).last())
        assertTrue(messageRows(chat(user(1), message(2, MessageRole.ASSISTANT, "Hal", MessageState.STREAMING), run = thinking)).none { it == Row.Thinking })
        assertTrue(messageRows(sample(SampleIds.QUESTION)).none { it == Row.Thinking })
        assertTrue(messageRows(chat(user(1), reply(2))).none { it == Row.Thinking })
    }

    @Test
    fun `find matches every place, case ignored, in message order`() {
        val chat = chat(user(1).copy(text = "Paragraph one and paragraph two"), reply(2).copy(text = "PARAGRAPH"))
        assertEquals(
            listOf(FindMatch("m1", 0..8), FindMatch("m1", 18..26), FindMatch("m2", 0..8)),
            findMatches(chat, "paragraph"),
        )
        assertEquals(emptyList<FindMatch>(), findMatches(chat, ""))
    }

    @Test
    fun `plain text drops the Markdown marks and keeps the words`() {
        val markdown = "## Plan\n\nFix `parseAge` in **AgeField.kt**, see [the docs](https://example.invalid).\n\n```kotlin\nval a = 1\n```\n\n- one\n- two"
        assertEquals("Plan\n\nFix parseAge in AgeField.kt, see the docs.\n\nval a = 1\n\n- one\n- two", plainText(markdown))
        assertEquals("snake_case_name stays", plainText("snake_case_name stays"))
    }

    @Test
    fun `a quote goes at the end of the draft, after a blank line`() {
        assertEquals("> Line one\n>\n> Line two\n\n", quoteInto("", "Line one\n\nLine two"))
        assertEquals("Thanks.\n\n> Yes\n\n", quoteInto("Thanks.  ", "Yes"))
    }

    private fun chat(vararg messages: ChatMessageView, run: RunView = RunView()) = ChatState(chatId = "c", messages = messages.toList(), run = run)

    private fun message(n: Int, role: String, text: String, state: String = MessageState.COMPLETE) =
        ChatMessageView(id = "m$n", role = role, text = text, createdAt = n.toLong(), state = state)

    private fun user(n: Int) = message(n, MessageRole.USER, "Message $n")
    private fun reply(n: Int) = message(n, MessageRole.ASSISTANT, "Reply $n")
    private fun tool(n: Int) = message(n, MessageRole.TOOL, "Step $n")
}
