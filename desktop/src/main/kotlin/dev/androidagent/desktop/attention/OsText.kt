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

package dev.androidagent.desktop.attention

import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.uilogic.withRtlLines

/**
 * Text that leaves the window for the system: a window title, a notification, a tray label, a
 * live region. The system draws it, so it gets the module's direction rules here, and text from
 * the node is treated as untrusted:
 *
 * - [clean] makes it one line: line breaks, tabs and every control character become one space,
 *   and the node's own direction and format characters (marks, embeddings, overrides, isolates)
 *   are dropped, so a title cannot turn the rest of the line around or escape its isolate.
 *   Joiners stay (they are part of emoji and of some scripts). Then it is cut to a length.
 * - [isolated] puts the cleaned text inside a first-strong isolate (FSI…PDI), for a sentence of
 *   Mike's that holds it, so the sentence keeps its own direction. Only here: this text is drawn
 *   by the system, never by Compose, whose text throws on a click in an isolate (task W; inside
 *   the window, `Bidi` writes embeddings).
 * - [line] gives a whole line the phone's rule (`withRtlLines`): a line with a Hebrew or Arabic
 *   letter starts with a right-to-left mark. Every line of the Hebrew interface goes through it;
 *   in English only a line that is the node's text alone does ([own]).
 *
 * What reaches the system holds no control character (`Character.isISOControl`); the only
 * invisible characters are Mike's own right-to-left mark and isolates, which are format
 * characters the system's text engine reads.
 */
internal object OsText {
    private const val ELLIPSIS = "…"
    private const val ZWNJ = 0x200C
    private const val ZWJ = 0x200D
    private const val FSI = '\u2068'
    private const val PDI = '\u2069'

    /** [text] on one line, with no control or direction characters, cut to at most [max] characters. Null or blank gives "". */
    fun clean(text: String?, max: Int): String {
        if (text.isNullOrEmpty()) return ""
        val out = StringBuilder(text.length)
        var space = false
        var at = 0
        while (at < text.length) {
            val point = text.codePointAt(at)
            at += Character.charCount(point)
            when {
                Character.isISOControl(point) || Character.isWhitespace(point) || Character.isSpaceChar(point) -> space = true
                Character.getType(point) == Character.FORMAT.toInt() && point != ZWJ && point != ZWNJ -> Unit
                else -> {
                    if (space && out.isNotEmpty()) out.append(' ')
                    space = false
                    out.appendCodePoint(point)
                }
            }
        }
        return cut(out.toString(), max)
    }

    /** [text] itself when it fits in [max] characters, else its start and `…`, [max] in all; never splits a surrogate pair. */
    fun cut(text: String, max: Int): String {
        if (text.length <= max) return text
        if (max <= 1) return ELLIPSIS.take(max)
        var end = max - 1
        if (text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end) + ELLIPSIS
    }

    /** [text] cleaned and cut to [max], inside an isolate of its own direction; null when nothing is left. */
    fun isolated(text: String?, max: Int): String? = clean(text, max).takeIf { it.isNotEmpty() }?.let { "$FSI$it$PDI" }

    /** A whole line of the interface of [strings]: in Hebrew it reads right to left. */
    fun line(text: String, strings: MikeStrings): String = if (strings.language.rtl) withRtlLines(text) else text

    /** A line that is only the node's text: right to left when it holds a Hebrew or Arabic letter, in either interface. */
    fun own(text: String): String = withRtlLines(text)
}

/** A chat's title for the system: one line, cut, `New chat` when it has none. */
internal fun chatTitle(title: String?, strings: MikeStrings, max: Int): String =
    OsText.clean(title, max).ifEmpty { strings.core.newChat }
