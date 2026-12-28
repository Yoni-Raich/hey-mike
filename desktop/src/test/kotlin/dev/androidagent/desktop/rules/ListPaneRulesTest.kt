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
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.MouseButton
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import dev.androidagent.desktop.app.ListMode
import dev.androidagent.desktop.app.ShellLayout
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.app.SideMode
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rules 41 to 47 of the plan, on the whole app: the list's sections and the panes. */
class ListPaneRulesTest {
    private val sectionIds = listOf("needsYou", "working", "pinned", "today", "yesterday", "thisWeek", "earlier")

    /** The id of the section whose header is the last one above the row of [chatId]. */
    private fun AppTest.sectionOf(chatId: String): String {
        // The place in the window, not the bounds: those are clipped to the visible part of the list.
        fun top(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().positionInRoot.y
        val row = top(ListTags.chatRow(chatId))
        val headers = sectionIds.filter { exists(ListTags.section(it)) }.map { it to top(ListTags.section(it)) }
        return headers.filter { it.second <= row }.maxByOrNull { it.second }?.first ?: error("no section above the row of $chatId")
    }

    /** Every row drawn, by chat id: a chat is one row, so no id may come twice (rule 41). */
    private fun AppTest.rows(): List<String> = tagsWith("chatRow:").map { it.removePrefix("chatRow:") }

    private fun AppTest.change(chatId: String, status: ChatStatus, pinned: Boolean = false, since: Long = SampleNodes.NOW) {
        node.setChat(chatId) {
            it.copy(summary = it.summary!!.copy(status = status, pinned = pinned, statusSince = since, lastActivityAt = since, unread = false))
        }
        slide()
    }

    /** Lets the rows that moved finish their slide: one frame to start it, then its time. */
    private fun AppTest.slide() {
        advance(0)
        advance(MikeMotion.rowMove.toLong() + 100)
    }

    private fun AppTest.assertEachOnce() {
        val shown = rows()
        assertEquals("a chat is never in two sections: $shown", shown.distinct(), shown)
    }

    @Test
    fun `while a live run plays, a chat moves Working → Needs you → Working → Today as its flags change, and is never in two sections`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        advance(MikeMotion.rowMove.toLong())
        assertEachOnce()
        change(id, ChatStatus.WORKING)
        assertEquals("working", sectionOf(id))
        assertEachOnce()
        change(id, ChatStatus.NEEDS_APPROVAL)
        assertEquals("needsYou", "needsYou", sectionOf(id))
        assertEachOnce()
        // Rule 42: a need wins over a pin.
        change(id, ChatStatus.NEEDS_APPROVAL, pinned = true)
        assertEquals("a need wins over a pin", "needsYou", sectionOf(id))
        assertEachOnce()
        change(id, ChatStatus.WORKING, pinned = true)
        assertEquals("working wins over a pin too", "working", sectionOf(id))
        change(id, ChatStatus.IDLE, pinned = true)
        assertEquals("pinned", sectionOf(id))
        assertEachOnce()
        change(id, ChatStatus.IDLE)
        assertEquals("today", sectionOf(id))
        assertEachOnce()
        // The chat is on the screen exactly once, and the list holds each top-level chat once.
        val top = node.state.value.chats.filter { it.parentChatId == null }.map { it.id }
        assertEquals(top.sorted(), rows().sorted())
    }

