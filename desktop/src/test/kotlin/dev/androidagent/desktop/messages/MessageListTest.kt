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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.FindModel
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageListTest {
    private val edge = { _: CoroutineScope -> SampleNodes.edgeCases() }
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }
    private val sixty = SampleIds.EDGE_SIXTY_MESSAGES

    @Test
    fun `at the end, a new message keeps the view at the end`() = appTest(edge) {
        open(sixty)
        compose.onNodeWithTag(MessagesTags.row("$sixty-m60")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.jump(0)))

        arrive(sixty, "A new message at the end")
        compose.onNodeWithTag(MessagesTags.row("new-1")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.jump(0)))
    }

    @Test
    fun `scrolled up, a new message leaves the view where it was and Jump to latest says 1`() = appTest(edge) {
        open(sixty)
        scrollUp()
        compose.onNodeWithTag(MessagesTags.row("$sixty-m1")).assertIsDisplayed()

        arrive(sixty, "A new message below")
        compose.onNodeWithTag(MessagesTags.row("$sixty-m1")).assertIsDisplayed()
        assertFalse(shown(MessagesTags.row("new-1")))
        assertEquals("Jump to latest (1)", description(MessagesTags.jump(0)))
    }

    @Test
    fun `End and the button jump and clear the count`() = appTest(edge) {
        open(sixty)
        scrollUp()
        arrive(sixty, "First")
        compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        compose.onRoot().performKeyInput { pressKey(Key.MoveEnd) }
        advance(1_000)
        compose.onNodeWithTag(MessagesTags.row("new-1")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.jump(0)))

        scrollUp()
        arrive(sixty, "Second", n = 2)
        assertEquals("Jump to latest (1)", description(MessagesTags.jump(0)))
        compose.onNodeWithTag(MessagesTags.jump(0)).performClick()
        advance(1_000)
        compose.onNodeWithTag(MessagesTags.row("new-2")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.jump(0)))

        // Scrolling up again shows the button with no count: nothing new arrived.
        scrollUp()
        assertEquals("Jump to latest", description(MessagesTags.jump(0)))
    }

    @Test
    fun `Page Up, Page Down and the arrows scroll the messages, and a new message does not pull them back`() = appTest(edge) {
        open(sixty)
        val last = MessagesTags.row("$sixty-m60")
        compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        fun press(key: Key) {
            compose.onRoot().performKeyInput { pressKey(key) }
            advance(1_000)
        }
        val bottom = compose.onNodeWithTag(last).fetchSemanticsNode().boundsInRoot.top
        press(Key.DirectionUp)
        assertTrue("Up moves the text down", compose.onNodeWithTag(last).fetchSemanticsNode().boundsInRoot.top > bottom)
        press(Key.DirectionDown)
        assertEquals(bottom, compose.onNodeWithTag(last).fetchSemanticsNode().boundsInRoot.top, 1f)
        repeat(2) { press(Key.PageUp) }
        assertFalse(shown(last))
        arrive(sixty, "A new message below")
        assertFalse(shown(MessagesTags.row("new-1")))
        assertEquals("Jump to latest (1)", description(MessagesTags.jump(0)))
        repeat(4) { press(Key.PageDown) }
        compose.onNodeWithTag(MessagesTags.row("new-1")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.jump(0)))
    }

    @Test
    fun `the current find match is brought into view`() = appTest(edge) {
        open(sixty)
        assertFalse(shown(MessagesTags.row("$sixty-m4")))
        ui.panes[0].find = FindModel(TextFieldValue("Paragraph 2 reads"))
        advance(1_000)
        compose.onNodeWithTag(MessagesTags.row("$sixty-m4")).assertIsDisplayed()
    }

    @Test
    fun `Edit and send again puts the last user message into the composer, after a draft, and sends nothing`() = appTest(busy) {
        val request = "Update the project's dependencies to their latest versions."
        open(SampleIds.FAILED)
        compose.onNodeWithTag(MessagesTags.useAgain).performClick()
        advance(0)
        assertEquals(request, ui.panes[0].composer.text)
        assertEquals(request.length, ui.panes[0].composer.selection.start)
        ui.panes[0].composer = TextFieldValue("Only the tests.")
        advance(0)
        repeat(2) {
            compose.onNodeWithTag(MessagesTags.useAgain).performClick()
            advance(0)
        }
        assertEquals("Only the tests.\n\n$request", ui.panes[0].composer.text)
        assertTrue("a step of the failed run may have happened: only the user sends", sent().none { it is Submit })
    }

    @Test
    fun `Quote in reply puts the text, quoted, at the end of the composer and does not send`() = appTest(busy) {
        open(SampleIds.IDLE)
        ui.panes[0].composer = TextFieldValue("Thanks.")
        advance(0)
        hover("${SampleIds.IDLE}-m2")
        compose.onNodeWithTag(MessagesTags.quote("${SampleIds.IDLE}-m2")).performClick()
        advance(0)
        assertEquals(
            "Thanks.\n\n> Three short novels that start good talks:\n>\n> 1. A lighthouse story\n> 2. A road trip story\n> 3. A family story\n\n",
            ui.panes[0].composer.text,
        )
        assertEquals(ui.panes[0].composer.text.length, ui.panes[0].composer.selection.start)
        assertTrue(sent().none { it is Submit })
    }

    @Test
    fun `C4 the actions of an answer lie under its words`() {
        appTest(busy) {
            open(SampleIds.IDLE)
            val id = "${SampleIds.IDLE}-m2"
            hover(id)
            val bar = compose.onNodeWithTag(MessagesTags.actions(id)).fetchSemanticsNode().boundsInRoot
            val node = compose.onAllNodes(
                hasText("Three short novels", substring = true) and hasAnyAncestor(hasTestTag(MessagesTags.row(id))),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().first()
            assertTrue("the bar ($bar) lies over the words ($node)", bar.top >= node.boundsInRoot.bottom)
        }
    }

    @Test
    fun `an answer written in pieces has one line of actions, about all of it, whichever piece is hovered`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat ->
            fun said(id: String, role: String, text: String) = ChatMessageView(id, role, text, SampleNodes.NOW)
            chat.copy(messages = listOf(
                said("u", MessageRole.USER, "Do it"), said("a", MessageRole.ASSISTANT, "First **piece**"),
                said("t", MessageRole.TOOL, "Looked"), said("b", MessageRole.ASSISTANT, "Second piece"), said("c", MessageRole.ASSISTANT, "Third piece"),
            ))
        }
        open(SampleIds.IDLE)
        val before = compose.onNodeWithTag(MessagesTags.row("a")).fetchSemanticsNode().boundsInRoot
        for (piece in listOf("a", "b", "c")) {
            hover(piece)
            assertEquals(listOf(false, false, true), listOf("a", "b", "c").map { exists(MessagesTags.actions(it)) })
        }
        assertEquals("nothing moves when it shows", before, compose.onNodeWithTag(MessagesTags.row("a")).fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag(MessagesTags.copy("c")).performClick()
        advance(0)
        assertEquals("First piece\n\nSecond piece\n\nThird piece", platform.copied.last())
        compose.onNodeWithTag(MessagesTags.copyMarkdown("c")).performClick()
        advance(0)
        assertEquals("First **piece**\n\nSecond piece\n\nThird piece", platform.copied.last())
        compose.onNodeWithTag(MessagesTags.continueFrom("c")).performClick()
        advance(0)
        assertEquals("c", sent().filterIsInstance<dev.androidagent.node.ContinueInNewChat>().last().messageId)
    }

    @Test
    fun `the hover bar of a short message of the user lies beside it, level with its top`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat -> chat.copy(messages = listOf(chat.messages.first().copy(id = "short", text = "Fix this\nplease"))) }
        open(SampleIds.IDLE)
        compose.onNodeWithTag(MessagesTags.bubble("short")).performMouseInput { moveTo(center) }
        advance(0)
        val bar = compose.onNodeWithTag(MessagesTags.actions("short")).fetchSemanticsNode().boundsInRoot
        val bubble = compose.onNodeWithTag(MessagesTags.bubble("short")).fetchSemanticsNode().boundsInRoot
        assertTrue("the bar ($bar) covers the bubble ($bubble)", bar.right <= bubble.left)
        assertEquals(bubble.top, bar.top, 1f)
        // The way to the bar stays inside the row, so the bar does not go away under the pointer.
        compose.onNodeWithTag(MessagesTags.copy("short")).performClick()
        assertTrue(ui.toasts.any { it.text == "Copied" })
    }

    @Test
    fun `Copy puts the plain text on the clipboard and shows Copied`() = appTest(busy) {
        open(SampleIds.WORKING)
        val id = "${SampleIds.WORKING}-m2"
        hover(id)
        compose.onNodeWithTag(MessagesTags.copy(id)).performClick()
        advance(0)
        val copied = platform.copied.last()
        assertTrue(copied, "src/main/kotlin/signup/AgeField.kt" in copied && "fun parseAge" in copied)
        assertFalse(copied, '`' in copied)
        assertTrue(ui.toasts.any { it.text == "Copied" })

        compose.onNodeWithTag(MessagesTags.copyMarkdown(id)).performClick()
        advance(0)
        assertTrue("```kotlin" in platform.copied.last())
    }

    @Test
    fun `Ctrl+Shift+C copies the last reply`() = appTest(busy) {
        open(SampleIds.IDLE)
        compose.onNodeWithTag(ShellTags.pane(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.C) } } }
        advance(0)
        assertEquals("Three short novels that start good talks:\n\n1. A lighthouse story\n2. A road trip story\n3. A family story", platform.copied.last())
    }

    @Test
    fun `the failure of an earlier run says first what it was, in the phone's words`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { chat ->
            chat.copy(messages = chat.messages + ChatMessageView("limit", MessageRole.SYSTEM, "You've hit your usage limit.", SampleNodes.NOW, state = MessageState.FAILED))
        }
        open(SampleIds.IDLE)
        val row = compose.onNodeWithTag(MessagesTags.row("limit")).fetchSemanticsNode().let { node ->
            fun all(n: androidx.compose.ui.semantics.SemanticsNode): String =
                n.config.getOrElse(SemanticsProperties.Text) { emptyList() }.joinToString(" ") + " " + n.children.joinToString(" ") { all(it) }
            all(node)
        }
        assertTrue(row, "reached its usage limit" in row && "You've hit your usage limit." in row && "Failed" !in row)
    }

    @Test
    fun `an unknown role, state, stage and result draw plainly and offer nothing`() = appTest(edge) {
        node.setChat(SampleIds.EDGE_ROLES) {
            it.copy(run = it.run.copy(stage = RunStage.UNKNOWN, result = RunResult.UNKNOWN))
        }
        open(SampleIds.EDGE_ROLES)
        compose.onNodeWithTag(MessagesTags.row("${SampleIds.EDGE_ROLES}-m5")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.useAgain))
        assertFalse(exists(MessagesTags.turnFailed))
        assertFalse(exists(MessagesTags.running))
    }

    private fun AppTest.open(chatId: String) {
        ui.openChat(chatId)
        advance(0)
        advance(0)
    }

    private fun AppTest.arrive(chatId: String, text: String, n: Int = 1) {
        node.setChat(chatId) { it.copy(messages = it.messages + ChatMessageView("new-$n", MessageRole.ASSISTANT, text, SampleNodes.NOW)) }
        advance(0)
        advance(0)
    }

    private fun AppTest.scrollUp() {
        compose.onNode(hasScrollToIndexAction() and hasAnyAncestor(hasTestTag(MessagesTags.scroller(0)))).performScrollToIndex(lastIndex())
        advance(0)
    }

    /** The oldest row's index in the lazy list (it lays the newest out first). */
    private fun AppTest.lastIndex(): Int {
        val chat = node.chat(ui.panes[0].chatId)
        return runBlocking { messageRows(chat.first()).lastIndex }
    }

    private fun AppTest.hover(messageId: String) {
        compose.onNodeWithTag(MessagesTags.row(messageId)).performMouseInput { moveTo(center) }
        advance(0)
    }

    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTagCount(tag) > 0

    private fun AppTest.shown(tag: String): Boolean =
        exists(tag) && runCatching { compose.onNodeWithTag(tag).assertIsDisplayed() }.isSuccess

    private fun AppTest.description(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
}

private fun androidx.compose.ui.test.ComposeUiTest.onAllNodesWithTagCount(tag: String): Int =
    onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().size
