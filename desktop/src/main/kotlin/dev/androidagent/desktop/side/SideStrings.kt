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

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the side area and the new-chat picker (task B9), read through `LocalStrings.current.side`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 * The tab names (`Activity`, `Files`, `Details`), `Copy`, `Stop` and `General chat` are words of
 * `CoreStrings`.
 */
interface SideStrings {
    // The area.
    val tabsLabel: String
    val closeSideArea: String
    val nothingYet: String

    // Activity.
    val output: String

    // Files.
    val filterFiles: String
    val noFilesChanged: String
    val noFileMatches: String
    val readingFiles: String
    val filesFailed: String
    val tryAgain: String
    val someFilesNotListed: String
    val showInFolder: String
    val added: String
    val modified: String
    val deleted: String
    fun files(n: Int): String
    fun filesOf(shown: Int, total: Int): String
    fun changed(n: Int): String

    // Details.
    val runsOn: String
    fun thisComputer(name: String): String
    fun computer(name: String): String
    fun phone(name: String): String
    fun server(name: String): String
    val folder: String
    val noFolderGeneral: String
    val folderMissing: String
    val engine: String
    val model: String
    val defaultModel: String
    val threadId: String
    val notStartedYet: String
    val chatId: String
    val created: String
    val lastActive: String
    val helpers: String
    val copyName: String
    val copyThreadId: String
    val engineUnknown: String
    fun todayAt(time: String): String
    fun effort(value: String): String

    // Helper statuses (`HelperStatus`); starting, stopping, done, failed and stopped are core words.
    val queued: String
    val running: String
    val waitingForYou: String
    val statusUnknown: String

    // The picker.
    val whereShouldMikeWork: String
    val youCanChangeThis: String
    val generalChatNote: String
    val chooseFolder: String
    val startChat: String
    val places: String
    fun ago(time: String): String

    // An engine that cannot run a chat now, and why.
    val notInstalled: String
    val signedOut: String
    val signingIn: String
    val signInFailed: String
    val setupFailed: String
    val notReady: String
    fun preparing(percent: Int): String

    // A blank chat's pane.
    val newChatNotStarted: String
    val changeFolder: String
    val useNoFolder: String
    val chooseNewFolder: String
}

object SideStringsEn : SideStrings {
    override val tabsLabel = "Side area"
    override val closeSideArea = "Close the side area"
    override val nothingYet = "Nothing yet"

    override val output = "Output"

    override val filterFiles = "Filter files"
    override val noFilesChanged = "No files changed"
    override val noFileMatches = "No file matches"
    override val readingFiles = "Reading the files…"
    override val filesFailed = "Mike could not read the files."
    override val tryAgain = "Try again"
    override val someFilesNotListed = "Some files are not listed."
    override val showInFolder = "Show in folder"
    override val added = "Added"
    override val modified = "Modified"
    override val deleted = "Deleted"
    override fun files(n: Int) = if (n == 1) "1 file" else "$n files"
    override fun filesOf(shown: Int, total: Int) = "$shown of $total files"
    override fun changed(n: Int) = "$n changed"

    override val runsOn = "Runs on"
    override fun thisComputer(name: String) = "This computer · $name"
    override fun computer(name: String) = "Computer · $name"
    override fun phone(name: String) = "Phone · $name"
    override fun server(name: String) = "Server · $name"
    override val folder = "Folder"
    override val noFolderGeneral = "No folder"
    override val folderMissing = "Folder missing"
    override val engine = "Engine"
    override val model = "Model"
    override val defaultModel = "The engine's default"
    override val threadId = "Thread ID"
    override val notStartedYet = "Not started yet"
    override val chatId = "Chat ID"
    override val created = "Created"
    override val lastActive = "Last active"
    override val helpers = "Helpers"
    override val copyName = "Copy name"
    override val copyThreadId = "Copy thread ID"
    override val engineUnknown = "Unknown engine"
    override fun todayAt(time: String) = "Today $time"
    override fun effort(value: String) = when (value) {
        "minimal" -> "Minimal"
        "low" -> "Low"
        "medium" -> "Medium"
        "high" -> "High"
        "xhigh" -> "Extra High"
        else -> value
    }

    override val queued = "Queued"
    override val running = "Running"
    override val waitingForYou = "Waiting for you"
    override val statusUnknown = "Status unknown"

