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

package dev.androidagent.uilogic

import dev.androidagent.core.CompactResult
import dev.androidagent.core.TokenUsage
import java.util.Locale
import kotlin.math.roundToInt

/** Tokens the way the CLI writes them: `911`, `7.0k`, `1.2m`. */
fun formatTokens(tokens: Long): String = when {
    tokens < 1_000 -> tokens.toString()
    tokens < 1_000_000 -> String.format(Locale.ROOT, "%.1fk", tokens / 1_000.0)
    else -> String.format(Locale.ROOT, "%.1fm", tokens / 1_000_000.0)
}

/** How long something took, to the second: `12s`, `1m 05s`. */
fun elapsedLabel(millis: Long): String {
    val seconds = (millis.coerceAtLeast(0) / 1000).toInt()
    return if (seconds < 60) "${seconds}s" else String.format(Locale.ROOT, "%dm %02ds", seconds / 60, seconds % 60)
}

/** The line left in the chat once a compaction is done: what shrank, and how long it took. */
fun compactedNote(result: CompactResult?, elapsedMillis: Long): String {
    val parts = mutableListOf("Chat compacted")
    val before = result?.tokensBefore
    val after = result?.tokensAfter
    if (before != null && after != null && before > 0 && after <= before) {
        val saved = ((before - after) * 100.0 / before).roundToInt()
        parts += "${formatTokens(before)} → ${formatTokens(after)} tokens (−$saved%)"
    } else parts += "Token reduction not reported"
    parts += elapsedLabel(elapsedMillis)
    return parts.joinToString(" · ")
}

/** How full the chat's context is, from the engine's own counts. */
data class ContextFill(val tokens: Long, val window: Long?) {
    val fraction: Float? get() = window?.takeIf { it > 0 }?.let { (tokens.toDouble() / it).toFloat().coerceIn(0f, 1f) }
    val percent: Int? get() = fraction?.let { (it * 100).roundToInt() }
    /** `412.0k · 41%`, or only the tokens while the window is not known yet. */
    val label: String get() = formatTokens(tokens) + (percent?.let { " · $it%" } ?: "")
    val spoken: String get() = "Context: ${formatTokens(tokens)} tokens" +
        (window?.let { " of ${formatTokens(it)}" } ?: "") + (percent?.let { ", $it% full" } ?: "")
}

/** Null until the chat's first model call has reported its size. */
fun contextFill(usage: TokenUsage?): ContextFill? = usage?.context?.let { ContextFill(it, usage.contextWindow) }

data class ContextCategory(val name: String, val tokens: String, val percent: Double?)

/** What `/context` answers: how full the window is, and where it went. */
data class ContextUsage(
    val model: String?,
    val used: String,
    val window: String,
    val percent: Double,
    val categories: List<ContextCategory>,
)

private val CONTEXT_TOKENS = Regex("""\*\*Tokens:\*\*\s*(\S+)\s*/\s*(\S+)\s*\(([\d.]+)%\)""")
private val CONTEXT_MODEL = Regex("""\*\*Model:\*\*\s*(.+)""")

/**
 * Reads the CLI's own `/context` answer, or null for any other text. The
 * answer is markdown the CLI writes; only its first table is a list of parts.
 */
fun parseContextUsage(text: String): ContextUsage? {
    if (!text.trimStart().startsWith("## Context Usage")) return null
    val tokens = CONTEXT_TOKENS.find(text) ?: return null
    val percent = tokens.groupValues[3].toDoubleOrNull() ?: return null
    val model = CONTEXT_MODEL.find(text)?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
    val categories = mutableListOf<ContextCategory>()
    var inCategories = false
    for (line in text.lineSequence().map { it.trim() }) {
        if (line.startsWith("#")) {
            if (inCategories) break
            inCategories = line.contains("by category", ignoreCase = true)
            continue
        }
        if (!inCategories || !line.startsWith("|")) continue
        val cells = line.trim('|').split('|').map { it.trim() }
        if (cells.size < 3 || cells[0].equals("Category", ignoreCase = true) || cells[0].all { it == '-' || it == ':' }) continue
        categories += ContextCategory(cells[0], cells[1], cells[2].removeSuffix("%").toDoubleOrNull())
    }
    return ContextUsage(model, tokens.groupValues[1], tokens.groupValues[2], percent, categories)
}
