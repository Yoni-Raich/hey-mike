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

package dev.androidagent.desktop.list

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.PinChat
import dev.androidagent.node.RenameChat
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class ListKeysTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.focusRow(chatId: String) {
        ui.list.focusedChatId = chatId
        advance(0)
        assertTrue("the row of $chatId has the focus", compose.onNodeWithTag(ListTags.chatRow(chatId)).isFocused())
    }

    private fun AppTest.press(key: Key, ctrl: Boolean = false) {
        compose.onRoot().performKeyInput { if (ctrl) withKeyDown(Key.CtrlLeft) { pressKey(key) } else pressKey(key) }
        advance(0)
    }

    private fun AppTest.drawnOrder(): List<String> =
        sections(node.state.value.chats, SampleNodes.NOW, ZoneId.of("Asia/Jerusalem"), ListFilter.All, false, false).rowIds()

    @Test
    fun `with no run the rows' times still move, each minute`() {
        var now = SampleNodes.NOW
        appTest(busy, clock = { now }) {
            node.state.value.chats.map { it.id }.filter { it != SampleIds.IDLE }.forEach(node::removeChat)
            node.setChat(SampleIds.IDLE) { chat -> chat.copy(summary = chat.summary!!.copy(lastActivityAt = now)) }
            advance(0)
            fun time() = compose.onNodeWithTag(ListTags.time(SampleIds.IDLE), useUnmergedTree = true)
                .fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("") { it.text }
            assertTrue(time(), "now" in time())
            now += 12 * 60_000L
            advance(60_000)
            assertTrue(time(), "12 min" in time())
        }
    }

    @Test
    fun `Up and Down move the focus over rows across sections`() = appTest(busy) {
        val order = drawnOrder()
        val lastNeedy = 11
        assertEquals(SampleIds.APPROVAL, order[lastNeedy])
        assertEquals(SampleIds.STARTING, order[lastNeedy + 1])
        focusRow(order[lastNeedy - 1])
        press(Key.DirectionDown)
        assertEquals(order[lastNeedy], ui.list.focusedChatId)
        press(Key.DirectionDown)
        assertEquals("from Needs you into Working", SampleIds.STARTING, ui.list.focusedChatId)
        assertTrue(compose.onNodeWithTag(ListTags.chatRow(SampleIds.STARTING)).isFocused())
        // Down to the last section and on past it: the focus stops at the last row.
        repeat(order.size) { press(Key.DirectionDown) }
        assertEquals(order.last(), ui.list.focusedChatId)
        assertTrue("the last row is scrolled into view and focused", compose.onNodeWithTag(ListTags.chatRow(order.last())).isFocused())
        press(Key.DirectionUp)
        assertEquals(order[order.size - 2], ui.list.focusedChatId)
        press(Key.MoveHome)
        assertEquals(order.first(), ui.list.focusedChatId)
        assertTrue("moving the focus opens nothing", ui.panes.isEmpty())
    }

    @Test
    fun `Enter opens, Ctrl+Enter and middle click open in a new pane`() = appTest(busy) {
        focusRow(SampleIds.DONE)
        press(Key.Enter)
        assertEquals(listOf(SampleIds.DONE), ui.panes.map { it.chatId })

        focusRow(SampleIds.IDLE)
        press(Key.Enter, ctrl = true)
        assertEquals(listOf(SampleIds.DONE, SampleIds.IDLE), ui.panes.map { it.chatId })
        assertEquals(1, ui.focusedPane)

        compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)).performMouseInput { moveTo(center); press(MouseButton.Tertiary); release(MouseButton.Tertiary) }
        advance(0)
        assertEquals(listOf(SampleIds.DONE, SampleIds.IDLE, SampleIds.STOPPED), ui.panes.map { it.chatId })
        assertNull("a middle click opens no menu", ui.surface)

        // A plain click shows the chat in the focused pane.
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.QUESTION)).performClick()
        advance(0)
        assertEquals(SampleIds.QUESTION, ui.focused?.chatId)
        assertEquals(3, ui.panes.size)
    }

    @Test
    fun `F2 renames, P pins, U marks unread, Del asks before deleting`() = appTest(busy) {
        focusRow(SampleIds.IDLE)
        press(Key.F2)
        assertEquals(SampleIds.IDLE, ui.list.renaming)
        assertTrue(compose.onNodeWithTag(ListTags.renameField).isFocused())
        press(Key.Escape)
        assertNull(ui.list.renaming)
        assertTrue("the focus is back on the row", compose.onNodeWithTag(ListTags.chatRow(SampleIds.IDLE)).isFocused())

        press(Key.P)
        val pin = lastSent<PinChat>()
        assertEquals(SampleIds.IDLE, pin.chatId)
        assertTrue(pin.pinned)

        press(Key.U)
        assertEquals(SampleIds.IDLE, lastSent<MarkUnread>().chatId)

        press(Key.Delete)
        assertEquals(Surface.Dialog(DeleteChatDialog(SampleIds.IDLE)), ui.surface)
        assertTrue("nothing is deleted before the dialog says so", sent().none { it is DeleteChat })
    }

    @Test
    fun `rename sends one RenameChat with the typed text, and none on Esc`() = appTest(busy) {
        focusRow(SampleIds.IDLE)
        press(Key.F2)
        val field = compose.onNodeWithTag(ListTags.renameField)
        assertEquals("the field starts with the title", "Book club reading list", ui.list.renameText.text)
        field.performTextReplacement("Books for spring")
        advance(0)
        field.performKeyInput { pressKey(Key.Enter) }
        advance(0)
        val renames = sent().filterIsInstance<RenameChat>()
        assertEquals(1, renames.size)
        assertEquals(SampleIds.IDLE, renames.single().chatId)
        assertEquals("Books for spring", renames.single().title)
        assertNull(ui.list.renaming)

        press(Key.F2)
        compose.onNodeWithTag(ListTags.renameField).performTextReplacement("Something else")
        advance(0)
        press(Key.Escape)
        assertNull(ui.list.renaming)
        assertEquals("Esc sends nothing", 1, sent().filterIsInstance<RenameChat>().size)

        press(Key.F2)
        compose.onNodeWithTag(ListTags.renameField).performTextReplacement("   ")
        advance(0)
        compose.onNodeWithTag(ListTags.renameField).performKeyInput { pressKey(Key.Enter) }
        advance(0)
        assertNull("an empty name leaves", ui.list.renaming)
        assertEquals(1, sent().filterIsInstance<RenameChat>().size)
    }

    @Test
    fun `Resume on a held row sends ResumeQueue for that chat`() = appTest(busy) {
        compose.onNodeWithTag(ListTags.resume(SampleIds.QUEUE_HELD), useUnmergedTree = true).performClick()
        advance(0)
        assertEquals(SampleIds.QUEUE_HELD, lastSent<ResumeQueue>().chatId)
        assertEquals(1, sent().filterIsInstance<ResumeQueue>().size)
        assertTrue("Resume does not open the chat", ui.panes.isEmpty())
    }

    @Test
    fun `files dropped on a row are staged in that chat, which opens`() = appTest(busy) {
        val file = kotlin.io.path.createTempFile("drop", ".txt").toFile().apply { writeText("x"); deleteOnExit() }
        ListActions(client, ui, env).onFilesDropped(SampleIds.IDLE, listOf(file.absolutePath))
        advance(0)
        val staged = lastSent<dev.androidagent.node.StageFiles>()
        assertEquals(SampleIds.IDLE, staged.chatId)
        assertEquals(listOf(file.absolutePath), staged.paths)
        assertEquals(SampleIds.IDLE, ui.focused?.chatId)
        ListActions(client, ui, env).onFilesDropped(SampleIds.DONE, emptyList())
        advance(0)
        assertEquals("nothing dropped, nothing sent", 1, sent().filterIsInstance<dev.androidagent.node.StageFiles>().size)
    }
}