    override val whereShouldMikeWork = "Where should Mike work?"
    override val youCanChangeThis = "You can change this until you send the first message."
    override val generalChatNote = "No folder. Ask, plan, write."
    override val chooseFolder = "Choose a folder…"
    override val startChat = "Start chat"
    override val places = "Places"
    override fun ago(time: String) = "$time ago"

    override val notInstalled = "Not installed"
    override val signedOut = "Signed out"
    override val signingIn = "Signing in…"
    override val signInFailed = "Sign-in failed"
    override val setupFailed = "Setup failed"
    override val notReady = "Not ready"
    override fun preparing(percent: Int) = "Preparing $percent%"

    override val newChatNotStarted = "New chat · not started"
    override val changeFolder = "Change folder"
    override val useNoFolder = "No folder"
    override val chooseNewFolder = "Choose a new folder"
}

object SideStringsHe : SideStrings {
    override val tabsLabel = "אזור צדדי"
    override val closeSideArea = "סגירת האזור הצדדי"
    override val nothingYet = "אין כאן עדיין כלום"

    override val output = "פלט"

    override val filterFiles = "סינון קבצים"
    override val noFilesChanged = "לא השתנו קבצים"
    override val noFileMatches = "אין קובץ מתאים"
    override val readingFiles = "קריאת הקבצים…"
    override val filesFailed = "Mike לא הצליח לקרוא את הקבצים."
    override val tryAgain = "ניסיון חוזר"
    override val someFilesNotListed = "חלק מהקבצים לא מוצגים."
    override val showInFolder = "הצגה בתיקייה"
    override val added = "נוסף"
    override val modified = "שונה"
    override val deleted = "נמחק"
    override fun files(n: Int) = when (n) { 1 -> "קובץ אחד"; 2 -> "שני קבצים"; else -> "$n קבצים" }
    override fun filesOf(shown: Int, total: Int) = "$shown מתוך $total קבצים"
    override fun changed(n: Int) = "שינויים: $n"

    override val runsOn = "רץ על"
    override fun thisComputer(name: String) = "המחשב הזה · ${Bidi.auto(name, true)}"
    override fun computer(name: String) = "מחשב · ${Bidi.auto(name, true)}"
    override fun phone(name: String) = "טלפון · ${Bidi.auto(name, true)}"
    override fun server(name: String) = "שרת · ${Bidi.auto(name, true)}"
    override val folder = "תיקייה"
    override val noFolderGeneral = "בלי תיקייה"
    override val folderMissing = "התיקייה חסרה"
    override val engine = "מנוע"
    override val model = "מודל"
    override val defaultModel = "ברירת המחדל של המנוע"
    override val threadId = "מזהה השיחה במנוע"
    override val notStartedYet = "עדיין לא התחיל"
    override val chatId = "מזהה הצ'אט"
    override val created = "נוצר"
    override val lastActive = "פעילות אחרונה"
    override val helpers = "עוזרים"
    override val copyName = "העתקת השם"
    override val copyThreadId = "העתקת מזהה השיחה"
    override val engineUnknown = "מנוע לא מוכר"
    override fun todayAt(time: String) = "היום $time"
    override fun effort(value: String) = when (value) {
        "minimal" -> "מינימלי"
        "low" -> "נמוך"
        "medium" -> "בינוני"
        "high" -> "גבוה"
        "xhigh" -> "גבוה מאוד"
        else -> Bidi.ltr(value, true)
    }

    override val queued = "בתור"
    override val running = "רץ"
    override val waitingForYou = "ממתין לך"
    override val statusUnknown = "מצב לא ידוע"

    override val whereShouldMikeWork = "איפה Mike יעבוד?"
    override val youCanChangeThis = "אפשר לשנות את זה עד שליחת ההודעה הראשונה."
    override val generalChatNote = "בלי תיקייה. שאלות, תכנון, כתיבה."
    override val chooseFolder = "בחירת תיקייה…"
    override val startChat = "התחלת צ'אט"
    override val places = "מקומות"
    override fun ago(time: String) = "לפני $time"

    override val notInstalled = "לא מותקן"
    override val signedOut = "לא מחובר"
    override val signingIn = "בהתחברות…"
    override val signInFailed = "ההתחברות נכשלה"
    override val setupFailed = "ההתקנה נכשלה"
    override val notReady = "לא מוכן"
    override fun preparing(percent: Int) = "בהכנה $percent%"

    override val newChatNotStarted = "צ'אט חדש · עוד לא התחיל"
    override val changeFolder = "שינוי תיקייה"
    override val useNoFolder = "בלי תיקייה"
    override val chooseNewFolder = "בחירת תיקייה חדשה"
}
