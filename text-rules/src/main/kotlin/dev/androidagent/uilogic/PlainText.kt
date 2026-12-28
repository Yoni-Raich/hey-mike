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

/**
 * [markdown] as plain text, for `Copy` and for one line in a list: code fences, heading and quote marks, emphasis, inline
 * code ticks and link targets taken away; list marks and line breaks kept.
 */
fun plainText(markdown: String): String {
    val lines = mutableListOf<String>()
    var inFence = false
    for (line in markdown.lines()) {
        if (line.trimStart().startsWith("```") || line.trimStart().startsWith("~~~")) {
            inFence = !inFence
            continue
        }
        if (inFence) {
            lines += line
            continue
        }
        var out = line
        out = HEADING.replace(out, "")
        out = QUOTE.replace(out, "")
        out = IMAGE.replace(out) { it.groupValues[1] }
        out = LINK.replace(out) { it.groupValues[1] }
        out = INLINE_CODE.replace(out) { it.groupValues[1] }
        out = BOLD.replace(out) { it.groupValues[2] }
        out = STRIKE.replace(out) { it.groupValues[1] }
        out = ITALIC_STAR.replace(out) { it.groupValues[1] }
        out = ITALIC_UNDERSCORE.replace(out) { it.groupValues[1] }
        lines += out
    }
    return lines.joinToString("\n").trim('\n')
}

private val HEADING = Regex("^\\s{0,3}#{1,6}\\s+")
private val QUOTE = Regex("^\\s{0,3}>\\s?")
private val IMAGE = Regex("!\\[([^\\]]*)]\\([^)]*\\)")
private val LINK = Regex("\\[([^\\]]+)]\\([^)]*\\)")
private val INLINE_CODE = Regex("`([^`]+)`")
private val BOLD = Regex("(\\*\\*|__)(.+?)\\1")
private val STRIKE = Regex("~~(.+?)~~")
private val ITALIC_STAR = Regex("(?<![\\w*])\\*(?!\\s)(.+?)(?<!\\s)\\*(?![\\w*])")
private val ITALIC_UNDERSCORE = Regex("(?<!\\w)_(?!\\s)(.+?)(?<!\\s)_(?!\\w)")
