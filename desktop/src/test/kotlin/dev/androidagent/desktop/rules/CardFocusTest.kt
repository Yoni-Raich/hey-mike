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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.PaneFocus
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Where the focus goes when a card comes and goes, on the whole app (task C2; Review Focus 3).
 * The rules are the shell's (task W, A14): a card takes the focus only when its pane holds it in
 * an empty composer ([PaneFocus.COMPOSER]); never from text, never from another place; Esc and an
 * answered or vanished card give it back to the composer.
 */
class CardFocusTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    private fun AppTest.focused(tag: String): Boolean = compose.onNodeWithTag(tag).isFocused()

    private fun AppTest.answers(): List<AnswerApproval> = sent().filterIsInstance<AnswerApproval>()

    private fun AppTest.key(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        advance(0)
    }

    private fun card(id: String = "approval-late") = ApprovalCard(
        id = id, kind = ApprovalKind.COMMAND, title = "Run a command", summary = "Delete the old build output",
        command = "rm -r build/old", choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY),
    )

    /** [SampleIds.APPROVAL] open in pane 0 with no card yet, and its composer holding the focus. */
    private fun AppTest.withoutCard() {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        ui.openChat(SampleIds.APPROVAL)
        advance(0)
        if (!focused(ComposerTags.field(0))) {
            compose.onNodeWithTag(ComposerTags.field(0)).performClick()
            advance(0)
        }
        assertTrue(focused(ComposerTags.field(0)))
    }

    private fun AppTest.cardArrives(id: String = "approval-late") {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = card(id))) }
        advance(0)
    }

    @Test
    fun `a card that appears while the composer has text leaves the focus and the caret where they were, and the next key is a letter in the field`() = appTest(busy) {
        withoutCard()
        ui.panes[0].composer = TextFieldValue("hello world", TextRange(5))
        advance(0)
        val before = ui.panes[0].composer
        cardArrives()
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertTrue("the card is on the screen", exists(DockTags.approvalCard))
        assertTrue("the composer keeps the focus", focused(ComposerTags.field(0)))
        assertEquals(PaneFocus.COMPOSER, ui.panes[0].focusIn)
        assertEquals("the text is as it was", before.text, ui.panes[0].composer.text)
        assertEquals("the caret is where it was", before.selection, ui.panes[0].composer.selection)
        // The keys that mean something to a card are letters here.
        key(Key.Y)
        key(Key.N)
        compose.onNodeWithTag(ComposerTags.field(0)).performTextInput("y")
        advance(0)
        assertEquals("helloy world", ui.panes[0].composer.text)
        assertEquals(emptyList<AnswerApproval>(), answers())
        // Even after it had time to arm.
        advance(DockCardKeys.ARM_MILLIS + 100)
        compose.onNodeWithTag(ComposerTags.field(0)).performTextInput("s")
        advance(0)
        assertEquals("helloys world", ui.panes[0].composer.text)
        assertEquals(emptyList<AnswerApproval>(), answers())
    }

    @Test
    fun `a card that appears while the composer is empty and its pane is focused takes the focus`() = appTest(busy) {
        withoutCard()
        cardArrives()
        assertTrue("the card has the focus", focused(DockTags.approvalCard))
        assertEquals(PaneFocus.DOCK, ui.panes[0].focusIn)
        // It does not answer for the key that was being pressed: nothing before the card is armed.
        key(Key.Y)
        assertEquals(emptyList<AnswerApproval>(), answers())
        advance(DockCardKeys.ARM_MILLIS + 100)
        key(Key.Y)
        assertEquals(listOf(ApprovalChoice.ALLOW), answers().map { it.choice })
    }

    @Test
    fun `a card in a pane that is not focused never takes the focus`() = appTest(busy) {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        ui.openChat(SampleIds.APPROVAL)
        ui.openChat(SampleIds.IDLE, newPane = true)
        advance(0)
        assertEquals(1, ui.focusedPane)
        assertTrue(focused(ComposerTags.field(1)))
        // Pane 0's composer is empty, but its pane is not the focused one.
        cardArrives()
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertTrue(exists(DockTags.approvalCard))
        assertTrue("the focused pane keeps its composer", focused(ComposerTags.field(1)))
        assertEquals(1, ui.focusedPane)
        // Neither does it take the focus from the list or the side area.
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        advance(0)
        compose.onNodeWithTag(ShellTags.list).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        cardArrives("approval-again")
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertTrue("the list keeps the focus", focused(ShellTags.list))
        key(Key.Y)
        assertEquals(emptyList<AnswerApproval>(), answers())
    }

    @Test
    fun `Esc in a card returns to the composer`() = appTest(busy) {
        ui.openChat(SampleIds.APPROVAL)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
        compose.onAllNodesWithTag(DockTags.approvalCard, useUnmergedTree = true)[0].performMouseInput { moveTo(Offset(4f, 4f)); press(); release() }
        advance(0)
        assertTrue(focused(DockTags.approvalCard))
        key(Key.Escape)
        assertTrue("the composer has the focus", focused(ComposerTags.field(0)))
        assertEquals(PaneFocus.COMPOSER, ui.panes[0].focusIn)
        assertEquals("Esc answers nothing", emptyList<AnswerApproval>(), answers())
        assertNull("and it does not start a stop", ui.panes[0].escArmedAt)
        assertTrue(sent().none { it is StopChat })
        assertTrue("the card is still there", exists(DockTags.approvalCard))
    }

    @Test
    fun `when the card goes, the focus returns to the composer`() {
        // Answered from the card.
        appTest(busy) {
            withoutCard()
            cardArrives()
            advance(DockCardKeys.ARM_MILLIS + 100)
            assertTrue(focused(DockTags.approvalCard))
            key(Key.Y)
            advance(500)
            assertFalse(exists(DockTags.approvalCard))
            assertTrue("answered: the composer has the focus", focused(ComposerTags.field(0)))
            assertEquals(PaneFocus.COMPOSER, ui.panes[0].focusIn)
        }
        // Answered elsewhere while the card has the focus.
        appTest(busy) {
            withoutCard()
            cardArrives()
            advance(DockCardKeys.ARM_MILLIS + 100)
            assertTrue(focused(DockTags.approvalCard))
            node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
            advance(500)
            assertFalse(exists(DockTags.approvalCard))
            assertTrue("gone elsewhere: the composer has the focus", focused(ComposerTags.field(0)))
            assertEquals(emptyList<AnswerApproval>(), answers())
        }
    }
}
