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
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rail beside the chat list: it sets the list's filter, shows the devices and opens Settings. */
class RailTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.config(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config
    private fun AppTest.on(tag: String) = config(tag).getOrNull(SemanticsProperties.Selected) == true
    private fun AppTest.state(tag: String) = config(tag).getOrNull(SemanticsProperties.StateDescription)
    private fun AppTest.text(tag: String) = config(tag)[SemanticsProperties.Text].joinToString("") { it.text }
    private fun AppTest.click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        advance(0)
    }

    @Test
    fun `All and Pinned set the filter, and the heading and its count follow`() = appTest(busy) {
        val all = node.state.value.chats.filter { it.parentChatId == null }
        assertTrue(on(ListTags.filterAll))
        assertEquals("Everything", text(ListTags.heading))
        assertEquals("${all.size} chats", text(ListTags.summary))

        click(ListTags.filterPinned)
        assertEquals(ListFilter.Pinned, ui.listView.filter)
        assertTrue(on(ListTags.filterPinned) && !on(ListTags.filterAll))
        assertEquals("Pinned", text(ListTags.heading))
        val pinned = all.count { ListFilter.Pinned.accepts(it) }
        assertEquals(if (pinned == 1) "1 pinned chat" else "$pinned pinned chats", text(ListTags.summary))

        // A second click on the one that is on goes back to every chat.
        click(ListTags.filterPinned)
        assertEquals(ListFilter.All, ui.listView.filter)

        // Projects divides the list; the second click picks one project.
        click(ListTags.filterProjects)
        assertEquals(ListFilter.Projects, ui.listView.filter)
        assertNull(ui.surface)
        assertEquals("Projects", text(ListTags.heading))
        assertEquals("${all.size} chats", text(ListTags.summary))
        click(ListTags.filterProjects)
        assertEquals(Surface.ProjectsMenu, ui.surface)
    }

    @Test
    fun `This PC lists its projects with their chats, and opens no settings`() = appTest(busy) {
        click(ListTags.railThisPc)
        assertTrue(on(ListTags.railThisPc))
        assertEquals(Screen.Main, ui.screen)
        assertEquals("This PC", text(ListTags.heading))
        val projects = projectSections(node.state.value.chats, ListFilter.ThisPc).filter { it.key is SectionKey.Folder }
        assertTrue(projects.size > 1)
        val first = projects.first()
        fun shown(tag: String) = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
        assertTrue(shown(ListTags.chatRow(first.rows.first().chat.id)))

        click(ListTags.projectToggle(first.key.id))
        assertTrue(!shown(ListTags.chatRow(first.rows.first().chat.id)) && shown(ListTags.projectToggle(first.key.id)))

        click(ListTags.projectNewChat(first.key.id))
        assertEquals(first.folder, sent().filterIsInstance<dev.androidagent.node.CreateChat>().single().folder)
    }

    @Test
    fun `a native pin requests the phone without opening a made up local chat`() = appTest(busy) {
        val thread = dev.androidagent.node.SharedThread("t1", "Before import", "CODEX", 50, true)
        val folder = dev.androidagent.node.SharedProject("p1", "Imported", true, true, listOf(thread))
        node.setState { it.copy(sharedProjects = listOf(folder)) }
        var requested: String? = null
        env.requestPhoneChat = { requested = it; true }
        advance(0)
        click(ListTags.filterPinned)
        click("phone-thread:t1")
        assertEquals("t1", requested)
        click("phone-project:p1")
        assertEquals(ListFilter.Project(folder.listKey), ui.listView.filter)
        assertEquals(1, compose.onAllNodesWithTag("phone-thread:t1").fetchSemanticsNodes().size)
    }

    @Test
    fun `with no project the views say how to get one`() = appTest(busy) {
        val sample = node.state.value.chats.first()
        node.state.value.chats.forEach { node.removeChat(it.id) }
        // The busy fixture has recent folders even after all its chats are gone.
        node.setState { it.copy(recentFolders = emptyList()) }
        repeat(8) { i ->
            node.setChat("quiet-$i") {
                ChatState("quiet-$i", summary = ChatSummary("quiet-$i", "Quiet $i", sample.homeNodeId, sample.engine, createdAt = 0, lastActivityAt = SampleNodes.NOW - i))
            }
        }
        advance(0)
        click(ListTags.filterProjects)
        assertTrue(compose.onAllNodesWithTag(ListTags.noProjects).fetchSemanticsNodes().isNotEmpty())
        val general = projectSections(node.state.value.chats, ListFilter.Projects).single()
        assertEquals(SectionKey.General, general.key)
        assertEquals("The rest is one click away, not all drawn", CHATS_PER_PROJECT to 8, general.rows.size to general.count)
        compose.onNodeWithTag(ListTags.projectMore("general")).performScrollTo()
        click(ListTags.projectMore("general"))
        assertEquals(setOf("general"), ui.listView.openProjects)
    }

    @Test
    fun `a paired device says whether it is connected, and opens the Devices page without filtering`() = appTest(busy) {
        node.setState {
            it.copy(nodes = listOf(PairedNode("p1", "Pixel", NodeKind.PHONE, true), PairedNode("s1", "Lab server", NodeKind.SERVER, false)))
        }
        advance(0)
        assertEquals("Connected", state(ListTags.railDevice("p1")))
        assertEquals("Not connected", state(ListTags.railDevice("s1")))
        click(ListTags.railDevice("p1"))
        assertEquals(Screen.Settings(SettingsSection.DEVICES), ui.screen)
        assertEquals(ListFilter.All, ui.listView.filter)
    }

    @Test
    fun `a phone paired for history alone is shown once and is not called connected`() = appTest(busy) {
        assertTrue(compose.onAllNodesWithTag(ListTags.railDevice("phone")).fetchSemanticsNodes().isEmpty())
        val paired = MutableStateFlow(false)
        env.pairedPhone = paired
        ui.listView.filter = ListFilter.Pinned
        advance(0)
        ui.listView.filter = ListFilter.All
        paired.value = true
        advance(0)
        assertEquals("Chat history only", state(ListTags.railDevice("phone")))
        node.setState { it.copy(nodes = listOf(PairedNode("p1", "Pixel", NodeKind.PHONE, true))) }
        advance(0)
        assertTrue(compose.onAllNodesWithTag(ListTags.railDevice("phone")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `the gear at the foot opens Settings`() = appTest(busy) {
        assertNull(ui.surface)
        click(ListTags.railSettings)
        assertTrue(ui.screen is Screen.Settings)
    }
}
