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

import android.content.Context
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
import io.noties.markwon.movement.MovementMethodPlugin
import io.noties.markwon.ext.tables.TablePlugin
import io.noties.markwon.ext.tables.TableAwareMovementMethod
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import dev.androidagent.uilogic.bindNumbersToLabels
import dev.androidagent.uilogic.keepListsTogether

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
                    builder.linkResolver { view, link ->
                        // Only user-tapped web links are opened. No file, intent, or script URLs.
                        if (android.net.Uri.parse(link).scheme in setOf("https", "http", "mailto")) {
                            runCatching { view.context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) }
                        }
                    }
                }
            }).build()

@Composable
internal fun MarkdownMessage(value: String, textColor: Color, onLongPress: (() -> Unit)? = null) {
    val fontSize = MaterialTheme.typography.bodyLarge.fontSize.value
    val renderer = (LocalChatMarkdown.current ?: rememberMarkdown()).value
    val rendered = remember(renderer, value) { renderer.toMarkdown(keepListsTogether(bindNumbersToLabels(value))) }
    AndroidView(
        modifier = Modifier.fillMaxWidth().semantics { text = AnnotatedString(rendered.toString()) },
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
private const val MarkdownSurface = 0xFF1B1B1B.toInt()
private const val MarkdownBorder = 0xFF333333.toInt()
private const val MarkdownInlineCode = 0xFF2A2A2A.toInt()
private const val MarkdownCodeBlock = 0xFF0C0C0C.toInt()
private const val MarkdownCodeInk = 0xFFE6E6E6.toInt()
