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
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import dev.androidagent.desktop.dock.focusCard
import dev.androidagent.node.ChatStatus
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.app.DeleteChatDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.ChipsTags
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.pane.PaneTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.Engine
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review Focus 5: what shows a chat, or a choice, that changes under it. Each test opens the
 * surface on the whole app, changes the node as another device or the node itself would, and
 * looks at what is left.
 *
 * - A chat removed: its row menu, its delete dialog, its pane (and the draft it was saving) and
 *   its palette row go, and nothing is sent for it.
 * - A model pick applied while the model menu is open: the marks move.
 * - An approval answered elsewhere while its card has the focus: the card goes, the focus goes
 *   back to the composer, a Y in the same frame answers nothing.
 * - A queued message that ran while it was being edited: the edit field goes, a toast says so.
 */
class StaleSurfaceTest {
    private fun AppTest.opened(chatId: String) {
        ui.openChat(chatId)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
    }

    @Test
    fun `removeChat while its row menu is open - the menu closes, no intent is sent`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        ui.open(Surface.RowMenu(id))
        advance(0)
        val before = sent().size
        node.removeChat(id)
        advance(0)
        assertNull("the row menu closed", ui.surface)
        assertEquals("nothing was sent", before, sent().size)
        advance(1_000)
        assertEquals(before, sent().size)
    }

    @Test
    fun `removeChat while its delete dialog is open - the dialog closes`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        ui.open(Surface.Dialog(DeleteChatDialog(id)))
        advance(0)
        assertTrue("the dialog is up", exists(OverlaysTags.deleteDialog))
        val before = sent().size
        node.removeChat(id)
        advance(0)
        assertNull("the dialog's surface closed", ui.surface)
        advance(1_000)
        assertFalse("and it is not drawn", exists(OverlaysTags.deleteDialog))
        assertEquals("no DeleteChat for a chat that is gone", before, sent().size)
    }

    @Test
    fun `removeChat while it is open in a pane - the pane closes and its draft save is dropped`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        opened(id)
        compose.onNodeWithTag(ComposerTags.field(0)).performTextInput("a draft that never got saved")
        advance(0)
        val saved = sent().filterIsInstance<SaveDraft>().size
        node.removeChat(id)
        advance(0)
        assertEquals("the pane closed", emptyList<String>(), ui.panes.map { it.chatId })
        assertFalse("and no gone line is left behind", exists(PaneTags.gone(id)))
        advance(2_000)
        assertEquals("no SaveDraft for the deleted chat", saved, sent().filterIsInstance<SaveDraft>().size)
    }

    @Test
    fun `removeChat while the palette lists it - the row goes`() = appTest(busyNode) {
        chord(Key.K, ctrl = true)
        val rows = tagsWith("palette:chat:")
        assertTrue("the palette lists chats: $rows", rows.isNotEmpty())
        val row = rows.first()
        val id = row.removePrefix("palette:chat:")
        val before = sent().size
        node.removeChat(id)
        advance(0)
        assertFalse("$row is gone", exists(OverlaysTags.paletteChat(id)))
        assertTrue("the palette is still open", exists(OverlaysTags.palette))
        assertEquals("nothing was sent", before, sent().size)
    }

    @Test
    fun `a pending pick applied while the model menu is open - the mark moves`() = appTest(busyNode) {
        val id = SampleIds.IDLE
        opened(id)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        fun selected(tag: String) = androidx.compose.ui.test.SemanticsMatcher("selected") {
            it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Selected) == true
        }.matches(compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
        assertTrue(selected(ChipsTags.engineRow("codex")))
        node.setChat(id) { it.copy(selection = it.selection.copy(pending = PendingPickView(Engine.CLAUDE, "claude-deep", waitsForIdle = true))) }
        advance(0)
        assertTrue("a pending pick marks its engine", selected(ChipsTags.engineRow("claude")))
        // It lands: the chat's own choice is now Claude deep, nothing pending.
        node.setChat(id) { it.copy(selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-deep", pending = null)) }
        advance(0)
        assertEquals("the menu stays open", Surface.ModelMenu(0), ui.surface)
        assertTrue(selected(ChipsTags.engineRow("claude")))
        assertFalse(selected(ChipsTags.engineRow("codex")))
        assertTrue(selected(ChipsTags.modelRow("claude-deep")))
        assertTrue("it picked nothing itself", sent().none { it is dev.androidagent.node.PickModel })
    }

    @Test
    fun `an approval answered elsewhere while its card has the focus - the card goes, the focus returns to the composer, a Y in the same frame answers nothing`() = appTest(busyNode) {
        val id = SampleIds.APPROVAL
        opened(id)
        assertTrue("the card is up", exists(DockTags.approvalCard))
        focusCard(DockTags.approvalCard)
        compose.onNodeWithTag(DockTags.approvalCard, useUnmergedTree = true).assertIsFocused()
        // Another device answers it: the run goes on, with no card.
        node.setChat(id) { it.copy(run = it.run.copy(approval = null), summary = it.summary!!.copy(status = ChatStatus.WORKING)) }
        // A Y in the same frame, before the screen has taken the change in.
        compose.onRoot().performKeyInput { pressKey(Key.Y) }
        advance(0)
        assertEquals("nothing is answered for the old card", emptyList<AnswerApproval>(), sentOf(AnswerApproval::class.java))
        assertFalse("the card is gone", exists(DockTags.approvalCard))
        val where = compose.onAllNodes(androidx.compose.ui.test.SemanticsMatcher("focused") { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Focused) == true }, useUnmergedTree = true)
            .fetchSemanticsNodes().map { n -> generateSequence(n) { it.parent }.mapNotNull { it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag) }.toList() }
        assertTrue("the focus is in the composer, it is in $where", focused(ComposerTags.field(0)))
        // And a Y now is a letter for the composer, not an answer.
        advance(DockCardKeys.ARM_MILLIS + 100)
        chord(Key.Y)
        assertEquals(emptyList<AnswerApproval>(), sentOf(AnswerApproval::class.java))
    }

    @Test
    fun `a queued item that ran while it was being edited - the edit field closes and says the message was sent`() = appTest(busyNode) {
        val id = SampleIds.WORKING
        val item = "chat-working-q1"
        opened(id)
        compose.onNodeWithTag(DockTags.queueEdit(item)).performClick()
        advance(0)
        assertEquals(item, ui.panes[0].editingQueued)
        assertTrue("the edit field is up", exists(DockTags.queueField(item)))
        // The turn ended and the item ran: it is not in the queue any more.
        node.setChat(id) { it.copy(queued = it.queued.filter { q -> q.id != item }) }
        advance(0)
        assertNull("the edit closed", ui.panes[0].editingQueued)
        assertFalse(exists(DockTags.queueField(item)))
        val words = MikeStrings.of(Language.ENGLISH).dock.queuedSent
        assertEquals("a toast says it was sent", listOf(words), ui.toasts.map { it.text })
        assertTrue("nothing was sent from the closed edit", sent().none { it is dev.androidagent.node.EditQueued })
    }
}
