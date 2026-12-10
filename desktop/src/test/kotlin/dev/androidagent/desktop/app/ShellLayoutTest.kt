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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpRect
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.status.StatusTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shell of DESIGN §3 on `SampleNodes.busy()` with the stub slots of task A7. */
class ShellLayoutTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.bounds(tag: String): DpRect = compose.onNodeWithTag(tag).getBoundsInRoot()
    private fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun DpRect.w(): Float = (right - left).value

    /** Presses the middle of [tag], moves the mouse by [dx] and lets go. The mouse of a test starts at the window's corner. */
    private fun AppTest.drag(tag: String, dx: Float) {
        compose.onNodeWithTag(tag).performMouseInput { moveTo(center); press(); moveBy(Offset(dx, 0f)); release() }
        advance(0)
    }
    private fun AppTest.key(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            when {
                ctrl && shift -> withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(key) } }
                ctrl -> withKeyDown(Key.CtrlLeft) { pressKey(key) }
                shift -> withKeyDown(Key.ShiftLeft) { pressKey(key) }
                else -> pressKey(key)
            }
        }
        advance(0)
    }

    /** One pane on [chat], the side area open. */
    private fun AppTest.onePaneAndSide(chat: String = SampleIds.WORKING) {
        ui.openChat(chat)
        ui.side.open = true
        advance(0)
    }

    private fun AppTest.threePanes() {
        ui.openChat(SampleIds.WORKING)
        ui.openChat(SampleIds.QUESTION, newPane = true)
        ui.openChat(SampleIds.DONE, newPane = true)
        advance(0)
    }

    @Test
    fun `at 1440 the list, one pane and the side area sit side by side`() = appTest(busy) {
        onePaneAndSide()
        val list = bounds(ShellTags.list)
        val pane = bounds(ShellTags.pane(0))
        val side = bounds(ShellTags.side)
        assertEquals(0f, list.left.value)
        assertEquals(288f, list.w())
        assertEquals(288f, pane.left.value)
        assertEquals(1440f - 288f - 360f, pane.w())
        assertEquals(1440f - 360f, side.left.value)
        assertEquals(360f, side.w())
        assertTrue(exists(ListTags.chatList))
        assertTrue(exists(StatusTags.listFooter))
        assertFalse(exists(ShellTags.sideOverlay))
    }

    @Test
    fun `in Hebrew the list is on the right and the side area on the left`() = appTest(busy, language = Language.HEBREW) {
        onePaneAndSide()
        val list = bounds(ShellTags.list)
        val side = bounds(ShellTags.side)
        val pane = bounds(ShellTags.pane(0))
        assertEquals(1440f, list.right.value)
        assertEquals(288f, list.w())
        assertEquals(0f, side.left.value)
        assertEquals(360f, side.w())
        assertEquals(360f, pane.left.value)
        assertEquals(1440f - 288f, pane.right.value)
    }

    @Test
    fun `at 1100 the side area is an overlay above the pane`() = appTest(busy, widthPx = 1100, heightPx = 800) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        val before = bounds(ShellTags.pane(0))
        assertEquals(1100f - 288f, before.w())
        ui.side.open = true
        advance(0)
        assertTrue(exists(ShellTags.sideOverlay))
        val side = bounds(ShellTags.side)
        val pane = bounds(ShellTags.pane(0))
        assertEquals("the pane keeps its width", before, pane)
        assertEquals(1100f, side.right.value)
        assertEquals(360f, side.w())
        assertTrue("the side area lies over the pane", side.left < pane.right)
        // Esc in the side area closes it.
        compose.onNodeWithTag(ShellTags.side).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        key(Key.Escape)
        assertFalse(ui.side.open)
        assertFalse(exists(ShellTags.side))
    }

    @Test
    fun `at 1100 with three panes two fold into chips`() = appTest(busy, widthPx = 1100, heightPx = 800) {
        threePanes()
        assertEquals(2, ui.focusedPane)
        assertTrue(exists(ShellTags.pane(2)))
        assertFalse(exists(ShellTags.pane(0)))
        assertFalse(exists(ShellTags.pane(1)))
        compose.onAllNodesWithTag(PaneTags.chip(0)).assertCountEquals(1)
        compose.onAllNodesWithTag(PaneTags.chip(1)).assertCountEquals(1)
        compose.onAllNodesWithTag(PaneTags.chip(2)).assertCountEquals(0)
        compose.onNodeWithTag(PaneTags.chip(0)).performClick()
        advance(0)
        assertEquals(0, ui.focusedPane)
        assertTrue(exists(ShellTags.pane(0)))
        assertFalse(exists(ShellTags.pane(2)))
        assertEquals(1100f - 288f, bounds(ShellTags.pane(0)).w())
        compose.onAllNodesWithTag(PaneTags.chip(2)).assertCountEquals(1)
        assertEquals("nothing was closed", 3, ui.panes.size)
    }

    @Test
    fun `at 640 the list is a drawer`() = appTest(busy, widthPx = 640, heightPx = 900) {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        assertFalse("the drawer is closed at start", exists(ShellTags.drawer))
        assertFalse(exists(ShellTags.list))
        assertEquals(640f, bounds(ShellTags.pane(0)).w())
        val needYou = node.state.value.chats.count { it.needsYou && it.parentChatId == null }
        assertTrue(needYou > 0)
        compose.onNodeWithTag(PaneTags.listBadge, useUnmergedTree = true).assertTextEquals(needYou.toString())

        compose.onNodeWithTag(PaneTags.listButton).performClick()
        advance(0)
        assertTrue(exists(ShellTags.drawerScrim))
        val drawer = bounds(ShellTags.drawer)
        assertEquals(0f, drawer.left.value)
        assertEquals(320f, drawer.w())
        assertTrue(exists(ShellTags.list))

        // A click on the scrim, beside the drawer, closes it.
        compose.onNodeWithTag(ShellTags.drawerScrim).performMouseInput { click(Offset(600f, 450f)) }
        advance(0)
        assertFalse(ui.drawerOpen)
        assertFalse(exists(ShellTags.drawer))

        // Esc closes it too.
        compose.onNodeWithTag(PaneTags.listButton).performClick()
        advance(0)
        assertTrue(ui.drawerOpen)
        key(Key.Escape)
        assertFalse(ui.drawerOpen)
        assertFalse(exists(ShellTags.drawerScrim))
    }

    @Test
    fun `the message column is never wider than 760 and a pane never narrower than 480`() {
        for (width in listOf(640, 900, 1100, 1280, 1440, 1600, 1920, 2560)) {
            for (count in 1..3) {
                appTest(busy, widthPx = width, heightPx = 800) {
                    val chats = listOf(SampleIds.WORKING, SampleIds.QUESTION, SampleIds.DONE).take(count)
                    chats.forEachIndexed { i, id -> ui.openChat(id, newPane = i > 0) }
                    ui.side.open = true
                    advance(0)
                    var shown = 0
                    for (i in 0 until count) {
                        if (!exists(ShellTags.pane(i))) continue
                        shown++
                        val pane = bounds(ShellTags.pane(i)).w()
                        assertTrue("$width/$count: pane $i is $pane wide", pane >= 480f)
                        val column = bounds(MessagesTags.column(i)).w()
                        assertTrue("$width/$count: column $i is $column wide", column <= 760f)
                    }
                    assertTrue("$width/$count: no pane shows", shown >= 1)
                }
            }
        }
    }

    @Test
    fun `a splitter moves with the mouse and with the arrow keys and stops at the limits`() = appTest(busy) {
        onePaneAndSide()
        drag(ShellTags.listSplitter, 50f)
        advance(0)
        assertEquals(338f, bounds(ShellTags.list).w())
        drag(ShellTags.listSplitter, 400f)
        advance(0)
        assertEquals(400f, bounds(ShellTags.list).w())

        drag(ShellTags.sideSplitter, -40f)
        advance(0)
        assertEquals(400f, bounds(ShellTags.side).w())

        compose.onNodeWithTag(ShellTags.listSplitter).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        key(Key.DirectionLeft)
        assertEquals(392f, bounds(ShellTags.list).w())
        repeat(30) { key(Key.DirectionLeft) }
        assertEquals(240f, bounds(ShellTags.list).w())
        assertEquals(240, ui.list.width)
    }

    @Test
    fun `in Hebrew dragging left makes the list wider`() = appTest(busy, language = Language.HEBREW) {
        onePaneAndSide()
        drag(ShellTags.listSplitter, -50f)
        advance(0)
        assertEquals(338f, bounds(ShellTags.list).w())
        assertEquals(1440f, bounds(ShellTags.list).right.value)
    }

    @Test
    fun `Ctrl+B and Ctrl+J hide and show`() = appTest(busy) {
        onePaneAndSide()
        key(Key.B, ctrl = true)
        assertFalse(exists(ShellTags.list))
        assertEquals(0f, bounds(ShellTags.pane(0)).left.value)
        key(Key.B, ctrl = true)
        assertTrue(exists(ShellTags.list))
        key(Key.J, ctrl = true)
        assertFalse(exists(ShellTags.side))
        assertEquals(1440f - 288f, bounds(ShellTags.pane(0)).w())
        key(Key.J, ctrl = true)
        assertTrue(exists(ShellTags.side))
    }

    @Test
    fun `F6 moves list, pane, side area and back, skipping a hidden region`() =
        appTest(busy, prefs = UiPrefs(openPanes = listOf(SampleIds.WORKING), sideOpen = true)) {
        // Focus rule 1 and task W's B2: the pane region hands the focus on to its composer's field.
        assertTrue("the pane's composer has the focus at start", compose.onNodeWithTag(ComposerTags.field(0)).isFocused())
        key(Key.F6)
        assertTrue(compose.onNodeWithTag(ShellTags.side).isFocused())
        key(Key.F6)
        assertTrue(compose.onNodeWithTag(ShellTags.list).isFocused())
        key(Key.F6)
        assertTrue("F6 into the pane lands in its composer", compose.onNodeWithTag(ComposerTags.field(0)).isFocused())
        key(Key.F6, shift = true)
        assertTrue(compose.onNodeWithTag(ShellTags.list).isFocused())

        key(Key.B, ctrl = true)
        compose.onNodeWithTag(ShellTags.pane(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        key(Key.F6)
        assertTrue(compose.onNodeWithTag(ShellTags.side).isFocused())
        key(Key.F6)
        assertTrue("the hidden list is skipped", compose.onNodeWithTag(ComposerTags.field(0)).isFocused())
    }

    @Test
    fun `at zoom 200 percent on 1440x900 the layout is the one of a 720-wide window`() = appTest(busy, prefs = UiPrefs(zoom = 2f)) {
        onePaneAndSide()
        assertFalse("the list is a drawer", exists(ShellTags.list))
        assertTrue(exists(PaneTags.listButton))
        // Bounds are in the app's own dp, which the zoom doubles: the one pane fills a 720 dp window.
        assertEquals(720f, bounds(ShellTags.pane(0)).w())
        assertTrue("the side area is an overlay", exists(ShellTags.sideOverlay))
        assertEquals(360f, bounds(ShellTags.side).w())
        // Ctrl+- and Ctrl+0 bring it back.
        key(Key.Minus, ctrl = true)
        assertEquals(1.9f, ui.prefs.zoom, 0.001f)
        key(Key.Zero, ctrl = true)
        assertEquals(1f, ui.prefs.zoom, 0.001f)
        assertTrue(exists(ShellTags.list))
        repeat(20) { key(Key.Minus, ctrl = true) }
        assertEquals(0.8f, ui.prefs.zoom, 0.001f)
        repeat(20) { key(Key.Equals, ctrl = true) }
        assertEquals(2f, ui.prefs.zoom, 0.001f)
    }

    @Test
    fun `first run shows while consent is not accepted, and nothing of the shell is reachable behind it`() =
        appTest({ SampleNodes.firstRun() }) {
            assertTrue(exists(FirstRunTags.firstRun))
            for (tag in listOf(ShellTags.list, ShellTags.chatArea, ShellTags.side, ListTags.chatList, StatusTags.listFooter)) {
                assertFalse(tag, exists(tag))
            }
            key(Key.K, ctrl = true)
            key(Key.B, ctrl = true)
            key(Key.Comma, ctrl = true)
            assertEquals(null, ui.surface)
            assertTrue(ui.listVisible)
            // Task W, B7: a node whose terms are not accepted shows first run from its first step.
            assertEquals(Screen.FirstRun(FirstRunStep.WELCOME), ui.screen)
            assertTrue(exists(FirstRunTags.firstRun))
        }

    @Test
    fun `a node that is starting shows the phase screen and no list`() = appTest({ SampleNodes.starting() }) {
        assertTrue(exists(StatusTags.nodePhaseScreen))
        assertFalse(exists(ShellTags.list))
        assertFalse(exists(ListTags.chatList))
        assertFalse(exists(FirstRunTags.firstRun))
    }

    @Test
    fun `the window layout is saved to preferences and restored`() {
        var saved = UiPrefs()
        appTest(busy) {
            ui.openChat(SampleIds.WORKING)
            ui.openChat(SampleIds.DONE, newPane = true)
            ui.side.open = true
            advance(0)
            drag(ShellTags.listSplitter, 32f)
            advance(1_000)
            saved = (env.prefs as MemoryPrefsStore).prefs
            assertEquals(listOf(SampleIds.WORKING, SampleIds.DONE), saved.openPanes)
            assertEquals(1, saved.focusedPane)
            assertEquals(320, saved.listWidth)
            assertTrue(saved.sideOpen)
        }
        // Start again on those preferences, with a chat that no longer exists among the panes.
        appTest(busy, prefs = saved.copy(openPanes = listOf(SampleIds.WORKING, "chat-that-is-gone", SampleIds.DONE), focusedPane = 2)) {
            advance(0)
            assertEquals(listOf(SampleIds.WORKING, SampleIds.DONE), ui.panes.map { it.chatId })
            assertEquals(SampleIds.DONE, ui.focused?.chatId)
            assertEquals(320f, bounds(ShellTags.list).w())
            assertTrue(exists(ShellTags.side))
        }
    }
}
