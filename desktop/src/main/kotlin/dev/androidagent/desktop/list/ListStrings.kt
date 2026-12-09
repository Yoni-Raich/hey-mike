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
 * The texts of the chat list (task B1), read through `LocalStrings.current.list`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * A function that takes a value from the node (a command, a question, a time, an engine's name)
 * takes it already wrapped by the caller in `Bidi.ltr` or `Bidi.auto`: these texts never wrap.
 * The words of the design are facts §4.4, letter for letter.
 */
interface ListStrings {
    // Header and search.
    val searchChatsAndActions: String
    val listMenu: String

    // Filters.
    val all: String
    val projects: String

    /** Under the filter chips: needy chats the filter hides (DESIGN §4.1). */
    fun moreNeedYou(n: Int): String
    val generalChats: String

    // The list menu.
    val groupByProject: String
    val showHelpers: String
    val markAllRead: String

    // Second lines, by status (DESIGN §4.1).
    fun wantsToRun(command: String): String
    fun helperWantsToRun(command: String): String
    fun asks(question: String): String
    fun helperAsks(question: String): String
    fun limitReached(engine: String): String
    fun limitResets(engine: String, time: String): String
    val usageLimitReached: String
    fun usageLimitResets(time: String): String
    fun held(n: Int): String
    fun failedBecause(detail: String): String
    fun running(detail: String): String
    val thinking: String
    fun continuesAt(time: String): String
    fun doneAgo(time: String): String
    fun helpers(n: Int): String
    val notStarted: String
    val folderMissing: String

    // The row, for a screen reader and the hover buttons.
    val unread: String
    val openInOtherPane: String
    val titlePending: String
    val moreActions: String
    val unpin: String
    val renameField: String

    // The row menu.
    val markUnread: String
    val markRead: String
    val deleteWhileWorking: String
    val threePanesOpen: String

    // The empty list.
    val noChatsYet: String
    val emptyBody: String
}

object ListStringsEn : ListStrings {
    override val searchChatsAndActions = "Search chats and actions"
    override val listMenu = "List options"

    override val all = "All"
    override val projects = "Projects"
    override fun moreNeedYou(n: Int) = if (n == 1) "1 more needs you in other filters" else "$n more need you in other filters"
    override val generalChats = "General chats"

    override val groupByProject = "Group by project"
    override val showHelpers = "Show helpers"
    override val markAllRead = "Mark all read"

    override fun wantsToRun(command: String) = "Wants to run $command"
    override fun helperWantsToRun(command: String) = "A helper wants to run $command"
    override fun asks(question: String) = "Asks: $question"
    override fun helperAsks(question: String) = "A helper asks: $question"
    override fun limitReached(engine: String) = "$engine limit reached"
    override fun limitResets(engine: String, time: String) = "$engine limit reached · resets $time"
    override val usageLimitReached = "Usage limit reached"
    override fun usageLimitResets(time: String) = "Usage limit reached · resets $time"
    override fun held(n: Int) = if (n == 1) "1 message held" else "$n messages held"
    override fun failedBecause(detail: String) = "Failed: $detail"
    override fun running(detail: String) = "Running $detail"
    override val thinking = "Thinking"
    override fun continuesAt(time: String) = "Continues at $time"
    override fun doneAgo(time: String) = "Done · $time"
    override fun helpers(n: Int) = if (n == 1) "1 helper" else "$n helpers"
    override val notStarted = "New chat · not started"
    override val folderMissing = "Folder missing"

    override val unread = "Unread"
    override val openInOtherPane = "Open in another pane"
    override val titlePending = "Making a title"
    override val moreActions = "More actions"
    override val unpin = "Unpin"
    override val renameField = "Chat name"

    override val markUnread = "Mark unread"
    override val markRead = "Mark read"
    override val deleteWhileWorking = "This chat is working. Stop it first."
    override val threePanesOpen = "Three panes are open. Close one first."

    override val noChatsYet = "No chats yet"
    override val emptyBody = "Start a chat, or open a folder to work on a project."
}

object ListStringsHe : ListStrings {
    override val searchChatsAndActions = "חיפוש צ'אטים ופעולות"
    override val listMenu = "אפשרויות הרשימה"

    override val all = "הכול"
    override val projects = "פרויקטים"
    override fun moreNeedYou(n: Int) = when (n) {
        1 -> "עוד אחד צריך אותך במסננים אחרים"
        2 -> "עוד שניים צריכים אותך במסננים אחרים"
        else -> "עוד $n צריכים אותך במסננים אחרים"
    }
    override val generalChats = "צ'אטים כלליים"

    override val groupByProject = "קיבוץ לפי פרויקט"
    override val showHelpers = "הצגת עוזרים"
    override val markAllRead = "סימון הכול כנקרא"

    override fun wantsToRun(command: String) = "מבקש להריץ $command"
    override fun helperWantsToRun(command: String) = "עוזר מבקש להריץ $command"
    override fun asks(question: String) = "שואל: $question"
    override fun helperAsks(question: String) = "עוזר שואל: $question"
    override fun limitReached(engine: String) = "הושגה המגבלה של $engine"
    override fun limitResets(engine: String, time: String) = "הושגה המגבלה של $engine · מתאפסת ב־$time"
    override val usageLimitReached = "הושגה מגבלת השימוש"
    override fun usageLimitResets(time: String) = "הושגה מגבלת השימוש · מתאפסת ב־$time"
    override fun held(n: Int) = when (n) {
        1 -> "הודעה אחת ממתינה"
        2 -> "שתי הודעות ממתינות"
        else -> "$n הודעות ממתינות"
    }
    override fun failedBecause(detail: String) = "נכשל: $detail"
    override fun running(detail: String) = "מריץ $detail"
    override val thinking = "חושב"
    override fun continuesAt(time: String) = "ימשיך ב־$time"
    override fun doneAgo(time: String) = "הושלם · $time"
    override fun helpers(n: Int) = when (n) {
        1 -> "עוזר אחד"
        2 -> "שני עוזרים"
        else -> "$n עוזרים"
    }
    override val notStarted = "צ'אט חדש · עוד לא התחיל"
    override val folderMissing = "התיקייה חסרה"

    override val unread = "לא נקרא"
    override val openInOtherPane = "פתוח בחלונית אחרת"
    override val titlePending = "הכותרת בהכנה"
    override val moreActions = "פעולות נוספות"
    override val unpin = "הסרת הצמדה"
    override val renameField = "שם הצ'אט"

    override val markUnread = "סימון כלא נקרא"
    override val markRead = "סימון כנקרא"
    override val deleteWhileWorking = "הצ'אט עובד עכשיו. קודם צריך לעצור אותו."
    override val threePanesOpen = "שלוש חלוניות פתוחות. קודם צריך לסגור אחת."

    override val noChatsYet = "אין עדיין צ'אטים"
    override val emptyBody = "אפשר להתחיל צ'אט, או לפתוח תיקייה ולעבוד על פרויקט."
}
