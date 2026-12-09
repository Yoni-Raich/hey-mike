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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.TextUnit
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.uilogic.RLM
import dev.androidagent.uilogic.bindNumbersToLabels
import dev.androidagent.uilogic.containsRtl
import dev.androidagent.uilogic.keepListsTogether

/*
 * Direction and inline text of a reply (task B3, DESIGN §5.10).
 *
 * Compose 1.8.2 throws `Directionality #22 is not defined` when a click lands in text that holds
 * an isolate mark (U+2066 to U+2069): `SkiaParagraph.getOffsetForPosition` asks Kotlin's
 * `CharDirectionality` about the character, and Kotlin knows no isolates. So the renderer keeps
 * isolates out of every string it draws:
 * - a paragraph's direction is set on the paragraph (`TextDirection.Rtl` or `Ltr`), decided by
 *   the phone's rules, and not by a mark in the text;
 * - inline code, a link's address, and a path inside a right-to-left line are wrapped in a
 *   left-to-right embedding (LRE … PDF), which Kotlin knows, followed by a right-to-left mark so
 *   a number after the code stays on the Hebrew side;
 * - an isolate that arrives in the reply itself becomes the matching embedding ([Marks.safe]).
 * Text copied from a reply loses every such mark ([Marks.clean]).
 */

/** The direction marks the renderer writes and takes away again on copy. */
internal object Marks {
    const val LRE = '\u202A'
    const val RLE = '\u202B'
    const val PDF = '\u202C'
    const val LRM = '\u200E'
    const val NBSP = '\u00A0'

    /** Word joiner: no line break on either side. */
    const val WJ = '\u2060'
    private const val ALM = '\u061C'
    private const val LRI = '\u2066'
    private const val RLI = '\u2067'
    private const val FSI = '\u2068'
    private const val PDI = '\u2069'

    /** [text] with each isolate turned into the embedding of the same direction; the length stays. */
    fun safe(text: String): String {
        if (text.none { it in LRI..PDI }) return text
        val out = StringBuilder(text.length)
        text.forEachIndexed { i, c ->
            out.append(
                when (c) {
                    LRI -> LRE
                    RLI -> RLE
                    FSI -> if (firstStrongIsRtl(text, i + 1)) RLE else LRE
                    PDI -> PDF
                    else -> c
                },
            )
        }
        return out.toString()
    }

    /** [text] as a person wants it on the clipboard: no direction marks, ordinary spaces. */
    fun clean(text: String): String {
        val out = StringBuilder(text.length)
        for (c in text) {
            when (c) {
                LRM, RLM, ALM, WJ, in '\u202A'..'\u202E', in LRI..PDI -> Unit
                NBSP -> out.append(' ')
                else -> out.append(c)
            }
        }
        return out.toString()
    }

    private fun firstStrongIsRtl(text: String, from: Int): Boolean {
        for (i in from until text.length) {
            val c = text[i]
            if (c == PDI) return false
            if (containsRtl(c.toString())) return true
            if (c.isLetter()) return false
        }
        return false
    }
}

/**
 * The reply as it is parsed: the text rules of the phone run first ([bindNumbersToLabels] keeps a
 * Hebrew word with its number, [keepListsTogether] marks the Latin items of a Hebrew list), and
 * [at] turns an offset of the reply as sent into an offset of [text].
 */
internal class Prepared private constructor(val text: String, private val map: IntArray) {
    fun at(original: Int): Int = map[original.coerceIn(0, map.size - 1)]

    /** A range of the reply as sent, as a range of [text]; empty when it was empty. */
    fun range(original: IntRange): IntRange {
        if (original.isEmpty()) return IntRange.EMPTY
        return at(original.first) until at(original.last + 1)
    }

    companion object {
        fun of(original: String): Prepared {
            val safe = Marks.safe(original)
            val text = keepListsTogether(bindNumbersToLabels(safe))
            // The rules add right-to-left marks, change spaces into no-break spaces, and write
            // line ends as \n; everything else keeps its place.
            val map = IntArray(original.length + 1)
            var j = 0
            for (i in safe.indices) {
                val c = safe[i]
                while (j < text.length && text[j] == RLM && c != RLM) j++
                map[i] = j
                when {
                    c == '\r' && safe.getOrNull(i + 1) == '\n' -> Unit
                    j < text.length -> j++
                }
            }
            map[original.length] = text.length
            return Prepared(text, map)
        }
    }
}

/** True for text that reads right to left: a Hebrew or Arabic letter, or the phone's mark. */
internal fun isRtlText(text: String): Boolean = containsRtl(text) || RLM in text

