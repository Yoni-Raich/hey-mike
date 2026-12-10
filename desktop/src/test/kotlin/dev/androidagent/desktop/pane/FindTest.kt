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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FindTest {
    private fun message(id: String, text: String, role: String = MessageRole.USER) = ChatMessageView(id = id, role = role, text = text, createdAt = 0)

    /** The idle chat with [texts] as its messages, open, with Ctrl+F pressed and [query] typed. */
    private fun PaneTest.findIn(texts: List<String>, query: String) {
        node.setChat(SampleIds.IDLE) { it.copy(messages = texts.mapIndexed { i, t -> message("m$i", t) }) }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        press(Key.F, ctrl = true)
        assertTrue("Ctrl+F gives the field the focus", compose.onNodeWithTag(PaneTags.findField(0)).isFocused())
        compose.onNodeWithTag(PaneTags.findField(0)).performTextInput(query)
        advance(0)
    }

    private fun PaneTest.count(): String? = compose.onAllNodesWithTag(PaneTags.findCount(0)).fetchSemanticsNodes().singleOrNull()
        ?.let { node -> node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } }

    @Test
    fun `findMatches finds across messages, ignores case, and finds Hebrew`() {
        val messages = listOf(
            message("a", "Pause the queue, then PAUSE it again."),
            message("b", "Nothing here."),
            message("c", "השהיה של התור. ושוב השהיה.", MessageRole.ASSISTANT),
            message("d", "aaaa"),
        )
        assertEquals(
            listOf(FindMatch("a", 0..4), FindMatch("a", 22..26)),
            findMatches(messages, "pause"),
        )
        assertEquals(listOf(FindMatch("c", 0..4), FindMatch("c", 20..24)), findMatches(messages, "השהיה"))
        assertEquals("matches do not overlap", listOf(FindMatch("d", 0..1), FindMatch("d", 2..3)), findMatches(messages, "aa"))
        assertEquals(emptyList<FindMatch>(), findMatches(messages, ""))
        assertEquals(emptyList<FindMatch>(), findMatches(messages, "   "))
        assertEquals(emptyList<FindMatch>(), findMatches(messages, "zebra"))
    }

    @Test
    fun `F3 and Shift+F3 step and wrap`() = paneTest {
        findIn(listOf("plan one", "plan two", "the plan three"), "plan")
        val find = ui.panes[0].find
        assertNotNull(find)
        assertEquals(0, find!!.current)
        press(Key.F3)
        assertEquals(1, find.current)
        press(Key.F3)
        assertEquals(2, find.current)
        press(Key.F3)
        assertEquals("wraps to the first", 0, find.current)
        press(Key.F3, shift = true)
        assertEquals("wraps to the last", 2, find.current)
        press(Key.F3, shift = true)
        assertEquals(1, find.current)
        // Enter and Shift+Enter in the field do the same.
        press(Key.Enter)
        assertEquals(2, find.current)
        press(Key.Enter, shift = true)
        assertEquals(1, find.current)
    }

    @Test
    fun `the counter says 2 of 9`() {
        val nine = listOf("tab tab tab", "tab", "a tab and a tab", "Tab", "none", "TAB tab")
        paneTest {
            findIn(nine, "tab")
            assertEquals("1 of 9", count())
            press(Key.F3)
            compose.onNodeWithTag(PaneTags.findCount(0)).assertTextEquals("2 of 9")
        }
        paneTest(language = Language.HEBREW) {
            findIn(nine, "tab")
            press(Key.F3)
            compose.onNodeWithTag(PaneTags.findCount(0)).assertTextEquals("2 מתוך 9")
        }
    }

    @Test
    fun `no match says No results and the field keeps the focus`() = paneTest {
        findIn(listOf("plan one"), "zebra")
        assertEquals("No results", count())
        press(Key.F3)
        press(Key.F3, shift = true)
        assertTrue(compose.onNodeWithTag(PaneTags.findField(0)).isFocused())
        assertEquals("No results", count())
    }

    @Test
    fun `new messages while the bar is open update the count and keep the current match`() = paneTest {
        findIn(listOf("plan one", "plan two", "the plan three"), "plan")
        press(Key.F3)
        assertEquals("2 of 3", count())
        val current = FindMatch("m1", 0..3)
        fun currentMatch(): FindMatch {
            val find = ui.panes[0].find!!
            return findMatches(client.chat(SampleIds.IDLE).value!!.messages, find.query.text)[find.current]
        }
        assertEquals(current, currentMatch())

        // A reply arrives at the end.
        node.setChat(SampleIds.IDLE) { it.copy(messages = it.messages + message("m3", "a new plan")) }
        advance(0)
        assertEquals("2 of 4", count())
        assertEquals(current, currentMatch())

        // An older message appears before it: the same match stays current, one further on.
        node.setChat(SampleIds.IDLE) { it.copy(messages = listOf(message("m-1", "the first plan")) + it.messages) }
        advance(0)
        assertEquals("3 of 5", count())
        assertEquals(current, currentMatch())
        assertTrue(compose.onNodeWithTag(PaneTags.findField(0)).isFocused())
    }

    @Test
    fun `Esc closes the bar and gives the focus back to where it was`() = paneTest {
        node.setChat(SampleIds.IDLE) { it.copy(messages = listOf(message("m0", "plan"))) }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        // Focus rule 2 (DESIGN §6): opening a chat puts the focus in its composer.
        assertTrue("the composer of the pane has the focus", compose.onNodeWithTag(ComposerTags.field(0)).isFocused())
        press(Key.F, ctrl = true)
        assertTrue(compose.onNodeWithTag(PaneTags.findField(0)).isFocused())
        press(Key.Escape)
        assertNull(ui.panes[0].find)
        assertFalse(compose.onAllNodesWithTag(PaneTags.findBar(0)).fetchSemanticsNodes().isNotEmpty())
        assertTrue("the focus is back in the composer", compose.onNodeWithTag(ComposerTags.field(0)).isFocused())
    }

    @Test
    fun `Esc gives the focus back to the pane when the pane itself held it`() = paneTest {
        node.setChat(SampleIds.IDLE) { it.copy(messages = listOf(message("m0", "plan"))) }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        assertTrue(compose.onNodeWithTag(MessagesTags.list(0)).isFocused())
        press(Key.F, ctrl = true)
        assertTrue(compose.onNodeWithTag(PaneTags.findField(0)).isFocused())
        press(Key.Escape)
        assertTrue("the focus is back where it was", compose.onNodeWithTag(MessagesTags.list(0)).isFocused())
    }
}
