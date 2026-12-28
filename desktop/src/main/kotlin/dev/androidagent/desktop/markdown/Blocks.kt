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

import androidx.compose.runtime.Immutable
import org.intellij.markdown.IElementType
import org.intellij.markdown.MarkdownElementTypes as E
import org.intellij.markdown.MarkdownTokenTypes as T
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import org.intellij.markdown.parser.MarkdownParser

/*
 * The blocks of a Markdown reply (task B3, ruling 7): the JetBrains parser's GFM tree turned into
 * a small model the renderer draws. Pure: no Compose, no I/O. Every piece of text keeps the
 * offset it came from, so a find match (a range of the source) can be painted on what is drawn.
 */

/** What a [Span] is. */
enum class SpanKind {
    /** Prose. */
    TEXT,

    /** Inline code: drawn mono on `sunken`, always left to right. */
    CODE,

    /** A link: its [Span.target] is the address. */
    LINK,

    /** An image: never loaded; its alt text is drawn as a link to its [Span.target]. */
    IMAGE,

    /** A hard line break (two spaces or a backslash at the end of a line); its text is `\n`. */
    BREAK,
}

/**
 * A run of inline text with one look. Character `i` of [text] came from offset `source + i` of
 * the parsed text ([source] is -1 when the text was not in the source).
 */
@Immutable
data class Span(
    val text: String,
    val source: Int,
    val kind: SpanKind = SpanKind.TEXT,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val target: String? = null,
)

/** The alignment of a table column, as its separator row writes it (`:--`, `:-:`, `--:`). */
enum class ColumnAlign { NONE, LEFT, CENTER, RIGHT }

/** One cell of a table. */
@Immutable
data class Cell(val spans: List<Span>)

/** One item of a list: its [number] (ordered lists), its check box (task lists) and its blocks. */
@Immutable
data class ListItem(val number: Int?, val checked: Boolean?, val blocks: List<Block>)

/** A block of a reply. [start] and [end] are its range in the parsed text (end exclusive). */
@Immutable
sealed interface Block {
    val start: Int
    val end: Int

    @Immutable
    data class Paragraph(val spans: List<Span>, override val start: Int, override val end: Int) : Block

    /** A heading; [level] is 1 to 4 (5 and 6 are drawn as 4). */
    @Immutable
    data class Heading(val level: Int, val spans: List<Span>, override val start: Int, override val end: Int) : Block

    /** A bullet list, or a numbered one when [ordered]. Items hold nested lists. */
    @Immutable
    data class ListBlock(val ordered: Boolean, val items: List<ListItem>, override val start: Int, override val end: Int) : Block

    @Immutable
    data class Quote(val blocks: List<Block>, override val start: Int, override val end: Int) : Block

    /**
     * A code block. [language] is the first word of the fence's info string, as written (null
     * when there is none). [lineStarts] is the source offset of each line of [code]. [closed] is
     * false for a fence that has not ended (a reply still arriving).
     */
    @Immutable
    data class Code(
        val language: String?,
        val code: String,
        val lineStarts: List<Int>,
        val closed: Boolean,
        override val start: Int,
        override val end: Int,
    ) : Block

    /** A table: the [alignments] of its columns, the [header] cells and the [rows], each as wide as the header. */
    @Immutable
    data class Table(
        val alignments: List<ColumnAlign>,
        val header: List<Cell>,
        val rows: List<List<Cell>>,
        override val start: Int,
        override val end: Int,
    ) : Block

    @Immutable
    data class Rule(override val start: Int, override val end: Int) : Block
}

/** The blocks of [text] (GitHub-flavoured Markdown). Never throws; raw HTML is kept as text. */
fun parseBlocks(text: String): List<Block> = parseBlocks(text, streaming = false)

/**
 * [parseBlocks], and while [streaming] an emphasis, strike or code mark in the last block that
 * opens and has not closed yet is left out, so a word does not show its stars until it is done.
 */