    @Test
    fun `a hovered or focused row does not change place until the pointer or focus leaves`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        val other = SampleIds.DONE
        advance(MikeMotion.rowMove.toLong())
        assertEquals("today", sectionOf(id))
        // Hovered: the pointer is on the row.
        bringIntoView(compose.onNodeWithTag(ListTags.chatRow(id)))
        compose.onNodeWithTag(ListTags.chatRow(id)).performMouseInput { moveTo(center) }
        advance(0)
        change(id, ChatStatus.NEEDS_APPROVAL)
        assertEquals("a hovered row keeps its place", "today", sectionOf(id))
        compose.onNodeWithTag(ListTags.chatList).performMouseInput { moveTo(Offset(2f, 2f)) }
        slide()
        assertEquals("it moves when the pointer leaves", "needsYou", sectionOf(id))
        // Focused: the keyboard focus is on the row.
        val focusedId = SampleIds.STOPPED
        advance(MikeMotion.rowMove.toLong())
        val before = sectionOf(focusedId)
        compose.onNodeWithTag(ListTags.chatRow(focusedId)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        assertEquals(focusedId, ui.list.focusedChatId)
        change(focusedId, ChatStatus.NEEDS_APPROVAL)
        assertEquals("a focused row keeps its place", before, sectionOf(focusedId))
        compose.onNodeWithTag(ListTags.chatRow(other)).performSemanticsAction(SemanticsActions.RequestFocus)
        slide()
        assertEquals("it moves when the focus leaves", "needsYou", sectionOf(focusedId))
    }

