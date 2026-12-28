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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.composer.focusField
import dev.androidagent.desktop.composer.press
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.EditQueued
import dev.androidagent.node.MessageRole
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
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

/** The queue across the whole app (facts section 2.3, rules 19 to 23, and ruling 11). */
class QueueRulesTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
    private val edge: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

    private val three = SampleIds.EDGE_QUEUE_THREE

    private fun AppTest.queuedTexts(chatId: String): List<String> = node.chatNow(chatId).queued.map { it.text }

    private fun AppTest.editField(itemId: String, text: String) {
        val field = compose.onNodeWithTag(DockTags.queueField(itemId))
        field.performTextClearance()
        field.performTextInput(text)
        advance(0)
    }

    @Test
    fun `Edit, Enter saves, Esc leaves the item as it was`() = appTest(edge) {
        openChat(three)
        val item = "$three-q1"
        val original = node.chatNow(three).queued.first().text
        // Esc: nothing is sent and the item is as it was, on the screen and on the node.
        compose.onNodeWithTag(DockTags.queueEdit(item)).performClick()
        advance(0)
        editField(item, "Changed, then abandoned")
        compose.onNodeWithTag(DockTags.queueField(item)).performKeyInput { pressKey(Key.Escape) }
        advance(0)
        assertNull(ui.panes[0].editingQueued)
        assertTrue(sent().none { it is EditQueued })
        assertEquals(original, node.chatNow(three).queued.first().text)
        assertTrue("the item shows its old text", exists(DockTags.queueText(item)))
        assertTrue(compose.onAllNodes(hasText(original, substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
        // Enter: one EditQueued with the new text, and the item shows it from the state.
        compose.onNodeWithTag(DockTags.queueEdit(item)).performClick()
        advance(0)
        editField(item, "Add a plan C for the cold")
        compose.onNodeWithTag(DockTags.queueField(item)).performKeyInput { pressKey(Key.Enter) }
        advance(0)
        val edit = sent().filterIsInstance<EditQueued>().single()
        assertEquals(item, edit.itemId)
        assertEquals(three, edit.chatId)
        assertEquals("Add a plan C for the cold", edit.text)
        assertEquals("Add a plan C for the cold", node.chatNow(three).queued.first().text)
        assertNull(ui.panes[0].editingQueued)
        assertTrue(compose.onAllNodes(hasText("Add a plan C for the cold", substring = true), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `Alt+Up edits the last queued item, Ctrl+Enter in an empty composer sends the oldest now`() = appTest(edge) {
        openChat(three)
        focusField()
        press(Key.DirectionUp, alt = true)
        advance(0)
        val last = node.chatNow(three).queued.last().id
        assertEquals(last, ui.panes[0].editingQueued)
        assertTrue("the last item is in its field", exists(DockTags.queueField(last)))
        assertFalse(exists(DockTags.queueField("$three-q1")))
        compose.onNodeWithTag(DockTags.queueField(last)).performKeyInput { pressKey(Key.Escape) }
        advance(0)
        assertNull(ui.panes[0].editingQueued)
        // The composer is empty: Ctrl+Enter sends the oldest queued item now.
        focusField()
        press(Key.Enter, ctrl = true)
        advance(0)
        val now = lastSent<SendQueuedNow>()
        assertEquals(three, now.chatId)
        assertEquals("$three-q1", now.itemId)
        assertTrue("no Submit for the empty field", sent().none { it is dev.androidagent.node.Submit })
    }

    @Test
    fun `the held banner's Resume runs the items in order, and Clear removes them after a confirmation`() {
        appTest {
            openChat(SampleIds.QUEUE_HELD)
            val items = node.chatNow(SampleIds.QUEUE_HELD).queued.map { it.text }
            assertEquals(2, items.size)
            assertTrue(exists(DockTags.held))
            compose.onNodeWithTag(DockTags.resume).performClick()
            advance(0)
            assertEquals(SampleIds.QUEUE_HELD, lastSent<ResumeQueue>().chatId)
            advance(30_000)
            val ran = node.chatNow(SampleIds.QUEUE_HELD).messages.filter { it.role == MessageRole.USER }.map { it.text }.takeLast(2)
            assertEquals("the items ran in their order", items, ran)
            assertTrue(node.chatNow(SampleIds.QUEUE_HELD).queued.isEmpty())
            assertFalse("the banner is gone", exists(DockTags.held))
        }
        appTest(busy) {
            openChat(SampleIds.QUEUE_HELD)
            val ids = node.chatNow(SampleIds.QUEUE_HELD).queued.map { it.id }
            compose.onNodeWithTag(DockTags.clear).performClick()
            advance(0)
            assertTrue("asks first, sends nothing", sent().none { it is CancelQueued })
            assertTrue(exists(DockTags.clearQuestion))
            compose.onNodeWithTag(DockTags.clearYes).performClick()
            advance(0)
            assertEquals("one CancelQueued per item, in order", ids, sent().filterIsInstance<CancelQueued>().map { it.itemId })
            assertTrue(node.chatNow(SampleIds.QUEUE_HELD).queued.isEmpty())
        }
    }

    @Test
    fun `stopping one chat holds its queue and leaves another chat's queue running`() = appTest(edge) {
        openChat(SampleIds.WORKING)
        assertFalse(node.chatNow(SampleIds.WORKING).queueHeld)
        compose.onNodeWithTag(ComposerTags.stop(0)).performClick()
        advance(0)
        assertEquals(SampleIds.WORKING, lastSent<StopChat>().chatId)
        assertEquals("one stop", 1, sent().count { it is StopChat })
        node.settle(SampleIds.WORKING)
        advance(0)
        assertTrue("the stopped chat's queue is held", node.chatNow(SampleIds.WORKING).queueHeld)
        assertTrue("and its banner says so", exists(DockTags.held))
        // The other chat keeps its queue, running.
        assertFalse(node.chatNow(three).queueHeld)
        assertEquals(3, node.chatNow(three).queued.size)
        openChat(three)
        assertFalse("no banner on the other chat", exists(DockTags.held))
        assertTrue(exists(DockTags.queueItem("$three-q1")))
        assertTrue(node.chatNow(three).run.active)
    }

    @Test
    fun `Remove sends CancelQueued at once and there is no Undo`() = appTest(edge) {
        openChat(three)
        compose.onNodeWithTag(DockTags.queueRemove("$three-q2")).performClick()
        advance(0)
        val removed = sent().filterIsInstance<CancelQueued>().single()
        assertEquals("$three-q2", removed.itemId)
        assertEquals(three, removed.chatId)
        assertEquals("at once: the node has already dropped it", listOf("$three-q1", "$three-q3"), node.chatNow(three).queued.map { it.id })
        assertTrue("no toast", ui.toasts.isEmpty())
        assertTrue("no Undo anywhere", compose.onAllNodes(hasText("Undo", substring = true, ignoreCase = true), useUnmergedTree = true).fetchSemanticsNodes().isEmpty())
        advance(10_000)
        assertEquals("nothing brings it back", listOf("$three-q1", "$three-q3"), node.chatNow(three).queued.map { it.id })
        assertEquals(1, sent().count { it is CancelQueued })
    }
}
