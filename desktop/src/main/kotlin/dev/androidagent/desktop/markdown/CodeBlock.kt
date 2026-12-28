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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.androidagent.desktop.components.focusRing
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import kotlinx.coroutines.delay

/** A find match inside a code block: a range of its code (end exclusive) and whether it is the current one. */
internal data class CodeMark(val range: IntRange, val current: Boolean)

/**
 * The find matches of [marks] that fall in [block]'s code, as ranges of the code. A match is a
 * range of the parsed text; [Block.Code.lineStarts] tells where each line of the code came from.
 */
internal fun codeMarks(block: Block.Code, marks: BlockMarks): List<CodeMark> {
    if (marks.ranges.isEmpty() && marks.current == null) return emptyList()
    val sources = IntArray(block.code.length)
    var line = 0
    var column = 0
    for (k in block.code.indices) {
        sources[k] = (block.lineStarts.getOrNull(line) ?: -1).let { if (it < 0) -1 else it + column }
        if (block.code[k] == '\n') {
            line++
            column = 0
        } else {
            column++
        }
    }
    val all = marks.ranges.map { it to (it == marks.current) } + listOfNotNull(marks.current?.takeIf { it !in marks.ranges }?.let { it to true })
    return all.mapNotNull { (range, current) ->
        val first = sources.indexOfFirst { it in range }
        if (first < 0) return@mapNotNull null
        val last = sources.indexOfLast { it in range }
        CodeMark(first until last + 1, current)
    }
}

/**
 * A code block of mockup `.cblk`: `sunken` fill, a `line` border, radius 12; a 32 header with the
 * language (12/16 `text-3`) and a small quiet `Copy` that says `Copied` for a moment; then the
 * code, mono 13/20, never wrapped, scrolling sideways. The block is left to right in any window
 * and any reply. Diff lines are tinted whole: added on `done-bg`, removed on `failed-bg`.
 */
@Composable
internal fun CodeView(code: String, language: String?, onCopy: () -> Unit, marks: List<CodeMark>, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(MikeDimens.codeBlockRadius)
    val lines = remember(code, language) { Highlighter.lines(code, language) }
    val text = remember(lines, colors, marks) { codeText(lines, colors, marks) }
    val tints = remember(lines) {
        lines.map { tokens -> tokens.singleOrNull()?.kind?.takeIf { it == TokenKind.ADDED || it == TokenKind.REMOVED } }
    }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MILLIS)
            copied = false
        }
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.sunken, shape)
                .border(MikeDimens.border, colors.line, shape)
                .testTag(MarkdownTags.codeBlock),
        ) {
            DisableSelection {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(MikeDimens.codeBlockHeader)
                        .padding(start = MarkdownDimens.codeHeaderStart, end = MarkdownDimens.codeHeaderEnd),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        language.orEmpty(),
                        style = MikeType.caption.copy(textDirection = TextDirection.Ltr),
                        color = colors.text3,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).testTag(MarkdownTags.codeLanguage),
                    )
                    QuietButton(
                        if (copied) strings.core.copied else strings.core.copy,
                        onClick = {
                            onCopy()
                            copied = true
                        },
                        small = true,
                        icon = if (copied) MikeIcons.check else MikeIcons.copy,
                        modifier = Modifier.testTag(MarkdownTags.codeCopy),
                    )
                }
            }
            Divider()
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val scroll = rememberScrollState()
                val viewport = maxWidth
                var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
                Box(Modifier.focusRing(RoundedCornerShape(MikeDimens.radius8)).horizontalScroll(scroll)) {
                    BasicText(
                        text,
                        modifier = Modifier
                            .widthIn(min = viewport)
                            .padding(
                                start = MarkdownDimens.codePaddingInline,
                                end = MarkdownDimens.codePaddingInline,
                                top = MarkdownDimens.codePaddingTop,
                                bottom = MarkdownDimens.codePaddingBottom,
                            )
                            .drawBehind {
                                val result = layout ?: return@drawBehind
                                val inline = MarkdownDimens.codePaddingInline.toPx()
                                tints.forEachIndexed { index, tint ->
                                    if (tint == null || index >= result.lineCount) return@forEachIndexed
                                    val top = result.getLineTop(index)
                                    drawRect(
                                        if (tint == TokenKind.ADDED) colors.doneBg else colors.failedBg,
                                        topLeft = Offset(-inline, top),
                                        size = Size(size.width + inline * 2, result.getLineBottom(index) - top),
                                    )
                                }
                            }
                            .testTag(MarkdownTags.codeText),
                        style = sized(MikeType.code).copy(color = colors.text, textDirection = TextDirection.Ltr, textAlign = TextAlign.Left),
                        softWrap = false,
                        onTextLayout = { layout = it },
                    )
                }
                HorizontalScrollbar(
                    rememberScrollbarAdapter(scroll),
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(MikeDimens.scrollbarInset),
                    style = scrollbarStyle(colors, LocalReducedMotion.current),
                )
            }
        }
    }
}

/** The code with each token in its colour and the find matches painted over it. */
private fun codeText(lines: List<List<Token>>, colors: MikeColors, marks: List<CodeMark>): AnnotatedString {
    val b = AnnotatedString.Builder()
    lines.forEachIndexed { index, tokens ->
        if (index > 0) b.append("\n")
        for (token in tokens) {
            val start = b.length
            b.append(token.text)
            val color = when (token.kind) {
                TokenKind.KEYWORD -> colors.kw
                TokenKind.STRING -> colors.str
                TokenKind.COMMENT -> colors.com
                TokenKind.FUNCTION, TokenKind.VARIABLE -> colors.fn
                TokenKind.NUMBER -> colors.num
                // Added and removed lines keep the text colour; their whole line is tinted.
                TokenKind.ADDED, TokenKind.REMOVED, TokenKind.PLAIN -> null
            }
            if (color != null) b.addStyle(SpanStyle(color = color), start, b.length)
        }
    }
    for (mark in marks.sortedBy { it.current }) {
        val from = mark.range.first.coerceIn(0, b.length)
        val to = (mark.range.last + 1).coerceIn(from, b.length)
        val style = if (mark.current) SpanStyle(background = colors.needs, color = colors.onPrimary) else SpanStyle(background = colors.needsBg)
        b.addStyle(style, from, to)
    }
    return b.toAnnotatedString()
}

private fun scrollbarStyle(colors: MikeColors, reducedMotion: Boolean) = ScrollbarStyle(
    minimalHeight = MikeDimens.scrollbarMinThumb,
    thickness = MikeDimens.scrollbar,
    shape = RoundedCornerShape(MikeDimens.scrollbar / 2),
    hoverDurationMillis = MikeMotion.duration(MikeMotion.hover, reducedMotion),
    unhoverColor = colors.lineStrong,
    hoverColor = colors.lineFocus,
)

/** How long `Copied` shows on a code block's button. */
private const val COPIED_MILLIS = 1500L
