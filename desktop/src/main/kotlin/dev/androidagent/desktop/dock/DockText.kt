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

package dev.androidagent.desktop.dock

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/**
 * Text from the node is untrusted (an engine wrote it). Two ways to put it on the screen:
 *
 * - [plain]: for words the user reads (a question, an option, a summary, a queued message). Every
 *   invisible character that steers direction or hides text is taken out (direction marks,
 *   embeddings, overrides, isolates, zero-width characters); every other control character
 *   becomes a space; a line break stays only where several lines are allowed; the length is
 *   bounded. No isolate is left, so a click or a selection in it cannot hit the Compose 1.8.2
 *   crash on isolates (task B3), and the paragraph's direction comes from its own letters.
 * - [exact]: for what the user approves (a command, its folder, a file path). Nothing is taken
 *   out and nothing is hidden: every control, format, separator or unusual space character is
 *   drawn as a visible `[U+202E]` in the warning colour, so the shown command reads exactly as
 *   the one that runs, and a right-to-left override cannot turn its end around. Line breaks stay.
 */
internal object DockText {
    /** The longest text drawn from one field; the rest is cut with `…` (no field the dock draws is meant to be longer). */
    const val MAX_CHARS = 4000

    fun plain(text: String, multiline: Boolean = true, max: Int = MAX_CHARS): String {
        val out = StringBuilder(minOf(text.length, max + 1))
        var i = 0
        while (i < text.length && out.length < max) {
            val c = text[i]
            when {
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                c == '\n' || c == '\r' || c == ' ' || c == ' ' -> out.append(if (multiline) '\n' else ' ')
                isSteering(c) -> Unit
                c.isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() == true -> {
                    out.append(c).append(text[i + 1])
                    i++
                }
                c.isSurrogate() -> out.append('�')
                Character.getType(c) == Character.CONTROL.toInt() -> out.append(' ')
                Character.getType(c) == Character.FORMAT.toInt() -> Unit
                else -> out.append(c)
            }
            i++
        }
        if (i < text.length) out.append('…')
        return out.toString()
    }

    /** [text] with every hidden character drawn as `[U+XXXX]` in [mark] on [markGround]. */
    fun exact(text: String, mark: Color, markGround: Color): AnnotatedString = buildAnnotatedString {
        val style = SpanStyle(color = mark, background = markGround)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\n' -> append('\n')
                c == '\r' && text.getOrNull(i + 1) == '\n' -> Unit
                c.isHighSurrogate() && text.getOrNull(i + 1)?.isLowSurrogate() == true -> {
                    append(c)
                    append(text[i + 1])
                    i++
                }
                isHidden(c) -> withStyle(style) { append(token(c)) }
                else -> append(c)
            }
            i++
        }
    }

    /** The visible form of [c]: `[U+202E]`. */
    fun token(c: Char): String = "[U+" + c.code.toString(16).uppercase().padStart(4, '0') + "]"

    /** [exact]'s text with no styling, for a screen reader or an announcement. */
    fun exactText(text: String): String = exact(text, Color.Unspecified, Color.Unspecified).text

    /** A character that changes the direction of what follows it or hides text: marks, embeddings, overrides, isolates, zero-width ones. */
    private fun isSteering(c: Char): Boolean =
        c == '‎' || c == '‏' || c == '؜' || c in '‪'..'‮' || c in '⁦'..'⁩' ||
            c in '​'..'‍' || c == '⁠' || c == '﻿'

    private fun isHidden(c: Char): Boolean {
        if (c == ' ') return false
        if (isSteering(c) || c.isSurrogate()) return true
        return when (Character.getType(c)) {
            Character.CONTROL.toInt(), Character.FORMAT.toInt(), Character.LINE_SEPARATOR.toInt(),
            Character.PARAGRAPH_SEPARATOR.toInt(), Character.SPACE_SEPARATOR.toInt(), Character.PRIVATE_USE.toInt(),
            Character.UNASSIGNED.toInt(),
            -> true
            else -> false
        }
    }
}
