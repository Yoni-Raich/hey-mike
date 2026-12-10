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

package dev.androidagent.desktop.attention

import dev.androidagent.uilogic.RLM

/**
 * The texts of the window title, notifications, the tray and the live regions (task B13), read through `LocalStrings.current.attention`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * A parameter that holds the node's text (a title, a command, a question) comes already cleaned
 * and isolated (`OsText.isolated`); these functions only place it. The words shared with other
 * groups (`Needs you`, `Stop all`, the status names) come from `CoreStrings`.
 */
interface AttentionStrings {
    // Notification bodies (DESIGN §7): one line by kind of need or outcome.
    /** An approval waits; [detail] is what it is for, the command when it is one. */
    fun approvalBody(detail: String): String

    /** A question waits; [question] is the question. */
    fun questionBody(question: String): String

    /** A panel waits. */
    val panelBody: String

    /** [engine] reached a usage limit. */
    fun limitBody(engine: String): String

    /** When the limit resets, after [limitBody]: `resets 14:20`. */
    fun resets(time: String): String

    /** Stop held [n] queued messages. */
    fun messagesHeld(n: Int): String

    /** The run finished; [preview] is the first line of the reply. */
    fun doneBody(preview: String): String

    /** The run failed; [reason] is why. */
    fun failedBody(reason: String): String

    // A merged notification: events of several chats within 5 s.
    fun chatsNeedYou(n: Int): String
    fun chatsDone(n: Int): String
    fun chatsFailed(n: Int): String

    // The tray (DESIGN §7).
    /** How many chats work, in the tooltip: `3 working`. */
    fun working(n: Int): String

    /** The menu's header over the working chats: `Working · 3`. */
    fun workingHeader(n: Int): String
    val openMike: String
    val quitMike: String

    /** The notice the first time the window closes to the tray. */
    val stillRunningInTray: String

    /** The tray's pause item (DESIGN §7), and the item that ends a pause early. */
    val pauseNotifications: String
    val resumeNotifications: String

    // The live regions (DESIGN §12); [title] is the chat's title.
    fun approvalNeededIn(title: String): String
    fun asksIn(title: String): String

    /** A chat's run status: `Release v0.9.0: Working`. */
    fun statusOf(title: String, status: String): String

    /** A chat was opened in the focused pane (X06). */
    fun opened(title: String): String
}

object AttentionStringsEn : AttentionStrings {
    override fun approvalBody(detail: String) = "Needs approval: $detail"
    override fun questionBody(question: String) = "Asks: $question"
    override val panelBody = "A panel waits for you"
    override fun limitBody(engine: String) = "$engine limit reached"
    override fun resets(time: String) = "resets $time"
    override fun messagesHeld(n: Int) = if (n == 1) "1 message held" else "$n messages held"
    override fun doneBody(preview: String) = "Done: $preview"
    override fun failedBody(reason: String) = "Failed: $reason"

    override fun chatsNeedYou(n: Int) = if (n == 1) "1 chat needs you" else "$n chats need you"
    override fun chatsDone(n: Int) = if (n == 1) "1 chat is done" else "$n chats are done"
    override fun chatsFailed(n: Int) = if (n == 1) "1 chat failed" else "$n chats failed"

    override fun working(n: Int) = "$n working"
    override fun workingHeader(n: Int) = "Working · $n"
    override val openMike = "Open Mike"
    override val quitMike = "Quit Mike"
    override val stillRunningInTray = "Mike is still running in the tray"
    override val pauseNotifications = "Pause notifications for 1 hour"
    override val resumeNotifications = "Resume notifications"

    override fun approvalNeededIn(title: String) = "Approval needed in $title"
    override fun asksIn(title: String) = "Mike asks in $title"
    override fun statusOf(title: String, status: String) = "$title: $status"
    override fun opened(title: String) = "Opened $title"
}

object AttentionStringsHe : AttentionStrings {
    override fun approvalBody(detail: String) = "ממתין לאישור: $detail"
    override fun questionBody(question: String) = "שואל: $question"
    override val panelBody = "חלונית ממתינה לתשובה"
    override fun limitBody(engine: String) = "הגיע למגבלת השימוש של $engine"
    override fun resets(time: String) = "מתאפס ב-$time"

    // One and two in words, by the noun's gender (as `CoreStrings` counts).
    override fun messagesHeld(n: Int) = when (n) { 1 -> "הודעה אחת מוחזקת"; 2 -> "שתי הודעות מוחזקות"; else -> "$n הודעות מוחזקות" }
    override fun doneBody(preview: String) = "הושלם: $preview"
    override fun failedBody(reason: String) = "נכשל: $reason"

    override fun chatsNeedYou(n: Int) = when (n) { 1 -> "צ'אט אחד צריך אותך"; 2 -> "שני צ'אטים צריכים אותך"; else -> "$n צ'אטים צריכים אותך" }
    override fun chatsDone(n: Int) = when (n) { 1 -> "צ'אט אחד הושלם"; 2 -> "שני צ'אטים הושלמו"; else -> "$n צ'אטים הושלמו" }
    override fun chatsFailed(n: Int) = when (n) { 1 -> "צ'אט אחד נכשל"; 2 -> "שני צ'אטים נכשלו"; else -> "$n צ'אטים נכשלו" }

    override fun working(n: Int) = when (n) { 1 -> "אחד עובד"; 2 -> "שניים עובדים"; else -> "$n עובדים" }
    override fun workingHeader(n: Int) = "עובדים · $n"
    override val openMike = "פתיחת Mike"
    override val quitMike = "יציאה מ-Mike"
    override val stillRunningInTray = "${RLM}Mike ממשיך לפעול במגש"
    override val pauseNotifications = "השהיית ההתראות לשעה"
    override val resumeNotifications = "חידוש ההתראות"

    override fun approvalNeededIn(title: String) = "נדרש אישור בצ'אט $title"
    override fun asksIn(title: String) = "${RLM}Mike שואל בצ'אט $title"
    override fun statusOf(title: String, status: String) = "$title: $status"
    override fun opened(title: String) = "נפתח הצ'אט $title"
}
