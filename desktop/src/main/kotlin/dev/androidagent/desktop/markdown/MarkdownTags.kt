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


package dev.androidagent.desktop.markdown

/**
 * The test tags of Markdown replies and code blocks (task B3): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 *
 * A block's id is its path: `3` is the fourth block of the reply, `3.1.0` the first block of the
 * second item of that list.
 */
object MarkdownTags {
    /** The root of [MarkdownText]. */
    const val markdownText = "markdown:text"

    /** The root of [CodeBlock] (and of each code block of a reply). */
    const val codeBlock = "markdown:codeBlock"

    /** The language name in a code block's header. */
    const val codeLanguage = "markdown:codeLanguage"

    /** The Copy button of a code block. */
    const val codeCopy = "markdown:codeCopy"

    /** The code of a code block (the text node). */
    const val codeText = "markdown:codeText"

    /** A block of a reply, by its path; a paragraph or heading is its text node. */
    fun block(path: String) = "markdown:block:$path"

    /** The bullet, number or check box of the list item at [path] (`<list path>.<item>`). */
    fun marker(path: String) = "markdown:marker:$path"

    /** A cell of the table at [path]: row 0 is the header. */
    fun cell(path: String, row: Int, column: Int) = "markdown:cell:$path.$row.$column"
}
