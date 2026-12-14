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


package dev.androidagent.desktop.status

import dev.androidagent.desktop.theme.LocalStrings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.node.Engine
import dev.androidagent.node.UsageLimitView
import kotlin.math.floor
import kotlin.math.roundToInt

// What this group computes from the node's state, kept pure so tests and pictures read the same
// thing. Nothing here decides what the user may do: that is `ComposerState`'s.

/** The engines this build offers anywhere (ruling 12). */
internal val OFFERED_ENGINES: List<Engine> = listOf(Engine.CODEX, Engine.CLAUDE)

/** The product name of [engine]; null for one this build does not know. */
internal fun engineName(engine: Engine): String? = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    // The contract's own name, as a product name: never offered, only named (ruling 12).
    Engine.ANTIGRAVITY -> "Antigravity"
    Engine.UNKNOWN -> null
}

/** One usage window the node gave in full: its length, the whole percent left, when it resets. */
internal class UsageWindow(val minutes: Long, val left: Int, val resetsAt: Long?)

/**
 * The windows of [usage] the footer and the popover can show, shortest first. A window with no
 * percent or no length is left out (never shown as 0). What is left is rounded down, so Mike
 * never says more is left than there is.
 */
internal fun usageWindows(usage: List<UsageLimitView>): List<UsageWindow> = usage.mapNotNull { window ->
    val used = window.usedPercent?.takeIf { it.isFinite() } ?: return@mapNotNull null
    val minutes = window.windowMinutes?.takeIf { it > 0 } ?: return@mapNotNull null
    UsageWindow(minutes, floor(100.0 - used).coerceIn(0.0, 100.0).toInt(), window.resetsAt)
}.sortedBy { it.minutes }

/** The name of a window of [minutes]: `5 h`, `week`, `2 days`, `90 min`. */
internal fun windowLabel(minutes: Long, s: StatusStrings): String = when {
    minutes % WEEK == 0L -> s.windowWeeks(minutes / WEEK)
    minutes % DAY == 0L -> s.windowDays(minutes / DAY)
    minutes % HOUR == 0L -> s.windowHours(minutes / HOUR)
    else -> s.windowMinutes(minutes)
}

/** The footer's line, `5 h · 62% left · week 81%`; null when no window is given. */
internal fun usageLine(windows: List<UsageWindow>, s: StatusStrings): String? {
    if (windows.isEmpty()) return null
    return windows.mapIndexed { i, w ->
        val label = windowLabel(w.minutes, s)
        if (i == 0) s.usageFirst(label, w.left) else s.usageNext(label, w.left)
    }.joinToString(" · ")
}

/** A whole percent of a 0..1 [progress]; null when there is none to show. */
internal fun percentOf(progress: Float?): Int? = progress?.takeIf { it.isFinite() }?.let { (it * 100).roundToInt().coerceIn(0, 100) }

/**
 * Text from the node, made safe for one line: control and direction characters become spaces,
 * runs of white space become one, and it is cut to [max] characters with `…`. Untrusted: it is
 * shown, never read for meaning.
 */
internal fun nodeLine(text: String, max: Int = LINE_MAX): String = cut(clean(text, keepLines = false), max)

/** As [nodeLine], but its line breaks stay (at most one empty line between paragraphs). */
internal fun nodeParagraph(text: String, max: Int = PARAGRAPH_MAX): String = cut(clean(text, keepLines = true), max)

/** [text] as a screen reader and a test read it: without the direction isolates and marks. */
internal fun spoken(text: String): String = Bidi.clean(text)

private fun clean(text: String, keepLines: Boolean): String {
    val out = StringBuilder(text.length)
    for (ch in text) {
        out.append(
            when {
                keepLines && ch == '\n' -> '\n'
                ch.isISOControl() || ch.category == CharCategory.FORMAT || ch == ' ' || ch == ' ' -> ' '
                else -> ch
            },
        )
    }
    val spaced = out.toString().replace(SPACES, " ")
    return if (keepLines) spaced.lines().joinToString("\n") { it.trim() }.replace(EMPTY_LINES, "\n\n").trim() else spaced.trim()
}

private fun cut(text: String, max: Int): String {
    if (text.length <= max) return text
    var end = max - 1
    if (end > 0 && text[end - 1].isHighSurrogate()) end--
    return text.substring(0, end).trimEnd() + "…"
}

/**
 * A line of this group's text: in its own direction ([Bidi.auto]), one line with `…`
 * unless [maxLines] says more. Screen readers and tests read it without the direction marks inside
 * it (a version wrapped in `Bidi.ltr`).
 */
@Composable
internal fun StatusText(text: String, style: TextStyle, color: Color, modifier: Modifier = Modifier, maxLines: Int = 1) {
    Text(
        Bidi.auto(text, LocalStrings.current.language),
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(spoken(text)) },
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The usage ring (DESIGN §4.1, mockup 04: 16, the tightest window): a [track] circle with the part
 * that is left drawn over it in [tint], from the top, clockwise. [left] null draws the track only.
 * Decoration: the words beside it say the same.
 */
@Composable
internal fun UsageRing(left: Int?, tint: Color, track: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val stroke = this.size.minDimension * RING_STROKE
        val inset = stroke / 2
        val box = Size(this.size.width - stroke, this.size.height - stroke)
        drawArc(track, 0f, FULL_TURN, useCenter = false, topLeft = Offset(inset, inset), size = box, style = Stroke(stroke))
        if (left != null && left > 0) {
            drawArc(tint, START_AT_TOP, FULL_TURN * left / 100f, useCenter = false, topLeft = Offset(inset, inset), size = box, style = Stroke(stroke, cap = StrokeCap.Round))
        }
    }
}

private const val HOUR = 60L
private const val DAY = 24 * HOUR
private const val WEEK = 7 * DAY
private const val LINE_MAX = 240
private const val PARAGRAPH_MAX = 600
private const val FULL_TURN = 360f
private const val START_AT_TOP = -90f
private const val RING_STROKE = 0.14f
private val SPACES = Regex("[ \t ]+")
private val EMPTY_LINES = Regex("\n{3,}")
