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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QueueTest {
    private fun AppTest.count(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().size

    @Test
    fun `Edit, change, Enter sends EditQueued with the item's id and the new text, Esc sends nothing`() = appTest(busy) {
        val item = "chat-working-q1"
        open(SampleIds.WORKING)
        compose.onNodeWithTag(DockTags.queueEdit(item)).performClick()
        advance(0)
        assertEquals(item, ui.panes[0].editingQueued)
        val field = compose.onNodeWithTag(DockTags.queueField(item))
        field.performTextClearance()
        field.performTextInput("Update the README too")
        advance(0)
        press(Key.Escape)
        assertNull(ui.panes[0].editingQueued)
        assertEquals(emptyList<EditQueued>(), sent().filterIsInstance<EditQueued>())

        compose.onNodeWithTag(DockTags.queueEdit(item)).performClick()
        advance(0)
        val again = compose.onNodeWithTag(DockTags.queueField(item))
        again.performTextClearance()
        again.performTextInput("Update the README too")
        advance(0)
        press(Key.Enter)
        val edit = sent().filterIsInstance<EditQueued>().single()
        assertEquals(item, edit.itemId)
        assertEquals("Update the README too", edit.text)
        assertEquals(SampleIds.WORKING, edit.chatId)
        assertNull(ui.panes[0].editingQueued)
    }

    @Test
    fun `Send now and Remove send for the right item`() = appTest(edge) {
        val three = SampleIds.EDGE_QUEUE_THREE
        open(three)
        compose.onNodeWithTag(DockTags.queueSendNow("$three-q2")).performClick()
        advance(0)
        assertEquals("$three-q2", sent().filterIsInstance<SendQueuedNow>().single().itemId)
        compose.onNodeWithTag(DockTags.queueRemove("$three-q3")).performClick()
        advance(0)
        val removed = sent().filterIsInstance<CancelQueued>().single()
        assertEquals("$three-q3", removed.itemId)
        assertEquals(three, removed.chatId)
    }

    @Test
    fun `an item with its own model shows the chip, one without does not`() = appTest(edge) {
        val three = SampleIds.EDGE_QUEUE_THREE
        open(three)
        assertEquals("Codex standard · High", compose.textOf(DockTags.queueChip("$three-q2")))
        assertEquals(0, count(DockTags.queueChip("$three-q1")))
        assertEquals(1, count(DockTags.queueAttachments("$three-q3")))
        assertEquals(0, count(DockTags.queueAttachments("$three-q1")))
    }

    @Test
    fun `Resume sends ResumeQueue, Clear asks, then sends one CancelQueued per item, in order`() {
        appTest(busy) {
            open(SampleIds.QUEUE_HELD)
            compose.onNodeWithTag(DockTags.resume).performClick()
            advance(0)
            assertEquals(SampleIds.QUEUE_HELD, sent().filterIsInstance<ResumeQueue>().single().chatId)
        }
        appTest(busy) {
            open(SampleIds.QUEUE_HELD)
            compose.onNodeWithTag(DockTags.clear).performClick()
            advance(0)
            assertEquals(emptyList<CancelQueued>(), sent().filterIsInstance<CancelQueued>())
            assertEquals("Remove the 2 waiting messages?", compose.textOf(DockTags.clearQuestion))
            compose.onNodeWithTag(DockTags.clearNo).performClick()
            advance(0)
            assertEquals(emptyList<CancelQueued>(), sent().filterIsInstance<CancelQueued>())
            compose.onNodeWithTag(DockTags.clear).performClick()
            advance(0)
            compose.onNodeWithTag(DockTags.clearYes).performClick()
            advance(0)
            assertEquals(listOf("chat-queue-held-q1", "chat-queue-held-q2"), sent().filterIsInstance<CancelQueued>().map { it.itemId })
        }
    }

    @Test
    fun `the banner's words for STOPPED and for RESTARTED`() {
        appTest(edge) {
            open(SampleIds.QUEUE_HELD)
            assertEquals("Stop held 2 messages. Resume runs them in order.", compose.textOf(DockTags.heldText))
            open(SampleIds.EDGE_QUEUE_RESTARTED)
            assertEquals("Mike restarted with 2 messages waiting. Resume runs them in order.", compose.textOf(DockTags.heldText))
        }
        appTest(edge, language = Language.HEBREW) {
            open(SampleIds.QUEUE_HELD)
            assertEquals("העצירה השאירה שתי הודעות בהמתנה. המשך מריץ אותן לפי הסדר.", compose.textOf(DockTags.heldText))
            open(SampleIds.EDGE_QUEUE_RESTARTED)
            assertEquals("אחרי הפעלה מחדש של Mike יש שתי הודעות בהמתנה. המשך מריץ אותן לפי הסדר.", compose.textOf(DockTags.heldText))
        }
    }

    @Test
    fun `an unknown hold reason draws a neutral sentence`() = appTest(busy) {
        node.setChat(SampleIds.QUEUE_HELD) { it.copy(queueHoldReason = QueueHoldReason.UNKNOWN) }
        open(SampleIds.QUEUE_HELD)
        assertEquals("2 messages are held. Resume runs them in order.", compose.textOf(DockTags.heldText))
    }

    @Test
    fun `a queue of another chat is not shown or touched`() = appTest(busy) {
        val stray = QueuedItem(id = "stray-q", chatId = SampleIds.QUEUE_HELD, text = "Not this chat's", engine = Engine.CODEX)
        node.setChat(SampleIds.WORKING) { it.copy(queued = it.queued + stray) }
        open(SampleIds.WORKING)
        assertEquals(0, count(DockTags.queueItem("stray-q")))
        assertEquals(1, count(DockTags.queueItem("chat-working-q1")))
        assertTrue(compose.textOf(DockTags.queueHeader).startsWith("Up next · 1"))
        assertEquals(emptyList<CancelQueued>(), sent().filterIsInstance<CancelQueued>())
    }
}
