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

package dev.androidagent.desktop.markdown

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.graphics.Color
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.MikeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LinksTest {
    /** Clicks the middle of [word] in the block at [path]. */
    private fun UiTest.clickWord(path: String, word: String) {
        val layout = compose.layoutOf(MarkdownTags.block(path))
        val at = layout.layoutInput.text.text.indexOf(word)
        assertTrue("$word is drawn", at >= 0)
        val box = layout.getBoundingBox(at + word.length / 2)
        compose.onNodeWithTag(MarkdownTags.block(path), useUnmergedTree = true)
            .performMouseInput { moveTo(Offset(box.center.x, box.center.y)); press(); release() }
        advance(0)
    }

    /** The characters of [text] painted with the background [fill]. */
    private fun painted(text: AnnotatedString, fill: Color): String {
        val covered = sortedSetOf<Int>()
        text.spanStyles.filter { it.item.background == fill }.forEach { covered += it.start until it.end }
        return covered.map { text.text[it] }.joinToString("")
    }

    @Test
    fun `a click calls onLink with the address`() {
        val opened = mutableListOf<String>()
        uiTest {
            showReply { MarkdownText("Read [the setup guide](https://example.com/docs/setup) before you start.", onLink = { opened += it }) }
            val drawn = compose.layoutOf(MarkdownTags.block("0")).layoutInput.text.text
            // The address's host is shown after the link's words.
            assertEquals("Read the setup guide (example.com) before you start.", drawn)
            clickWord("0", "setup guide")
            // A click on plain words opens nothing.
            clickWord("0", "before")
        }
        assertEquals(listOf("https://example.com/docs/setup"), opened)
    }

    @Test
    fun `a link cannot pretend to lead elsewhere`() = uiTest {
        showReply { MarkdownText("[https://bank.example](https://other.example/login) and https://plain.example") }
        val drawn = compose.layoutOf(MarkdownTags.block("0")).layoutInput.text.text
        assertEquals("https://bank.example (other.example) and https://plain.example", drawn)
    }

    @Test
    fun `an image makes no request and shows its alt text`() {
        val opened = mutableListOf<String>()
        uiTest {
            showReply { MarkdownText("Look: ![the build graph](https://example.com/graph.png)", onLink = { opened += it }) }
            val drawn = compose.layoutOf(MarkdownTags.block("0")).layoutInput.text.text
            assertEquals("Look: Image: the build graph (example.com)", drawn)
            // Nothing is an image on screen; nothing was opened by drawing.
            assertEquals(0, compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Image), useUnmergedTree = true).fetchSemanticsNodes().size)
            assertTrue(opened.isEmpty())
            // It is a link to the picture: a click hands the address to the caller.
            clickWord("0", "build graph")
        }
        assertEquals(listOf("https://example.com/graph.png"), opened)
    }

    @Test
    fun `raw HTML is text`() = uiTest {
        showReply { MarkdownText("Use <b>bold</b> or <script>alert(1)</script>.\n\n<div class=\"x\">\nblock\n</div>") }
        assertEquals("Use <b>bold</b> or <script>alert(1)</script>.", compose.layoutOf(MarkdownTags.block("0")).layoutInput.text.text)
        assertEquals("<div class=\"x\">\nblock\n</div>", compose.layoutOf(MarkdownTags.block("1")).layoutInput.text.text)
    }

    @Test
    fun `a highlight range paints the background of exactly those characters, also across bold`() = uiTest {
        val source = "plain **bold** end and more"
        // "ain **bo": from inside the plain word into the bold one, across the stars.
        val across = source.indexOf("ain") until source.indexOf("ld**")
        val more = source.indexOf("more") until source.indexOf("more") + 4
        showReply { MarkdownText(source, highlights = listOf(across, more), currentHighlight = 1) }
        val text = compose.layoutOf(MarkdownTags.block("0")).layoutInput.text
        assertEquals("plain bold end and more", text.text)
        assertEquals("ain bo", painted(text, MikeColors.Dark.needsBg))
        assertEquals("more", painted(text, MikeColors.Dark.needs))
    }

    @Test
    fun `a highlight inside a code block and a list item is painted there`() = uiTest {
        val source = "- first item\n- second item\n\n```\nval needle = 1\n```"
        val inItem = source.indexOf("second") until source.indexOf("second") + 6
        val inCode = source.indexOf("needle") until source.indexOf("needle") + 6
        showReply { MarkdownText(source, highlights = listOf(inItem, inCode), currentHighlight = 0) }
        assertEquals("second", painted(compose.layoutOf(MarkdownTags.block("0.1.0")).layoutInput.text, MikeColors.Dark.needs))
        assertEquals("needle", painted(compose.layoutOf(MarkdownTags.codeText).layoutInput.text, MikeColors.Dark.needsBg))
    }
}
