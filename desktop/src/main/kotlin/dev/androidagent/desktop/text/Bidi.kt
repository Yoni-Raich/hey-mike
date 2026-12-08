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

/**
 * Direction marks for text of one direction inside a line of the other (DESIGN §5.10). Compose
 * takes a paragraph's direction from its first strong letter outside any isolate, so a line
 * that starts with an isolate takes the window's direction. Shorten first ([middle]), then wrap.
 */
object Bidi {
    private const val LRI = '\u2066'
    private const val FSI = '\u2068'
    private const val PDI = '\u2069'
    private const val ELLIPSIS = '…'

    /** Left to right whatever surrounds it: code, paths, commands, keys, text from the node. */
    fun ltr(text: String): String = "$LRI$text$PDI"

    /** The direction of its own first strong letter: a title or a name of unknown direction. */
    fun auto(text: String): String = "$FSI$text$PDI"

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
