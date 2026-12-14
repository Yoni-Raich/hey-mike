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
 * The texts of Markdown replies and code blocks (task B3), read through `LocalStrings.current.markdown`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 * Copy and Copied are `CoreStrings`.
 */
interface MarkdownStrings {
    /** An image of a reply, never loaded: its [alt] text, drawn as a link to it. */
    fun image(alt: String): String

    /** The state of a ticked item of a task list, for screen readers. */
    val taskDone: String

    /** The state of an item of a task list that is not ticked. */
    val taskOpen: String
}

object MarkdownStringsEn : MarkdownStrings {
    override fun image(alt: String) = if (alt.isBlank()) "Image" else "Image: $alt"
    override val taskDone = "Done"
    override val taskOpen = "Not done"
}

object MarkdownStringsHe : MarkdownStrings {
    override fun image(alt: String) = if (alt.isBlank()) "תמונה" else "תמונה: $alt"
    override val taskDone = "בוצע"
    override val taskOpen = "לא בוצע"
}
