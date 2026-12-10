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

package dev.androidagent.desktop.text

import dev.androidagent.uilogic.EMBED_LEAD
import dev.androidagent.uilogic.embedLtr
import dev.androidagent.uilogic.embedOwn
import dev.androidagent.uilogic.isolatesToEmbeddings
import dev.androidagent.uilogic.withoutDirectionMarks

/**
 * Direction for text of one direction inside a line of the other (DESIGN §5.10), the one helper of
 * the app. Every path, command, file name, model name, key, version, time and piece of chat text
 * that sits inside a sentence of the interface goes through [ltr] or [auto]; a sentence of the
 * strings does it for the values it takes.
 *
 * No isolate mark (U+2066..U+2069) is ever written: Compose 1.8.2 throws on a click or a selection
 * in text that holds one. A run is an embedding closed with the mark of its line (`:text-rules`,
 * `embedLtr`): `[rtl]` says whether the line it sits in reads right to left, which is the
 * interface language for a sentence of the strings and for a label (`language.rtl`). Shorten
 * first ([middle]), then wrap. What is copied goes through [clean].
 */
object Bidi {
    private const val ELLIPSIS = '…'

    /** How many characters [ltr] and [auto] put before the text: a span's offsets move by this much. */
    const val LEAD: Int = EMBED_LEAD

    /** Left to right whatever surrounds it, in a line that reads right to left when [rtl]: code, paths, commands, keys, text from the node. */
    fun ltr(text: String, rtl: Boolean): String = embedLtr(text, rtl)

    /** [ltr] in a line of the interface [language]. */
    fun ltr(text: String, language: Language): String = embedLtr(text, language.rtl)

    /** The direction of its own first strong letter, in a line that reads right to left when [rtl]: a title, a name, a question from a chat. */
    fun auto(text: String, rtl: Boolean): String = embedOwn(text, rtl)

    /** [auto] in a line of the interface [language]. */
    fun auto(text: String, language: Language): String = embedOwn(text, language.rtl)

    /** [text] with any isolate it brings turned into the embedding of the same direction; the length stays. For text from a chat or the node drawn as it is. */
    fun safe(text: String): String = isolatesToEmbeddings(text)

    /**
     * A path to draw left to right: when it holds right-to-left letters, a left-to-right mark
     * follows each `\` and `/`, so a separator between two Hebrew folder names stays a left-to-right
     * break and the folders read in their order (`D:\שולחן העבודה\טיול` is not turned into
     * `D:\טיול\שולחן העבודה`). Wrap the result with [ltr]; [clean] takes the marks out again.
     */
    fun path(text: String): String {
        if (text.none { Character.getDirectionality(it).let { d -> d == Character.DIRECTIONALITY_RIGHT_TO_LEFT || d == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC } }) return text
        return buildString { for (c in text) { append(c); if (c == '\\' || c == '/') append(LRM_MARK) } }
    }

    private const val LRM_MARK = '\u200E'

    /**
     * True when every strong letter of [text] reads right to left, false when every one reads left
     * to right, null when it holds both or none (`2.5.0`, `GPT-5.5 · גבוה`).
     */
    fun single(text: String): Boolean? {
        var ltr = false
        var rtl = false
        for (c in text) {
            when (Character.getDirectionality(c)) {
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> ltr = true
                Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> rtl = true
            }
            if (ltr && rtl) return null
        }
        return if (rtl) true else if (ltr) false else null
    }

    /** [text] with no direction mark and ordinary spaces: what a person gets on the clipboard. */
    fun clean(text: String): String = withoutDirectionMarks(text)

    /**
     * [text] shortened in the middle to at most [max] characters, with one `…`, keeping both
     * ends (a path keeps its drive and its file name). Never splits a surrogate pair. Text that
     * fits is returned as it is. Never throws: a [max] of 0 or less gives an empty string, and
     * a [max] of 1 gives the text if it is one character long and `…` otherwise.
     */
    fun middle(text: String, max: Int): String {
        if (max <= 0) return ""
        if (text.length <= max) return text
        if (max == 1) return ELLIPSIS.toString()
        val room = max - 1
        var headEnd = (room + 1) / 2
        var tailStart = text.length - room / 2
        if (headEnd > 0 && text[headEnd - 1].isHighSurrogate()) headEnd--
        if (tailStart < text.length && text[tailStart].isLowSurrogate()) tailStart++
        return text.substring(0, headEnd) + ELLIPSIS + text.substring(tailStart)
    }
}
