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


package dev.androidagent.desktop.side

/**
 * The test tags of the side area and the new-chat picker (task B9): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object SideTags {
    /** The root of [SideArea]. */
    const val sideArea = "side:area"

    /** The tab row of the side area; each tab is `ComponentTags.tab(i, tabs)`. */
    const val tabs = "side:tabs"
    const val close = "side:close"

    /** The Activity tab, one step's row by its message id, and the selected step's detail. */
    const val activity = "side:activity"
    fun step(messageId: String): String = "side:step:$messageId"
    const val stepDetail = "side:stepDetail"

    /** The box of the step's text, and the text itself. */
    const val stepOutput = "side:stepOutput"
    const val stepText = "side:stepText"
    const val stepCopy = "side:stepCopy"

    /** The Files tab: the filter field, the count, a row and its change mark by path, the failure's Try again. */
    const val files = "side:files"
    const val filesFilter = "side:filesFilter"
    const val filesCount = "side:filesCount"
    fun fileRow(path: String): String = "side:file:$path"
    fun fileMark(path: String): String = "side:fileMark:$path"
    const val filesRetry = "side:filesRetry"

    /** The Subagents tab: this chat or all, the counts, Stop all working; a row by `HelperView.id`, its Stop, its detail and that one's buttons. */
    const val subagents = "side:subagents"
    const val subagentsScope = "side:subagentsScope"
    const val subagentsSummary = "side:subagentsSummary"
    const val subagentsStopAll = "side:subagentsStopAll"
    fun helper(helperId: String): String = "side:helper:$helperId"
    fun helperStop(helperId: String): String = "side:helperStop:$helperId"
    fun subagentDetail(helperId: String): String = "side:subagentDetail:$helperId"
    fun subagentOpen(helperId: String): String = "side:subagentOpen:$helperId"
    fun subagentFiles(helperId: String): String = "side:subagentFiles:$helperId"
    fun subagentRepeat(helperId: String): String = "side:subagentRepeat:$helperId"

    /** The Details tab and its copy buttons. */
    const val details = "side:details"
    const val copyNodeName = "side:copyNodeName"
    const val copyThreadId = "side:copyThreadId"
    const val copyChatId = "side:copyChatId"

    /** The root of [NewChatPicker]. */
    const val newChatPicker = "newChat:picker"

    /** The picker's rows: General chat, a recent folder by its path, Choose a folder…. */
    const val placeGeneral = "newChat:general"
    fun place(path: String): String = "newChat:place:$path"
    const val placeChoose = "newChat:choose"

    /** The engine chip and its menu, the start button, the node's refusal. */
    const val pickerEngine = "newChat:engine"

    /** The engine chip's overlay anchor, its own for each picker shown ([serial]). */
    fun pickerEngineAnchor(serial: Int): String = "newChat:engineAnchor:$serial"
    const val pickerEngineMenu = "newChat:engineMenu"
    const val pickerStart = "newChat:start"
    const val pickerCancel = "newChat:cancel"
    const val pickerRefusal = "newChat:refusal"

    /** A blank chat's place ([BlankChatPane]) and its buttons, by chat id. */
    fun blank(chatId: String): String = "newChat:blank:$chatId"
    fun changeFolder(chatId: String): String = "newChat:changeFolder:$chatId"
    fun noFolder(chatId: String): String = "newChat:noFolder:$chatId"
}
