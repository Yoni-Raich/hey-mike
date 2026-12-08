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

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Approvals and questions. Contract: `ApprovalCard`, `QuestionCard`, `AnswerApproval`, `AnswerQuestion`, `Submit`; the status precedence of `ChatStatus`. */
abstract class CardConformance : NodeConformance() {
    private fun approvalRun() = ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") }

    private fun questionRun() = ScriptedRun.build { question("Which month?", listOf("May", "June")); reply("June it is") }

    /** A chat whose run waits for the approval of `gradle test`. */
    private suspend fun NodeHarness.waitingForApproval(): String {
        val chatId = newChat()
        script(chatId, approvalRun())
        accepted(Submit(id(), chatId, "Test it"))
        quiet()
        return chatId
    }

    private suspend fun NodeHarness.waitingForAnswer(): String {
        val chatId = newChat()
        script(chatId, questionRun())
        accepted(Submit(id(), chatId, "Plan the trip"))
        quiet()
        return chatId
    }

    @Test
    fun `an approval shows NEEDS_APPROVAL and the card - ALLOW clears it and the run goes on`() = runTest {
        val h = open()
        val chatId = h.waitingForApproval()
        val waiting = h.chat(chatId)
        val card = waiting.run.approval!!
        assertEquals(ChatStatus.NEEDS_APPROVAL, waiting.status())
        assertEquals(ChatStatus.NEEDS_APPROVAL, h.listed(chatId)!!.status)
        assertEquals("gradle test", card.command)
        assertTrue(ApprovalChoice.ALLOW in card.choices)
        assertTrue(ApprovalChoice.DENY in card.choices)
        assertFalse(waiting.replied("All green"))

        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW))
        val answered = h.chat(chatId)
        assertNull(answered.run.approval)
        assertNotEquals(ChatStatus.NEEDS_APPROVAL, answered.status())
        h.quiet()
        val done = h.chat(chatId)
        assertTrue(done.replied("All green"))
        assertEquals(ChatStatus.DONE, done.status())
        h.quietAndConsistent()
    }

    @Test
    fun `DENY clears it`() = runTest {
        val h = open()
        val chatId = h.waitingForApproval()
        val card = h.chat(chatId).run.approval!!
        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.DENY))
        assertNull(h.chat(chatId).run.approval)
        h.quiet()
        val after = h.chat(chatId)
        assertNull(after.run.approval)
        assertFalse(after.run.active)
        assertNotEquals(ChatStatus.NEEDS_APPROVAL, after.status())
        assertFalse(after.replied("All green"))
        h.quietAndConsistent()
    }

    @Test
    fun `a choice that was not offered is INVALID`() = runTest {
        val h = open()
        val chatId = h.waitingForApproval()
        val card = h.chat(chatId).run.approval!!
        val missing = listOf(ApprovalChoice.ALLOW_FOR_CHAT, ApprovalChoice.ALLOW, ApprovalChoice.DENY).firstOrNull { it !in card.choices }
        assumeTrue("The card offers every choice", missing != null)
        assertEquals(RefusalCode.INVALID, h.refusal(AnswerApproval(id(), chatId, card.id, missing!!)))
        val still = h.chat(chatId)
        assertEquals(card, still.run.approval)
        assertEquals(ChatStatus.NEEDS_APPROVAL, still.status())
        h.quietAndConsistent()
    }

    @Test
    fun `an answer to a card that is gone is NOT_FOUND`() = runTest {
        val h = open()
        val chatId = h.waitingForApproval()
        val card = h.chat(chatId).run.approval!!
        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW)))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerQuestion(id(), chatId, "no-such-question", "Yes")))
        h.quiet()
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.DENY)))
        assertTrue(h.chat(chatId).replied("All green"))
        h.quietAndConsistent()
    }

    @Test
    fun `a question shows NEEDS_ANSWER, composer answersRequest is true, and typed text answers it`() = runTest {
        val h = open()
        val chatId = h.waitingForAnswer()
        val waiting = h.chat(chatId)
        val question = waiting.run.question!!
        assertEquals(ChatStatus.NEEDS_ANSWER, waiting.status())
        assertEquals("Which month?", question.question)
        assertEquals(listOf("May", "June"), question.options)
        assertTrue(waiting.composer.answersRequest)
        val sent = waiting.userTexts()

        h.accepted(Submit(id(), chatId, "June"))
        val answered = h.chat(chatId)
        assertNull(answered.run.question)
        assertFalse(answered.composer.answersRequest)
        assertEquals(sent, answered.userTexts())
        assertTrue(answered.queued.isEmpty())
        h.quiet()
        val done = h.chat(chatId)
        assertTrue(done.replied("June it is"))
        assertEquals(ChatStatus.DONE, done.status())
        h.quietAndConsistent()
    }

    @Test
    fun `a skipped question (answer = null) clears the card`() = runTest {
        val h = open()
        val chatId = h.waitingForAnswer()
        val question = h.chat(chatId).run.question!!
        h.accepted(AnswerQuestion(id(), chatId, question.id, answer = null))
        val skipped = h.chat(chatId)
        assertNull(skipped.run.question)
        assertFalse(skipped.composer.answersRequest)
        assertNotEquals(ChatStatus.NEEDS_ANSWER, skipped.status())
        h.quiet()
        assertNull(h.chat(chatId).run.question)
        assertNotEquals(ChatStatus.NEEDS_ANSWER, h.chat(chatId).status())
        h.quietAndConsistent()
    }

    @Test
    fun `a card wins over WORKING in the status`() = runTest {
        val h = open()
        val chatId = h.waitingForApproval()
        val chat = h.chat(chatId)
        assertNotNull(chat.run.approval)
        assertTrue("The run is still live while it waits", chat.run.active)
        assertEquals(ChatStatus.NEEDS_APPROVAL, chat.status())
        assertTrue(chat.summary!!.needsYou)
        assertFalse(chat.summary!!.inProgress)
        assertEquals(chat.summary, h.listed(chatId))
        h.quietAndConsistent()
    }
}
