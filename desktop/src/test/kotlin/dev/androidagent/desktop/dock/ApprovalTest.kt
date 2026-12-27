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

package dev.androidagent.desktop.dock

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.Intent
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class ApprovalTest {
    private fun AppTest.answers(): List<AnswerApproval> = sent().filterIsInstance<AnswerApproval>()

    private fun AppTest.setApproval(chatId: String, change: (ApprovalCard) -> ApprovalCard) {
        node.setChat(chatId) { it.copy(run = it.run.copy(approval = change(it.run.approval!!))) }
        advance(0)
    }

    private fun AppTest.exists(tag: String): Boolean =
        compose.onAllNodesWithTagCount(tag) > 0

    private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagCount(tag: String): Int =
        onAllNodes(androidx.compose.ui.test.hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `Y, N and S send AnswerApproval with ALLOW, DENY and ALLOW_FOR_CHAT and the card's id`() {
        for ((key, choice) in listOf(Key.Y to ApprovalChoice.ALLOW, Key.N to ApprovalChoice.DENY, Key.S to ApprovalChoice.ALLOW_FOR_CHAT)) {
            appTest(busy) {
                open(SampleIds.APPROVAL)
                focusCard(DockTags.approvalCard)
                press(key)
                val sent = answers()
                assertEquals("$key", 1, sent.size)
                assertEquals(choice, sent[0].choice)
                assertEquals("approval-sample", sent[0].approvalId)
                assertEquals(SampleIds.APPROVAL, sent[0].chatId)
            }
        }
    }

    @Test
    fun `the summary leaves out only what the card draws in its own place`() {
        val card = ApprovalCard(
            "a", ApprovalKind.COMMAND, "Run this on the computer?",
            "Command: git tag\n  v1\nIn: garden\nWhy: Create a tag\nand 1 path outside this chat's folders",
            command = "git tag\n  v1", workingFolder = "garden", reason = "Create a tag", waitingSince = 0,
        )
        assertEquals("and 1 path outside this chat's folders", summaryBeside(card))
        assertEquals("other words stay", "Command: git tag\n  v1\nWhy: Create a tag\nand 1 path outside this chat's folders", summaryBeside(card.copy(command = "git", reason = "Another")))
        assertEquals("", summaryBeside(card.copy(summary = "Command: git tag\n  v1\nWhy: Create a tag")))
    }

    @Test
    fun `S does nothing and the button is absent when choices lacks ALLOW_FOR_CHAT`() {
        for (chat in listOf(SampleIds.APPROVAL_FILES, SampleIds.APPROVAL_NETWORK, SampleIds.APPROVAL_TOOL, SampleIds.APPROVAL_OTHER)) {
            appTest(busy) {
                open(chat)
                assertFalse(chat, exists(DockTags.approvalAllowForChat))
                assertTrue(chat, exists(DockTags.approvalAllow))
                assertTrue(chat, exists(DockTags.approvalDeny))
                focusCard(DockTags.approvalCard)
                press(Key.S)
                assertEquals(chat, emptyList<AnswerApproval>(), answers())
            }
        }
    }

    @Test
    fun `the keys do nothing while the composer has the focus`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        advance(0)
        field.assertIsFocused()
        field.performTextInput("y")
        advance(0)
        press(Key.Y, Key.N, Key.S)
        assertEquals("y", ui.panes[0].composer.text)
        assertEquals(emptyList<AnswerApproval>(), answers())
        field.assertIsFocused()
    }

    @Test
    fun `a 30-line command shows 12 lines and Show all, then all`() = appTest(edge) {
        open(SampleIds.EDGE_LONG_APPROVAL)
        val folded = compose.textOf(DockTags.approvalCommand)
        assertEquals(12, folded.lines().size)
        assertTrue(exists(DockTags.showAll))
        compose.onNodeWithTag(DockTags.showAll).performClick()
        advance(0)
        assertTrue(ui.panes[0].showAllCard)
        assertEquals(30, compose.textOf(DockTags.approvalCommand).lines().size)
    }

    @Test
    fun `each kind draws its fields - command`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        assertEquals("rm -r build/old", compose.textOf(DockTags.approvalCommand))
        assertEquals("C:\\Users\\me\\projects\\garden-planner", compose.textOf(DockTags.approvalFolder))
        assertEquals("Delete the old build output", compose.textOf(DockTags.approvalSummary))
        assertTrue(compose.textOf(DockTags.approvalHeader).isNotBlank())
    }

    @Test
    fun `each kind draws its fields - file change`() = appTest(busy) {
        open(SampleIds.APPROVAL_FILES)
        assertEquals("config/app.yaml", compose.textOf(DockTags.approvalFile(0)))
        assertEquals("config/app.local.yaml", compose.textOf(DockTags.approvalFile(1)))
        assertFalse(exists(DockTags.approvalCommand))
    }

    @Test
    fun `each kind draws its fields - network`() = appTest(busy) {
        open(SampleIds.APPROVAL_NETWORK)
        assertEquals("Download rates from rates.example.invalid", compose.textOf(DockTags.approvalSummary))
        assertEquals("The price list needs today's rates, and they are only online.", compose.textOf(DockTags.approvalReason))
    }

    @Test
    fun `each kind draws its fields - tool`() = appTest(busy) {
        open(SampleIds.APPROVAL_TOOL)
        assertEquals("Use a tool", compose.textOf(DockTags.approvalTitle))
        assertEquals("Open the weather page in the browser tool", compose.textOf(DockTags.approvalSummary))
        assertEquals("The forecast is on a web page.", compose.textOf(DockTags.approvalReason))
    }

    @Test
    fun `each kind draws its fields - other`() = appTest(busy) {
        open(SampleIds.APPROVAL_OTHER)
        assertEquals("Change a setting", compose.textOf(DockTags.approvalTitle))
        assertEquals("Turn on Do Not Disturb from 23:00 to 07:00", compose.textOf(DockTags.approvalSummary))
    }

    @Test
    fun `kind UNKNOWN draws title, summary, Allow and Deny`() = appTest(busy) {
        ui.openChat(SampleIds.APPROVAL_OTHER)
        setApproval(SampleIds.APPROVAL_OTHER) { it.copy(kind = ApprovalKind.UNKNOWN, choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY, ApprovalChoice.UNKNOWN)) }
        advance(DockCardKeys.ARM_MILLIS + 100)
        assertEquals("Change a setting", compose.textOf(DockTags.approvalTitle))
        assertEquals("Turn on Do Not Disturb from 23:00 to 07:00", compose.textOf(DockTags.approvalSummary))
        assertTrue(exists(DockTags.approvalAllow))
        assertTrue(exists(DockTags.approvalDeny))
        assertFalse(exists(DockTags.approvalAllowForChat))
    }

    @Test
    fun `the command is left-to-right`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(DockTags.approvalCommand, useUnmergedTree = true)
            .fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
        val layout = layouts.single()
        assertEquals(ResolvedTextDirection.Ltr, layout.getParagraphDirection(0))
        // Aligned left in its block, as in an English window.
        assertEquals(0f, layout.getLineLeft(0), 0.5f)
        assertEquals(ResolvedTextDirection.Ltr, layout.getBidiRunDirection(0))
    }

    @Test
    fun `the card says Approval needed in the chat's title assertively to a screen reader`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        val config = compose.onNodeWithTag(DockTags.approvalCard, useUnmergedTree = true).fetchSemanticsNode().config
        assertEquals(LiveRegionMode.Assertive, config[SemanticsProperties.LiveRegion])
        val said = config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertTrue(said, said.startsWith("Approval needed in Clean up the build scripts"))
        assertTrue(said, "rm -r build/old" in said)
    }

    @Test
    fun `two fast key presses send one answer`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        focusCard(DockTags.approvalCard)
        press(Key.Y, Key.Y)
        assertEquals(1, answers().size)
    }

    @Test
    fun `a double click on Allow sends one answer`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        compose.onNodeWithTag(DockTags.approvalAllow).performMouseInput { moveTo(center); press(); release(); press(); release() }
        advance(0)
        assertEquals(1, answers().size)
    }

    @Test
    fun `a refused answer brings the buttons back`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        node.refuse { it is AnswerApproval }
        focusCard(DockTags.approvalCard)
        compose.onNodeWithTag(DockTags.approvalAllow).performClick()
        advance(0)
        compose.onNodeWithTag(DockTags.approvalAllow).assertIsEnabled()
        press(Key.Y)
        assertEquals(2, answers().size)
    }

    @Test
    fun `a card that appears while the composer is focused and empty takes the focus but not the key just pressed`() = appTest(busy) {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        open(SampleIds.APPROVAL)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        advance(0)
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = approvalCard())) }
        advance(0)
        compose.onNodeWithTag(DockTags.approvalCard).assertIsFocused()
        press(Key.Y)
        press(Key.Enter)
        assertEquals(emptyList<AnswerApproval>(), answers())
        advance(DockCardKeys.ARM_MILLIS + 100)
        press(Key.Y)
        assertEquals(ApprovalChoice.ALLOW, answers().single().choice)
    }

    @Test
    fun `a card that appears while the composer holds text leaves the focus there`() = appTest(busy) {
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = null)) }
        open(SampleIds.APPROVAL)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        field.performTextInput("yes")
        advance(0)
        node.setChat(SampleIds.APPROVAL) { it.copy(run = it.run.copy(approval = approvalCard())) }
        advance(0)
        field.assertIsFocused()
        field.performTextInput("y")
        advance(0)
        assertEquals("yesy", ui.panes[0].composer.text)
        assertEquals(emptyList<AnswerApproval>(), answers())
    }

    @Test
    fun `Esc in a card returns the focus to the composer and answers nothing`() = appTest(busy) {
        open(SampleIds.APPROVAL)
        focusCard(DockTags.approvalCard)
        press(Key.Escape)
        compose.onNodeWithTag(ComposerTags.field(0)).assertIsFocused()
        assertEquals(emptyList<Intent>(), answers())
    }

    @Test
    fun `a command holding a right-to-left override shows the mark and not its effect`() = appTest(busy) {
        ui.openChat(SampleIds.APPROVAL)
        setApproval(SampleIds.APPROVAL) { it.copy(command = "echo done \u202Egnp.exe", workingFolder = "C:\\work\u202E\\x") }
        val shown = compose.textOf(DockTags.approvalCommand)
        assertFalse(shown, '\u202E' in shown)
        assertEquals("echo done [U+202E]gnp.exe", shown)
        assertFalse('\u202E' in compose.textOf(DockTags.approvalFolder))
        val said = compose.onNodeWithTag(DockTags.approvalCard, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsProperties.ContentDescription].joinToString(" ")
        assertFalse(said, '\u202E' in said)
    }

    @Test
    fun `control characters in the node's texts never reach the screen as they are`() = appTest(busy) {
        ui.openChat(SampleIds.APPROVAL_NETWORK)
        setApproval(SampleIds.APPROVAL_NETWORK) { it.copy(summary = "Get\u0007 rates\u200F now\u2066", reason = "Because\u0000 \u202Bit\u202C is\tneeded") }
        for (tag in listOf(DockTags.approvalSummary, DockTags.approvalReason)) {
            val shown = compose.textOf(tag)
            assertTrue(shown, shown.none { Character.getType(it) == Character.CONTROL.toInt() || Character.getType(it) == Character.FORMAT.toInt() })
        }
    }

    @Test
    fun `the whole command is reachable, never cut without a way to read it`() = appTest(edge, heightPx = 700) {
        open(SampleIds.EDGE_LONG_APPROVAL)
        // The cards scroll inside the dock: Show all is reached by scrolling.
        compose.onNodeWithTag(DockTags.approvalCard).performMouseInput { moveTo(Offset(width / 2f, 8f)); scroll(5000f) }
        advance(1000)
        compose.onNodeWithTag(DockTags.showAll).performClick()
        advance(0)
        val command = runBlocking { node.chat(SampleIds.EDGE_LONG_APPROVAL).first() }.run.approval!!.command!!
        assertEquals(command, compose.textOf(DockTags.approvalCommand))
        assertTrue(exists(DockTags.showAll))
    }

    private fun approvalCard() = ApprovalCard(
        id = "approval-new", kind = ApprovalKind.COMMAND, title = "Run a command", summary = "Delete the old build output",
        command = "rm -r build/old", choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.DENY),
    )
}
