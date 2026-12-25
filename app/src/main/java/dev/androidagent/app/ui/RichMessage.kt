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

import dev.androidagent.app.ui.theme.MikeColors
import android.content.Context
import android.text.SpannableStringBuilder
import android.util.LruCache
import android.view.View
import android.widget.TextView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.LiveCards
import dev.androidagent.core.MessagePart
import io.noties.markwon.Markwon
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.MarkwonConfiguration
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.syntax.SyntaxHighlight
import io.noties.markwon.movement.MovementMethodPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import dev.androidagent.uilogic.bindNumbersToLabels
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser

/**
 * Mike's reply: its Markdown, with each `mike-card` fence drawn as a live
 * card in place. A fence still streaming shows as an empty card frame.
 */
@Composable
internal fun AssistantText(message: ChatMessage, textColor: Color, onLongPress: (() -> Unit)? = null) {
    val streaming = message.state.equals("streaming", ignoreCase = true)
    val parts = remember(message.text, streaming) { LiveCards.split(message.text, streaming) }
    if (parts.size == 1 && parts[0] is MessagePart.Markdown) {
        MarkdownMessage(message.text, textColor, onLongPress)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        parts.forEachIndexed { index, part ->
            when (part) {
                is MessagePart.Markdown -> MarkdownMessage(part.text, textColor, onLongPress)
                is MessagePart.Card -> LiveCardView(part.card, key = "${message.id}#$index")
                is MessagePart.Broken -> BrokenLiveCard(part.reason, part.source, textColor)
                MessagePart.Pending -> LiveCardSkeleton()
            }
        }
    }
}

// Share the parser and syntax grammars across rows on the UI thread. Spans
// (especially tables) belong to one TextView and stay local to each row.
private val LocalChatMarkdown = staticCompositionLocalOf<Lazy<Markwon>?> { null }

@Composable
internal fun ProvideChatMarkdown(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalChatMarkdown provides rememberMarkdown(), content = content)
}

@Composable
private fun rememberMarkdown(): Lazy<Markwon> {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.secondary.toArgb()
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    return remember(context, accent, density) {
        lazy { chatMarkdown(context, accent, density) }
    }
}

internal fun chatMarkdown(context: Context, accent: Int, density: Float): Markwon =
        Markwon.builder(context)
            .usePlugin(TablePlugin.create { table ->
                table.tableBorderColor(MarkdownBorder)
                    .tableBorderWidth(density.toInt().coerceAtLeast(1))
                    .tableCellPadding((8 * density).toInt())
                    .tableHeaderRowBackgroundColor(MarkdownSurface)
                    .tableEvenRowBackgroundColor(0)
                    .tableOddRowBackgroundColor(0)
            })
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(MovementMethodPlugin.create(TableAwareMovementMethod.create()))
            .usePlugin(CodeLanguages.syntax())
            .usePlugin(object : AbstractMarkwonPlugin() {
                // After the syntax plugin, so these colors win over its theme.
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder.codeBackgroundColor(MarkdownInlineCode)
                        .codeTextColor(MarkdownCodeInk)
                        .codeBlockBackgroundColor(MarkdownCodeBlock)
                        .codeBlockMargin((12 * density).toInt())
                        .blockQuoteColor(accent)
                        .blockQuoteWidth((3 * density).toInt())
                        .linkColor(accent)
                        .bulletWidth((5 * density).toInt())
                        .thematicBreakColor(MarkdownBorder)
                        .headingBreakHeight(0)
                        .headingTextSizeMultipliers(floatArrayOf(1.4f, 1.25f, 1.12f, 1f, 0.95f, 0.9f))
                }
            })
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureConfiguration(builder: MarkwonConfiguration.Builder) {
                    builder.syntaxHighlight(ColouredCode)
                    builder.linkResolver { view, link ->
                        // Only user-tapped web links are opened. No file, intent, or script URLs.
                        if (android.net.Uri.parse(link).scheme in setOf("https", "http", "mailto")) {
                            runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) }
                                .onFailure { android.widget.Toast.makeText(view.context, "No app on this phone can open this link", android.widget.Toast.LENGTH_LONG).show() }
                        }
                    }
                }
            }).build()

/**
 * Code with its colours, kept by its text. Colouring one block took longer than all else on a page,
 * and the same block is drawn again each time its row comes back into view.
 */
internal object ColouredCode : SyntaxHighlight {
    private const val KEPT_CHARACTERS = 200_000

