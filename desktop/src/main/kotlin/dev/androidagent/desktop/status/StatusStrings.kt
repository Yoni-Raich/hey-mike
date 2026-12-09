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


package dev.androidagent.desktop.status

/**
 * The texts of the list footer, usage, node phases, no chat open and engine notices (task B2), read through `LocalStrings.current.status`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * An argument named `engine` is a product name (`Codex`, `Claude`); `version`, `time` and `label`
 * come already isolated by the caller (`Bidi.ltr`), so a version or a time stays whole and left to
 * right inside a Hebrew sentence. Every Hebrew sentence starts with a Hebrew letter, so its
 * paragraph is right to left even when an engine's name comes early.
 */
interface StatusStrings {
    // The footer (DESIGN §4.1, mockup 04).

    /** The first usage window of the footer line: `5 h · 62% left`. */
    fun usageFirst(label: String, left: Int): String

    /** Every later window of the footer line: `week 81%`. */
    fun usageNext(label: String, left: Int): String

    /** The name of a usage window of [n] minutes, [n] hours, [n] days or [n] weeks. */
    fun windowMinutes(n: Long): String
    fun windowHours(n: Long): String
    fun windowDays(n: Long): String
    fun windowWeeks(n: Long): String

    val usageNotRead: String
    val refreshUsage: String
    val signedOut: String

    /** The footer's account button, for a screen reader. */
    val accountAndUsage: String

    /** The footer's first line when the default engine is one this build does not know. */
    val engineNotKnown: String

    // The usage popover (§4.1, mockup 07-A).
    val usageTitle: String

    /** One window in the popover: `5 h · 18% left`. */
    fun windowLeft(label: String, left: Int): String
    fun resetsAt(time: String): String
    fun readAt(time: String): String
    val refresh: String
    val accounts: String
    val accountInUse: String
    val switchingAccount: String
    val signingInShort: String
    val signInFailedShort: String
    val signInUnknownShort: String

    // The update pill (§4.1, §8, mockup 04-A) and the restart dialog (mockup 14).
    fun updateAvailable(version: String): String
    val updateAvailableNoVersion: String
    fun updateDownloading(percent: Int): String
    val updateDownloadingNoProgress: String
    fun updateReady(version: String): String
    val updateReadyNoVersion: String
    val updateFailed: String
    fun restartTitle(version: String): String
    val restartTitleNoVersion: String
    fun restartBody(working: Int): String
    val restartNow: String

    // The node's phases (ruling 12).
    val startingMike: String
    val couldNotStart: String
    val noProblemGiven: String
    val unknownPhase: String
    val stageMissing: String
    val stagePreparing: String
    fun stagePreparingPercent(percent: Int): String
    val stageReady: String
    val stageRunning: String
    val stageError: String
    val stageUnknown: String

    // No chat open (§8, mockup 14).
    val pickAChat: String
    fun chatsNeedYou(n: Int): String

    // Engine notices (§8, mockup 14).
    fun signedOutOnComputer(engine: String): String
    val signInToSend: String
    fun useEngineForChat(engine: String): String
    fun preparingEngine(engine: String): String
    fun sendsWhenReady(engine: String): String
    fun cannotRun(engine: String): String
    val downloadAgain: String
    fun notInstalled(engine: String): String
    fun signingIn(engine: String): String
    fun signInFailed(engine: String): String
    fun unknownEngineState(engine: String): String
    val notAvailable: String
    val unknownEngine: String
}

object StatusStringsEn : StatusStrings {
    override fun usageFirst(label: String, left: Int) = "$label · $left% left"
    override fun usageNext(label: String, left: Int) = "$label $left%"
    override fun windowMinutes(n: Long) = "$n min"
    override fun windowHours(n: Long) = "$n h"
    override fun windowDays(n: Long) = if (n == 1L) "day" else "$n days"
    override fun windowWeeks(n: Long) = if (n == 1L) "week" else "$n weeks"
    override val usageNotRead = "Usage not read yet"
    override val refreshUsage = "Refresh usage"
    override val signedOut = "Signed out"
    override val accountAndUsage = "Account and usage"
    override val engineNotKnown = "Engine not known"

