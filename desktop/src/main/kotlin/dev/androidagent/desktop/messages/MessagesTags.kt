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


package dev.androidagent.desktop.messages

/**
 * The test tags of the messages of a chat (task B5): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object MessagesTags {
    /** The root of the [MessageList] of the pane at [paneIndex], the pane's full width. */
    fun list(paneIndex: Int): String = "messages:$paneIndex"

    /** The readable column inside it: at most 760 wide, centred (DESIGN §3.2). `ShellLayoutTest` measures it. */
    fun column(paneIndex: Int): String = "messages:column:$paneIndex"

    /** The scrolling area of the pane at [paneIndex]; the lazy list with the scroll actions is inside it. */
    fun scroller(paneIndex: Int): String = "messages:scroller:$paneIndex"

    /** One row of the list, by its `Row.key`: a message's id, `group:<first step>`, `running`, `failed`, … */
    fun row(key: String): String = "messages:row:$key"

    /** The user bubble of [messageId]. */
    fun bubble(messageId: String): String = "messages:bubble:$messageId"

    /** The `Steered` tag under the bubble of [messageId]. */
    fun steered(messageId: String): String = "messages:steered:$messageId"

    /** The `Interrupted` line under the reply [messageId]. */
    fun interrupted(messageId: String): String = "messages:interrupted:$messageId"

    /** The failed mark of the message [messageId] (states ERROR and FAILED). */
    fun failedMark(messageId: String): String = "messages:failedMark:$messageId"

    /** The hover actions of [messageId], and each of its buttons. */
    fun actions(messageId: String): String = "messages:actions:$messageId"
    fun copy(messageId: String): String = "messages:copy:$messageId"
    fun copyMarkdown(messageId: String): String = "messages:copyMarkdown:$messageId"
    fun quote(messageId: String): String = "messages:quote:$messageId"
    fun editEarlier(messageId: String): String = "messages:editEarlier:$messageId"
    fun continueFrom(messageId: String): String = "messages:continueFrom:$messageId"

    /** An activity group, by its id (the id of its first step), and its header that opens and closes it. */
    fun group(groupId: String): String = "messages:group:$groupId"
    fun groupHeader(groupId: String): String = "messages:groupHeader:$groupId"

    /** `N earlier steps`, over the newest steps of a live group. */
    fun earlier(groupId: String): String = "messages:earlier:$groupId"

    /** One step of a group, by its message's id. */
    fun step(messageId: String): String = "messages:step:$messageId"

    /** The run line: what a live run does now. */
    const val running = "messages:running"

    /** The error block of a failed turn, its buttons, and the unfolded failure text. */
    const val turnFailed = "messages:turnFailed"
    const val useAgain = "messages:useAgain"
    const val copyDetails = "messages:copyDetails"
    const val details = "messages:details"
    const val failureText = "messages:failureText"
    const val failureDetail = "messages:failureDetail"

    /** The block of a run whose outcome is unknown (ruling 11), and its Copy details. */
    const val uncertain = "messages:uncertain"
    const val uncertainCopy = "messages:uncertainCopy"

    /** The note after a stop. */
    const val stopped = "messages:stopped"

    /** The Jump to latest button of the pane at [paneIndex]. */
    fun jump(paneIndex: Int): String = "messages:jump:$paneIndex"

    /** A picture, large. */
    const val picture = "messages:picture"
    const val pictureImage = "messages:pictureImage"
    const val pictureFolder = "messages:pictureFolder"
    const val pictureClose = "messages:pictureClose"

    /** The chip of an attached file, and its 32 thumbnail, by the file's path. */
    fun attachment(path: String): String = "messages:attachment:$path"
    fun thumbnail(path: String): String = "messages:thumbnail:$path"
}
