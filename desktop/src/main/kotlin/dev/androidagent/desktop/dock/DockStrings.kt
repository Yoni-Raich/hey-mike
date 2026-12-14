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


package dev.androidagent.desktop.dock

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the dock: approvals, questions, panels, limits, the queue (task B6), read through `LocalStrings.current.dock`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 *
 * Words the dock shares with other places (`Allow`, `Deny`, `Allow for this chat`, `Resume`,
 * `Clear`, `Cancel`, `Up next`, `Check again`, `Stop not confirmed`) come from `CoreStrings`.
 * Keys (`Esc`, `Alt+↑`) and data (an account's label) are wrapped in `Bidi.ltr`: such a text is
 * a hint or a button, never selectable text (Compose 1.8.2 throws on a click into an isolate).
 */
interface DockStrings {
    /** The card's heading, per kind of approval. */
    val approvalCommand: String
    val approvalFiles: String
    val approvalNetwork: String
    val approvalTool: String

    /** The heading for an approval of kind OTHER or of a kind this build does not know. */
    val approvalOther: String

    /** The label before the folder a command runs in. */
    val inFolder: String

    /** The label before the engine's reason. */
    val reason: String

    /** Under the buttons when typed text answers the card (DESIGN §5.1). */
    val typeAnswerHint: String
    val showAll: String
    val showLess: String

    /** Beside `Show all`: how many lines are folded away. */
    fun moreLines(n: Int): String

    /** Said once, assertively, when an approval arrives (DESIGN §5.5): `Approval needed in <chat>: <what>`. */
    fun approvalNeeded(chat: String, what: String): String

    /** Said once, assertively, when a question arrives. */
    fun questionAsked(chat: String, question: String): String

    /** The question card's own name, before the question. */
    val question: String
    val otherAnswer: String
    val skip: String

    /** The hint at the end of the question card: `1–3 to answer · or type below`; [typed] adds `or type below`. */
    fun questionHint(options: Int, typed: Boolean): String

    /** The limit card's heading: `Codex 5-hour limit reached.`; [hours] 0 when the window is not known. */
    fun limitReached(engine: String, hours: Int): String

    /** The same for a limit of a week. */
    fun weeklyLimitReached(engine: String): String

    /** `Resets at 14:20.` */
    fun resetsAt(time: String): String
    fun continueAt(time: String): String
    val continueWhenItResets: String

    /** Under the option that waits: the message stays. */
    val yourMessageWaits: String
    fun switchTo(account: String): String
    fun useEngine(engine: String): String

    /** Beside an account or engine with no usage now. */
    fun freeAt(time: String): String
    fun continuesAt(time: String): String
    val waitsForReset: String
    val dontWait: String
    val switching: String
    val continuing: String
    val limitUnknown: String
    val closeLimit: String
    val stopNotConfirmedBody: String
    val forceEnd: String

    /** The held banner (DESIGN §5.3) for a Stop, for a restart, and for a reason this build does not know. */
    fun heldByStop(n: Int): String
    fun heldByRestart(n: Int): String
    fun held(n: Int): String

    /** `Clear` asks first. */
    fun clearQuestion(n: Int): String
    val remove: String
    val edit: String
    val sendNow: String
    val save: String

    /** Why Send now is off: the chat runs and cannot steer now. */
    val sendNowOff: String

    /** The queue's header hint (mockup 06-A). */
    val queueHint: String

    /** The accessible name of the field that edits a queued message. */
    val queuedMessage: String

    /** Said when a queued message ran while it was being edited: the edit closes. */
    val queuedSent: String

    /** A queued message's attachments: `1 file`. */
    fun files(n: Int): String
    val effortLow: String
    val effortMedium: String
    val effortHigh: String
    val effortExtraHigh: String
}

object DockStringsEn : DockStrings {
    override val approvalCommand = "Mike wants to run a command"
    override val approvalFiles = "Mike wants to change files"
    override val approvalNetwork = "Mike wants to use the network"
    override val approvalTool = "Mike wants to use a tool"
    override val approvalOther = "Mike asks for your approval"
    override val inFolder = "In"
    override val reason = "Reason:"
    override val typeAnswerHint = "Or type your answer below · Esc back to typing"
    override val showAll = "Show all"
    override val showLess = "Show less"
    override fun moreLines(n: Int) = if (n == 1) "1 more line" else "$n more lines"
    override fun approvalNeeded(chat: String, what: String) = "Approval needed in $chat: $what"
    override fun questionAsked(chat: String, question: String) = "Mike asks in $chat: $question"
    override val question = "Question"
    override val otherAnswer = "Other answer…"
    override val skip = "Skip"
    override fun questionHint(options: Int, typed: Boolean): String {
        val keys = if (options <= 1) "1 to answer" else "1–$options to answer"
        return if (typed) "$keys · or type below" else keys
    }
    override fun limitReached(engine: String, hours: Int) = if (hours > 0) "$engine $hours-hour limit reached." else "$engine limit reached."
    override fun weeklyLimitReached(engine: String) = "$engine weekly limit reached."
    override fun resetsAt(time: String) = "Resets at $time."
    override fun continueAt(time: String) = "Continue at $time automatically"
    override val continueWhenItResets = "Continue when it resets"
    override val yourMessageWaits = "Your message waits"
    override fun switchTo(account: String) = "Switch to ${Bidi.ltr(account, false)}"
    override fun useEngine(engine: String) = "Use $engine for this chat"
    override fun freeAt(time: String) = "Free at $time"
    override fun continuesAt(time: String) = "Continues at $time"
    override val waitsForReset = "Waits for the limit to reset"
    override val dontWait = "Don't wait"
    override val switching = "Moving on to continue…"
    override val continuing = "Continuing…"
    override val limitUnknown = "This limit is in a state this version does not know."
    override val closeLimit = "Close"
    override val stopNotConfirmedBody = "Mike sent Stop but could not confirm it. The agent may finish its current step."
    override val forceEnd = "Force end"
    override fun heldByStop(n: Int) = "Stop held ${messages(n)}. Resume runs them in order."
    override fun heldByRestart(n: Int) = "Mike restarted with ${messages(n)} waiting. Resume runs them in order."
    override fun held(n: Int) = if (n == 1) "1 message is held. Resume runs it." else "$n messages are held. Resume runs them in order."
    override fun clearQuestion(n: Int) = if (n == 1) "Remove the waiting message?" else "Remove the $n waiting messages?"
    override val remove = "Remove"
    override val edit = "Edit"
    override val sendNow = "Send now"
    override val save = "Save"
    override val sendNowOff = "The running turn cannot take it now; it waits its turn"
    override val queueHint = "Alt+↑ edits the last · Ctrl+Enter sends the first now"
    override val queuedMessage = "Queued message"
    override val queuedSent = "That message was sent"
    override fun files(n: Int) = if (n == 1) "1 file" else "$n files"
    override val effortLow = "Low"
    override val effortMedium = "Medium"
    override val effortHigh = "High"
    override val effortExtraHigh = "Extra High"

    private fun messages(n: Int) = if (n == 1) "1 message" else "$n messages"
}

object DockStringsHe : DockStrings {
    override val approvalCommand = "הרצת פקודה ממתינה לאישור"
    override val approvalFiles = "שינוי קבצים ממתין לאישור"
    override val approvalNetwork = "גישה לרשת ממתינה לאישור"
    override val approvalTool = "שימוש בכלי ממתין לאישור"
    override val approvalOther = "בקשה ממתינה לאישור"
    override val inFolder = "בתיקייה"
    override val reason = "סיבה:"
    override val typeAnswerHint = "אפשר גם להקליד תשובה למטה · ${Bidi.ltr("Esc", true)} חזרה להקלדה"
    override val showAll = "הצגת הכול"
    override val showLess = "הצגה מקוצרת"
    override fun moreLines(n: Int) = when (n) { 1 -> "עוד שורה אחת"; 2 -> "עוד שתי שורות"; else -> "עוד $n שורות" }
    override fun approvalNeeded(chat: String, what: String) = "נדרש אישור בצ'אט $chat: $what"
    override fun questionAsked(chat: String, question: String) = "שאלה בצ'אט $chat: $question"
    override val question = "שאלה"
    override val otherAnswer = "תשובה אחרת…"
    override val skip = "דילוג"
    override fun questionHint(options: Int, typed: Boolean): String {
        val keys = if (options <= 1) "תשובה במקש ${Bidi.ltr("1", true)}" else "תשובה במקשים ${Bidi.ltr("1–$options", true)}"
        return if (typed) "$keys · או הקלדה למטה" else keys
    }
    override fun limitReached(engine: String, hours: Int) = when {
        hours == 1 -> "מכסת השעה של $engine נגמרה."
        hours > 0 -> "מכסת $hours השעות של $engine נגמרה."
        else -> "המכסה של $engine נגמרה."
    }
    override fun weeklyLimitReached(engine: String) = "המכסה השבועית של $engine נגמרה."
    override fun resetsAt(time: String) = "מתאפסת ב-$time."
    override fun continueAt(time: String) = "המשך אוטומטי ב-$time"
    override val continueWhenItResets = "המשך כשהמכסה מתאפסת"
    override val yourMessageWaits = "ההודעה ממתינה"
    override fun switchTo(account: String) = "מעבר לחשבון ${Bidi.ltr(account, true)}"
    override fun useEngine(engine: String) = "שימוש ב-$engine בצ'אט הזה"
    override fun freeAt(time: String) = "פנוי ב-$time"
    override fun continuesAt(time: String) = "ההמשך ב-$time"
    override val waitsForReset = "המתנה לאיפוס המכסה"
    override val dontWait = "בלי המתנה"
    override val switching = "מעבר להמשך…"
    override val continuing = "ההמשך מתחיל…"
    override val limitUnknown = "המגבלה במצב שהגרסה הזו לא מכירה."
    override val closeLimit = "סגירה"
    override val stopNotConfirmedBody = "נשלחה עצירה, אבל Mike לא הצליח לוודא שהיא נקלטה. ייתכן שהסוכן יסיים את השלב הנוכחי."
    override val forceEnd = "סיום בכוח"
    override fun heldByStop(n: Int) = "העצירה השאירה ${messages(n)} בהמתנה. המשך ${them(n)} לפי הסדר."
    override fun heldByRestart(n: Int) = "אחרי הפעלה מחדש של Mike יש ${messages(n)} בהמתנה. המשך ${them(n)} לפי הסדר."
    override fun held(n: Int) = "${messages(n)} בהמתנה. המשך ${them(n)} לפי הסדר."
    override fun clearQuestion(n: Int) = when (n) {
        1 -> "להסיר את ההודעה שבהמתנה?"
        2 -> "להסיר את שתי ההודעות שבהמתנה?"
        else -> "להסיר את $n ההודעות שבהמתנה?"
    }
    override val remove = "הסרה"
    override val edit = "עריכה"
    override val sendNow = "שליחה עכשיו"
    override val save = "שמירה"
    override val sendNowOff = "התור הרץ לא יכול לקבל אותה עכשיו, אז היא ממתינה לתורה"
    override val queueHint = "עריכת האחרונה ${Bidi.ltr("Alt+↑", true)} · שליחה עכשיו ${Bidi.ltr("Ctrl+Enter", true)}"
    override val queuedMessage = "הודעה בתור"
    override val queuedSent = "ההודעה נשלחה"
    override fun files(n: Int) = when (n) { 1 -> "קובץ אחד"; 2 -> "שני קבצים"; else -> "$n קבצים" }
    override val effortLow = "נמוך"
    override val effortMedium = "בינוני"
    override val effortHigh = "גבוה"
    override val effortExtraHigh = "גבוה מאוד"

    private fun messages(n: Int) = when (n) { 1 -> "הודעה אחת"; 2 -> "שתי הודעות"; else -> "$n הודעות" }

    private fun them(n: Int) = if (n == 1) "מריץ אותה" else "מריץ אותן"
}