/** True when [block] holds a right-to-left letter outside its code. */
internal fun Block.hasRtl(): Boolean = spans().any { it.kind != SpanKind.CODE && isRtlText(it.text) }

private fun Block.hasLetters(): Boolean = spans().any { it.kind != SpanKind.CODE && it.text.any(Char::isLetter) }

/**
 * The direction of [this] block: right to left when it holds a Hebrew or Arabic letter (a list
 * as a whole, the rule of `keepListsTogether`), left to right when it holds other letters, and
 * [hint] (the block before it) when it holds no letter. Code is always left to right on its own
 * and passes [hint] on.
 */
internal fun Block.rtl(hint: Boolean): Boolean = when (this) {
    is Block.Code, is Block.Rule -> hint
    else -> if (hasRtl()) true else if (hasLetters()) false else hint
}

/** The find matches that fall on one block, as ranges of the parsed text, and the current one. */
@Immutable
internal data class BlockMarks(val ranges: List<IntRange>, val current: IntRange?) {
    fun within(start: Int, end: Int): BlockMarks {
        val inside = ranges.filter { it.first < end && it.last >= start }
        val now = current?.takeIf { it.first < end && it.last >= start }
        return if (inside.isEmpty() && now == null) NONE else BlockMarks(inside, now)
    }

    companion object {
        val NONE = BlockMarks(emptyList(), null)
    }
}

/** The colours inline text is drawn with, from the theme. */
@Immutable
internal data class InlineLook(
    val link: Color,
    val quiet: Color,
    val markFill: Color,
    val currentFill: Color,
    val currentInk: Color,
    val codeSize: TextUnit,
    val codeFamily: androidx.compose.ui.text.font.FontFamily,
    /** Added to the space beside inline code, so its box does not touch the next word. */
    val codeGap: TextUnit,
)

/**
 * A block's inline text, ready to draw: [text], the source offset of each of its characters
 * ([sources], -1 for what the renderer added), and where its inline code sits ([code], end
 * exclusive), for the rounded `sunken` boxes drawn behind it.
 */
internal class InlineText(val text: AnnotatedString, val sources: IntArray, val code: List<IntRange>)

/**
 * [spans] as one paragraph of [rtl] direction. With [perLine], each line after a hard break
 * takes its own direction by the phone's rule (a line with a Hebrew letter is right to left).
 * Links call [onLink] with their address; an image is [imageLabel] of its alt text, as a link.
 * A link whose text is not its address shows the address's host after it, quietly, so a link
 * cannot pretend to lead elsewhere.
 */
internal fun buildInline(
    spans: List<Span>,
    rtl: Boolean,
    perLine: Boolean,
    look: InlineLook,
    marks: BlockMarks,
    imageLabel: (String) -> String,
    onLink: (String) -> Unit,
): InlineText {
    val b = InlineBuilder(look, onLink)
    val lines = splitLines(spans)
    val directions = lines.map { line ->
        if (!perLine) {
            rtl
        } else {
            val prose = line.filter { it.kind != SpanKind.CODE }
            when {
                prose.any { isRtlText(it.text) } -> true
                prose.any { span -> span.text.any(Char::isLetter) } -> false
                else -> rtl
            }
        }
    }
    val lineStarts = mutableListOf<Int>()
    lines.forEachIndexed { index, line ->
        lineStarts += b.length
        val lineRtl = directions[index]
        var i = 0
        while (i < line.size) {
            val span = line[i]
            when (span.kind) {
                SpanKind.TEXT -> b.prose(span, lineRtl)
                SpanKind.BREAK -> b.add("\n", span.source)
                SpanKind.CODE -> b.code(span, lineRtl)
                SpanKind.LINK, SpanKind.IMAGE -> {
                    // A link's text may be several spans (bold inside it): take them all.
                    var j = i
                    while (j + 1 < line.size && line[j + 1].kind == span.kind && line[j + 1].target == span.target) j++
                    b.link(line.subList(i, j + 1), lineRtl, imageLabel)
                    i = j
                }
            }
            i++
        }
    }
    // Lines of differing direction each get a paragraph of their own.
    if (lines.size > 1 && directions.distinct().size > 1) {
        lineStarts.forEachIndexed { index, start ->
            val end = lineStarts.getOrNull(index + 1) ?: b.length
            if (end > start) b.out.addStyle(ParagraphStyle(textDirection = if (directions[index]) TextDirection.Rtl else TextDirection.Ltr), start, end)
        }
    }
    b.spaceCode()
    b.paint(marks)
    return InlineText(b.out.toAnnotatedString(), b.sources.toIntArray(), b.codeRanges)
}

