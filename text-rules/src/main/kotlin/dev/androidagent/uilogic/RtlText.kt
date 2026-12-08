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

private val RTL_LETTER = Regex("[\u0590-\u08FF\uFB1D-\uFDFF\uFE70-\uFEFF]")
const val RLM = '\u200F'

/** True when [text] holds any Hebrew or Arabic letter. */
fun containsRtl(text: String): Boolean = RTL_LETTER.containsMatchIn(text)

/** True when the last line of [text] reads right to left: the side the reader's eye ends on. */
fun endsRtl(text: String): Boolean = containsRtl(text.trimEnd().substringAfterLast('\n'))

/**
 * Any line with a Hebrew or Arabic letter reads right to left, even when it
 * starts with Latin ("Yoni Raich (את/ה)"). Text is laid out by its first strong
 * character, so such lines get an invisible right-to-left mark in front.
 */
fun withRtlLines(text: String): String =
    text.lines().joinToString("\n") { line ->
        if (containsRtl(line) && !line.startsWith(RLM)) "$RLM$line" else line
    }

/**
 * Where [withRtlLines] puts its marks: the start offset of every line that
 * holds a Hebrew or Arabic letter. The composer uses it to show the marks
 * without writing them into the draft.
 */
fun rtlLineStarts(text: String): List<Int> {
    val starts = mutableListOf<Int>()
    var lineStart = 0
    for (line in text.split('\n')) {
        if (containsRtl(line) && !line.startsWith(RLM)) starts += lineStart
        lineStart += line.length + 1
    }
    return starts
}

private val LIST_ITEM = Regex("^(\\s*(?:[-*+]|\\d+[.)])\\s+)(.*)$")

/**
 * A Markdown list with any right-to-left item reads right to left as one
 * block: its all-Latin items ("Team Standup") get a right-to-left mark so they
 * stay on the same side as their neighbours. Code blocks are left alone.
 */
fun keepListsTogether(markdown: String): String {
    val lines = markdown.lines().toMutableList()
    var inFence = false
    var index = 0
    while (index < lines.size) {
        if (lines[index].trimStart().startsWith("```")) inFence = !inFence
        if (inFence || !LIST_ITEM.matches(lines[index])) {
            index++
            continue
        }
        var end = index
        while (end + 1 < lines.size && LIST_ITEM.matches(lines[end + 1])) end++
        if ((index..end).any { containsRtl(lines[it]) }) {
            for (line in index..end) {
                val match = LIST_ITEM.find(lines[line]) ?: continue
                val body = match.groupValues[2]
                if (!containsRtl(body) && !body.startsWith(RLM)) lines[line] = match.groupValues[1] + RLM + body
            }
        }
        index = end + 1
    }
    return lines.joinToString("\n")
}

private val RTL_WORD_THEN_NUMBER = Regex("(?<=[\u0590-\u05FF\u0600-\u06FF]) (?=\\d)")

/**
 * Keeps a Hebrew or Arabic word on the same line as the number after it, so
 * "עונה 1" is never split with "עונה" ending one line and "1:" starting the
 * next. A no-break space does that and lays out like the space it replaces.
 * Only lines with an RTL letter change, and never code: a fenced block or an
 * inline span keeps its spaces.
 */
fun bindNumbersToLabels(markdown: String): String {
    var inFence = false
    return markdown.lines().joinToString("\n") { line ->
        if (line.trimStart().startsWith("```")) inFence = !inFence
        if (inFence || !containsRtl(line)) {
            line
        } else {
            // Pieces at odd positions sit between backticks: inline code.
            line.split('`').mapIndexed { at, piece ->
                if (at % 2 == 1) piece else RTL_WORD_THEN_NUMBER.replace(piece, "\u00A0")
            }.joinToString("`")
        }
    }
}