    @Test
    fun `a chat opens in one pane only, Ctrl+W with one pane does nothing`() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        ui.openChat(SampleIds.QUESTION, newPane = true)
        advance(0)
        // Opening a chat that is open in a pane focuses that pane, from the list and from the keyboard.
        bringIntoView(compose.onNodeWithTag(ListTags.chatRow(SampleIds.WORKING)))
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.WORKING)).performClick()
        advance(0)
        assertEquals(listOf(SampleIds.WORKING, SampleIds.QUESTION), ui.panes.map { it.chatId })
        assertEquals(0, ui.focusedPane)
        ui.openChat(SampleIds.QUESTION, newPane = true)
        advance(0)
        assertEquals("still two panes", listOf(SampleIds.WORKING, SampleIds.QUESTION), ui.panes.map { it.chatId })
        assertEquals(1, ui.focusedPane)
        // Ctrl+W closes the focused pane, never the chat; the last pane stays.
        chord(Key.W, ctrl = true)
        assertEquals(listOf(SampleIds.WORKING), ui.panes.map { it.chatId })
        assertTrue("the chat is still in the node", node.state.value.chats.any { it.id == SampleIds.QUESTION })
        chord(Key.W, ctrl = true)
        assertEquals("with one pane Ctrl+W does nothing", listOf(SampleIds.WORKING), ui.panes.map { it.chatId })
        assertTrue(exists(ShellTags.pane(0)))
        assertTrue("no intent for a closed pane", sent().none { it.javaClass.simpleName.let { n -> n == "DeleteChat" || n == "StopChat" } })
    }

    @Test
    fun `Ctrl+, Ctrl+Enter and middle click open a new pane`() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        // Ctrl+\ asks the palette which chat; the pick opens in a new pane.
        chord(Key.Backslash, ctrl = true)
        assertTrue("the palette opens", ui.surface is Surface.Palette)
        compose.onNodeWithTag(OverlaysTags.paletteChat(SampleIds.DONE)).performClick()
        advance(0)
        assertEquals(listOf(SampleIds.WORKING, SampleIds.DONE), ui.panes.map { it.chatId })
        assertEquals(1, ui.focusedPane)
        // Ctrl+Enter on a focused row.
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.IDLE)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        chord(Key.Enter, ctrl = true)
        assertEquals(listOf(SampleIds.WORKING, SampleIds.DONE, SampleIds.IDLE), ui.panes.map { it.chatId })
        // Middle click on a row opens a menu of nothing, and a pane when there is room: the fourth is refused.
        bringIntoView(compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)))
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)).performMouseInput { moveTo(center); press(MouseButton.Tertiary); release(MouseButton.Tertiary) }
        advance(0)
        assertEquals("three panes at most", 3, ui.panes.size)
        assertNull(ui.surface)
        ui.closePane(2)
        advance(0)
        bringIntoView(compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)))
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)).performMouseInput { moveTo(center); press(MouseButton.Tertiary); release(MouseButton.Tertiary) }
        advance(0)
        assertEquals(listOf(SampleIds.WORKING, SampleIds.DONE, SampleIds.STOPPED), ui.panes.map { it.chatId })
    }

    @Test
    fun `Ctrl+B and Ctrl+J`() = appTest(busyNode) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        assertTrue(exists(ShellTags.list))
        assertFalse(exists(ShellTags.side))
        chord(Key.B, ctrl = true)
        assertFalse("Ctrl+B hides the list", exists(ShellTags.list))
        assertFalse(ui.listVisible)
        chord(Key.B, ctrl = true)
        assertTrue("and shows it", exists(ShellTags.list))
        chord(Key.J, ctrl = true)
        assertTrue("Ctrl+J shows the side area", exists(ShellTags.side))
        chord(Key.J, ctrl = true)
        assertFalse("and hides it", exists(ShellTags.side))
        assertFalse(ui.side.open)
    }

    @Test
    fun `the shrink order at 1279, 1100, 899 and 640 wide with one, two and three panes`() {
        // The pure rule first: side area to an overlay, then panes to chips, then the list to a drawer.
        data class Expect(val width: Int, val list: ListMode, val visible: List<Int>)
        val chats = listOf(SampleIds.WORKING, SampleIds.QUESTION, SampleIds.DONE)
        val table = listOf(
            // Medium: the list stays docked with its rail (320), and the 959 left hold one pane; two need a window of 1280.
            Expect(1279, ListMode.DOCKED, listOf(0)),
            Expect(1100, ListMode.DOCKED, listOf(0)),
            Expect(899, ListMode.DRAWER, listOf(0)),
            Expect(640, ListMode.DRAWER, listOf(0)),
        )
        for (row in table) {
            for (panes in 1..3) {
                val layout = ShellLayout.of(row.width.dp, panes, focusedPane = panes - 1, listVisible = true, listWidth = 320, sideOpen = true, sideWidth = 360)
                assertEquals("${row.width} wide, $panes panes: the list", row.list, layout.listMode)
                assertEquals("${row.width} wide, $panes panes: the side area is an overlay first", SideMode.OVERLAY, layout.sideMode)
                val shown = minOf(panes, row.visible.size)
                assertEquals("${row.width} wide, $panes panes: shown", shown, layout.visiblePanes.size)
                assertTrue("the focused pane is shown", (panes - 1) in layout.visiblePanes)
                assertEquals("nothing is closed: the rest are chips", panes - shown, layout.folded.size)
            }
        }
        // The side area gives way before a pane does: 1600 wide holds two panes, but not two panes and the side area.
        val docked = ShellLayout.of(1900.dp, 2, 1, true, 320, true, 360)
        assertEquals(SideMode.DOCKED, docked.sideMode)
        val overlay = ShellLayout.of(1600.dp, 2, 1, true, 320, true, 360)
        assertEquals(SideMode.OVERLAY, overlay.sideMode)
        assertEquals("both panes stay", listOf(0, 1), overlay.visiblePanes)

        // Then the whole app at each width.
        for (row in table) {
            appTest(busyNode, widthPx = row.width, heightPx = 800) {
                ui.side.open = true
                chats.forEachIndexed { i, id ->
                    ui.openChat(id, newPane = i > 0)
                    advance(0)
                    val panes = i + 1
                    val shown = minOf(panes, row.visible.size)
                    val where = "${row.width} wide, $panes panes"
                    assertEquals("$where: the list", row.list == ListMode.DOCKED, exists(ShellTags.list))
                    assertTrue("$where: the side area is an overlay", exists(ShellTags.sideOverlay))
                    val visible = (0 until panes).filter { exists(ShellTags.pane(it)) }
                    assertEquals("$where: panes shown", shown, visible.size)
                    assertTrue("$where: the focused pane is shown", ui.focusedPane in visible)
                    val chips = (0 until panes).filter { exists(PaneTags.chip(it)) }
                    assertEquals("$where: panes folded into chips", panes - shown, chips.size)
                    assertEquals("$where: nothing is closed", panes, ui.panes.size)
                }
            }
        }
    }
}