    private val colours by lazy { CodeLanguages.colours() }
    private val kept = object : LruCache<String, CharSequence>(KEPT_CHARACTERS) {
        override fun sizeOf(key: String, value: CharSequence) = key.length
    }

    // The grammars are filled in as they are used, so one block at a time.
    @Synchronized
    override fun highlight(info: String?, code: String): CharSequence {
        val key = "${info.orEmpty()}\n$code"
        return kept.get(key) ?: colours.highlight(info, code).also { kept.put(key, it) }
    }
}

/**
 * The replies a chat opens on, parsed before its page is drawn. Parsing was the largest single piece
 * of the first frame of a long chat. Only [warm] keeps what it parsed: a reply still being written is
 * a new text with every word.
 */
internal object ParsedReplies {
    private const val KEPT = 32
    private const val ON_FIRST_PAGE = 8

    // The same extensions as the plugins of [chatMarkdown] add.
    private val parser by lazy { Parser.builder().extensions(listOf(TablesExtension.create(), StrikethroughExtension.create())).build() }
    private val kept = LruCache<String, List<ReplyBlock>>(KEPT)

    /** The parts of a page to draw once: drawing a list counts its start number up inside it, so none is handed out twice. */
    fun of(text: String): List<ReplyBlock> = kept.remove(text) ?: parse(text)

    /** Call off the main thread. */
    fun warm(messages: List<ChatMessage>) = messages.takeLast(ON_FIRST_PAGE)
        .filter { it.role.equals("assistant", true) && it.text.isNotBlank() && !LiveCards.mayHold(it.text) && kept.get(it.text) == null }
        .forEach { message ->
            val page = parse(message.text)
            page.filterIsInstance<ReplyBlock.Code>().forEach { ColouredCode.highlight(it.info, it.text) }
            kept.put(message.text, page)
        }

    private fun parse(text: String): List<ReplyBlock> = replyBlocks(parser.parse(bindNumbersToLabels(text)).also(::alignLists))
}

@Composable
internal fun MarkdownMessage(value: String, textColor: Color, onLongPress: (() -> Unit)? = null) {
    val blocks = remember(value) { ParsedReplies.of(value) }
    if (blocks.isEmpty()) {
        ProseBlock(null, value, textColor, onLongPress)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        blocks.forEach { block ->
            when (block) {
                is ReplyBlock.Prose -> ProseBlock(block, value, textColor, onLongPress)
                is ReplyBlock.Code -> CodeBlock(block, onLongPress)
            }
        }
    }
}

/** The words of a reply between two blocks of code. [fallback] is shown when they draw as nothing. */
@Composable
private fun ProseBlock(prose: ReplyBlock.Prose?, fallback: String, textColor: Color, onLongPress: (() -> Unit)?) {
    val fontSize = MaterialTheme.typography.bodyLarge.fontSize.value
    val renderer = (LocalChatMarkdown.current ?: rememberMarkdown()).value
    val rendered = remember(renderer, prose, fallback) {
        prose?.let { renderer.render(it.page) }?.takeIf { it.isNotEmpty() } ?: SpannableStringBuilder(if (prose == null) fallback else "")
    }
    AndroidView(
        modifier = Modifier.fillMaxWidth().semantics { text = AnnotatedString(withoutIsolates(rendered)) },
        factory = { TextView(it).apply {
            // Follows the app's type scale; sp keeps the phone's font size setting.
            textSize = fontSize
            setLineSpacing(0f, 1.25f)
            // Not selectable: a long press opens the message's menu instead
            // (copy, select text), so it must reach the view's own listener.
            // Decided per line: any Hebrew or Arabic letter makes the whole
            // line right-to-left, so "Yoni Raich (את/ה)" no longer flips a
            // Hebrew list to the left just because it starts with Latin.
            textDirection = View.TEXT_DIRECTION_ANY_RTL
        } },
        update = { view ->
            view.setTextColor(textColor.toArgb())
            view.setOnLongClickListener(onLongPress?.let { press -> View.OnLongClickListener { press(); true } })
            if (view.tag !== rendered) {
                renderer.setParsedMarkdown(view, rendered)
                view.tag = rendered
            }
        },
    )
}

// Markdown surfaces, matched to the dark chat palette in ChatComposer.
private val MarkdownSurface = MikeColors.surface.toArgb()
private val MarkdownBorder = MikeColors.lineRaised.toArgb()
private val MarkdownInlineCode = MikeColors.raised.toArgb()
private val MarkdownCodeBlock = MikeColors.sunken.toArgb()
private val MarkdownCodeInk = MikeColors.text.toArgb()
