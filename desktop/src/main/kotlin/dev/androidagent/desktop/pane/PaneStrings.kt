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

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the pane header and the pane states (task B4), read through `LocalStrings.current.pane`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * A function that takes a value from the node (a path, a title, a time) takes it already wrapped
 * by the caller in `Bidi.ltr` or `Bidi.auto`: these texts never wrap a value. The shared words
 * (Stop, Rename, Pin, Starting…, Waiting for approval, …) are `CoreStrings`.
 */
interface PaneStrings {
    // The place line (DESIGN §4.2).
    /** An engine this build does not know (ruling 12: drawn plain). */
    val unknownEngine: String
    val effortLow: String
    val effortMedium: String
    val effortHigh: String
    val effortExtraHigh: String

    /** The place line's folder, for a screen reader; [path] is wrapped. */
    fun folder(path: String): String

    /** The title, for a screen reader, with how to rename it. */
    val titleHint: String
    val renameField: String

    // The run pill.
    /** `Working · 3:12`; [elapsed] is the running time. */
    fun working(elapsed: String): String

    /** The pill of a stage this build does not know. */
    val inProgress: String

    /** What a click on the pill does, for a screen reader. */
    val showActivity: String

    // Stop.
    /** The Stop tooltip, with the key shown beside it (DESIGN §4.2). */
    val stopTooltip: String

    /** The first Esc of two (DESIGN §5.4). */
    val pressEscAgain: String

    // The header's buttons.
    val sideArea: String
    val openBeside: String
    val threePanesOpen: String
    val moreActions: String

    // The pane menu.
    val unpin: String
    val find: String
    val compact: String
    val deleteWhileWorking: String
    val folderIsGone: String

    // The pane's states.
    val loading: String
    val gone: String

    /** The compacting banner; [elapsed] is how long it has run. */
    fun compacting(elapsed: String): String

    /** The folder gone block's first sentence (DESIGN §8); [path] is wrapped. */
    fun folderGone(path: String): String
    val cannotWorkHere: String
    val chooseNewFolder: String

    /** The banner of a helper chat; [title] is the parent's, wrapped. */
    fun helperOf(title: String): String
    val openParent: String

    /** The heading of the helper cards in a parent chat. */
    fun helpers(n: Int): String
    val helperQueued: String
    val helperRunning: String
    val helperWaiting: String
    val helperUnknown: String

    /** Stop of one helper, for a screen reader; [title] is wrapped. */
    fun stopHelper(title: String): String

    /** A chat with nothing sent yet (state N03, until the side area's own pane is wired here). */
    val notStarted: String

    // The find bar (DESIGN §5.9).
    val findField: String

    /** `2 of 9`. */
    fun matchOf(current: Int, total: Int): String
    val noResults: String
    val previousMatch: String
    val nextMatch: String
    val closeFind: String
}

object PaneStringsEn : PaneStrings {
    override val unknownEngine = "Unknown engine"
    override val effortLow = "Low"
    override val effortMedium = "Medium"
    override val effortHigh = "High"
    override val effortExtraHigh = "Extra High"
    override fun folder(path: String) = "Folder $path"
    override val titleHint = "Chat title. Double-click or F2 to rename."
    override val renameField = "Chat title"

    override fun working(elapsed: String) = "Working · $elapsed"
    override val inProgress = "In progress"
    override val showActivity = "Show the activity"

    override val stopTooltip = "Stop this chat. Steps that already ran are not undone."
    override val pressEscAgain = "Press Esc again to stop"

    override val sideArea = "Side area"
    override val openBeside = "Open a chat beside this one"
    override val threePanesOpen = "Three panes are open"
    override val moreActions = "More actions"

    override val unpin = "Unpin"
    override val find = "Find in chat"
    override val compact = "Compact"
    override val deleteWhileWorking = "Stop the chat before deleting it"
    override val folderIsGone = "The folder is gone"

    override val loading = "Loading the chat"
    override val gone = "This chat no longer exists."
    override fun compacting(elapsed: String) = "Compacting the conversation · $elapsed"
    override fun folderGone(path: String) = "The folder $path is gone."
    override val cannotWorkHere = "Mike cannot work in this chat."
    override val chooseNewFolder = "Choose a new folder"
    override fun helperOf(title: String) = "Helper of $title"
    override val openParent = "Open"
    override fun helpers(n: Int) = if (n == 1) "1 helper" else "$n helpers"
    override val helperQueued = "Queued"
    override val helperRunning = "Running"
    override val helperWaiting = "Waiting for you"
    override val helperUnknown = "Unknown"
    override fun stopHelper(title: String) = "Stop $title"
    override val notStarted = "Not started"

    override val findField = "Find in chat"
    override fun matchOf(current: Int, total: Int) = "$current of $total"
    override val noResults = "No results"
    override val previousMatch = "Previous match"
    override val nextMatch = "Next match"
    override val closeFind = "Close find"
}

object PaneStringsHe : PaneStrings {
    override val unknownEngine = "מנוע לא ידוע"
    override val effortLow = "נמוך"
    override val effortMedium = "בינוני"
    override val effortHigh = "גבוה"
    override val effortExtraHigh = "גבוה במיוחד"
    override fun folder(path: String) = "תיקייה $path"
    override val titleHint = "כותרת הצ'אט. לחיצה כפולה או ${Bidi.ltr("F2", true)} לשינוי השם."
    override val renameField = "כותרת הצ'אט"

    override fun working(elapsed: String) = "עובד · $elapsed"
    override val inProgress = "בתהליך"
    override val showActivity = "הצגת הפעילות"

    override val stopTooltip = "עצירת הצ'אט הזה. מה שכבר רץ נשאר כפי שהוא."
    override val pressEscAgain = "לחיצה נוספת על ${Bidi.ltr("Esc", true)} עוצרת"

    override val sideArea = "אזור הצד"
    override val openBeside = "פתיחת צ'אט נוסף לצד הזה"
    override val threePanesOpen = "שלוש חלוניות פתוחות"
    override val moreActions = "פעולות נוספות"

    override val unpin = "הסרת ההצמדה"
    override val find = "חיפוש בצ'אט"
    override val compact = "דחיסה"
    override val deleteWhileWorking = "קודם צריך לעצור את הצ'אט"
    override val folderIsGone = "התיקייה כבר לא קיימת"

    override val loading = "טוען את הצ'אט"
    override val gone = "הצ'אט הזה כבר לא קיים."
    override fun compacting(elapsed: String) = "דוחס את השיחה · $elapsed"
    override fun folderGone(path: String) = "התיקייה $path כבר לא קיימת."
    override val cannotWorkHere = "אין ל-Mike אפשרות לעבוד בצ'אט הזה."
    override val chooseNewFolder = "בחירת תיקייה חדשה"
    override fun helperOf(title: String) = "עוזר של $title"
    override val openParent = "פתיחה"
    override fun helpers(n: Int) = when (n) { 1 -> "עוזר אחד"; 2 -> "שני עוזרים"; else -> "$n עוזרים" }
    override val helperQueued = "בתור"
    override val helperRunning = "רץ"
    override val helperWaiting = "ממתין לך"
    override val helperUnknown = "לא ידוע"
    override fun stopHelper(title: String) = "עצירה של $title"
    override val notStarted = "עוד לא התחיל"

    override val findField = "חיפוש בצ'אט"
    override fun matchOf(current: Int, total: Int) = "$current מתוך $total"
    override val noResults = "אין תוצאות"
    override val previousMatch = "התוצאה הקודמת"
    override val nextMatch = "התוצאה הבאה"
    override val closeFind = "סגירת החיפוש"
}