internal fun parseBlocks(text: String, streaming: Boolean): List<Block> {
    val root = try {
        MarkdownParser(FLAVOUR).buildMarkdownTreeFromString(text)
    } catch (e: Exception) {
        // The parser is not expected to throw; if it does, the reply is still readable.
        return listOf(Block.Paragraph(listOf(Span(text, 0)), 0, text.length))
    }
    val top = root.children.filter { it.type != T.EOL && it.type != T.WHITE_SPACE }
    val tail = if (streaming) top.lastOrNull()?.startOffset ?: Int.MAX_VALUE else Int.MAX_VALUE
    return Converter(text, definitions(root, text), tail).blocks(root.children)
}

private val FLAVOUR = GFMFlavourDescriptor()

/** The link reference definitions (`[label]: address`) of the document, by lower-case label. */
private fun definitions(root: ASTNode, text: String): Map<String, String> {
    val found = mutableMapOf<String, String>()
    fun walk(node: ASTNode) {
        if (node.type == E.LINK_DEFINITION) {
            val label = node.children.firstOrNull { it.type == E.LINK_LABEL }?.let { text.slice(it).trim('[', ']') }
            val target = node.children.firstOrNull { it.type == E.LINK_DESTINATION }?.let { destination(text.slice(it)) }
            if (label != null && target != null) found.putIfAbsent(label.lowercase(), target)
        } else {
            node.children.forEach(::walk)
        }
    }
    walk(root)
    return found
}

private fun String.slice(node: ASTNode): String = substring(node.startOffset, node.endOffset)

private fun destination(raw: String): String = raw.trim().removePrefix("<").removeSuffix(">")

private val SKIPPED_BLOCKS = setOf(T.EOL, T.WHITE_SPACE, E.LINK_DEFINITION, T.BLOCK_QUOTE)

private class Converter(val text: String, val links: Map<String, String>, val tail: Int) {

    fun blocks(nodes: List<ASTNode>): List<Block> = nodes.mapNotNull(::block)

    fun block(node: ASTNode): Block? {
        val s = node.startOffset
        val e = node.endOffset
        return when (node.type) {
            in SKIPPED_BLOCKS -> null
            E.PARAGRAPH -> paragraph(node.children, s, e)
            E.ATX_1, E.ATX_2, E.ATX_3, E.ATX_4, E.ATX_5, E.ATX_6 -> {
                val content = node.children.firstOrNull { it.type == T.ATX_CONTENT }
                val spans = content?.let { inlines(it.children) }.orEmpty()
                Block.Heading(atxLevel(node.type).coerceAtMost(4), trimEnd(spans, '#'), s, e)
            }
            E.SETEXT_1, E.SETEXT_2 -> {
                val content = node.children.firstOrNull { it.type == T.SETEXT_CONTENT }
                Block.Heading(if (node.type == E.SETEXT_1) 1 else 2, content?.let { inlines(it.children) }.orEmpty(), s, e)
            }
            E.UNORDERED_LIST, E.ORDERED_LIST -> list(node)
            E.BLOCK_QUOTE -> Block.Quote(blocks(node.children), s, e)
            E.CODE_FENCE -> fence(node)
            E.CODE_BLOCK -> indented(node)
            GFMElementTypes.TABLE -> table(node)
            T.HORIZONTAL_RULE -> Block.Rule(s, e)
            // Raw HTML is shown as the text it is; nothing of it is interpreted.
            E.HTML_BLOCK -> Block.Paragraph(listOf(Span(text.substring(s, e).trimEnd(), s)), s, e)
            // Anything this build does not know (math, alerts): its source, as text.
            else -> text.substring(s, e).trimEnd().takeIf { it.isNotBlank() }?.let { Block.Paragraph(listOf(Span(it, s)), s, e) }
        }
    }

