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

package dev.androidagent.desktop.text

/**
 * The glossary and the words more than one group uses. A group takes a word from here instead
 * of writing it again, so one word reads the same everywhere. Hebrew buttons are action nouns
 * (ruling 15). No text says that a stop took back what already ran.
 */
interface CoreStrings {
    // The glossary.
    val needsYou: String
    val working: String
    val pinned: String
    val today: String
    val yesterday: String
    val thisWeek: String
    val earlier: String
    val chat: String
    val newChat: String
    val send: String
    val steer: String
    val queue: String
    val upNext: String
    val stop: String
    val stopAll: String
    val allow: String
    val deny: String
    val allowForThisChat: String
    val askFirst: String
    val fullAccess: String
    val activity: String
    val files: String
    val details: String
    val settings: String
    val resume: String
    val clear: String
    val copy: String
    val copied: String

    /** The toast after a delete (ruling 11: no Undo). */
    val chatDeleted: String
    val cancel: String
    val done: String
    val failed: String
    val stopped: String
    val starting: String
    val stopping: String
    val joinsTheRunningTurn: String
    val runsAfterThisTurn: String

    // Shared words of the design (facts §4.4).
    val appName: String
    val generalChat: String
    val open: String
    val openInNewPane: String
    val rename: String
    val pin: String
    val delete: String
    val openFolder: String
    val openFolderInExplorer: String
    val copyChatId: String
    val retry: String
    val copyDetails: String
    val checkAgain: String
    val signIn: String
    val continueAction: String
    val quit: String
    val later: String
    val waitingForApproval: String
    val asksYou: String
    val waitingForYourAnswer: String
    val stopNotConfirmed: String
    val stoppedByYou: String

    /** The design's own sentence after a stop; the only place the word "undone" may appear. */
    val stepsAlreadyRanStay: String

    // The names of the status glyphs (DESIGN §4.1, §12), for screen readers.
    val glyphNeedsApproval: String
    val glyphQuestionWaiting: String
    val glyphPanelWaiting: String
    val glyphLimitReached: String
    val glyphQueueHeld: String
    val glyphWaitingForReset: String
    val glyphDoneUnread: String
    val glyphUnknown: String
    val glyphIdle: String

    // Times, for `Formats`.
    val now: String

    /** Monday first, as `java.time.DayOfWeek`. */
    val dayNames: List<String>

    /** January first. */
    val monthNames: List<String>

    fun minutesAgo(minutes: Long): String
    fun hoursAgo(hours: Long): String

    /** [monthIndex] counts from 0 (January). */
    fun shortDate(dayOfMonth: Int, monthIndex: Int): String

    // Sizes and amounts, for `Formats`; the amount comes formatted.
    fun bytes(amount: String): String
    fun kilobytes(amount: String): String
    fun megabytes(amount: String): String
    fun gigabytes(amount: String): String
    fun thousands(amount: String): String
    fun millions(amount: String): String

    // Counts.
    fun chats(n: Int): String
    fun steps(n: Int): String
    fun messages(n: Int): String

    /** How many chats need you, as in the window title `Mike — 2 need you`. */
    fun needYou(n: Int): String
}

object CoreStringsEn : CoreStrings {
    override val needsYou = "Needs you"
    override val working = "Working"
    override val pinned = "Pinned"
    override val today = "Today"
    override val yesterday = "Yesterday"
    override val thisWeek = "This week"
    override val earlier = "Earlier"
    override val chat = "chat"
    override val newChat = "New chat"
    override val send = "Send"
    override val steer = "Steer"
    override val queue = "Queue"
    override val upNext = "Up next"
    override val stop = "Stop"
    override val stopAll = "Stop all"
    override val allow = "Allow"
    override val deny = "Deny"
    override val allowForThisChat = "Allow for this chat"
    override val askFirst = "Ask first"
    override val fullAccess = "Full access"
    override val activity = "Activity"
    override val files = "Files"
    override val details = "Details"
    override val settings = "Settings"
    override val resume = "Resume"
    override val clear = "Clear"
    override val copy = "Copy"
    override val copied = "Copied"
    override val chatDeleted = "Chat deleted"
    override val cancel = "Cancel"
    override val done = "Done"
    override val failed = "Failed"
    override val stopped = "Stopped"
    override val starting = "Starting…"
    override val stopping = "Stopping…"
    override val joinsTheRunningTurn = "Joins the running turn"
    override val runsAfterThisTurn = "Runs after this turn"

