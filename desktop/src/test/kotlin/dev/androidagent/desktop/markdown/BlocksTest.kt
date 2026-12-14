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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlocksTest {
    private fun Block.plain(): String = spans().joinToString("") { it.text }

    private inline fun <reified T : Block> single(text: String): T {
        val blocks = parseBlocks(text)
        assertEquals("one block for: $text → $blocks", 1, blocks.size)
        return blocks.single() as T
    }

    @Test
    fun `a paragraph keeps its words, its emphasis and where each came from`() {
        val text = "Hello **bold** and *it* `code` ~~gone~~"
        val block = single<Block.Paragraph>(text)
        assertEquals(
            listOf(
                Span("Hello ", 0),
                Span("bold", 8, bold = true),
                Span(" and ", 14),
                Span("it", 20, italic = true),
                Span(" ", 23),
                Span("code", 25, SpanKind.CODE),
                Span(" ", 30),
                Span("gone", 33, strike = true),
            ),
            block.spans,
        )
        // Each span's text is the source at its offset.
        block.spans.forEach { assertEquals(it.text, text.substring(it.source, it.source + it.text.length)) }
        assertEquals(0, block.start)
    }

    @Test
    fun `a soft line break is a space and a hard one a break`() {
        val block = single<Block.Paragraph>("one\ntwo  \nthree")
        assertEquals("one two\nthree", block.plain())
        assertEquals(1, block.spans.count { it.kind == SpanKind.BREAK })
    }

    @Test
    fun `headings 1 to 4, and 5 and 6 drawn as 4`() {
        val blocks = parseBlocks("# One\n\n## Two\n\n### Three\n\n#### Four\n\n###### Six ##\n\nSetext\n===")
        assertEquals(listOf(1, 2, 3, 4, 4, 1), blocks.map { (it as Block.Heading).level })
        assertEquals(listOf("One", "Two", "Three", "Four", "Six", "Setext"), blocks.map { it.plain() })
    }

    @Test
    fun `a bullet list`() {
        val list = single<Block.ListBlock>("- apples\n- pears")
        assertFalse(list.ordered)
        assertEquals(listOf("apples", "pears"), list.items.map { item -> item.blocks.single().plain() })
        assertTrue(list.items.all { it.number == null && it.checked == null })
    }

    @Test
    fun `a numbered list keeps its numbers`() {
        val list = single<Block.ListBlock>("3. three\n4. four")
        assertTrue(list.ordered)
        assertEquals(listOf(3, 4), list.items.map { it.number })
    }

    @Test
    fun `nested lists keep their depth`() {
        val list = single<Block.ListBlock>("- a\n  - b\n    - c\n- d")
        assertEquals(2, list.items.size)
        val second = list.items[0].blocks[1] as Block.ListBlock
        assertEquals("b", second.items.single().blocks[0].plain())
        val third = second.items.single().blocks[1] as Block.ListBlock
        assertEquals("c", third.items.single().blocks.single().plain())
        assertEquals("d", list.items[1].blocks.single().plain())
    }

    @Test
    fun `a task list knows what is done`() {
        val list = single<Block.ListBlock>("- [x] done\n- [ ] todo\n- plain")
        assertEquals(listOf(true, false, null), list.items.map { it.checked })
        assertEquals(listOf("done", "todo", "plain"), list.items.map { it.blocks.single().plain() })
    }

    @Test
    fun `a quote holds its blocks without its marks`() {
        val quote = single<Block.Quote>("> quoted line\n> and more\n>\n> - item")
        assertEquals("quoted line and more", quote.blocks[0].plain())
        assertTrue(quote.blocks[1] is Block.ListBlock)
    }

    @Test
    fun `a code block keeps its language, its lines and where they came from`() {
        val text = "```kotlin\nval x = 1\n\nfun f() = x\n```"
        val code = single<Block.Code>(text)
        assertEquals("kotlin", code.language)
        assertEquals("val x = 1\n\nfun f() = x", code.code)
        assertTrue(code.closed)
        assertEquals(text.indexOf("val"), code.lineStarts[0])
        assertEquals(text.indexOf("fun"), code.lineStarts[2])
        // An indented block is code with no language.
        val indented = parseBlocks("text\n\n    indented()\n").last() as Block.Code
        assertNull(indented.language)
        assertEquals("indented()", indented.code)
    }

    @Test
    fun `a code fence with an unknown info string is a code block with that language name`() {
        val code = single<Block.Code>("```frobnicate extra words\nsome code\n```")
        assertEquals("frobnicate", code.language)
        assertEquals("some code", code.code)
    }

    @Test
    fun `a fence with the info string mike-card is an ordinary code block`() {
        val code = single<Block.Code>("```mike-card\n{\"title\": \"x\"}\n```")
        assertEquals("mike-card", code.language)
        assertEquals("{\"title\": \"x\"}", code.code)
    }

    @Test
    fun `a table keeps its alignments`() {
        val table = single<Block.Table>("| a | b | c | d |\n|:--|:-:|--:|---|\n| 1 | 2 | 3 | 4 |\n| 5 |")
        assertEquals(listOf(ColumnAlign.LEFT, ColumnAlign.CENTER, ColumnAlign.RIGHT, ColumnAlign.NONE), table.alignments)
        assertEquals(listOf("a", "b", "c", "d"), table.header.map { cell -> cell.spans.joinToString("") { it.text } })
        assertEquals(listOf("1", "2", "3", "4"), table.rows[0].map { cell -> cell.spans.joinToString("") { it.text } })
        // A short row is filled to the header's width.
        assertEquals(listOf("5", "", "", ""), table.rows[1].map { cell -> cell.spans.joinToString("") { it.text } })
    }

    @Test
    fun `a rule between two paragraphs`() {
        val blocks = parseBlocks("above\n\n---\n\nbelow")
        assertEquals(listOf(Block.Paragraph::class, Block.Rule::class, Block.Paragraph::class), blocks.map { it::class })
    }

    @Test
    fun `links, images, autolinks and raw HTML`() {
        val spans = single<Block.Paragraph>("See [docs](https://a.example/d) ![cat](https://a.example/c.png) https://b.example <i>x</i> &amp; \\*").spans
        val link = spans.first { it.kind == SpanKind.LINK }
        assertEquals("docs" to "https://a.example/d", link.text to link.target)
        val image = spans.single { it.kind == SpanKind.IMAGE }
        assertEquals("cat" to "https://a.example/c.png", image.text to image.target)
        assertEquals("https://b.example", spans.filter { it.kind == SpanKind.LINK }[1].target)
        val text = spans.joinToString("") { it.text }
        assertTrue(text, text.endsWith(" <i>x</i> & *"))
    }

    @Test
    fun `a reference link takes its address from the definition`() {
        val blocks = parseBlocks("Read [the guide][g].\n\n[g]: https://guide.example")
        val link = (blocks.single() as Block.Paragraph).spans.single { it.kind == SpanKind.LINK }
        assertEquals("https://guide.example", link.target)
    }

    @Test
    fun `a dollar sign is text, not math`() {
        assertEquals("It costs \$5 and \$6.", single<Block.Paragraph>("It costs \$5 and \$6.").plain())
    }

    @Test
    fun `while streaming an emphasis that has not closed shows no stars`() {
        val text = "Done. This is **important"
        assertEquals("Done. This is important", (parseBlocks(text, streaming = true).single()).plain())
        assertEquals("Done. This is **important", (parseBlocks(text, streaming = false).single()).plain())
        // A star with a space after it is a star.
        assertEquals("2 * 3", parseBlocks("2 * 3", streaming = true).single().plain())
    }

    @Test
    fun `an open fence is a code block that has not closed`() {
        val code = parseBlocks("Here:\n\n```kotlin\nval x = 1\nval y", streaming = true).last() as Block.Code
        assertFalse(code.closed)
        assertEquals("val x = 1\nval y", code.code)
    }

    @Test
    fun `the phone's text rules run before parsing, and find offsets follow them`() {
        val text = "פתחתי:\n\n1. דנה כהן\n2. Team Standup\n\nעונה 1 נגמרה"
        val prepared = Prepared.of(text)
        // The Latin item got the phone's mark; the label and its number a no-break space.
        assertTrue(prepared.text.contains("2. \u200FTeam Standup"))
        assertTrue(prepared.text.contains("עונה\u00A01"))
        val at = text.indexOf("Team")
        assertEquals("Team", prepared.text.substring(prepared.at(at), prepared.at(at + 4)))
        val range = prepared.range(at until at + 4)
        assertEquals("Team", prepared.text.substring(range.first, range.last + 1))
        // Line ends written as \r\n keep their offsets right too.
        val crlf = Prepared.of("a\r\nb")
        assertEquals('b', crlf.text[crlf.at(3)])
    }
}