    private fun atxLevel(type: IElementType) = when (type) {
        E.ATX_1 -> 1
        E.ATX_2 -> 2
        E.ATX_3 -> 3
        else -> 4
    }

    private fun paragraph(children: List<ASTNode>, s: Int, e: Int): Block? {
        val spans = inlines(children)
        return if (spans.isEmpty()) null else Block.Paragraph(spans, s, e)
    }

    private fun list(node: ASTNode): Block {
        val ordered = node.type == E.ORDERED_LIST
        val items = node.children.filter { it.type == E.LIST_ITEM }.map { item ->
            val marker = item.children.firstOrNull { it.type == T.LIST_NUMBER || it.type == T.LIST_BULLET }
            val number = if (ordered && marker != null) text.slice(marker).trim().trimEnd('.', ')').toIntOrNull() else null
            val box = item.children.firstOrNull { it.type == GFMTokenTypes.CHECK_BOX }?.let { text.slice(it).trim() }
            val checked = box?.let { it.length >= 3 && (it[1] == 'x' || it[1] == 'X') }
            val content = item.children.filter { it.type != T.LIST_NUMBER && it.type != T.LIST_BULLET && it.type != GFMTokenTypes.CHECK_BOX }
            ListItem(number, checked, blocks(content))
        }
        return Block.ListBlock(ordered, items, node.startOffset, node.endOffset)
    }

    private fun fence(node: ASTNode): Block {
        val language = node.children.firstOrNull { it.type == T.FENCE_LANG }
            ?.let { text.slice(it).trim().split(' ', '\t').firstOrNull()?.takeIf { word -> word.isNotEmpty() } }
        val firstEol = node.children.indexOfFirst { it.type == T.EOL }
        val closed = node.children.any { it.type == T.CODE_FENCE_END }
        val body = if (firstEol < 0) emptyList() else node.children.drop(firstEol + 1).filter { it.type != T.CODE_FENCE_END }
        return code(language, body, T.CODE_FENCE_CONTENT, closed, node)
    }

    private fun indented(node: ASTNode): Block = code(null, node.children, T.CODE_LINE, closed = true, node)

    /** The lines of a code block: each [lineType] node is a line's text, each EOL a line end. */
    private fun code(language: String?, body: List<ASTNode>, lineType: IElementType, closed: Boolean, node: ASTNode): Block {
        val lines = mutableListOf<Pair<String, Int>>()
        var current: Pair<String, Int>? = null
        for (child in body) {
            when (child.type) {
                lineType -> {
                    // An indented block's lines lose their four spaces of indent.
                    val line = text.slice(child)
                    val indent = if (lineType == T.CODE_LINE) line.takeWhile { it == ' ' }.length.coerceAtMost(4) else 0
                    current = line.substring(indent) to child.startOffset + indent
                }
                T.EOL -> {
                    lines += current ?: ("" to child.startOffset)
                    current = null
                }
            }
        }
        current?.let { lines += it }
        // The line end before the closing fence is not part of the code.
        if (closed && lines.isNotEmpty() && lines.last().first.isEmpty() && body.lastOrNull()?.type == T.EOL) lines.removeAt(lines.lastIndex)
        return Block.Code(language, lines.joinToString("\n") { it.first }, lines.map { it.second }, closed, node.startOffset, node.endOffset)
    }

    private fun table(node: ASTNode): Block {
        val separator = node.children.firstOrNull { it.type == GFMTokenTypes.TABLE_SEPARATOR }?.let { text.slice(it) }.orEmpty()
        val alignments = separator.trim().trim('|').split('|').map { cell ->
            val c = cell.trim()
            when {
                c.startsWith(':') && c.endsWith(':') && c.length > 1 -> ColumnAlign.CENTER
                c.endsWith(':') -> ColumnAlign.RIGHT
                c.startsWith(':') -> ColumnAlign.LEFT
                else -> ColumnAlign.NONE
            }
        }
        fun cells(row: ASTNode) = row.children.filter { it.type == GFMTokenTypes.CELL }.map { Cell(inlines(it.children)) }
        val header = node.children.firstOrNull { it.type == GFMElementTypes.HEADER }?.let(::cells).orEmpty()
        val width = header.size
        val rows = node.children.filter { it.type == GFMElementTypes.ROW }.map { row ->
            val got = cells(row)
            List(width) { got.getOrNull(it) ?: Cell(emptyList()) }
        }
        return Block.Table(List(width) { alignments.getOrNull(it) ?: ColumnAlign.NONE }, header, rows, node.startOffset, node.endOffset)
    }

