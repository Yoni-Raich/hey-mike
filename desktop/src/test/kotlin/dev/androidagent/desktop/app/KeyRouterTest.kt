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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.list.listedChats
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRouterTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private val digits = listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)

    private fun AppTest.ctrl(key: Key, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            withKeyDown(Key.CtrlLeft) { if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key) }
        }
        advance(0)
    }

    @Test
    fun `Ctrl+1 to Ctrl+9 open the nth chat of the list`() = appTest(busy) {
        val order = listedChats(node.state.value, ui)
        assertTrue("the sample has at least nine chats in the list", order.size >= 9)
        digits.forEachIndexed { i, digit ->
            // The list as it is at the key press: an opened chat is seen (task E10), and a seen failed chat leaves Needs you.
            val nth = listedChats(node.state.value, ui)[i]
            ctrl(digit)
            assertEquals("Ctrl+${i + 1}", nth.id, ui.focused?.chatId)
            assertEquals(1, ui.panes.size)
        }
    }

    @Test
    fun `the shortcuts work after the control with the focus went away`() = appTest(busy) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        // Stop takes the focus, then turns off while the run stops, and goes away with the run.
        compose.onNodeWithTag(PaneTags.stop(0)).requestFocus().performClick()
        advance(1_000)
        ctrl(Key.N)
        assertEquals(Surface.NewChat, ui.surface)
    }

    @Test
    fun `Ctrl+W closes a pane and does nothing with one left`() = appTest(busy) {
        ui.openChat(SampleIds.WORKING)
        ui.openChat(SampleIds.DONE, newPane = true)
        advance(0)
        assertEquals(2, ui.panes.size)
        ctrl(Key.W)
        assertEquals(listOf(SampleIds.WORKING), ui.panes.map { it.chatId })
        ctrl(Key.W)
        assertEquals(listOf(SampleIds.WORKING), ui.panes.map { it.chatId })
    }

    @Test
    fun `Ctrl+Tab goes to the chat used before`() = appTest(busy) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        ui.openChat(SampleIds.DONE)
        advance(0)
        ui.openChat(SampleIds.IDLE)
        advance(0)
        ctrl(Key.Tab)
        assertEquals(SampleIds.DONE, ui.focused?.chatId)
        ctrl(Key.Tab)
        assertEquals("twice goes back again", SampleIds.IDLE, ui.focused?.chatId)
        assertEquals(1, ui.panes.size)
    }

    @Test
    fun `a key a text field wants is not taken from it`() = appTest(busy) {
        ui.openChat(SampleIds.IDLE)
        advance(0)
        val field = compose.onNodeWithTag(ComposerTags.field(0))
        field.performClick()
        advance(0)
        assertTrue(field.isFocused())
        val before = sent().size
        // Letters that are commands in a card (Y, N, K) or in the list (P, U), and the slash of the composer's own menu.
        compose.onRoot().performKeyInput {
            for (key in listOf(Key.Y, Key.N, Key.K, Key.P, Key.U, Key.Slash, Key.One)) pressKey(key)
        }
        advance(0)
        assertTrue("the field keeps the focus", field.isFocused())
        assertEquals(null, ui.offered)
        assertEquals(null, ui.surface)
        assertEquals(Screen.Main, ui.screen)
        assertEquals("nothing was sent", before, sent().size)
        // The test API types no text through key events, so the text goes in as text input.
        field.performTextInput("ypn")
        advance(0)
        assertEquals("ypn", ui.panes[0].composer.text)
        // A global key still works from inside the field.
        ctrl(Key.J)
        assertTrue(ui.side.open)
        assertTrue(field.isFocused())
    }

    @Test
    fun `a pane command reaches its group and the shell's own commands run`() = appTest(busy) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        ctrl(Key.F)
        // Ctrl+F is offered to the pane, which takes it and opens its find bar (task B4).
        assertTrue("the pane took Ctrl+F", ui.panes[0].find != null)
        assertEquals(null, ui.offered)
        ctrl(Key.K)
        assertTrue(ui.surface is Surface.Palette)
        ui.closeSurface()
        advance(MikeMotion.menuOut.toLong())
        ctrl(Key.Comma)
        assertEquals(Screen.Settings(SettingsSection.GENERAL), ui.screen)
    }
}