    override val usageTitle = "Usage"
    override fun windowLeft(label: String, left: Int) = "$label · $left% left"
    override fun resetsAt(time: String) = "Resets $time"
    override fun readAt(time: String) = "Read at $time"
    override val refresh = "Refresh"
    override val accounts = "Accounts"
    override val accountInUse = "In use"
    override val switchingAccount = "Switching…"
    override val signingInShort = "Signing in…"
    override val signInFailedShort = "Sign-in failed"
    override val signInUnknownShort = "Sign-in not known"

    override fun updateAvailable(version: String) = "Update $version available"
    override val updateAvailableNoVersion = "Update available"
    override fun updateDownloading(percent: Int) = "Downloading update · $percent%"
    override val updateDownloadingNoProgress = "Downloading update…"
    override fun updateReady(version: String) = "Update $version ready · Restart"
    override val updateReadyNoVersion = "Update ready · Restart"
    override val updateFailed = "Update failed"
    override fun restartTitle(version: String) = "Restart to update to $version?"
    override val restartTitleNoVersion = "Restart to update?"
    override fun restartBody(working: Int) =
        if (working == 1) {
            "1 chat is working. Restarting now stops it; steps that already ran stay done."
        } else {
            "$working chats are working. Restarting now stops them; steps that already ran stay done."
        }
    override val restartNow = "Restart now"

    override val startingMike = "Starting Mike…"
    override val couldNotStart = "Mike could not start"
    override val noProblemGiven = "Mike did not say why."
    override val unknownPhase = "Mike is in a state this version does not know"
    override val stageMissing = "Not installed"
    override val stagePreparing = "Preparing"
    override fun stagePreparingPercent(percent: Int) = "Preparing · $percent%"
    override val stageReady = "Ready"
    override val stageRunning = "Running"
    override val stageError = "Could not be prepared"
    override val stageUnknown = "State not known"

    override val pickAChat = "Pick a chat or start a new one"
    override fun chatsNeedYou(n: Int) = if (n == 1) "1 chat needs you." else "$n chats need you."

    override fun signedOutOnComputer(engine: String) = "$engine is signed out on this computer."
    override val signInToSend = "Sign in to send. Your chats and drafts are kept."
    override fun useEngineForChat(engine: String) = "Use $engine for this chat"
    override fun preparingEngine(engine: String) = "Preparing $engine"
    override fun sendsWhenReady(engine: String) = "Sends when $engine is ready"
    override fun cannotRun(engine: String) = "$engine cannot run on this computer"
    override val downloadAgain = "Download again"
    override fun notInstalled(engine: String) = "$engine is not installed on this computer."
    override fun signingIn(engine: String) = "Signing in to $engine…"
    override fun signInFailed(engine: String) = "$engine could not sign in."
    override fun unknownEngineState(engine: String) = "Mike cannot tell whether $engine can run this chat."
    override val notAvailable = "This engine is not available on this computer."
    override val unknownEngine = "This chat's engine is not known to this version of Mike."
}

object StatusStringsHe : StatusStrings {
    override fun usageFirst(label: String, left: Int) = "$label · נותרו $left%"
    override fun usageNext(label: String, left: Int) = "$label $left%"
    override fun windowMinutes(n: Long) = "$n דק׳"
    override fun windowHours(n: Long) = "$n ש׳"
    override fun windowDays(n: Long) = when (n) { 1L -> "יום"; 2L -> "יומיים"; else -> "$n ימים" }
    override fun windowWeeks(n: Long) = when (n) { 1L -> "שבוע"; 2L -> "שבועיים"; else -> "$n שבועות" }
    override val usageNotRead = "השימוש עוד לא נקרא"
    override val refreshUsage = "רענון נתוני השימוש"
    override val signedOut = "מנותק"
    override val accountAndUsage = "חשבון ושימוש"
    override val engineNotKnown = "מנוע לא מוכר"