    // ---- Inline ----------------------------------------------------------------------------

    private data class Look(val bold: Boolean = false, val italic: Boolean = false, val strike: Boolean = false)

    fun inlines(children: List<ASTNode>): List<Span> {
        val out = mutableListOf<Span>()
        walk(children, Look(), out)
        return merge(trim(out))
    }

    private fun walk(children: List<ASTNode>, look: Look, out: MutableList<Span>) {
        var lineStart = false
        var afterBreak = false
        for (node in children) {
            val type = node.type
            // A continuation line's quote marks and indent are not text.
            if (lineStart && (type == T.WHITE_SPACE || type == T.BLOCK_QUOTE)) continue
            lineStart = false
            when (type) {
                T.EOL -> {
                    if (!afterBreak && out.lastOrNull()?.text?.endsWith(' ') != true) out += styled(" ", node.startOffset, look)
                    afterBreak = false
                    lineStart = true
                }
                T.HARD_LINE_BREAK -> {
                    out += Span("\n", node.startOffset, SpanKind.BREAK)
                    afterBreak = true
                }
                E.STRONG -> walk(inner(node.children, T.EMPH, 2), look.copy(bold = true), out)
                E.EMPH -> walk(inner(node.children, T.EMPH, 1), look.copy(italic = true), out)
                GFMElementTypes.STRIKETHROUGH -> walk(node.children.filter { it.type != GFMTokenTypes.TILDE }, look.copy(strike = true), out)
                E.CODE_SPAN -> codeSpan(node)?.let { out += it }
                E.INLINE_LINK -> link(node, look, out, node.children.firstOrNull { it.type == E.LINK_DESTINATION }?.let { destination(text.slice(it)) })
                E.FULL_REFERENCE_LINK -> {
                    val label = node.children.firstOrNull { it.type == E.LINK_LABEL }?.let { text.slice(it).trim('[', ']').lowercase() }
                    val target = label?.let { links[it] }
                    if (target == null) raw(node, look, out) else link(node, look, out, target)
                }
                E.SHORT_REFERENCE_LINK -> {
                    val labelNode = node.children.firstOrNull { it.type == E.LINK_LABEL }
                    val target = labelNode?.let { links[text.slice(it).trim('[', ']').lowercase()] }
                    if (target == null || labelNode == null) raw(node, look, out) else link(labelNode, look, out, target, textType = E.LINK_LABEL)
                }
                E.IMAGE -> image(node, look, out)
                E.AUTOLINK -> {
                    val inner = text.slice(node).removePrefix("<").removeSuffix(">")
                    val target = if ('@' in inner && ':' !in inner) "mailto:$inner" else inner
                    out += Span(inner, node.startOffset + 1, SpanKind.LINK, look.bold, look.italic, look.strike, target)
                }
                GFMTokenTypes.GFM_AUTOLINK -> {
                    val url = text.slice(node)
                    val target = if (url.startsWith("www.", ignoreCase = true)) "http://$url" else url
                    out += Span(url, node.startOffset, SpanKind.LINK, look.bold, look.italic, look.strike, target)
                }
                T.EMAIL_AUTOLINK -> {
                    val mail = text.slice(node)
                    out += Span(mail, node.startOffset, SpanKind.LINK, look.bold, look.italic, look.strike, "mailto:$mail")
                }
                T.EMPH, GFMTokenTypes.TILDE, T.BACKTICK ->
                    // A mark that opens and is not closed yet, while the reply arrives: left out.
                    if (!(node.startOffset >= tail && opensWord(node))) out += styled(text.slice(node), node.startOffset, look)
                T.TEXT -> text(node, look, out)
                else ->
                    if (node.children.isEmpty()) out += styled(text.slice(node), node.startOffset, look)
                    else walk(node.children, look, out)
            }
        }
    }

