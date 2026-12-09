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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `AnswerApproval` and `AnswerQuestion` (task 11). */
@OptIn(ExperimentalCoroutinesApi::class)
class CardIntentsTest : RunNodeTest() {
    private fun approvalRun() = ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") }

    /** A chat on [kind] whose run waits for the approval of `gradle test`. */
    private suspend fun LocalNodeHarness.waitingForApproval(kind: EngineKind, chatId: String): String {
        running(kind, chatId, approvalRun(), text = "Test it")
        quiet()
        assertEquals(ChatStatus.NEEDS_APPROVAL, chat(chatId).summary!!.status)
        return chatId
    }

    @Test
    fun `ALLOW reaches the engine that asked, with its own request id`() = runTest {
        val h = harness()
        val chatId = h.waitingForApproval(EngineKind.CLAUDE, "claude-asks")
        val card = h.chat(chatId).run.approval!!
        assertTrue(card.id.startsWith("claude|"))
        assertEquals(setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY), card.choices)

        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW))
        assertNull(h.chat(chatId).run.approval)
        h.quiet()
        assertEquals(listOf(card.id.removePrefix("claude|") to true), h.claude.approvalAnswers)
        assertTrue(h.codex.approvalAnswers.isEmpty())
        assertTrue(h.chat(chatId).replied("All green"))
    }

    @Test
    fun `DENY reaches it as a refusal`() = runTest {
        val h = harness()
        val chatId = h.waitingForApproval(EngineKind.CODEX, "codex-asks")
        val card = h.chat(chatId).run.approval!!
        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.DENY))
        assertNull(h.chat(chatId).run.approval)
        h.quiet()
        assertEquals(listOf(card.id.removePrefix("codex|") to false), h.codex.approvalAnswers)
        val after = h.chat(chatId)
        assertFalse(after.replied("All green"))
        assertFalse(after.run.active)
    }

    @Test
    fun `in a FULL chat an approval is allowed by itself and no card shows`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "full")
        h.platform.meta.update(chatId) { it.copy(permission = h.node.core.seal.sign(chatId, PermissionLevel.FULL)) }
        h.quiet()
        val seen = mutableListOf<ChatState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { h.node.chat(chatId).collect { seen += it } }
        h.script(chatId, approvalRun())
        h.accepted(dev.androidagent.node.Submit(id(), chatId, "Test it"))
        h.quiet()

        assertEquals(1, h.codex.approvalAnswers.size)
        assertTrue(h.codex.approvalAnswers.single().second)
        assertTrue("No card was ever shown", seen.none { it.run.approval != null })
        assertTrue(seen.none { it.summary?.status == ChatStatus.NEEDS_APPROVAL })
        assertTrue(h.chat(chatId).replied("All green"))
    }

    @Test
    fun `waitingSince does not change while the card waits`() = runTest {
        val h = harness()
        h.advance(5_000)
        val chatId = h.waitingForApproval(EngineKind.CODEX, "waits")
        val card = h.chat(chatId).run.approval!!
        assertEquals(5_000L, card.waitingSince)
        h.advance(10 * 60_000)
        h.quiet()
        assertEquals(card.waitingSince, h.chat(chatId).run.approval!!.waitingSince)
        assertEquals(card, h.chat(chatId).run.approval)
    }

    @Test
    fun `an answer after the run was stopped is NOT_FOUND`() = runTest {
        val h = harness()
        val chatId = h.waitingForApproval(EngineKind.CODEX, "stopped")
        val card = h.chat(chatId).run.approval!!
        h.accepted(StopChat(id(), chatId))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW)))
        h.quiet()
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW)))
        assertTrue("No ALLOW reached the engine", h.codex.approvalAnswers.none { it.second })
        assertFalse(h.chat(chatId).replied("All green"))
    }

    @Test
    fun `an answer for another chat's card, a choice not offered, or a second answer are refused and reach no engine`() = runTest {
        val h = harness()
        val chatId = h.waitingForApproval(EngineKind.CODEX, "asks")
        val other = h.waitingForApproval(EngineKind.CODEX, "also-asks")
        val card = h.chat(chatId).run.approval!!

        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), other, card.id, ApprovalChoice.ALLOW)))
        assertEquals(RefusalCode.INVALID, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW_FOR_CHAT)))
        h.quiet()
        assertTrue(h.codex.approvalAnswers.isEmpty())
        assertNotNull(h.chat(chatId).run.approval)
        assertNotNull(h.chat(other).run.approval)

        h.accepted(AnswerApproval(id(), chatId, card.id, ApprovalChoice.DENY))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerApproval(id(), chatId, card.id, ApprovalChoice.ALLOW)))
        h.quiet()
        assertEquals(listOf(card.id.removePrefix("codex|") to false), h.codex.approvalAnswers)
        assertNotNull("The other chat's card still waits", h.chat(other).run.approval)
    }

    @Test
    fun `a question is answered by its id, and a null answer skips it`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "asks-a-question", ScriptedRun.build { question("Which month?", listOf("May", "June")); reply("Noted") })
        h.quiet()
        val question = h.chat(chatId).run.question!!
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerQuestion(id(), chatId, "no-such-question", "May")))
        h.accepted(AnswerQuestion(id(), chatId, question.id, answer = null))
        val skipped = h.chat(chatId)
        assertNull(skipped.run.question)
        assertFalse(skipped.composer.answersRequest)
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerQuestion(id(), chatId, question.id, "May")))
        h.quiet()
        assertEquals(1, h.codex.toolAnswers.size)
        assertTrue(h.chat(chatId).replied("Noted"))
    }
}
