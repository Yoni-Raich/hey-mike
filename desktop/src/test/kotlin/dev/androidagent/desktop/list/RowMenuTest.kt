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

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.dock.LimitPlanDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RowMenuTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.item(menu: String, text: String) =
        compose.onNode(hasText(text) and hasAnyAncestor(hasTestTag(menu)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Role), useUnmergedTree = false)

    @Test
    fun `the menu of a working chat offers Stop and its Delete is disabled with the reason`() = appTest(busy) {
        ui.open(Surface.RowMenu(SampleIds.WORKING))
        advance(0)
        compose.onNodeWithTag(ListTags.rowMenu).fetchSemanticsNode()
        item(ListTags.rowMenu, "Stop").assertIsEnabled()
        val delete = item(ListTags.rowMenu, "Delete")
        delete.assertIsNotEnabled()
        assertEquals("This chat is working. Stop it first.", delete.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        item(ListTags.rowMenu, "Stop").performClick()
        advance(0)
        assertEquals(SampleIds.WORKING, sent().filterIsInstance<StopChat>().single().chatId)
        assertNull(ui.surface)
        assertTrue(sent().none { it is DeleteChat })

        // A quiet chat: no Stop, and Delete works (it asks first).
        advance(MikeMotion.menuOut.toLong())
        ui.open(Surface.RowMenu(SampleIds.STOPPED))
        advance(0)
        assertTrue(compose.onAllNodes(hasText("Stop") and hasAnyAncestor(hasTestTag(ListTags.rowMenu))).fetchSemanticsNodes().isEmpty())
        item(ListTags.rowMenu, "Delete").assertIsEnabled()
    }

    @Test
    fun `Delete in a menu asks, and the question stays when the menu goes`() = appTest(busy) {
        ui.open(Surface.RowMenu(SampleIds.STOPPED))
        advance(0)
        item(ListTags.rowMenu, "Delete").performClick()
        advance(MikeMotion.menuOut.toLong())
        assertEquals(Surface.Dialog(DeleteChatDialog(SampleIds.STOPPED)), ui.surface)
        compose.onNodeWithTag(OverlaysTags.deleteDialog).fetchSemanticsNode()
        assertTrue(sent().none { it is DeleteChat })
    }

    @Test
    fun `the pane menu opens the questions of Delete and of the limit plan`() = appTest(busy) {
        ui.openChat(SampleIds.STOPPED)
        for ((label, dialog) in listOf("Delete" to DeleteChatDialog(SampleIds.STOPPED), MikeStrings.English.pane.limitPlan to LimitPlanDialog(SampleIds.STOPPED))) {
            advance(MikeMotion.menuOut.toLong())
            ui.open(Surface.PaneMenu(0))
            advance(0)
            item(PaneTags.menu, label).performClick()
            advance(MikeMotion.menuOut.toLong())
            assertEquals(label, Surface.Dialog(dialog), ui.surface)
            ui.closeSurface()
        }
    }

    @Test
    fun `Mark all read sends one MarkSeen per unread chat and none for read ones`() = appTest(busy) {
        val unread = node.state.value.chats.filter { it.unread }.map { it.id }
        assertEquals(listOf(SampleIds.FAILED, SampleIds.DONE).sorted(), unread.sorted())
        compose.onNodeWithTag(ListTags.listMenuButton).performClick()
        advance(0)
        assertEquals(Surface.ListMenu, ui.surface)
        item(ListTags.listMenu, "Mark all read").performClick()
        advance(0)
        val seen = sent().filterIsInstance<MarkSeen>().map { it.chatId }
        assertEquals(unread.sorted(), seen.sorted())
        assertEquals("one each", seen.distinct().size, seen.size)
        assertNull(ui.surface)
    }

    @Test
    fun `a chat removed while its menu is open closes the menu`() = appTest(busy) {
        ui.open(Surface.RowMenu(SampleIds.DONE))
        advance(0)
        assertEquals(1, compose.onAllNodesWithTag(ListTags.rowMenu).fetchSemanticsNodes().size)
        val before = sent().size
        node.removeChat(SampleIds.DONE)
        advance(0)
        assertNull(ui.surface)
        assertTrue(compose.onAllNodesWithTag(ListTags.rowMenu).fetchSemanticsNodes().isEmpty())
        assertEquals("nothing is sent for a chat that is gone", before, sent().size)
    }

    @Test
    fun `the list menu switches grouping and helpers`() = appTest(busy) {
        ui.open(Surface.ListMenu)
        advance(0)
        item(ListTags.listMenu, "Group by project").performClick()
        advance(0)
        assertTrue(ui.prefs.groupByProject)
        compose.onNodeWithTag(ListTags.section("general")).fetchSemanticsNode()
        advance(MikeMotion.menuOut.toLong())
        ui.open(Surface.ListMenu)
        advance(0)
        item(ListTags.listMenu, "Show subagents").performClick()
        advance(0)
        assertTrue(ui.prefs.showHelpers)
        compose.onNodeWithTag(ListTags.chatRow(SampleIds.HELPER_B)).fetchSemanticsNode()
    }
}