/** [spans] cut after each hard break; the break stays at the end of its line. */
private fun splitLines(spans: List<Span>): List<List<Span>> {
    val lines = mutableListOf<MutableList<Span>>(mutableListOf())
    for (span in spans) {
        lines.last() += span
        if (span.kind == SpanKind.BREAK) lines += mutableListOf<Span>()
    }
    if (lines.size > 1 && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
    return lines
}

private class InlineBuilder(val look: InlineLook, val onLink: (String) -> Unit) {
    val out = AnnotatedString.Builder()
    private val plain = StringBuilder()
    val sources = ArrayList<Int>()
    val codeRanges = mutableListOf<IntRange>()
    val length: Int get() = sources.size

    fun add(text: String, source: Int, style: SpanStyle? = null) {
        if (text.isEmpty()) return
        val start = length
        out.append(text)
        plain.append(text)
        for (k in text.indices) sources += if (source < 0) -1 else source + k
        if (style != null) out.addStyle(style, start, length)
    }

    /** A left-to-right run inside a right-to-left line: embedded, then the line's own mark after it. */
    fun ltr(rtlLine: Boolean, body: () -> Unit) {
        if (!rtlLine) return body()
        add(Marks.LRE.toString(), -1)
        body()
        add("${Marks.PDF}$RLM", -1)
    }

    fun styleOf(span: Span): SpanStyle? {
        if (!span.bold && !span.italic && !span.strike) return null
        return SpanStyle(
            fontWeight = if (span.bold) FontWeight.W600 else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            textDecoration = if (span.strike) TextDecoration.LineThrough else null,
        )
    }

    /** Prose: the phone's marks are left out (the direction is the paragraph's); paths in a right-to-left line are embedded. */
    fun prose(span: Span, rtlLine: Boolean) {
        val style = styleOf(span)
        val text = span.text
        fun plain(from: Int, to: Int) {
            var k = from
            while (k < to) {
                var e = k
                while (e < to && text[e] != RLM && text[e] != Marks.LRM) e++
                add(text.substring(k, e), span.source + k, style)
                k = e + 1
            }
        }
        if (!rtlLine) return plain(0, text.length)
        var at = 0
        for (match in WORD.findAll(text)) {
            val path = pathIn(match.value) ?: continue
            val start = match.range.first + path.first
            val end = match.range.first + path.last + 1
            plain(at, start)
            ltr(true) { add(text.substring(start, end), span.source + start, style) }
            at = end
        }
        plain(at, text.length)
    }

    fun code(span: Span, rtlLine: Boolean) {
        ltr(rtlLine) {
            val start = length
            val style = SpanStyle(fontFamily = look.codeFamily, fontSize = look.codeSize)
            // Inline code does not wrap (mockup `white-space:nowrap`): no break at its spaces,
            // nor after its punctuation. Only a long one may wrap, after a slash.
            val long = span.text.length > NO_WRAP_MAX
            span.text.forEachIndexed { k, c ->
                add(if (c == ' ') Marks.NBSP.toString() else c.toString(), span.source + k, style)
                val joins = k < span.text.lastIndex && !c.isLetterOrDigit() && c != ' ' && !(long && (c == '/' || c == '\\'))
                if (joins) add(Marks.WJ.toString(), -1, style)
            }
            codeRanges += start until length
        }
    }

    fun link(parts: List<Span>, rtlLine: Boolean, imageLabel: (String) -> String) {
        val target = parts.first().target ?: return
        val linkStyle = SpanStyle(color = look.link, textDecoration = TextDecoration.Underline)
        val start = length
        if (parts.first().kind == SpanKind.IMAGE) {
            val alt = parts.joinToString("") { it.text }
            val label = imageLabel(alt)
            val at = label.indexOf(alt).takeIf { alt.isNotEmpty() && it >= 0 }
            // The alt text keeps its source offsets; the words around it are the app's.
            if (at == null) {
                add(label, -1)
            } else {
                add(label.substring(0, at), -1)
                add(alt, parts.first().source)
                add(label.substring(at + alt.length), -1)
            }
        } else {
            for (part in parts) {
                val style = styleOf(part)
                val label = part.text
                if (rtlLine && !isRtlText(label) && pathIn(label) != null) ltr(true) { add(label, part.source, style) } else add(label, part.source, style)
            }
        }
        out.addLink(
            LinkAnnotation.Clickable(target, TextLinkStyles(linkStyle)) { onLink(target) },
            start, length,
        )
        val label = parts.joinToString("") { it.text }.trim()
        val shown = shownTarget(target)
        if (parts.first().kind == SpanKind.IMAGE || !sameAddress(label, target, shown)) {
            val quiet = SpanStyle(color = look.quiet)
            // A link whose words end in Latin would pull the parentheses to its side.
            if (rtlLine) add(RLM.toString(), -1)
            add(" (", -1, quiet)
            ltr(rtlLine) { add(shown, -1, quiet) }
            add(")", -1, quiet)
        }
    }

    /** Widens the space on each side of inline code (past the direction marks) by [InlineLook.codeGap]. */
    fun spaceCode() {
        val text = plain.toString()
        fun isMark(k: Int) = sources[k] < 0 && text[k] in MARKS
        for (range in codeRanges) {
            var before = range.first - 1
            while (before >= 0 && isMark(before)) before--
            var after = range.last + 1
            while (after < text.length && isMark(after)) after++
            for (k in listOf(before, after)) {
                if (k in text.indices && (text[k] == ' ' || text[k] == Marks.NBSP)) out.addStyle(SpanStyle(letterSpacing = look.codeGap), k, k + 1)
            }
        }
    }

    /** Every find match painted: `needs-bg` under each, `needs` with `on-primary` for the current one. */
    fun paint(marks: BlockMarks) {
        if (marks.ranges.isEmpty() && marks.current == null) return
        val all = marks.ranges.map { it to (it == marks.current) } + listOfNotNull(marks.current?.takeIf { it !in marks.ranges }?.let { it to true })
        for ((range, current) in all.sortedBy { it.second }) {
            val style = if (current) SpanStyle(background = look.currentFill, color = look.currentInk) else SpanStyle(background = look.markFill)
            var k = 0
            while (k < sources.size) {
                if (sources[k] in range) {
                    var e = k
                    while (e < sources.size && (sources[e] in range || (sources[e] < 0 && e + 1 < sources.size && sources[e + 1] in range))) e++
                    out.addStyle(style, k, e)
                    k = e
                } else {
                    k++
                }
            }
        }
    }

    private companion object {
        val WORD = Regex("[^\\s\u00A0]+")
        val MARKS = setOf(Marks.LRE, Marks.PDF, RLM)

        /** Inline code longer than this may wrap after a slash. */
        const val NO_WRAP_MAX = 40
    }
}

/**
 * Where a path, a command option or a file name sits in [word] (a run without spaces), without
 * the sentence's punctuation around it; null when [word] is not one. Such a word in a Hebrew line
 * is kept left to right as a whole, so `./gradlew` never becomes `gradlew/.`.
 */
internal fun pathIn(word: String): IntRange? {
    var from = 0
    var to = word.length
    // A Hebrew prefix joined by a hyphen (the ב- of ב-C:\work) is the sentence's.
    PREFIX.find(word)?.let { from = it.range.last + 1 }
    while (from < to && word[from] in "([{\"'«") from++
    while (to > from && word[to - 1] in ".,;:!?)]}\"'»") to--
    if (from >= to) return null
    val core = word.substring(from, to)
    if (containsRtl(core) || core.none { it.isLetterOrDigit() }) return null
    val looksLikePath = '/' in core || '\\' in core || core[0] in "-.~$" || FILE_NAME.matches(core) || DRIVE.matches(core)
    return if (looksLikePath) from until to else null
}

private val PREFIX = Regex("^[\u0590-\u05FF]{1,3}[-\u05BE]")
private val FILE_NAME = Regex("[\\w-]+(\\.[\\w-]+)*\\.[A-Za-z][A-Za-z0-9]{0,7}")
private val DRIVE = Regex("[A-Za-z]:.*")

/** What a link shows of its [target]: the host of a web address, the address of a mail link, otherwise the target shortened in the middle. */
internal fun shownTarget(target: String): String {
    val lower = target.lowercase()
    return when {
        lower.startsWith("http://") || lower.startsWith("https://") ->
            target.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@')
        lower.startsWith("mailto:") -> target.substringAfter(':')
        else -> Bidi.middle(target, 48)
    }
}

private fun sameAddress(label: String, target: String, shown: String): Boolean {
    val bare = target.substringAfter("://").removeSuffix("/")
    val text = label.removePrefix("<").removeSuffix(">").substringAfter("://").removeSuffix("/")
    return label == target || text == bare || label == shown || text == shown || text.removePrefix("www.") == bare.removePrefix("www.")
}