    /** The children of an emphasis without its [count] marks at each end. */
    private fun inner(children: List<ASTNode>, mark: IElementType, count: Int): List<ASTNode> {
        var from = 0
        var to = children.size
        repeat(count) { if (from < to && children[from].type == mark) from++ }
        repeat(count) { if (to > from && children[to - 1].type == mark) to-- }
        return children.subList(from, to)
    }

    private fun opensWord(node: ASTNode): Boolean {
        val next = text.getOrNull(node.endOffset) ?: return true
        return !next.isWhitespace()
    }

    private fun styled(value: String, source: Int, look: Look) = Span(value, source, SpanKind.TEXT, look.bold, look.italic, look.strike)

    private fun raw(node: ASTNode, look: Look, out: MutableList<Span>) {
        out += styled(text.slice(node), node.startOffset, look)
    }

    /** Text with its backslash escapes and the common entities resolved, each piece at its offset. */
    private fun text(node: ASTNode, look: Look, out: MutableList<Span>) {
        val value = text.slice(node)
        var i = 0
        val piece = StringBuilder()
        var pieceStart = node.startOffset
        fun flush(next: Int) {
            if (piece.isNotEmpty()) out += styled(piece.toString(), pieceStart, look)
            piece.clear()
            pieceStart = next
        }
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length && value[i + 1] in ESCAPABLE) {
                flush(node.startOffset + i + 1)
                piece.append(value[i + 1])
                i += 2
                continue
            }
            if (c == '&') {
                val entity = ENTITIES.entries.firstOrNull { value.startsWith(it.key, i) }
                if (entity != null) {
                    flush(node.startOffset + i)
                    out += styled(entity.value, node.startOffset + i, look)
                    i += entity.key.length
                    pieceStart = node.startOffset + i
                    continue
                }
            }
            if (piece.isEmpty()) pieceStart = node.startOffset + i
            piece.append(c)
            i++
        }
        flush(node.startOffset + value.length)
    }

    private fun codeSpan(node: ASTNode): Span? {
        val raw = text.slice(node)
        val ticks = raw.takeWhile { it == '`' }.length
        if (raw.length < ticks * 2) return null
        var body = raw.substring(ticks, raw.length - ticks).replace('\n', ' ')
        var start = node.startOffset + ticks
        if (body.length >= 2 && body.startsWith(' ') && body.endsWith(' ') && body.isNotBlank()) {
            body = body.substring(1, body.length - 1)
            start++
        }
        return Span(body, start, SpanKind.CODE)
    }

    private fun link(node: ASTNode, look: Look, out: MutableList<Span>, target: String?, textType: IElementType = E.LINK_TEXT) {
        val label = node.children.firstOrNull { it.type == textType }
        if (label == null || target == null) {
            raw(node, look, out)
            return
        }
        val inner = mutableListOf<Span>()
        walk(label.children.filter { it.type != T.LBRACKET && it.type != T.RBRACKET }, look, inner)
        // Everything inside leads to this link's address, an address written as its text too.
        inner.forEach { span ->
            out += if (span.kind == SpanKind.CODE || span.kind == SpanKind.BREAK) span else span.copy(kind = SpanKind.LINK, target = target)
        }
    }

    private fun image(node: ASTNode, look: Look, out: MutableList<Span>) {
        val link = node.children.firstOrNull { it.type == E.INLINE_LINK || it.type == E.FULL_REFERENCE_LINK || it.type == E.SHORT_REFERENCE_LINK }
        if (link == null) {
            raw(node, look, out)
            return
        }
        val label = link.children.firstOrNull { it.type == E.LINK_TEXT || it.type == E.LINK_LABEL }
        val alt = label?.let { text.slice(it).trim('[', ']') }.orEmpty()
        val target = when (link.type) {
            E.INLINE_LINK -> link.children.firstOrNull { it.type == E.LINK_DESTINATION }?.let { destination(text.slice(it)) }
            else -> link.children.firstOrNull { it.type == E.LINK_LABEL }?.let { links[text.slice(it).trim('[', ']').lowercase()] }
        }
        if (target == null) raw(node, look, out)
        else out += Span(alt, label?.let { it.startOffset + 1 } ?: node.startOffset, SpanKind.IMAGE, look.bold, look.italic, look.strike, target)
    }

    /** Leading and trailing white space of a block's text taken away. */
    private fun trim(spans: List<Span>): List<Span> {
        val list = spans.toMutableList()
        while (list.isNotEmpty() && list.first().kind == SpanKind.TEXT && list.first().text.isBlank()) list.removeAt(0)
        while (list.isNotEmpty() && list.last().kind != SpanKind.CODE && list.last().text.isBlank()) list.removeAt(list.lastIndex)
        if (list.isNotEmpty() && list.first().kind == SpanKind.TEXT) {
            val first = list.first()
            val cut = first.text.length - first.text.trimStart().length
            list[0] = first.copy(text = first.text.substring(cut), source = first.source + cut)
        }
        if (list.isNotEmpty() && list.last().kind == SpanKind.TEXT) list[list.lastIndex] = list.last().copy(text = list.last().text.trimEnd())
        return list
    }

    /** Neighbours with one look whose source is contiguous become one span. */
    private fun merge(spans: List<Span>): List<Span> {
        val out = mutableListOf<Span>()
        for (span in spans) {
            if (span.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null && last.kind == span.kind && last.kind != SpanKind.BREAK && last.kind != SpanKind.CODE &&
                last.bold == span.bold && last.italic == span.italic && last.strike == span.strike && last.target == span.target &&
                last.source >= 0 && last.source + last.text.length == span.source
            ) {
                out[out.lastIndex] = last.copy(text = last.text + span.text)
            } else {
                out += span
            }
        }
        return out
    }

    private fun trimEnd(spans: List<Span>, mark: Char): List<Span> {
        if (spans.isEmpty() || spans.last().kind != SpanKind.TEXT) return spans
        val last = spans.last()
        val text = last.text.trimEnd()
        val withoutMarks = text.trimEnd(mark)
        // A closing run of # marks needs a space before it; "C#" keeps its mark.
        if (withoutMarks == text || (withoutMarks.isNotEmpty() && !withoutMarks.endsWith(' '))) return spans
        val stripped = withoutMarks.trimEnd()
        return if (stripped.isEmpty()) trim(spans.dropLast(1)) else spans.dropLast(1) + last.copy(text = stripped)
    }

    private companion object {
        const val ESCAPABLE = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        val ENTITIES = linkedMapOf(
            "&amp;" to "&", "&lt;" to "<", "&gt;" to ">", "&quot;" to "\"", "&#39;" to "'", "&apos;" to "'", "&nbsp;" to "\u00A0",
        )
    }
}

/** Every span of [block] and of the blocks inside it, in reading order; code blocks give none. */
internal fun Block.spans(): List<Span> = when (this) {
    is Block.Paragraph -> spans
    is Block.Heading -> spans
    is Block.ListBlock -> items.flatMap { item -> item.blocks.flatMap { it.spans() } }
    is Block.Quote -> blocks.flatMap { it.spans() }
    is Block.Table -> (header + rows.flatten()).flatMap { it.spans }
    is Block.Code, is Block.Rule -> emptyList()
}
