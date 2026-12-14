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


package dev.androidagent.desktop.pane

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import dev.androidagent.desktop.components.ComponentTags
import androidx.compose.ui.test.performSemanticsAction
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StopTest {
    private fun PaneTest.stops(): List<StopChat> = sent().filterIsInstance<StopChat>()

    private fun PaneTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `Stop sends one StopChat and is disabled while canStop is false`() = paneTest {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        compose.onNodeWithTag(PaneTags.stop(0)).assertIsEnabled().performClick()
        advance(0)
        assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
        // The chat is stopping now: its composer says it cannot stop again.
        compose.onNodeWithTag(PaneTags.stop(0)).assertIsNotEnabled().performClick()
        advance(0)
        assertEquals("one StopChat", 1, stops().size)
        assertTrue("ids are fresh", stops().single().id.isNotBlank())

        // The sample chat-stopping: shown, disabled, sends nothing.
        ui.openChat(SampleIds.STOPPING)
        advance(0)
        compose.onNodeWithTag(PaneTags.stop(0)).assertIsNotEnabled().performClick()
        advance(0)
        assertEquals(1, stops().size)
    }

    @Test
    fun `Stop is enabled by canStop even when the run view says nothing is running, and disabled by it even when a run is shown`() = paneTest {
        node.setChat(SampleIds.IDLE) { it.copy(run = RunView(stage = RunStage.IDLE), composer = it.composer.copy(canStop = true)) }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        compose.onNodeWithTag(PaneTags.stop(0)).assertIsEnabled().performClick()
        advance(0)
        assertEquals(listOf(SampleIds.IDLE), stops().map { it.chatId })

        node.setChat(SampleIds.WORKING) { it.copy(composer = it.composer.copy(canStop = false)) }
        ui.openChat(SampleIds.WORKING)
        advance(0)
        assertTrue("the run is shown", exists(PaneTags.pill(0)))
        compose.onNodeWithTag(PaneTags.stop(0)).assertIsNotEnabled().performClick()
        // Ctrl+. too sends nothing.
        press(Key.Period, ctrl = true)
        assertEquals(1, stops().size)
    }

    @Test
    fun `Stop's tooltip names the key and says steps that already ran stay`() = paneTest {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        compose.onNodeWithTag(PaneTags.stop(0)).performMouseInput { moveTo(center) }
        advance(MikeMotion.tooltipDelay.toLong() + 50)
        assertTrue("a tooltip shows", exists(ComponentTags.tooltip))
        compose.onNode(hasText("Stop this chat. Steps that already ran are not undone."), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("Ctrl .", substring = true) and hasAnyAncestor(hasTestTag(ComponentTags.tooltip)), useUnmergedTree = true).assertExists()
    }

    @Test
    fun `Ctrl+period stops the focused pane's chat`() = paneTest {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        press(Key.Period, ctrl = true)
        assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
    }

    @Test
    fun `Esc once shows the hint and sends nothing, Esc again within 1500 ms sends StopChat, after 1500 ms the hint is gone and the next Esc starts over`() =
        paneTest(alone = SampleIds.WORKING) {
            compose.onNodeWithTag(COMPOSER_STAND_IN).performSemanticsAction(SemanticsActions.RequestFocus)
            advance(0)
            press(Key.Escape)
            assertTrue("the hint shows", exists(PaneTags.escHint(0)))
            assertFalse("in the pill's place", exists(PaneTags.pill(0)))
            assertTrue(stops().isEmpty())

            // 1.5 s later the hint is gone, and the next Esc only arms again.
            now += 1_500
            advance(1_500)
            assertFalse(exists(PaneTags.escHint(0)))
            assertNull(ui.panes[0].escArmedAt)
            press(Key.Escape)
            assertTrue(exists(PaneTags.escHint(0)))
            assertTrue("starting over sends nothing", stops().isEmpty())

            // Within 1.5 s, the second Esc stops.
            now += 1_000
            advance(1_000)
            press(Key.Escape)
            assertEquals(listOf(SampleIds.WORKING), stops().map { it.chatId })
            assertFalse(exists(PaneTags.escHint(0)))
        }

    @Test
    fun `Esc with a menu open closes the menu and does not arm the stop`() = paneTest(alone = SampleIds.WORKING) {
        compose.onNodeWithTag(PaneTags.menuButton(0)).performClick()
        advance(0)
        assertEquals(Surface.PaneMenu(0), ui.surface)
        press(Key.Escape)
        advance(MikeMotion.menuOut.toLong())
        assertNull("the menu closed", ui.surface)
        assertNull("the stop is not armed", ui.panes[0].escArmedAt)
        assertFalse(exists(PaneTags.escHint(0)))
        // With a surface open, an Esc that reaches the pane is not for the stop either.
        ui.open(Surface.PaneMenu(0))
        advance(0)
        val actions = PaneActions(client, ui, env)
        assertFalse(actions.escape(ui.panes[0], null))
        assertNull(ui.panes[0].escArmedAt)
        assertTrue(stops().isEmpty())
    }

    @Test
    fun `Esc in a chat that cannot stop, or with text in the composer, is not taken`() = paneTest(alone = SampleIds.IDLE) {
        compose.onNodeWithTag(COMPOSER_STAND_IN).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        press(Key.Escape)
        press(Key.Escape)
        assertFalse(exists(PaneTags.escHint(0)))
        assertTrue(stops().isEmpty())
    }
}
