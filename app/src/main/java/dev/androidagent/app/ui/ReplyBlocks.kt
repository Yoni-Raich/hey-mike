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

import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import dev.androidagent.uilogic.RLM
import dev.androidagent.uilogic.containsRtl
import dev.androidagent.uilogic.listReadsRtl
import kotlinx.coroutines.delay
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.ListBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text as TextNode

/** One part of a reply: words, laid out together, or a block of code with its own frame. */
internal sealed interface ReplyBlock {
    class Prose(val page: Node) : ReplyBlock
    class Code(val language: String, val info: String?, val text: String) : ReplyBlock
}

/** Takes [page] apart: each code block that is not inside a list or a quote stands alone. */
internal fun replyBlocks(page: Node): List<ReplyBlock> {
    val blocks = mutableListOf<ReplyBlock>()
    var prose: Document? = null
    var node = page.firstChild
    while (node != null) {
        val next = node.next
        val code = when (node) {
            is FencedCodeBlock -> ReplyBlock.Code(codeLanguage(node.info), node.info, node.literal.orEmpty().trimEnd('\n'))
            is IndentedCodeBlock -> ReplyBlock.Code("", null, node.literal.orEmpty().trimEnd('\n'))
            else -> null
        }
        if (code != null) {
            blocks += code
            prose = null
        } else {
            val into = prose ?: Document().also { prose = it; blocks += ReplyBlock.Prose(it) }
            into.appendChild(node)
        }
        node = next
    }
    return blocks
}

private fun codeLanguage(info: String?): String = info.orEmpty().trim().takeWhile { !it.isWhitespace() && it != '{' }

private const val LEFT_TO_RIGHT = "\u2066"
private const val RIGHT_TO_LEFT = "\u2067"
private const val END = "\u2069"

/**
 * A list keeps one side, the one most of its items read from, and each item still reads in its own
 * direction. The view puts a line with any Hebrew letter outside an isolate on the right, so an
 * item that differs from its list is isolated, and an English one in a Hebrew list gets a mark.
 */
internal fun alignLists(page: Node) {
    page.accept(object : AbstractVisitor() {
        override fun visit(list: org.commonmark.node.BulletList) = align(list)
        override fun visit(list: org.commonmark.node.OrderedList) = align(list)
    })
}

private fun align(list: ListBlock) {
    val lines = mutableListOf<Pair<Paragraph, String>>()
    list.accept(object : AbstractVisitor() {
        override fun visit(paragraph: Paragraph) { lines += paragraph to words(paragraph) }
    })
    if (lines.none { containsRtl(it.second) }) return
    val rtl = listReadsRtl(lines.map { it.second })
    lines.forEach { (line, words) ->
        val own = containsRtl(words)
        when {
            rtl && !own -> line.wrap("$RLM$LEFT_TO_RIGHT")
            !rtl && own -> line.wrap(RIGHT_TO_LEFT)
        }
    }
}

private fun Paragraph.wrap(start: String) {
    prependChild(TextNode(start))
    appendChild(TextNode(END))
}

private fun words(node: Node): String = buildString {
    node.accept(object : AbstractVisitor() {
        override fun visit(text: TextNode) { append(text.literal) }
    })
}

/** The words of a rendered reply without the marks that only place them. */
internal fun withoutIsolates(text: CharSequence): String = text.filterNot { it in LEFT_TO_RIGHT || it in RIGHT_TO_LEFT || it in END }.toString()

/** Code in its own frame. A long line scrolls sideways, and Copy takes the code alone. */
@Composable
internal fun CodeBlock(code: ReplyBlock.Code, onLongPress: (() -> Unit)? = null) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) { if (copied) { delay(2_000); copied = false } }
    val coloured = remember(code.info, code.text) { ColouredCode.highlight(code.info, code.text).toAnnotated() }
    val press by rememberUpdatedState(onLongPress)
    val scroll = rememberScrollState()
    // Code reads left to right on a Hebrew phone too.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Column(
            Modifier.fillMaxWidth().clip(MikeShapes.medium).background(MikeColors.sunken)
                .pointerInput(Unit) { detectTapGestures(onLongPress = { press?.invoke() }) },
        ) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(code.language.ifEmpty { "Code" }, Modifier.weight(1f), style = MikeType.caption, color = MikeColors.text3)
                IconButton(
                    onClick = { clipboard.setText(AnnotatedString(code.text)); copied = true },
                    modifier = Modifier.size(48.dp).semantics { if (copied) stateDescription = "Copied" },
                ) {
                    Icon(
                        if (copied) Icons.Outlined.Check else Icons.Outlined.ContentCopy, contentDescription = "Copy code",
                        modifier = Modifier.size(18.dp), tint = if (copied) MikeColors.done else MikeColors.text2,
                    )
                }
            }
            Text(
                coloured,
                // A block that fits leaves the sideways swipe to the chat.
                Modifier.horizontalScroll(scroll, enabled = scroll.maxValue > 0).padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                style = MikeType.body.copy(fontFamily = FontFamily.Monospace, textDirection = TextDirection.Ltr),
                color = MikeColors.text,
                softWrap = false,
            )
        }
    }
}

private fun CharSequence.toAnnotated(): AnnotatedString {
    val source = this as? Spanned ?: return AnnotatedString(toString())
    return AnnotatedString.Builder(source.toString()).apply {
        source.getSpans(0, source.length, ForegroundColorSpan::class.java).forEach {
            addStyle(SpanStyle(color = Color(it.foregroundColor)), source.getSpanStart(it), source.getSpanEnd(it))
        }
        source.getSpans(0, source.length, StyleSpan::class.java).forEach {
            addStyle(
                SpanStyle(
                    fontWeight = if (it.style and android.graphics.Typeface.BOLD != 0) FontWeight.Bold else null,
                    fontStyle = if (it.style and android.graphics.Typeface.ITALIC != 0) FontStyle.Italic else null,
                ),
                source.getSpanStart(it), source.getSpanEnd(it),
            )
        }
    }.toAnnotatedString()
}
