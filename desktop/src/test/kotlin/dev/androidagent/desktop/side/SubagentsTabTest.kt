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

package dev.androidagent.desktop.side

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.SampleHelpers
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentsTabTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }
    private val en = MikeStrings.English

    private fun AppTest.show(chatId: String) {
        ui.openChat(chatId)
        ui.side.open = true
        ui.side.tab = SideTab.SUBAGENTS
        advance(0)
    }

    private fun AppTest.change(id: String, change: (HelperView) -> HelperView) {
        node.setChat(SampleIds.HELPERS) { chat -> chat.copy(helpers = chat.helpers.map { if (it.id == id) change(it) else it }) }
        advance(0)
    }

    private fun AppTest.click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        advance(0)
    }

    @Test
    fun `a chat's own subagents show with their counts, and all chats' when it has none`() = appTest(busy) {
        show(SampleIds.HELPERS)
        compose.onNodeWithTag(SideTags.subagentsSummary).assertTextEquals("1 needs you · 1 working")
        compose.onNodeWithTag(SideTags.helper("helper-a")).assertIsDisplayed()
        // A chat with none starts on all chats, so a subagent that needs the user is never out of sight.
        show(SampleIds.IDLE)
        compose.onNodeWithTag(SideTags.helper("helper-b")).assertIsDisplayed()
        compose.onNodeWithText(en.side.thisChat).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.subagentsSummary).assertTextEquals(en.side.noneInThisChat)
        compose.onNodeWithTag(SideTags.helper("helper-b")).assertDoesNotExist()
    }

    @Test
    fun `Stop ends the subagent, not its parent, and an ended one has none`() = appTest(busy) {
        show(SampleIds.HELPERS)
        click(SideTags.helperStop("helper-a"))
        assertEquals(SampleIds.HELPER_A, lastSent<StopChat>().chatId)
        assertTrue(sent().filterIsInstance<StopChat>().none { it.chatId == SampleIds.HELPERS })
        change("helper-a") { it.copy(status = HelperStatus.COMPLETED, active = false) }
        compose.onNodeWithTag(SideTags.helper("helper-a")).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.helperStop("helper-a")).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.helperStop("helper-b")).assertIsDisplayed()
    }

    @Test
    fun `Stop all working stops every subagent on show`() = appTest(busy) {
        show(SampleIds.HELPERS)
        click(SideTags.subagentsStopAll)
        assertEquals(setOf(SampleIds.HELPER_A, SampleIds.HELPER_B), sent().filterIsInstance<StopChat>().map { it.chatId }.toSet())
    }

    @Test
    fun `a row opens in place, and its chat opens to answer`() = appTest(busy) {
        show(SampleIds.HELPERS)
        compose.onNodeWithTag(SideTags.subagentDetail("helper-b")).assertDoesNotExist()
        click(SideTags.helper("helper-b"))
        compose.onNode(hasText("Read plan B and list its prices") and hasAnyAncestor(hasTestTag(SideTags.subagentDetail("helper-b")))).assertExists()
        click(SideTags.subagentOpen("helper-b"))
        assertEquals(SampleIds.HELPER_B, ui.focused?.chatId)
    }

    @Test
    fun `Files opens the subagent's chat on its files`() = appTest(busy) {
        show(SampleIds.HELPERS)
        click(SideTags.helper("helper-a"))
        click(SideTags.subagentFiles("helper-a"))
        assertEquals(SampleIds.HELPER_A, ui.focused?.chatId)
        assertEquals(SideTab.FILES, ui.side.tab)
    }

    @Test
    fun `Start again asks once, for the parent's chat, and only for one that may be repeated`() = appTest(busy) {
        show(SampleIds.HELPERS)
        click(SideTags.helper("helper-a"))
        compose.onNodeWithTag(SideTags.subagentRepeat("helper-a")).assertDoesNotExist()
        node.onIntent { if (it is RepeatHelper) dev.androidagent.node.IntentResult.Accepted(it.id) else null }
        change("helper-a") { it.copy(status = HelperStatus.FAILED, active = false, repeatable = true) }
        click(SideTags.subagentRepeat("helper-a"))
        val asked = lastSent<RepeatHelper>()
        assertEquals(SampleIds.HELPERS to "helper-a", asked.chatId to asked.helperId)
        compose.onNodeWithTag(SideTags.subagentRepeat("helper-a")).assertIsNotEnabled()
    }

    @Test
    fun `the groups put who needs you first, what waited longest first and what ended last first`() {
        val groups = subagentGroups(SampleHelpers.of(20)).toMap()
        assertEquals(SubagentGroup.entries.toList(), groups.keys.toList())
        assertEquals(listOf("sub-2", "sub-12"), groups.getValue(SubagentGroup.NEEDS_YOU).map { it.id })
        assertEquals("sub-19", groups.getValue(SubagentGroup.ENDED).first().id)
        assertEquals("2 need you · 8 working · 2 waiting", subagentSummary(SampleHelpers.of(20), en))
        assertEquals("one that failed and one that is done", "2 ended", subagentSummary(SampleHelpers.of(5).drop(3), en))
    }

    @Test
    fun `a wait for the usage limit is stopped as a wait`() {
        val waits = SampleHelpers.of(5).last().copy(continuesAt = SampleNodes.NOW + 60_000)
        assertEquals(SubagentGroup.WAITING, waits.group)
        assertEquals(CancelLimitWait("i", "chat-sub-5"), waits.stopIntent("i"))
    }

    @Test
    fun `a status from a newer node draws plain and offers nothing`() {
        val odd = SampleHelpers.of(1).single().copy(status = "paused-by-later-build", active = true)
        assertEquals(en.side.statusUnknown, subagentState(odd, en))
        assertEquals(SubagentGroup.WORKING, odd.group)
        assertNull(odd.stopIntent("i"))
        assertEquals(SubagentGroup.ENDED, odd.copy(active = false).group)
    }

    @Test
    fun `a subagent's own subagents belong to the chat too`() {
        val child = SampleHelpers.of(1).single()
        val grandchild = child.copy(id = "deep", chatId = "chat-deep", parentChatId = child.chatId)
        val other = child.copy(id = "other", chatId = "chat-other", parentChatId = "elsewhere")
        assertEquals(listOf("sub-1", "deep"), subagentsOf(SampleIds.HELPERS, listOf(child, grandchild, other)).map { it.id })
    }
}
