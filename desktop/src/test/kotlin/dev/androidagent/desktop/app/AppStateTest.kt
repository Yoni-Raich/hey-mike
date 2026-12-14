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

package dev.androidagent.desktop.app

import dev.androidagent.desktop.env.UiPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppStateTest {
    private fun state(vararg open: String) = AppState(UiPrefs(openPanes = open.toList()))

    private fun AppState.chats() = panes.map { it.chatId }

    @Test
    fun `a chat opens in one pane only`() {
        val state = state("a", "b")
        state.focusedPane = 0
        state.openChat("b")
        assertEquals(listOf("a", "b"), state.chats())
        assertEquals(1, state.focusedPane)

        state.openChat("a", newPane = true)
        assertEquals(listOf("a", "b"), state.chats())
        assertEquals(0, state.focusedPane)

        state.openChat("c")
        assertEquals("opening a new chat replaces the focused pane's", listOf("c", "b"), state.chats())
        state.openChat("d", newPane = true)
        assertEquals("a new pane goes after the focused one", listOf("c", "d", "b"), state.chats())
        assertEquals(1, state.focusedPane)
    }

    @Test
    fun `an offered command is taken once, only by its own command and pane`() {
        // SCROLL_TOP: a command the key router never offers, so no group takes it.
        val state = state("a", "b")
        state.focusedPane = 1
        state.offer(Command.SCROLL_TOP)
        assertEquals(Command.SCROLL_TOP, state.offered?.command)
        assertEquals(1, state.offered?.pane)
        assertNull("another command does not take it", state.take(Command.MODEL_MENU))
        assertNull("another pane does not take it", state.take(Command.SCROLL_TOP, pane = 0))
        assertEquals(Command.SCROLL_TOP, state.offered?.command)
        assertEquals(Command.SCROLL_TOP, state.take(Command.SCROLL_TOP, pane = 1)?.command)
        assertNull(state.offered)
        assertNull("taken once", state.take(Command.SCROLL_TOP))
    }

    @Test
    fun `a fourth pane is refused`() {
        val state = state("a", "b", "c")
        state.focusedPane = 2
        val kept = state.panes.toList()
        state.openChat("d", newPane = true)
        assertEquals(listOf("a", "b", "c"), state.chats())
        assertEquals(kept, state.panes.toList())
        assertEquals(2, state.focusedPane)
        assertEquals(false, state.canOpenPane)
    }

    @Test
    fun `closing the last pane does nothing`() {
        val state = state("a")
        state.closePane(0)
        assertEquals(listOf("a"), state.chats())

        val two = state("a", "b")
        two.focusedPane = 1
        two.closePane(1)
        assertEquals(listOf("a"), two.chats())
        assertEquals(0, two.focusedPane)
        two.closePane(0)
        assertEquals(listOf("a"), two.chats())
    }

    @Test
    fun `one surface at a time - opening one closes the other`() {
        val state = state("a", "b")
        state.open(Surface.RowMenu("a"))
        state.open(Surface.Palette())
        assertEquals(Surface.Palette::class, state.surface!!::class)
        state.open(Surface.ModelMenu(1))
        assertEquals(Surface.ModelMenu(1), state.surface)
        state.closeSurface()
        assertNull(state.surface)
    }

    @Test
    fun `chatGone closes the pane, the row menu and the delete dialog of that chat and nothing else`() {
        val state = state("a", "b", "c")
        state.focusedPane = 2
        state.list.renaming = "b"
        state.open(Surface.RowMenu("b"))
        state.chatGone("b")
        assertEquals(listOf("a", "c"), state.chats())
        assertEquals("the focus follows its pane", 1, state.focusedPane)
        assertNull(state.surface)
        assertNull(state.list.renaming)

        state.open(Surface.Dialog(DeleteChatDialog("c")))
        state.chatGone("c")
        assertNull(state.surface)
        assertEquals(listOf("a"), state.chats())

        // Another chat's surfaces and rename stay.
        val other = state("x", "y")
        other.list.renaming = "x"
        val dialog = Surface.Dialog(DeleteChatDialog("x"))
        other.open(dialog)
        other.chatGone("y")
        assertSame(dialog, other.surface)
        assertEquals("x", other.list.renaming)
        assertEquals(listOf("x"), other.chats())
        other.open(Surface.RowMenu("x"))
        other.chatGone("z")
        assertEquals(Surface.RowMenu("x"), other.surface)

        // The last pane goes too when its chat is gone.
        other.chatGone("x")
        assertEquals(emptyList<String>(), other.chats())
        assertNull(other.surface)
    }

    @Test
    fun `a pane surface follows its pane when an earlier pane closes`() {
        val state = state("a", "b", "c")
        state.open(Surface.ModelMenu(2))
        state.closePane(0)
        assertEquals(Surface.ModelMenu(1), state.surface)
        state.closePane(1)
        assertNull(state.surface)
    }

    @Test
    fun `the pane layout comes from the preferences and goes back to them`() {
        val state = AppState(UiPrefs(openPanes = listOf("a", "a", "b", "c", "d"), focusedPane = 7, listWidth = 300))
        assertEquals(listOf("a", "b", "c"), state.chats())
        assertEquals(2, state.focusedPane)
        val prefs = state.toPrefs()
        assertEquals(listOf("a", "b", "c"), prefs.openPanes)
        assertEquals(300, prefs.listWidth)
    }
}
