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

package dev.androidagent.desktop.rules

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The approval and the question card, end to end on the whole app (task C2; rules 29 to 36 of
 * `2d-facts.md`): which pane a key answers for, what the node offers, the fold, the way in with
 * Ctrl+Shift+A, what a screen reader is told, and what a denial leaves behind.
 */
class CardRulesTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
    private val edge: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

    private fun AppTest.approvals(): List<AnswerApproval> = sent().filterIsInstance<AnswerApproval>()

    private fun AppTest.questions(): List<AnswerQuestion> = sent().filterIsInstance<AnswerQuestion>()

    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun AppTest.focused(tag: String): Boolean = compose.onNodeWithTag(tag).isFocused()

    private fun AppTest.open(chatId: String, newPane: Boolean = false) {
        ui.openChat(chatId, newPane = newPane)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
    }

    private fun AppTest.key(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        advance(0)
    }

    /** A press on the start corner of the [index]th card tagged [tag]: it takes the focus, nothing is answered. */
    private fun AppTest.focusCard(tag: String, index: Int = 0) {
        compose.onAllNodesWithTag(tag, useUnmergedTree = true)[index].performMouseInput { moveTo(Offset(4f, 4f)); press(); release() }
        advance(0)
    }

    private fun AppTest.titleOf(chatId: String): String = node.state.value.chats.first { it.id == chatId }.title

    private fun String.plain(): String = filterNot { it in '\u200E'..'\u200F' || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }

    private fun SemanticsNode.allTexts(): List<String> =
        config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } + children.flatMap { it.allTexts() }

    // ---- 29: the keys answer the focused pane's card ----

    @Test
    fun `Y, N, S answer the card of the focused pane only`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        open(SampleIds.APPROVAL_FILES, newPane = true)
        assertEquals(2, compose.onAllNodesWithTag(DockTags.approvalCard, useUnmergedTree = true).fetchSemanticsNodes().size)
        // The focus is in pane 1's composer: no key answers either card.
        assertTrue(focused(ComposerTags.field(1)))
        key(Key.Y)
        key(Key.N)
        key(Key.S)
        assertEquals(emptyList<AnswerApproval>(), approvals())
        // Pane 1's card has the focus: Y answers pane 1's chat only.
        focusCard(DockTags.approvalCard, index = 1)
        key(Key.Y)
        assertEquals(listOf(SampleIds.APPROVAL_FILES to ApprovalChoice.ALLOW), approvals().map { it.chatId to it.choice })
        advance(500)
        assertTrue("the other pane's card is still there, unanswered", exists(DockTags.approvalCard))
        assertTrue("the focus went back to the composer of pane 1", focused(ComposerTags.field(1)))
        key(Key.N)
        assertEquals("N in the composer answers nothing", 1, approvals().size)
        // Pane 0's card: S is its own.
        ui.focusedPane = 0
        advance(0)
        focusCard(DockTags.approvalCard, index = 0)
        key(Key.S)
        assertEquals(
            listOf(SampleIds.APPROVAL_FILES to ApprovalChoice.ALLOW, SampleIds.APPROVAL to ApprovalChoice.ALLOW_FOR_CHAT),
            approvals().map { it.chatId to it.choice },
        )
    }

    // ---- 31: the choices are the node's ----

    @Test
    fun `Allow for this chat is offered exactly when the node offers it`() = appTest(busy) {
        val chats = listOf(SampleIds.APPROVAL, SampleIds.APPROVAL_FILES, SampleIds.APPROVAL_NETWORK, SampleIds.APPROVAL_TOOL, SampleIds.APPROVAL_OTHER)
        for (chat in chats) {
            open(chat)
            val offered = ApprovalChoice.ALLOW_FOR_CHAT in runBlocking { node.chat(chat).first() }.run.approval!!.choices
            assertEquals(chat, offered, exists(DockTags.approvalAllowForChat))
        }
        // The node changes its mind while the card is open: the button follows, and so does the S key.
        open(SampleIds.APPROVAL)
        assertTrue(exists(DockTags.approvalAllowForChat))
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = it.run.approval!!.copy(choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY)))) }
        advance(500)
        assertFalse(exists(DockTags.approvalAllowForChat))
        focusCard(DockTags.approvalCard)
        key(Key.S)
        assertEquals(emptyList<AnswerApproval>(), approvals())
        node.setChat(SampleIds.APPROVAL) {
            it.copy(run = it.run.copy(approval = it.run.approval!!.copy(choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY, ApprovalChoice.ALLOW_FOR_CHAT))))
        }
        advance(500)
        assertTrue(exists(DockTags.approvalAllowForChat))
        key(Key.S)
        assertEquals(listOf(ApprovalChoice.ALLOW_FOR_CHAT), approvals().map { it.choice })
    }

    // ---- 32: the fold ----

    @Test
    fun `a long approval folds at 12 lines`() {
        for (language in Language.entries) {
            appTest(edge, language = language) {
                open(SampleIds.EDGE_LONG_APPROVAL)
                val whole = runBlocking { node.chat(SampleIds.EDGE_LONG_APPROVAL).first() }.run.approval!!.command!!
                assertEquals(30, whole.lines().size)
                val shown = compose.onNodeWithTag(DockTags.approvalCommand, useUnmergedTree = true).fetchSemanticsNode().allTexts().joinToString("")
                assertEquals("$language: folded to 12 lines", whole.lines().take(12), shown.lines())
                assertTrue("$language: Show all is offered", exists(DockTags.showAll))
                compose.onNodeWithTag(DockTags.showAll).performClick()
                advance(0)
                val all = compose.onNodeWithTag(DockTags.approvalCommand, useUnmergedTree = true).fetchSemanticsNode().allTexts().joinToString("")
                assertEquals("$language: the whole command, nothing cut", whole, all)
                assertEquals("folding is no answer", emptyList<AnswerApproval>(), approvals())
            }
        }
    }

    // ---- 33: Ctrl+Shift+A ----

    @Test
    fun `Ctrl+Shift+A opens the chat with the oldest request and puts the focus on its card`() = appTest(busy) {
        val waiting = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)
        for (chat in node.state.value.chats.filter { it.status in waiting }) {
            node.setChat(chat.id) { it.copy(summary = it.summary!!.copy(statusSince = if (chat.id == SampleIds.APPROVAL_NETWORK) 1L else 1_000L)) }
        }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        key(Key.A, ctrl = true, shift = true)
        advance(0)
        assertEquals(SampleIds.APPROVAL_NETWORK, ui.focused?.chatId)
        assertTrue("its card has the focus", focused(DockTags.approvalCard))
        // The card is new to the screen: its keys wait before they answer (no key answers in the first 400 ms).
        key(Key.Y)
        assertEquals(emptyList<AnswerApproval>(), approvals())
        advance(DockCardKeys.ARM_MILLIS + 100)
        key(Key.Y)
        assertEquals(listOf(SampleIds.APPROVAL_NETWORK), approvals().map { it.chatId })
        // The next oldest is another chat's.
        key(Key.A, ctrl = true, shift = true)
        advance(0)
        assertTrue(ui.focused?.chatId != SampleIds.APPROVAL_NETWORK)
    }

    // ---- 34: the announcement ----

    @Test
    fun `the assertive announcement names the chat`() {
        for (language in Language.entries) {
            appTest(busy, language = language) {
                open(SampleIds.APPROVAL)
                open(SampleIds.QUESTION, newPane = true)
                for ((tag, chat, index) in listOf(Triple(DockTags.approvalCard, SampleIds.APPROVAL, 0), Triple(DockTags.questionCard, SampleIds.QUESTION, 0))) {
                    val config = compose.onAllNodesWithTag(tag, useUnmergedTree = true)[index].fetchSemanticsNode().config
                    assertEquals("$language $chat", LiveRegionMode.Assertive, config[SemanticsProperties.LiveRegion])
                    val said = config[SemanticsProperties.ContentDescription].joinToString(" ").plain()
                    assertTrue("$language: \"$said\" names \"${titleOf(chat)}\"", titleOf(chat).plain() in said)
                }
                // The approval's announcement names its own chat, not the focused pane's.
                val approvalSaid = compose.onNodeWithTag(DockTags.approvalCard, useUnmergedTree = true).fetchSemanticsNode()
                    .config[SemanticsProperties.ContentDescription].joinToString(" ").plain()
                assertFalse(approvalSaid, titleOf(SampleIds.QUESTION).plain() in approvalSaid)
            }
        }
    }

    // ---- 35: the question's keys ----

    @Test
    fun `digits answer a question, O goes to the composer, K skips`() {
        appTest(busy) {
            open(SampleIds.QUESTION)
            focusCard(DockTags.questionCard)
            key(Key.Four)
            key(Key.Nine)
            assertEquals("a digit with no option does nothing", emptyList<AnswerQuestion>(), questions())
            key(Key.Two)
            assertEquals(listOf("מאי"), questions().map { it.answer })
            assertEquals(SampleIds.QUESTION, questions().single().chatId)
        }
        appTest(busy) {
            open(SampleIds.QUESTION)
            focusCard(DockTags.questionCard)
            key(Key.O)
            compose.onNodeWithTag(ComposerTags.field(0)).assertIsFocused()
            assertEquals(emptyList<AnswerQuestion>(), questions())
            assertTrue("the question stays", exists(DockTags.questionCard))
        }
        appTest(busy) {
            open(SampleIds.QUESTION)
            focusCard(DockTags.questionCard)
            key(Key.K)
            assertNull("Skip declines with no answer", questions().single().answer)
        }
        // The click and the digit are one answer: whichever comes first.
        appTest(busy) {
            open(SampleIds.QUESTION)
            compose.onNodeWithTag(DockTags.option(1)).performClick()
            advance(0)
            key(Key.Two)
            assertEquals(1, questions().size)
        }
    }

    // ---- 36: a denial ----

    @Test
    fun `a denied approval ends the run and the note You denied is drawn`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        val title = runBlocking { node.chat(SampleIds.APPROVAL).first() }.run.approval!!.title
        focusCard(DockTags.approvalCard)
        key(Key.N)
        assertEquals(listOf(ApprovalChoice.DENY), approvals().map { it.choice })
        advance(500)
        val after = runBlocking { node.chat(SampleIds.APPROVAL).first() }
        assertTrue("the run ended", after.run.stage == dev.androidagent.node.RunStage.IDLE)
        assertFalse(after.composer.canStop)
        assertFalse("the card is gone", exists(DockTags.approvalCard))
        val texts = compose.onAllNodes(SemanticsMatcher("root") { it.parent == null }, useUnmergedTree = true).fetchSemanticsNodes()
            .flatMap { it.allTexts() }.map { it.plain() }
        assertTrue("You denied: $title in $texts", texts.any { "You denied: $title" in it })
        assertTrue("the composer is back", exists(ComposerTags.field(0)))
    }
}
