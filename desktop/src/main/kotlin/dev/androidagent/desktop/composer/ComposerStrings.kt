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


package dev.androidagent.desktop.composer

/**
 * The texts of the composer (task B7), read through `LocalStrings.current.composer`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * Steer, Queue, Send, Stop and the two delivery notes are in `CoreStrings`.
 */
interface ComposerStrings {
    /** The field's placeholder while the chat is idle (facts §4.4). */
    val placeholder: String

    /** The field's placeholder while the Steer / Queue switch shows (facts §4.4). */
    val placeholderRunning: String

    /** The primary button while typed text answers the waiting approval or question. */
    val answer: String

    /** The attach button's name. */
    val attachFiles: String

    /** The `+` button's name: it opens the menu of [attachFilesMenu] and [pasteFromClipboard] (DESIGN §4.2). */
    val addFilesOrText: String
    val attachFilesMenu: String
    val pasteFromClipboard: String

    /** The name of the button that takes [name] off the next message. */
    fun removeFile(name: String): String

    /** The Queue choice with the number of queued turns (`Queue · 2`). */
    fun queueCount(queue: String, count: Int): String

    /** The text after the key in the hint: Ctrl+Enter does the other choice once. */
    val steerInstead: String
    val queueInstead: String

    /** Why Queue is the only choice (`ComposerState.forced`). */
    val filesGoInTheirOwnTurn: String
    val queuedUntilTheRunStarts: String
    val engineCannotSteer: String
    val steerOffWhileStopping: String

    /** Why sending is off (`ComposerState.blocked`). */
    val loading: String
    val signInToSend: String
    val waitsForOtherDevice: String
    val folderGone: String
    val compacting: String
    val cannotSendNow: String

    /** The drop zone. */
    val dropToAttach: String

    /** The accessible name of the Steer / Queue switch. */
    val deliveryChoice: String
}

object ComposerStringsEn : ComposerStrings {
    override val placeholder = "Message, or type / for skills and commands"
    override val placeholderRunning = "Add an instruction…"
    override val answer = "Answer"
    override val attachFiles = "Attach files"
    override val addFilesOrText = "Attach or paste"
    override val attachFilesMenu = "Attach files…"
    override val pasteFromClipboard = "Paste from clipboard"
    override fun removeFile(name: String) = "Remove $name"
    override fun queueCount(queue: String, count: Int) = "$queue · $count"
    override val steerInstead = "Steer instead"
    override val queueInstead = "Queue instead"
    override val filesGoInTheirOwnTurn = "Files go in a turn of their own"
    override val queuedUntilTheRunStarts = "Queued until the run has started"
    override val engineCannotSteer = "This engine cannot take messages while it works"
    override val steerOffWhileStopping = "Steer is off while stopping"
    override val loading = "Loading…"
    override val signInToSend = "Sign in to send"
    override val waitsForOtherDevice = "Waits for the other device"
    override val folderGone = "This chat's folder is gone"
    override val compacting = "Compacting…"
    override val cannotSendNow = "Cannot send right now"
    override val dropToAttach = "Drop to attach to this chat"
    override val deliveryChoice = "Steer or queue"
}

object ComposerStringsHe : ComposerStrings {
    override val placeholder = "הודעה, או הקלדת / לכישורים ולפקודות"
    override val placeholderRunning = "הוספת הנחיה…"
    override val answer = "תשובה"
    override val attachFiles = "צירוף קבצים"
    override val addFilesOrText = "צירוף או הדבקה"
    override val attachFilesMenu = "צירוף קבצים…"
    override val pasteFromClipboard = "הדבקה מהלוח"
    override fun removeFile(name: String) = "הסרת $name"
    override fun queueCount(queue: String, count: Int) = "$queue · $count"
    override val steerInstead = "הכוונה במקום"
    override val queueInstead = "לתור במקום"
    override val filesGoInTheirOwnTurn = "קבצים נשלחים בתור משלהם"
    override val queuedUntilTheRunStarts = "בתור עד שהריצה תתחיל"
    override val engineCannotSteer = "המנוע הזה לא מקבל הודעות בזמן עבודה"
    override val steerOffWhileStopping = "הכוונה כבויה בזמן עצירה"
    override val loading = "בטעינה…"
    override val signInToSend = "נדרשת התחברות לשליחה"
    override val waitsForOtherDevice = "בהמתנה למכשיר השני"
    override val folderGone = "התיקייה של הצ'אט הזה כבר לא קיימת"
    override val compacting = "בדחיסה…"
    override val cannotSendNow = "אי אפשר לשלוח כרגע"
    override val dropToAttach = "שחרור כאן מצרף לצ'אט הזה"
    override val deliveryChoice = "הכוונה או תור"
}
