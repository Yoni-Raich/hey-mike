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


package dev.androidagent.desktop.app

/** The shell's own texts (task A7): what a screen reader names the regions, splitters and the list button. */
interface ShellStrings {
    /** The list region. */
    val chatList: String

    /** The side region. */
    val sideArea: String

    /** The region of the pane that shows the chat titled [title] (what a screen reader names it). */
    fun paneRegion(title: String): String

    /** The list button of a narrow window (DESIGN §3.3), which opens the list as a drawer. */
    val showChatList: String

    /** The scrim beside the open drawer, which closes it. */
    val closeChatList: String

    /** The splitter at the list's edge. */
    val listWidth: String

    /** The splitter at the side area's edge. */
    val sideAreaWidth: String

    /** The splitter between two panes. */
    val paneWidth: String

    /** A chip of a pane folded away in a narrow window: shows the chat [title] (a plain title; the chip isolates it). */
    fun showPane(title: String): String
}

object ShellStringsEn : ShellStrings {
    override val chatList = "Chat list"
    override val sideArea = "Side area"
    override fun paneRegion(title: String) = "Chat $title"
    override val showChatList = "Show the chat list"
    override val closeChatList = "Close the chat list"
    override val listWidth = "Chat list width"
    override val sideAreaWidth = "Side area width"
    override val paneWidth = "Pane width"
    override fun showPane(title: String) = "Show $title"
}

object ShellStringsHe : ShellStrings {
    override val chatList = "רשימת הצ'אטים"
    override val sideArea = "האזור הצדדי"
    override fun paneRegion(title: String) = "צ'אט $title"
    override val showChatList = "הצגת רשימת הצ'אטים"
    override val closeChatList = "סגירת רשימת הצ'אטים"
    override val listWidth = "רוחב רשימת הצ'אטים"
    override val sideAreaWidth = "רוחב האזור הצדדי"
    override val paneWidth = "רוחב החלונית"
    override fun showPane(title: String) = "הצגת $title"
}
