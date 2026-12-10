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

/*
 * A piece of one direction inside a line of the other, without isolate marks.
 *
 * Compose Multiplatform 1.8.2 throws `Directionality #22 is not defined` when a click or a
 * selection lands in text holding an isolate (U+2066..U+2069): Kotlin's `CharDirectionality`
 * stops at 18. Its embeddings (U+202A..U+202C) are known. So a run is written as
 * `mark, embedding, text, PDF, mark`, where `mark` is the line's own direction (RLM in a
 * right-to-left line, LRM in a left-to-right one):
 * - the embedding keeps the run's characters in its direction, as one piece;
 * - the mark after it gives what follows (a number, a `.`, a `?`) back to the line, which an
 *   isolate did by itself;
 * - the mark before it keeps the line's direction when the line starts with the run (a line takes
 *   its direction from its first strong letter, and an embedding is not skipped as an isolate is).
 */

const val LRM = '\u200E'
const val LRE = '\u202A'
const val RLE = '\u202B'
const val PDF = '\u202C'
private const val ALM = '\u061C'
private const val LRI = '\u2066'
private const val RLI = '\u2067'
private const val FSI = '\u2068'
private const val PDI = '\u2069'
private const val WORD_JOINER = '\u2060'
private const val NO_BREAK_SPACE = '\u00A0'

/** How many characters [embedLtr] and [embedOwn] put before their text. */
const val EMBED_LEAD = 2

/** How many characters [embedLtr] and [embedOwn] put after their text. */
const val EMBED_TAIL = 2

/** [text] as one left-to-right piece inside a line that reads right to left when [rtlLine]: a path, a command, a key, a version. */
fun embedLtr(text: String, rtlLine: Boolean): String = embed(LRE, text, rtlLine)

/** [text] as one piece in the direction of its own first strong letter (left to right when it has none): a title, a question from a chat. */
fun embedOwn(text: String, rtlLine: Boolean): String = embed(if (firstStrongIsRtl(text)) RLE else LRE, text, rtlLine)

private fun embed(start: Char, text: String, rtlLine: Boolean): String {
    val mark = if (rtlLine) RLM else LRM
    return "$mark$start${isolatesToEmbeddings(text)}$PDF$mark"
}

/** True when the first strong letter of [text] is right to left (Hebrew, Arabic); false when it is left to right or there is none. */
fun firstStrongIsRtl(text: String): Boolean = firstStrongIsRtl(text, 0)

private fun firstStrongIsRtl(text: String, from: Int): Boolean {
    for (i in from until text.length) {
        when (Character.getDirectionality(text[i])) {
            Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
            Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
        }
        if (text[i] == PDI) return false
    }
    return false
}

/**
 * [text] with each isolate turned into the embedding of the same direction (an FSI by its first
 * strong letter), so text that arrives with isolates is safe to click. The length stays, so
 * offsets into the text (find matches, a selection) do not move.
 */
fun isolatesToEmbeddings(text: String): String {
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

/**
 * [text] as a person wants it on the clipboard: no direction mark (LRM, RLM, ALM, embeddings,
 * overrides, isolates), no word joiner, and no-break spaces as ordinary spaces.
 */
fun withoutDirectionMarks(text: String): String {
    val out = StringBuilder(text.length)
    for (c in text) {
        when (c) {
            LRM, RLM, ALM, WORD_JOINER, in '\u202A'..'\u202E', in LRI..PDI -> Unit
            NO_BREAK_SPACE -> out.append(' ')
            else -> out.append(c)
        }
    }
    return out.toString()
}
