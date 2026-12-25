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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.SampleHelpers
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BannersTest {
    private fun PaneTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `the folder block offers a new folder only when canChangeFolder, and sends SetChatFolder with the picked path`() = paneTest {
        ui.openChat(SampleIds.FOLDER_MISSING)
        advance(0)
        assertTrue(exists(PaneTags.folderGone(SampleIds.FOLDER_MISSING)))
        assertFalse("the sample's composer allows no change", exists(PaneTags.chooseFolder(SampleIds.FOLDER_MISSING)))

        node.setChat(SampleIds.FOLDER_MISSING) { it.copy(composer = it.composer.copy(canChangeFolder = true)) }
        advance(0)
        val picked = "D:\\work\\אתר חדש"
        platform.folder = picked
        compose.onNodeWithTag(PaneTags.chooseFolder(SampleIds.FOLDER_MISSING)).performClick()
        advance(0)
        val sent = lastSent<SetChatFolder>()
        assertEquals(SampleIds.FOLDER_MISSING, sent.chatId)
        assertEquals(picked, sent.folder)
        assertEquals("the dialog starts beside the missing folder", listOf<String?>("C:\\Users\\me\\projects"), platform.folderStarts)
        assertFalse("the folder is set: the block goes", exists(PaneTags.folderGone(SampleIds.FOLDER_MISSING)))
    }

    @Test
    fun `a picker closed without a choice sends nothing`() = paneTest {
        node.setChat(SampleIds.FOLDER_MISSING) { it.copy(composer = it.composer.copy(canChangeFolder = true)) }
        ui.openChat(SampleIds.FOLDER_MISSING)
        advance(0)
        platform.folder = null
        compose.onNodeWithTag(PaneTags.chooseFolder(SampleIds.FOLDER_MISSING)).performClick()
        advance(0)
        assertEquals(1, platform.folderStarts.size)
        assertTrue(sent().none { it is SetChatFolder })
        assertTrue(exists(PaneTags.folderGone(SampleIds.FOLDER_MISSING)))
    }

    @Test
    fun `a helper card's Stop targets the helper's id`() = paneTest {
        ui.openChat(SampleIds.HELPERS)
        advance(0)
        assertTrue(exists(PaneTags.helper("helper-a")))
        assertTrue(exists(PaneTags.helper("helper-b")))
        compose.onNodeWithTag(PaneTags.helperStop("helper-a")).performClick()
        advance(0)
        assertEquals(SampleIds.HELPER_A, lastSent<StopChat>().chatId)
        assertTrue("the parent is not stopped", sent().filterIsInstance<StopChat>().none { it.chatId == SampleIds.HELPERS })
        // A finished helper has no Stop.
        node.setChat(SampleIds.HELPERS) { it.copy(helpers = it.helpers.map { h -> if (h.id == "helper-b") h.copy(status = "completed") else h }) }
        advance(0)
        compose.onAllNodesWithTag(PaneTags.helperStop("helper-b")).assertCountEquals(0)
    }

    @Test
    fun `twenty subagents show the three that matter most and a way to all`() = paneTest {
        node.setChat(SampleIds.HELPERS) { it.copy(helpers = SampleHelpers.of(20)) }
        ui.openChat(SampleIds.HELPERS)
        advance(0)
        assertTrue("two need the user", exists(PaneTags.helper("sub-2")) && exists(PaneTags.helper("sub-12")))
        assertTrue("then the one that works longest", exists(PaneTags.helper("sub-1")))
        assertFalse(exists(PaneTags.helper("sub-3")))
        compose.onNodeWithTag(PaneTags.allHelpers).performClick()
        advance(0)
        assertTrue(ui.side.open)
        assertEquals(SideTab.SUBAGENTS, ui.side.tab)
    }

    @Test
    fun `a helper chat shows its parent banner, which opens the parent`() = paneTest {
        ui.openChat(SampleIds.HELPER_A)
        advance(0)
        assertTrue(exists(PaneTags.parentBanner(SampleIds.HELPER_A)))
        compose.onNode(hasText("Open") and hasAnyAncestor(hasTestTag(PaneTags.parentBanner(SampleIds.HELPER_A)))).performClick()
        advance(0)
        assertEquals(SampleIds.HELPERS, ui.panes[0].chatId)
    }

    @Test
    fun `a chat that becomes gone shows the gone state and sends nothing more for it`() = paneTest(alone = SampleIds.WORKING) {
        assertTrue(exists(PaneTags.stop(0)))
        val before = sent().size
        node.removeChat(SampleIds.WORKING)
        advance(0)
        assertTrue(exists(PaneTags.gone(SampleIds.WORKING)))
        assertFalse("no Stop for a chat that is gone", exists(PaneTags.stop(0)))
        assertFalse(exists(PaneTags.pill(0)))
        // Neither a key, nor the menu, nor the actions send anything for it.
        val actions = PaneActions(client, ui, env)
        assertFalse(actions.stop(client.chat(SampleIds.WORKING).value))
        compose.onNodeWithTag(PaneTags.menuButton(0)).performClick()
        advance(0)
        press(Key.Escape)
        assertEquals(before, sent().size)
    }

    @Test
    fun `a compacting chat shows the banner with its elapsed time`() = paneTest {
        node.setChat(SampleIds.IDLE) {
            it.copy(compactingSince = SampleNodes.NOW - 12_000, composer = it.composer.copy(blocked = ComposerBlock.COMPACTING, canSubmit = false))
        }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        val node = compose.onNodeWithTag(PaneTags.compacting(SampleIds.IDLE)).fetchSemanticsNode()
        val text = node.config[SemanticsProperties.Text].joinToString("") { it.text }
        assertEquals("Compacting the conversation · 0:12", text)
        now += 5_000
        advance(1_000)
        val later = compose.onNodeWithTag(PaneTags.compacting(SampleIds.IDLE)).fetchSemanticsNode()
            .config[SemanticsProperties.Text].joinToString("") { it.text }
        assertEquals("Compacting the conversation · 0:17", later)
    }

    @Test
    fun `a loading chat shows the skeleton`() = paneTest {
        ui.openChat(SampleIds.LOADING)
        advance(0)
        assertTrue(exists(PaneTags.loading(SampleIds.LOADING)))
    }
}
