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

package dev.androidagent.app.ui

import dev.androidagent.core.ChatMessage
import org.commonmark.node.OrderedList
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class, manifest = Config.NONE)
class ParsedRepliesTest {
    /** Drawing a list counts its start number up inside the parsed page. */
    @Test fun aListStartsAtItsOwnNumberEachTimeItIsDrawn() {
        val renderer = chatMarkdown(RuntimeEnvironment.getApplication(), 0, 1f)
        val text = "3. Read the file\n4. Changed one line\n5. Ran the test"
        val reply = ChatMessage("reply", "chat", "assistant", text, 0)
        repeat(3) {
            ParsedReplies.warm(listOf(reply))
            repeat(2) {
                val page = (ParsedReplies.of(text).single() as ReplyBlock.Prose).page
                assertEquals(3, (page.firstChild as OrderedList).startNumber)
                renderer.render(page)
            }
        }
    }

    @Test fun codeStandsAloneBetweenTheWordsAroundIt() {
        val blocks = ParsedReplies.of("Before\n\n```kotlin title=x\nval a = 1\n\nval b = 2\n```\n\nAfter\n\n- one\n\n  ```\n  inside\n  ```")
        assertEquals(3, blocks.size)
        val code = blocks[1] as ReplyBlock.Code
        assertEquals("kotlin", code.language)
        assertEquals("val a = 1\n\nval b = 2", code.text)
        // Code in a list stays with its item.
        assertEquals("After\none\ninside", drawn(blocks[2]).filter { it != '\u00a0' }.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n"))
        assertEquals(emptyList<ReplyBlock>(), ParsedReplies.of(""))
    }

    /** The side comes from the letters outside an isolate, as the text view reads them. */
    @Test fun aListKeepsOneSideAndEachItemReadsInItsOwnDirection() {
        fun lines(text: String) = drawn(ParsedReplies.of(text).single()).lines().filter { it.isNotBlank() }
        fun right(line: String) = android.text.TextDirectionHeuristics.ANYRTL_LTR.isRtl(line, 0, line.length)
        val hebrew = lines("- פריט ראשון\n- Team Standup.\n- פריט שלישי")
        assertEquals(listOf(true, true, true), hebrew.map(::right))
        assertEquals("\u200F\u2066Team Standup.\u2069", hebrew[1].trim())
        val english = lines("1. Open the file\n2. חפש שלום.\n3. Save **it**")
        assertEquals(listOf(false, false, false), english.map(::right))
        assertEquals("\u2067חפש שלום.\u2069", english[1].trim())
        assertEquals("Open the file", english[0].trim())
        assertEquals("חפש שלום.", withoutIsolates(english[1]).trim())
    }

    private fun drawn(block: ReplyBlock): String =
        chatMarkdown(RuntimeEnvironment.getApplication(), 0, 1f).render((block as ReplyBlock.Prose).page).toString()
}
