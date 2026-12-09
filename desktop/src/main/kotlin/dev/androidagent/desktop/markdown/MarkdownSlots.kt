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

import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeFonts
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`.
 */

/**
 * A reply in Markdown (ruling 7): each paragraph in its own direction, code left to right, the
 * find [highlights] (ranges of [text]) with the [currentHighlight] one marked, links through
 * [onLink]. [streaming] is true while the reply still arrives.
 *
 * Each block is its own text layout, and a block that did not change is not composed or laid out
 * again while the reply grows. The text can be selected and copied; what is copied has none of
 * the direction marks the renderer adds. The renderer never opens a link and never loads an
 * image: a click on a link calls [onLink] with its address, and the caller checks the scheme.
 */
@Composable
fun MarkdownText(
    text: String,
    streaming: Boolean = false,
    highlights: List<IntRange> = emptyList(),
    currentHighlight: Int = -1,
    onLink: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val doc = remember(text, streaming) { MarkdownDoc.of(text, streaming) }
    val marks = remember(doc, highlights, currentHighlight) { doc.marks(highlights, currentHighlight) }
    val link by rememberUpdatedState(onLink)
    val outerClipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val actions = remember(outerClipboard, scope) {
        MarkdownActions(
            onLink = { link(it) },
            copy = { code -> scope.launch { copyText(outerClipboard, code) } },
        )
    }
    CleanCopy {
        SelectionContainer(modifier.testTag(MarkdownTags.markdownText)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
                doc.entries.forEachIndexed { index, entry ->
                    key(index) {
                        BlockView(entry.block, entry.rtl, index.toString(), marks[index], BlockContext.TOP, actions)
                    }
                }
            }
        }
    }
}

/**
 * A code block: always left to right, a header with the [language] and Copy ([onCopy]). Drawn by
 * `CodeView` (`CodeBlock.kt`), as every code block of a reply is.
 */
@Composable
fun CodeBlock(code: String, language: String?, onCopy: () -> Unit, modifier: Modifier = Modifier) {
    CodeView(code, language, onCopy, emptyList(), modifier)
}

/**
 * [content] with a clipboard that takes the direction marks out of what is copied (the marks of
 * `Bidi`, the renderer's embeddings, the phone's right-to-left marks) and writes no-break spaces
 * as spaces. Put it around a `SelectionContainer` whose text holds such marks.
 */
@Composable
fun CleanCopy(content: @Composable () -> Unit) {
    val outer = LocalClipboard.current
    val clean = remember(outer) { CleanClipboard(outer) }
    CompositionLocalProvider(LocalClipboard provides clean, content = content)
}

/** A clipboard that writes [Marks.clean] text through [outer]. */
internal class CleanClipboard(private val outer: Clipboard) : Clipboard {
    override suspend fun getClipEntry(): ClipEntry? = outer.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        outer.setClipEntry(clipEntry?.let(::cleaned))
    }

    override val nativeClipboard: NativeClipboard get() = outer.nativeClipboard

    private fun cleaned(entry: ClipEntry): ClipEntry {
        val transfer = entry.nativeClipEntry as? Transferable ?: return entry
        if (!transfer.isDataFlavorSupported(DataFlavor.stringFlavor)) return entry
        val text = try {
            transfer.getTransferData(DataFlavor.stringFlavor) as? String
        } catch (e: Exception) {
            null
        } ?: return entry
        return ClipEntry(StringSelection(Marks.clean(text)))
    }
}

/** Puts [text] on [clipboard]; a clipboard that cannot be reached (no display, another program holds it) is ignored. */
private suspend fun copyText(clipboard: Clipboard, text: String) {
    try {
        clipboard.setClipEntry(ClipEntry(StringSelection(text)))
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // A busy or missing clipboard is rare and passes; the slot has no way to report it (its
        // onCopy returns nothing), and the code stays on screen to select by hand.
    }
}

/**
 * For a test: called with a block's path each time that block is composed. A block that did not
 * change is not composed again while a reply grows.
 */
internal val LocalMarkdownProbe = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** What the blocks of one reply do: open a link through the caller, copy a code block. */
@Stable
internal class MarkdownActions(val onLink: (String) -> Unit, val copy: (String) -> Unit)

/** Where a block sits: inside a quote ([quiet], `text-2`), and how deep in lists ([listDepth]). */
@Immutable
internal data class BlockContext(val quiet: Boolean, val listDepth: Int) {
    companion object {
        val TOP = BlockContext(quiet = false, listDepth = 0)
    }
}

/** A top-level block and its direction. */
@Immutable
internal data class Entry(val block: Block, val rtl: Boolean)

/** A reply parsed: the text after the phone's text rules, and its blocks with their directions. */
internal class MarkdownDoc(val prepared: Prepared, val entries: List<Entry>) {
    /** The find matches per top-level block; [highlights] are ranges of the reply as sent, [current] an index into them. */
    fun marks(highlights: List<IntRange>, current: Int): List<BlockMarks> {
        if (highlights.isEmpty()) return entries.map { BlockMarks.NONE }
        val ranges = highlights.map(prepared::range).filterNot { it.isEmpty() }
        val now = highlights.getOrNull(current)?.let(prepared::range)?.takeUnless { it.isEmpty() }
        val all = BlockMarks(ranges, now)
        return entries.map { all.within(it.block.start, it.block.end) }
    }

    companion object {
        fun of(text: String, streaming: Boolean): MarkdownDoc {
            val prepared = Prepared.of(text)
            val blocks = parseBlocks(prepared.text, streaming)
            var hint = blocks.firstOrNull { block -> block.spans().any { span -> span.kind != SpanKind.CODE && span.text.any(Char::isLetter) } }?.hasRtl() ?: false
            val entries = blocks.map { block ->
                val rtl = block.rtl(hint)
                hint = rtl
                Entry(block, rtl)
            }
            return MarkdownDoc(prepared, entries)
        }
    }
}

/** Sizes of mockup 01 that the theme does not hold (see the task's report, "Wanted in shared code"). */
internal object MarkdownDimens {
    /** `.cblk .cbh{padding-inline:14px 6px}`. */
    val codeHeaderStart = 14.dp
    val codeHeaderEnd = 6.dp

    /** `.cblk pre{padding:10px 14px 12px}`. */
    val codePaddingTop = 10.dp
    val codePaddingInline = 14.dp
    val codePaddingBottom = 12.dp

    /** `.reply ul{padding-inline-start:22px}`: the room of a list's marker. */
    val listIndent = 22.dp

    /** The room of a marker up to `99.`. */
    val listIndentWide = 30.dp

    /** The gap between a marker and its item's text. */
    val listMarkerGap = 6.dp

    /** A task list's check box. */
    val taskBox = 14.dp

    /** A quote's bar. */
    val quoteBar = 3.dp

    /** How far the `sunken` box of inline code reaches beyond its letters (mockup `code{padding:0 5px}`). */
    val inlineCodeOutset = 3.dp

    /** The space a word keeps from inline code beside it, added to the space between them. */
    val inlineCodeGap = 4.sp

    /** The height of that box (a 13 mono line). */
    val inlineCodeHeight = 18.dp

    /** A table column's narrowest and widest. */
    val tableColumnMin = 48.dp
    val tableColumnMax = 320.dp
    val tableCellVertical = 6.dp
}

@Composable
private fun BlockView(block: Block, rtl: Boolean, path: String, marks: BlockMarks, context: BlockContext, actions: MarkdownActions) {
    LocalMarkdownProbe.current?.let { probe -> SideEffect { probe(path) } }
    val colors = LocalMikeColors.current
    val ink = if (context.quiet) colors.text2 else colors.text
    when (block) {
        is Block.Paragraph -> InlineBlock(block.spans, rtl, perLine = context.listDepth == 0, MikeType.bodyLg, ink, marks, actions, Modifier.testTag(MarkdownTags.block(path)))
        is Block.Heading -> InlineBlock(
            block.spans, rtl, perLine = false, headingStyle(block.level), ink, marks, actions,
            Modifier.padding(top = if (path == "0") 0.dp else MikeDimens.space8).testTag(MarkdownTags.block(path)),
        )
        is Block.ListBlock -> ListView(block, rtl, path, marks, context, actions)
        is Block.Quote -> QuoteView(block, rtl, path, marks, context, actions)
        is Block.Code -> Box(Modifier.fillMaxWidth().testTag(MarkdownTags.block(path))) {
            CodeView(block.code, block.language, onCopy = { actions.copy(block.code) }, marks = codeMarks(block, marks))
        }
        is Block.Table -> TableView(block, rtl, path, marks, actions)
        is Block.Rule -> Box(Modifier.fillMaxWidth().padding(vertical = MikeDimens.space4).testTag(MarkdownTags.block(path))) { Divider() }
    }
}

private fun headingStyle(level: Int): TextStyle = when (level) {
    1 -> MikeType.titleLg
    2 -> MikeType.title
    3 -> MikeType.bodyLg.copy(fontWeight = FontWeight.W600)
    else -> MikeType.body.copy(fontWeight = FontWeight.W600)
}

@Composable
private fun inlineLook(colors: MikeColors): InlineLook = remember(colors) {
    InlineLook(
        link = colors.accent, quiet = colors.text3, markFill = colors.needsBg, currentFill = colors.needs,
        currentInk = colors.onPrimary, codeSize = MikeType.code.fontSize, codeFamily = MikeFonts.mono,
        codeGap = MarkdownDimens.inlineCodeGap,
    )
}

@Composable
private fun rememberInline(spans: List<Span>, rtl: Boolean, perLine: Boolean, marks: BlockMarks, actions: MarkdownActions): InlineText {
    val look = inlineLook(LocalMikeColors.current)
    val strings = LocalStrings.current.markdown
    return remember(spans, rtl, perLine, look, marks, strings, actions) {
        buildInline(spans, rtl, perLine, look, marks, strings::image, actions.onLink)
    }
}

/** A paragraph or heading: one text layout in its own direction, aligned to its own start. */
@Composable
private fun InlineBlock(
    spans: List<Span>,
    rtl: Boolean,
    perLine: Boolean,
    style: TextStyle,
    color: Color,
    marks: BlockMarks,
    actions: MarkdownActions,
    modifier: Modifier = Modifier,
) {
    val inline = rememberInline(spans, rtl, perLine, marks, actions)
    InlineTextView(inline, style.copy(color = color), rtl, TextAlign.Start, modifier.fillMaxWidth())
}

/** [inline] drawn with the rounded `sunken` box of mockup `code` behind each piece of inline code. */
@Composable
private fun InlineTextView(inline: InlineText, style: TextStyle, rtl: Boolean, align: TextAlign, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val codeBoxes = if (inline.code.isEmpty()) Modifier else Modifier.drawBehind {
        val result = layout ?: return@drawBehind
        // The layout's text carries the link styles BasicText adds; its characters are ours.
        if (result.layoutInput.text.text != inline.text.text) return@drawBehind
        val outset = MarkdownDimens.inlineCodeOutset.toPx()
        val height = MarkdownDimens.inlineCodeHeight.toPx()
        val radius = CornerRadius(MikeDimens.radius6.toPx())
        val stroke = MikeDimens.border.toPx()
        for (range in inline.code) {
            if (range.isEmpty() || range.last >= result.layoutInput.text.length) continue
            val firstLine = result.getLineForOffset(range.first)
            val lastLine = result.getLineForOffset(range.last)
            for (line in firstLine..lastLine) {
                val from = maxOf(range.first, result.getLineStart(line))
                val to = minOf(range.last + 1, result.getLineEnd(line, visibleEnd = true))
                if (to <= from) continue
                val bounds = result.getPathForRange(from, to).getBounds()
                if (bounds.width <= 0f) continue
                val middle = (result.getLineTop(line) + result.getLineBottom(line)) / 2
                val topLeft = Offset(bounds.left - outset, middle - height / 2)
                val size = Size(bounds.width + outset * 2, height)
                drawRoundRect(colors.sunken, topLeft, size, radius)
                drawRoundRect(colors.line, topLeft, size, radius, style = Stroke(stroke))
            }
        }
    }
    BasicText(
        inline.text,
        modifier = modifier.then(codeBoxes),
        style = style.copy(textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr, textAlign = align),
        onTextLayout = { layout = it },
    )
}

/**
 * A list (mockup `.reply ul`): each item a row with its marker in a 22 room on the side its text
 * starts (right in a Hebrew list), bullets `•`, `◦`, `▪` by depth, numbers as written, a check
 * box for a task. A list with any Hebrew item reads right to left as a whole (`keepListsTogether`).
 */
@Composable
private fun ListView(block: Block.ListBlock, rtl: Boolean, path: String, marks: BlockMarks, context: BlockContext, actions: MarkdownActions) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.markdown
    val widest = block.items.maxOfOrNull { it.number ?: 0 } ?: 0
    val room = if (widest >= 10) MarkdownDimens.listIndentWide else MarkdownDimens.listIndent
    val inner = context.copy(listDepth = context.listDepth + 1)
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(Modifier.fillMaxWidth().testTag(MarkdownTags.block(path)), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
            block.items.forEachIndexed { j, item ->
                Row(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .widthIn(min = room)
                            .height(with(LocalDensity.current) { MikeType.bodyLg.lineHeight.toDp() })
                            .padding(end = MarkdownDimens.listMarkerGap)
                            .testTag(MarkdownTags.marker("$path.$j")),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        when {
                            item.checked != null -> TaskBox(item.checked, if (item.checked) strings.taskDone else strings.taskOpen)
                            block.ordered -> BasicText(
                                "${item.number ?: (j + 1)}.",
                                style = MikeType.bodyLg.copy(color = colors.text2, textDirection = if (rtl) TextDirection.Rtl else TextDirection.Ltr),
                            )
                            else -> BasicText(BULLETS[minOf(context.listDepth, BULLETS.lastIndex)], style = MikeType.bodyLg.copy(color = colors.text2))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
                        item.blocks.forEachIndexed { k, child ->
                            key(k) { BlockView(child, rtl, "$path.$j.$k", marks, inner, actions) }
                        }
                    }
                }
            }
        }
    }
}

/** A task list's box: read only, `accent` with a check when done, a `line-strong` ring when not. */
@Composable
private fun TaskBox(done: Boolean, state: String) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.checkboxRadius)
    Box(
        Modifier
            .size(MarkdownDimens.taskBox)
            .semantics { stateDescription = state }
            .background(if (done) colors.accent else Color.Transparent, shape)
            .border(MikeDimens.border, if (done) colors.accent else colors.lineStrong, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (done) Icon(MikeIcons.check, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(MikeDimens.iconChip))
    }
}

/** A quote: a 3 `line-strong` bar on the side its text starts, the text in `text-2`, 12 from the bar. */
@Composable
private fun QuoteView(block: Block.Quote, rtl: Boolean, path: String, marks: BlockMarks, context: BlockContext, actions: MarkdownActions) {
    val colors = LocalMikeColors.current
    val inner = context.copy(quiet = true)
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Column(
            Modifier
                .fillMaxWidth()
                .testTag(MarkdownTags.block(path))
                .drawBehind {
                    val bar = MarkdownDimens.quoteBar.toPx()
                    val x = if (layoutDirection == LayoutDirection.Rtl) size.width - bar else 0f
                    drawRoundRect(colors.lineStrong, Offset(x, 0f), Size(bar, size.height), CornerRadius(bar / 2))
                }
                .padding(start = MarkdownDimens.quoteBar + MikeDimens.space12),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            var hint = rtl
            block.blocks.forEachIndexed { k, child ->
                val childRtl = child.rtl(hint)
                hint = childRtl
                key(k) { BlockView(child, childRtl, "$path.$k", marks, inner, actions) }
            }
        }
    }
}

/**
 * A table: a `line` border, radius 12, the header on `surface` in 600, cells 14/20 with 6/12
 * padding; each column as wide as its widest cell (48 to 320, wrapping beyond), aligned as the
 * Markdown says, and a column with no alignment at the table's start. A table with Hebrew in it
 * runs right to left. It scrolls sideways when wider than the reply.
 */
@Composable
private fun TableView(block: Block.Table, rtl: Boolean, path: String, marks: BlockMarks, actions: MarkdownActions) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.markdown
    val look = inlineLook(colors)
    val shape = RoundedCornerShape(MikeDimens.codeBlockRadius)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val all = remember(block) { listOf(block.header) + block.rows }
    val cells = remember(block, look, marks, strings, actions) {
        all.map { row ->
            row.map { cell ->
                val cellRtl = Block.Paragraph(cell.spans, 0, 0).hasRtl()
                cellRtl to buildInline(cell.spans, cellRtl, perLine = false, look, marks, strings::image, actions.onLink)
            }
        }
    }
    val widths = remember(cells, density) {
        val padding = with(density) { (MikeDimens.space12 * 2).roundToPx() }
        List(block.header.size) { column ->
            val widest = cells.mapIndexed { row, line ->
                val style = if (row == 0) MikeType.body.copy(fontWeight = FontWeight.W600) else MikeType.body
                measurer.measure(line[column].second.text, style, softWrap = false).size.width
            }.maxOrNull() ?: 0
            with(density) { (widest + padding).toDp() }.coerceIn(MarkdownDimens.tableColumnMin, MarkdownDimens.tableColumnMax)
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        // The scrollbar goes under the table, not over its last row, and only when it scrolls.
        Column(Modifier.fillMaxWidth().testTag(MarkdownTags.block(path))) {
            val scroll = rememberScrollState()
            Box(Modifier.horizontalScroll(scroll)) {
                Column(Modifier.border(MikeDimens.border, colors.line, shape).background(Color.Transparent, shape)) {
                    cells.forEachIndexed { row, line ->
                        if (row > 0) Divider()
                        Row(
                            Modifier
                                .height(IntrinsicSize.Min)
                                .then(if (row == 0) Modifier.background(colors.surface, RoundedCornerShape(topStart = MikeDimens.codeBlockRadius, topEnd = MikeDimens.codeBlockRadius)) else Modifier),
                        ) {
                            line.forEachIndexed { column, (cellRtl, inline) ->
                                if (column > 0) Box(Modifier.width(MikeDimens.border).fillMaxHeight().background(colors.line))
                                val align = when (block.alignments[column]) {
                                    ColumnAlign.LEFT -> TextAlign.Left
                                    ColumnAlign.RIGHT -> TextAlign.Right
                                    ColumnAlign.CENTER -> TextAlign.Center
                                    ColumnAlign.NONE -> if (rtl) TextAlign.Right else TextAlign.Left
                                }
                                val style = (if (row == 0) MikeType.body.copy(fontWeight = FontWeight.W600) else MikeType.body).copy(color = colors.text)
                                InlineTextView(
                                    inline, style, cellRtl, align,
                                    Modifier
                                        .width(widths[column])
                                        .fillMaxHeight()
                                        .padding(horizontal = MikeDimens.space12, vertical = MarkdownDimens.tableCellVertical)
                                        .testTag(MarkdownTags.cell(path, row, column)),
                                )
                            }
                        }
                    }
                }
            }
            if (scroll.maxValue > 0) HorizontalScrollbar(
                rememberScrollbarAdapter(scroll),
                modifier = Modifier.fillMaxWidth().padding(top = MikeDimens.scrollbarInset),
                style = ScrollbarStyle(
                    minimalHeight = MikeDimens.scrollbarMinThumb,
                    thickness = MikeDimens.scrollbar,
                    shape = RoundedCornerShape(MikeDimens.scrollbar / 2),
                    hoverDurationMillis = MikeMotion.duration(MikeMotion.hover, LocalReducedMotion.current),
                    unhoverColor = colors.lineStrong,
                    hoverColor = colors.lineFocus,
                ),
            )
        }
    }
}

private val BULLETS = listOf("•", "◦", "▪")
