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


package dev.androidagent.desktop.list

/**
 * The test tags of the chat list (task B1): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object ListTags {
    /** The root of [ChatList]. */
    const val chatList = "list:chatList"

    /** The root of what [ListSurfaces] draws. */
    const val listSurfaces = "list:surfaces"

    /** The row of [chatId]; also the anchor of its row menu. */
    fun chatRow(chatId: String): String = "chatRow:$chatId"

    /** The title of the row of [chatId] (its text, or the field while it is renamed). */
    fun title(chatId: String): String = "list:title:$chatId"

    /** The second line of the row of [chatId]. */
    fun line(chatId: String): String = "list:line:$chatId"

    /** The trailing time of the row of [chatId]. */
    fun time(chatId: String): String = "list:time:$chatId"

    /** The `Resume` of a held row. */
    fun resume(chatId: String): String = "list:resume:$chatId"

    /** The folder chip, or the `Folder missing` mark, of the row of [chatId]. */
    fun folder(chatId: String): String = "list:folder:$chatId"

    /** The rename field of the row being renamed. */
    const val renameField = "list:rename"

    /** The hover buttons of the row of [chatId]. */
    fun pinButton(chatId: String): String = "list:pin:$chatId"
    fun moreButton(chatId: String): String = "list:more:$chatId"

    /** The header: new chat, the list menu button (the anchor of the list menu), the search button. */
    const val newChat = "list:newChat"
    const val listMenuButton = "list:menuButton"
    const val search = "list:search"

    /** The heading over the list, and the line under it. */
    const val heading = "list:heading"
    const val summary = "list:summary"

    /** The rail: its root, this computer, a paired device, add, Settings. */
    const val rail = "list:rail"
    const val railThisPc = "list:rail:thisPc"
    fun railDevice(id: String): String = "list:rail:device:$id"
    const val railAdd = "list:rail:add"
    const val railSettings = "list:rail:settings"

    /** The rail's filters; the projects button anchors the projects menu. */
    const val filterAll = "list:filter:all"
    const val filterProjects = "list:filter:projects"
    const val filterPinned = "list:filter:pinned"

    /** "2 more need you in other filters". */
    const val moreNeedYou = "list:moreNeedYou"

    /** The header of the section [key] (see `SectionKey.id`). */
    fun section(key: String): String = "list:section:$key"

    /** A project's header button, its new chat, its `Show all`; and the note that no chat has a project. */
    fun projectToggle(key: String): String = "list:project:$key"
    fun projectNewChat(key: String): String = "list:projectNew:$key"
    fun projectMore(key: String): String = "list:projectMore:$key"
    const val noProjects = "list:noProjects"
    const val noProjectsOpenFolder = "list:noProjects:openFolder"

    /** The menus: the row menu, the list menu, the projects menu; items are `<menu>:item:<i>`. */
    const val rowMenu = "list:rowMenu"
    const val listMenu = "list:listMenu"
    const val projectsMenu = "list:projectsMenu"

    /** The empty list and its two buttons. */
    const val empty = "list:empty"
    const val emptyNewChat = "list:empty:newChat"
    const val emptyOpenFolder = "list:empty:openFolder"
}
