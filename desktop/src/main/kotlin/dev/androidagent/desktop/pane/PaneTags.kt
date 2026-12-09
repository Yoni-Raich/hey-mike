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


package dev.androidagent.desktop.pane

/**
 * The test tags of the pane header and the pane states (task B4): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object PaneTags {
    /** The root of the [PaneHeader] of the pane at [paneIndex]. */
    fun header(paneIndex: Int): String = "pane:header:$paneIndex"

    /** The root of the [PaneState] of [chatId]. */
    fun state(chatId: String): String = "pane:state:$chatId"

    /** The root of what [PaneSurfaces] draws. */
    const val paneSurfaces = "pane:surfaces"

    /**
     * The chip of the folded pane at [paneIndex] in the focused pane's header; a click shows that
     * pane (DESIGN §3.3). Drawn by `FoldedPaneChips` of the shell; `ShellLayoutTest` finds it.
     */
    fun chip(paneIndex: Int): String = "pane:chip:$paneIndex"

    /** The list button of a narrow window, and its needs-you badge. Drawn by `DrawerButton` of the shell. */
    const val listButton = "pane:listButton"
    const val listBadge = "pane:listBadge"

    /** The Stop button of the pane at [paneIndex]. */
    fun stop(paneIndex: Int): String = "pane:stop:$paneIndex"

    // The header.
    fun title(paneIndex: Int): String = "pane:title:$paneIndex"
    fun renameField(paneIndex: Int): String = "pane:renameField:$paneIndex"

    /** The place line; its folder path, a click on which opens the Files tab. */
    fun place(paneIndex: Int): String = "pane:place:$paneIndex"
    fun path(paneIndex: Int): String = "pane:path:$paneIndex"

    /** The run pill, and the Esc hint drawn in its place. */
    fun pill(paneIndex: Int): String = "pane:pill:$paneIndex"
    fun escHint(paneIndex: Int): String = "pane:escHint:$paneIndex"
    fun sideButton(paneIndex: Int): String = "pane:sideButton:$paneIndex"
    fun splitButton(paneIndex: Int): String = "pane:splitButton:$paneIndex"

    /** The ⋯ button, the anchor of the pane menu. */
    fun menuButton(paneIndex: Int): String = "pane:menuButton:$paneIndex"

    /** The pane menu; its items are `ComponentTags.menuItem(i, menu)`. */
    const val menu = "pane:menu"

    // The pane's states, by chat.
    fun loading(chatId: String): String = "pane:loading:$chatId"
    fun gone(chatId: String): String = "pane:gone:$chatId"
    fun compacting(chatId: String): String = "pane:compacting:$chatId"
    fun folderGone(chatId: String): String = "pane:folderGone:$chatId"
    fun chooseFolder(chatId: String): String = "pane:chooseFolder:$chatId"
    fun parentBanner(chatId: String): String = "pane:parentBanner:$chatId"
    fun blank(chatId: String): String = "pane:blank:$chatId"

    /** A helper card in the parent's pane, by `HelperView.id`, and its Stop. */
    fun helper(helperId: String): String = "pane:helper:$helperId"
    fun helperStop(helperId: String): String = "pane:helperStop:$helperId"

    // The find bar of the pane at [paneIndex].
    fun findBar(paneIndex: Int): String = "pane:findBar:$paneIndex"
    fun findField(paneIndex: Int): String = "pane:findField:$paneIndex"
    fun findCount(paneIndex: Int): String = "pane:findCount:$paneIndex"
    fun findPrevious(paneIndex: Int): String = "pane:findPrevious:$paneIndex"
    fun findNext(paneIndex: Int): String = "pane:findNext:$paneIndex"
    fun findClose(paneIndex: Int): String = "pane:findClose:$paneIndex"
}
