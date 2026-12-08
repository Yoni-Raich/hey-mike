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
}