    override val usageTitle = "שימוש"
    override fun windowLeft(label: String, left: Int) = "$label · נותרו $left%"
    override fun resetsAt(time: String) = "מתאפס ב-$time"
    override fun readAt(time: String) = "נקרא ב-$time"
    override val refresh = "רענון"
    override val accounts = "חשבונות"
    override val accountInUse = "בשימוש"
    override val switchingAccount = "ההחלפה מתבצעת…"
    override val signingInShort = "ההתחברות מתבצעת…"
    override val signInFailedShort = "ההתחברות נכשלה"
    override val signInUnknownShort = "מצב ההתחברות לא ידוע"

    override fun updateAvailable(version: String) = "עדכון $version זמין"
    override val updateAvailableNoVersion = "יש עדכון זמין"
    override fun updateDownloading(percent: Int) = "הורדת העדכון · $percent%"
    override val updateDownloadingNoProgress = "הורדת העדכון…"
    override fun updateReady(version: String) = "עדכון $version מוכן · הפעלה מחדש"
    override val updateReadyNoVersion = "העדכון מוכן · הפעלה מחדש"
    override val updateFailed = "העדכון נכשל"
    override fun restartTitle(version: String) = "להפעיל מחדש לעדכון $version?"
    override val restartTitleNoVersion = "להפעיל מחדש לעדכון?"
    override fun restartBody(working: Int) = when (working) {
        1 -> "צ'אט אחד עובד. הפעלה מחדש עכשיו עוצרת אותו; מה שכבר רץ נשאר כפי שהוא."
        2 -> "שני צ'אטים עובדים. הפעלה מחדש עכשיו עוצרת אותם; מה שכבר רץ נשאר כפי שהוא."
        else -> "$working צ'אטים עובדים. הפעלה מחדש עכשיו עוצרת אותם; מה שכבר רץ נשאר כפי שהוא."
    }
    override val restartNow = "הפעלה מחדש עכשיו"

    override val startingMike = "הפעלת Mike…"
    override val couldNotStart = "לא ניתן היה להפעיל את Mike"
    override val noProblemGiven = "לא נמסרה סיבה."
    override val unknownPhase = "המצב של Mike לא מוכר לגרסה הזאת"
    override val stageMissing = "לא מותקן"
    override val stagePreparing = "בהכנה"
    override fun stagePreparingPercent(percent: Int) = "בהכנה · $percent%"
    override val stageReady = "מוכן"
    override val stageRunning = "פועל"
    override val stageError = "ההכנה נכשלה"
    override val stageUnknown = "מצב לא ידוע"

    override val pickAChat = "אפשר לבחור צ'אט או להתחיל צ'אט חדש"
    override fun chatsNeedYou(n: Int) = when (n) {
        1 -> "צ'אט אחד צריך אותך."
        2 -> "שני צ'אטים צריכים אותך."
        else -> "$n צ'אטים צריכים אותך."
    }

    override fun signedOutOnComputer(engine: String) = "אין חיבור ל-$engine במחשב הזה."
    override val signInToSend = "צריך להתחבר כדי לשלוח. הצ'אטים והטיוטות נשמרים."
    override fun useEngineForChat(engine: String) = "שימוש ב-$engine בצ'אט הזה"
    override fun preparingEngine(engine: String) = "הכנת $engine"
    override fun sendsWhenReady(engine: String) = "ההודעה תישלח כש-$engine יהיה מוכן"
    override fun cannotRun(engine: String) = "המנוע $engine לא יכול לפעול במחשב הזה"
    override val downloadAgain = "הורדה מחדש"
    override fun notInstalled(engine: String) = "המנוע $engine לא מותקן במחשב הזה."
    override fun signingIn(engine: String) = "ההתחברות ל-$engine מתבצעת…"
    override fun signInFailed(engine: String) = "ההתחברות ל-$engine נכשלה."
    override fun unknownEngineState(engine: String) = "אין ל-Mike דרך לדעת אם $engine יכול להריץ את הצ'אט הזה."
    override val notAvailable = "המנוע הזה לא זמין במחשב הזה."
    override val unknownEngine = "המנוע של הצ'אט הזה לא מוכר לגרסה הזאת של Mike."
}
