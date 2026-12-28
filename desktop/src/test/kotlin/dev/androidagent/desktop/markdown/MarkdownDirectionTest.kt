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

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.uiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownDirectionTest {
    private val TextLayoutResult.width get() = size.width.toFloat()

    @Test
    fun `a Hebrew paragraph after an English one aligns right, the English one left`() = uiTest {
        showReply { MarkdownText("This is a short English line.\n\nזו שורה קצרה בעברית.") }
        val english = compose.layoutOf(MarkdownTags.block("0"))
        val hebrew = compose.layoutOf(MarkdownTags.block("1"))
        assertEquals(0f, english.getLineLeft(0), 1f)
        assertTrue("the English line ends well before the right edge", english.getLineRight(0) < english.width - 100)
        assertEquals(hebrew.width, hebrew.getLineRight(0), 1f)
        assertTrue("the Hebrew line starts well after the left edge", hebrew.getLineLeft(0) > 100)
        // Both paragraphs span the whole reply; the alignment is the text's own.
        assertEquals(compose.boundsOf(MarkdownTags.block("0")).width, compose.boundsOf(MarkdownTags.block("1")).width, 0.5f)
    }

    @Test
    fun `a Hebrew bullet list has its bullets on the right`() {
        uiTest {
            showReply { MarkdownText("- פריט ראשון\n- Team Standup\n- פריט שלישי") }
            for (item in 0..2) {
                val marker = compose.boundsOf(MarkdownTags.marker("0.$item"))
                val text = compose.boundsOf(MarkdownTags.block("0.$item.0"))
                assertTrue("item $item: the bullet ($marker) is right of its text ($text)", marker.left >= text.right - 0.5f)
                // The Latin item stays on the Hebrew side: aligned right too.
                val layout = compose.layoutOf(MarkdownTags.block("0.$item.0"))
                assertEquals(layout.width, layout.getLineRight(0), 1f)
            }
        }
        // One Hebrew item does not move an English list, and it still reads right to left.
        uiTest {
            showReply { MarkdownText("- first item\n- חפש שלום.\n- third item") }
            for (item in 0..2) {
                val marker = compose.boundsOf(MarkdownTags.marker("0.$item"))
                assertTrue("item $item: bullet left", marker.right <= compose.boundsOf(MarkdownTags.block("0.$item.0")).left + 0.5f)
                assertEquals(0f, compose.layoutOf(MarkdownTags.block("0.$item.0")).getLineLeft(0), 1f)
            }
            val hebrew = compose.layoutOf(MarkdownTags.block("0.1.0"))
            val dot = hebrew.layoutInput.text.text.indexOf('.')
            assertTrue("the full stop ends the sentence on its left", hebrew.getBoundingBox(dot).left < hebrew.getBoundingBox(0).left)
        }
        // An English item in a Hebrew list keeps its full stop on its right.
        uiTest {
            showReply { MarkdownText("- פריט ראשון\n- Team Standup.\n- פריט שלישי") }
            val english = compose.layoutOf(MarkdownTags.block("0.1.0"))
            assertEquals(english.width, english.getLineRight(0), 1f)
            assertTrue(english.getBoundingBox(english.layoutInput.text.text.indexOf('.')).left > english.getBoundingBox(0).left)
        }
        // An English list keeps its bullets on the left.
        uiTest {
            showReply { MarkdownText("- first item\n- second item") }
            val marker = compose.boundsOf(MarkdownTags.marker("0.0"))
            val text = compose.boundsOf(MarkdownTags.block("0.0.0"))
            assertTrue("an English list: bullet left", marker.right <= text.left + 0.5f)
        }
    }

    @Test
    fun `inline code inside a Hebrew sentence keeps its order`() = uiTest {
        val code = "./gradlew :core:test --info"
        showReply { MarkdownText("הרצתי את `$code` ועכשיו 3 בדיקות עוברות.") }
        val layout = compose.layoutOf(MarkdownTags.block("0"))
        val text = layout.layoutInput.text.text
        // Drawn with no-break spaces, and a word joiner after each mark: it does not wrap.
        val drawnCode = code.mapIndexed { k, c ->
            val shown = if (c == ' ') "\u00A0" else c.toString()
            if (k < code.lastIndex && !c.isLetterOrDigit() && c != ' ') shown + "\u2060" else shown
        }.joinToString("")
        val at = text.indexOf(drawnCode)
        assertTrue("the code is in the drawn text: $text", at >= 0)
        val first = layout.getBoundingBox(at)
        val last = layout.getBoundingBox(at + drawnCode.length - 1)
        assertTrue("the first code character ($first) is left of the last ($last)", first.left < last.left)
        // Each character of the code sits left of the next: nothing flipped inside it.
        // Punctuation too: `./` must not read `/.`.
        val shown = (at until at + drawnCode.length).filter { text[it] != Marks.WJ }
        shown.zipWithNext().forEach { (a, b) ->
            assertTrue("'${text[a]}' is left of '${text[b]}'", layout.getBoundingBox(a).left < layout.getBoundingBox(b).left)
        }
        // The sentence is right to left: its first Hebrew word is at the right end.
        assertTrue(layout.getBoundingBox(0).left > layout.width / 2)
        // The number after the code stays on the Hebrew side of it, left of the code.
        val three = text.indexOf('3')
        assertTrue("3 sits left of the code", layout.getBoundingBox(three).right <= first.left)
    }

    @Test
    fun `inline code does not break at its spaces or hyphens`() = uiTest {
        var width by mutableIntStateOf(300)
        showReply { Box(Modifier.width(width.dp)) { MarkdownText("Then run `./gradlew :core:test --rerun-tasks` again, and also הרצתי `npm run build-all` שוב.") } }
        for (w in 300..420 step 6) {
            width = w
            advance(0)
            val layout = compose.layoutOf(MarkdownTags.block("0"))
            val text = layout.layoutInput.text.text
            for ((first, last) in listOf("gradlew" to "tasks", "npm" to "all")) {
                val start = text.indexOf(first)
                val end = text.indexOf(last, start) + last.length - 1
                assertEquals("at width $w, the code from $first to $last stays on one line", layout.getLineForOffset(start), layout.getLineForOffset(end))
            }
        }
    }

    @Test
    fun `a code block inside a Hebrew reply is left-aligned and left-to-right`() = uiTest {
        showReply { MarkdownText("הנה התיקון:\n\n```kotlin\nval age = text.trim().toIntOrNull()\n```") }
        val block = compose.boundsOf(MarkdownTags.codeBlock)
        val code = compose.boundsOf(MarkdownTags.codeText)
        assertEquals("the code starts 14 from the block's left edge", block.left + 14f, code.left, 1f)
        val layout = compose.layoutOf(MarkdownTags.codeText)
        assertEquals(0f, layout.getLineLeft(0), 1f)
        assertTrue(layout.getBoundingBox(0).left < layout.getBoundingBox(4).left)
        // The language sits at the left of the header, Copy at the right.
        assertTrue(compose.boundsOf(MarkdownTags.codeLanguage).left < compose.boundsOf(MarkdownTags.codeCopy).left)
    }

    @Test
    fun `a Hebrew label with a number after it stays together`() = uiTest {
        var width by mutableIntStateOf(120)
        val text = "בפרק 2 של ריצ'ר, עונה 1: הקובץ נמצא בתיקייה הראשית"
        showReply { Box(Modifier.width(width.dp)) { MarkdownText(text) } }
        for (w in 120..400 step 3) {
            width = w
            advance(0)
            val layout = compose.layoutOf(MarkdownTags.block("0"))
            val drawn = layout.layoutInput.text.text
            for (label in listOf("בפרק", "עונה")) {
                val at = drawn.indexOf(label)
                val number = at + label.length + 1
                assertTrue("a digit follows $label in: $drawn", drawn[number].isDigit())
                assertEquals(
                    "at width $w, $label and its number are on one line",
                    layout.getLineForOffset(at + label.length - 1), layout.getLineForOffset(number),
                )
            }
        }
    }

    @Test
    fun `a Hebrew reply is right-aligned in the English window`() = uiTest {
        showReply { MarkdownText("שלום, זו תשובה קצרה.\n\n- פריט\n\n## כותרת") }
        for (path in listOf("0", "1.0.0", "2")) {
            val layout = compose.layoutOf(MarkdownTags.block(path))
            assertEquals("block $path ends at the right edge", layout.width, layout.getLineRight(0), 1f)
            assertTrue("block $path starts away from the left edge", layout.getLineLeft(0) > 50)
        }
    }

    @Test
    fun `a path in a Hebrew sentence stays left to right`() = uiTest {
        showReply { MarkdownText("שמרתי את ./build/out.txt ליד C:\\Users\\dana\\notes.md, כמו שביקשת.") }
        val layout = compose.layoutOf(MarkdownTags.block("0"))
        val text = layout.layoutInput.text.text
        for (path in listOf("./build/out.txt", "C:\\Users\\dana\\notes.md")) {
            val at = text.indexOf(path)
            assertTrue(at >= 0)
            assertTrue("$path reads left to right", layout.getBoundingBox(at).left < layout.getBoundingBox(at + path.length - 1).left)
        }
        // The comma after the second path belongs to the sentence: it is left of the path.
        val comma = text.indexOf(',')
        val path = text.indexOf("C:")
        assertTrue(layout.getBoundingBox(comma).right <= layout.getBoundingBox(path).left + 0.5f)
    }
}
