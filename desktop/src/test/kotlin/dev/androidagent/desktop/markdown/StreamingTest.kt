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

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingTest {
    /** A reply with every construct, in English and Hebrew. */
    private val sample = """
        ## תוצאה

        Found it in `AgeField.kt`: the **text is _parsed_ without** a check. ראו [המדריך](https://example.com/guide).

        1. פריט ראשון עם `code`
        2. Second item
           - [x] nested done
           - [ ] nested open

        > A quote with ~~old~~ text.

        | Name | Count |
        |:-----|------:|
        | שלום | 12 |

        ---

        ```kotlin
        fun parseAge(text: String): Int? =
            text.trim().toIntOrNull() // safe
        ```

        ![diagram](https://example.com/d.png) done.
    """.trimIndent()

    /** Every node of the reply: its tag, its bounds and its text. */
    private fun UiTest.snapshot(): List<String> =
        compose.onAllNodes(isMarkdownNode, useUnmergedTree = true).fetchSemanticsNodes().map { node ->
            val tag = node.config[SemanticsProperties.TestTag]
            val text = node.config.getOrElseNullable(SemanticsProperties.Text) { null }?.joinToString("|") { it.text }
            "$tag ${node.boundsInRoot} $text"
        }

    @Test
    fun `an open fence draws as a code block`() = uiTest {
        showReply { MarkdownText("Here is the fix:\n\n```kotlin\nval x = 1\nval y", streaming = true) }
        compose.onNodeWithTag(MarkdownTags.codeBlock, useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("val x = 1\nval y", compose.layoutOf(MarkdownTags.codeText).layoutInput.text.text)
        assertEquals("kotlin", compose.layoutOf(MarkdownTags.codeLanguage).layoutInput.text.text)
    }

    @Test
    fun `text arriving in six pieces ends equal to the text set at once`() {
        var whole = emptyList<String>()
        uiTest(800, 1600) {
            showReply(Language.HEBREW) { MarkdownText(sample) }
            whole = snapshot()
        }
        var pieces = emptyList<String>()
        uiTest(800, 1600) {
            var text by mutableStateOf("")
            var streaming by mutableStateOf(true)
            showReply(Language.HEBREW) { MarkdownText(text, streaming = streaming) }
            val size = (sample.length + 5) / 6
            for (end in size until sample.length + size step size) {
                text = sample.substring(0, minOf(end, sample.length))
                advance(0)
            }
            streaming = false
            advance(0)
            pieces = snapshot()
        }
        assertTrue(whole.size > 10)
        assertEquals(whole, pieces)
    }

    @Test
    fun `an earlier block's node is not recomposed when a later one grows`() = uiTest {
        val composed = mutableMapOf<String, Int>()
        var text by mutableStateOf("The first paragraph is done.\n\n```kotlin\nval x = 1\n```\n\nThe third")
        showReply {
            CompositionLocalProvider(LocalMarkdownProbe provides { path -> composed[path] = (composed[path] ?: 0) + 1 }) {
                MarkdownText(text, streaming = true)
            }
        }
        val before = composed.toMap()
        for (word in listOf(" paragraph", " grows", " word", " by word.")) {
            text += word
            advance(0)
        }
        assertEquals("the first paragraph", before["0"], composed["0"])
        assertEquals("the code block", before["1"], composed["1"])
        assertTrue("the growing paragraph was composed again: $composed", (composed["2"] ?: 0) > (before["2"] ?: 0))
    }

    @Test
    fun `a reply cut at every character draws without throwing`() {
        // The parser and the text rules alone, for every cut, in both directions.
        for (end in 0..sample.length) {
            val doc = MarkdownDoc.of(sample.substring(0, end), streaming = true)
            doc.marks(listOf(0 until end), 0)
        }
        // And drawn: one frame per character.
        uiTest(800, 1600) {
            var text by mutableStateOf("")
            showReply(Language.HEBREW) { MarkdownText(text, streaming = true, highlights = listOf(0 until 3)) }
            for (end in 1..sample.length) {
                text = sample.substring(0, end)
                advance(0)
            }
        }
    }
}