    override val appName = "Mike"
    override val generalChat = "General chat"
    override val open = "Open"
    override val openInNewPane = "Open in new pane"
    override val rename = "Rename"
    override val pin = "Pin"
    override val delete = "Delete"
    override val openFolder = "Open folder"
    override val openFolderInExplorer = "Open folder in Explorer"
    override val copyChatId = "Copy chat ID"
    override val retry = "Retry"
    override val copyDetails = "Copy details"
    override val checkAgain = "Check again"
    override val signIn = "Sign in"
    override val continueAction = "Continue"
    override val quit = "Quit"
    override val later = "Later"
    override val waitingForApproval = "Waiting for approval"
    override val asksYou = "Asks you"
    override val waitingForYourAnswer = "Waiting for your answer"
    override val stopNotConfirmed = "Stop not confirmed"
    override val stoppedByYou = "Stopped by you."
    override val stepsAlreadyRanStay = "Steps that already ran are not undone."

    override val glyphNeedsApproval = "Needs approval"
    override val glyphQuestionWaiting = "Question waiting"
    override val glyphPanelWaiting = "Panel waiting"
    override val glyphLimitReached = "Usage limit reached"
    override val glyphQueueHeld = "Queue held"
    override val glyphWaitingForReset = "Waiting for the limit to reset"
    override val glyphDoneUnread = "Done, not read yet"
    override val glyphUnknown = "Unknown status"
    override val glyphIdle = "Idle"

    override val now = "now"
    override val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    override val monthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    override fun minutesAgo(minutes: Long) = "$minutes min"
    override fun hoursAgo(hours: Long) = "$hours h"
    override fun shortDate(dayOfMonth: Int, monthIndex: Int) = "$dayOfMonth ${monthNames[monthIndex]}"

    override fun bytes(amount: String) = "$amount B"
    override fun kilobytes(amount: String) = "$amount KB"
    override fun megabytes(amount: String) = "$amount MB"
    override fun gigabytes(amount: String) = "$amount GB"
    override fun thousands(amount: String) = "${amount}k"
    override fun millions(amount: String) = "${amount}M"

    override fun chats(n: Int) = if (n == 1) "1 chat" else "$n chats"
    override fun steps(n: Int) = if (n == 1) "1 step" else "$n steps"
    override fun messages(n: Int) = if (n == 1) "1 message" else "$n messages"
    override fun needYou(n: Int) = if (n == 1) "1 needs you" else "$n need you"
}

object CoreStringsHe : CoreStrings {
    override val needsYou = "צריך אותך"
    override val working = "עובד"
    override val pinned = "מוצמדים"
    override val today = "היום"
    override val yesterday = "אתמול"
    override val thisWeek = "השבוע"
    override val earlier = "מוקדם יותר"
    override val chat = "צ'אט"
    override val newChat = "צ'אט חדש"
    override val send = "שליחה"
    override val steer = "הכוונה"
    override val queue = "לתור"
    override val upNext = "הבאים בתור"
    override val stop = "עצירה"
    override val stopAll = "עצירת הכול"
    override val allow = "אישור"
    override val deny = "דחייה"
    override val allowForThisChat = "אישור לצ'אט הזה"
    override val askFirst = "לשאול קודם"
    override val fullAccess = "גישה מלאה"
    override val activity = "פעילות"
    override val files = "קבצים"
    override val details = "פרטים"
    override val settings = "הגדרות"
    override val resume = "המשך"
    override val clear = "ניקוי"
    override val copy = "העתקה"
    override val copied = "הועתק"
    override val chatDeleted = "הצ'אט נמחק"
    override val cancel = "ביטול"
    override val done = "הושלם"
    override val failed = "נכשל"
    override val stopped = "נעצר"
    override val starting = "מתחיל…"
    override val stopping = "עוצר…"
    override val joinsTheRunningTurn = "מצטרף לריצה הנוכחית"
    override val runsAfterThisTurn = "ירוץ אחרי הריצה הזאת"

    override val appName = "Mike"
    override val generalChat = "צ'אט כללי"
    override val open = "פתיחה"
    override val openInNewPane = "פתיחה בחלונית חדשה"
    override val rename = "שינוי שם"
    override val pin = "הצמדה"
    override val delete = "מחיקה"
    override val openFolder = "פתיחת תיקייה"
    override val openFolderInExplorer = "פתיחת התיקייה בסייר הקבצים"
    override val copyChatId = "העתקת מזהה הצ'אט"
    override val retry = "ניסיון חוזר"
    override val copyDetails = "העתקת הפרטים"
    override val checkAgain = "בדיקה חוזרת"
    override val signIn = "התחברות"
    override val continueAction = "המשך"
    override val quit = "יציאה"
    override val later = "אחר כך"
    override val waitingForApproval = "ממתין לאישור"
    override val asksYou = "שואל אותך"
    override val waitingForYourAnswer = "ממתין לתשובה שלך"
    override val stopNotConfirmed = "העצירה לא אושרה"
    override val stoppedByYou = "נעצר לבקשתך."
    override val stepsAlreadyRanStay = "מה שכבר רץ נשאר כפי שהוא."

    override val glyphNeedsApproval = "ממתין לאישור"
    override val glyphQuestionWaiting = "שאלה ממתינה"
    override val glyphPanelWaiting = "חלונית ממתינה"
    override val glyphLimitReached = "הגיע למגבלת השימוש"
    override val glyphQueueHeld = "התור מושהה"
    override val glyphWaitingForReset = "ממתין לאיפוס המגבלה"
    override val glyphDoneUnread = "הושלם, עדיין לא נקרא"
    override val glyphUnknown = "מצב לא ידוע"
    override val glyphIdle = "במנוחה"

    override val now = "עכשיו"
    override val dayNames = listOf("יום ב׳", "יום ג׳", "יום ד׳", "יום ה׳", "יום ו׳", "שבת", "יום א׳")
    override val monthNames = listOf("ינו׳", "פבר׳", "מרץ", "אפר׳", "מאי", "יוני", "יולי", "אוג׳", "ספט׳", "אוק׳", "נוב׳", "דצמ׳")
    override fun minutesAgo(minutes: Long) = "$minutes דק׳"
    override fun hoursAgo(hours: Long) = "$hours שע׳"
    override fun shortDate(dayOfMonth: Int, monthIndex: Int) = "$dayOfMonth ב${monthNames[monthIndex]}"

    override fun bytes(amount: String) = "$amount בתים"
    override fun kilobytes(amount: String) = "$amount ק״ב"
    override fun megabytes(amount: String) = "$amount מ״ב"
    override fun gigabytes(amount: String) = "$amount ג״ב"
    override fun thousands(amount: String) = "$amount אלף"
    override fun millions(amount: String) = "$amount מיליון"

    // One and two in words, by the noun's gender (שני for masculine, שתי for feminine).
    override fun chats(n: Int) = when (n) { 1 -> "צ'אט אחד"; 2 -> "שני צ'אטים"; else -> "$n צ'אטים" }
    override fun steps(n: Int) = when (n) { 1 -> "שלב אחד"; 2 -> "שני שלבים"; else -> "$n שלבים" }
    override fun messages(n: Int) = when (n) { 1 -> "הודעה אחת"; 2 -> "שתי הודעות"; else -> "$n הודעות" }
    override fun needYou(n: Int) = when (n) { 1 -> "אחד צריך אותך"; 2 -> "שניים צריכים אותך"; else -> "$n צריכים אותך" }
}
