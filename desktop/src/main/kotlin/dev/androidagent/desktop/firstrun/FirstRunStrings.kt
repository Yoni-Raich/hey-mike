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


package dev.androidagent.desktop.firstrun

import dev.androidagent.desktop.text.Bidi
import dev.androidagent.uilogic.RLM

/**
 * The texts of first run (task B10), read through `LocalStrings.current.firstRun`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 * Words the core already has (`Sign in`, `Check again`, `Continue`, `Cancel`, `General chat`) are
 * read from `core`.
 *
 * Hebrew buttons are action nouns (ruling 15), and no sentence addresses the user as a man or a
 * woman: requests are impersonal ("יש לסמן", "נכנסים"). A Hebrew sentence that starts with a Latin
 * name starts with [RLM], so it reads right to left (the phone's rule, `withRtlLines`).
 */
interface FirstRunStrings {
    // Every step
    /** The step line's name to a screen reader. */
    fun stepOf(step: Int, steps: Int): String
    val back: String
    val skipForNow: String

    // 1 Welcome (DESIGN §4.5)
    val welcomeTitle: String
    val welcomeBody: String
    val getStarted: String
    val language: String

    /** The `System` choice of the language menu, with the language the system gives now in its own name. */
    fun systemLanguage(name: String): String

    // 2 Consent
    val consentTitle: String
    val consentHint: String
    val consentRisk: String
    val consentMistakes: String
    val consentData: String
    val iAgree: String

    // 3 Engines
    val enginesTitle: String
    val enginesHint: String
    val codex: String
    val claude: String

    /** The status of an engine's runtime while it is prepared, with the share done (`38%`). */
    fun preparingRuntime(percent: String): String
    val preparingRuntimeNoShare: String
    val runtimeMissing: String
    val download: String
    val downloadAgain: String
    val enterCode: String
    val copyCode: String
    val openSignInPage: String
    val waitingForSignIn: String
    val pasteCode: String
    val codePlaceholder: String
    val vaultNote: String

    /** `Codex is ready · signed in`: [engine] is the engine's name. */
    fun readySignedIn(engine: String): String
    val signedIn: String
    val tryAgain: String
    val unknownSignIn: String
    val unknownRuntime: String
    val claudeMissing: String
    val claudeMissingNote: String
    val openInstallPage: String
    val claudeSignIn: String
    val continueReason: String

    // The tags at the end of an engine card's header
    val tagReady: String
    val tagSignedOut: String
    val tagWaiting: String
    val tagPreparing: String
    val tagFailed: String
    val tagRuntimeError: String
    val tagNotInstalled: String
    val tagUnknown: String

    // 4 First place
    val placeTitle: String
    val noEngineYet: String
    val places: String
    val recentFolders: String
    val chooseFolder: String
    val chooseFolderNote: String
    val generalChatNote: String
    val keepInTray: String
    val startWithWindows: String
    val start: String

    // Claude's sign-in in a terminal (plan 2E)
    val openTerminalToSignIn: String
    val finishInTerminal: String
    val terminalFailed: String
}

object FirstRunStringsEn : FirstRunStrings {
    override fun stepOf(step: Int, steps: Int) = "Step $step of $steps"
    override val back = "Back"
    override val skipForNow = "Skip for now"

    override val welcomeTitle = "Mike on your computer."
    override val welcomeBody = "Chats that run Codex or Claude on this PC, in your project folders, with your own subscriptions."
    override val getStarted = "Get started"
    override val language = "Language"
    override fun systemLanguage(name: String) = "System (${Bidi.auto(name, false)})"

    override val consentTitle = "Before you start"
    override val consentHint = "Tick each one to continue."
    override val consentRisk = "Mike runs commands and changes files in the folders you give it. That is a real risk."

    // DESIGN's "Steps it already took may not be undone, even when you press Stop." holds a word
    // the constraints keep to one sentence; this says the same with that sentence.
    override val consentMistakes = "Mike can make mistakes. Stop ends what comes next. Steps that already ran are not undone."
    override val consentData =
        "What you send goes to OpenAI (Codex) or Anthropic (Claude), under their terms. Hey Mike has no servers of its own."
    override val iAgree = "I agree"

    override val enginesTitle = "Connect an engine"
    override val enginesHint = "One is enough to start. You can add the other later in Settings."
    override val codex = "Codex"
    override val claude = "Claude"
    override fun preparingRuntime(percent: String) = "Preparing runtime · $percent"
    override val preparingRuntimeNoShare = "Preparing runtime"
    override val runtimeMissing = "The runtime is not downloaded yet."
    override val download = "Download"
    override val downloadAgain = "Download again"
    override val enterCode = "Enter this code on the sign-in page:"
    override val copyCode = "Copy code"
    override val openSignInPage = "Open sign-in page"
    override val waitingForSignIn = "Waiting for sign-in…"
    override val pasteCode = "Paste the code the sign-in page gives you:"
    override val codePlaceholder = "Code"
    override val vaultNote = "Mike keeps this account in its own vault. Your own Codex CLI sign-in in ~/.codex is not changed."
    override fun readySignedIn(engine: String) = "$engine is ready · signed in"
    override val signedIn = "Signed in"
    override val tryAgain = "Try again"
    override val unknownSignIn = "Mike cannot read this sign-in state."
    override val unknownRuntime = "Mike cannot read the state of this engine."
    override val claudeMissing = "Claude Code is not installed on this computer."
    override val claudeMissingNote = "Install it, then sign in inside it. Mike never reads its sign-in files."
    override val openInstallPage = "Open install page"
    override val claudeSignIn = "Sign in inside Claude Code, then check again."
    override val continueReason = "Sign in to one engine to continue."

    override val tagReady = "Ready"
    override val tagSignedOut = "Signed out"
    override val tagWaiting = "Waiting for sign-in"
    override val tagPreparing = "Preparing"
    override val tagFailed = "Sign-in failed"
    override val tagRuntimeError = "Runtime error"
    override val tagNotInstalled = "Not installed"
    override val tagUnknown = "Not known"

    override val placeTitle = "Where do you want to start?"
    override val noEngineYet = "No engine is signed in yet. You can sign in later in Settings."
    override val places = "Places"
    override val recentFolders = "Recent folders"
    override val chooseFolder = "Choose a folder…"
    override val chooseFolderNote = "Mike works on the files in it."
    override val generalChatNote = "Ask, plan, write. No folder."
    override val keepInTray = "Keep Mike in the tray when I close the window"
    override val startWithWindows = "Start Mike when I sign in to Windows"
    override val start = "Start"

    override val openTerminalToSignIn = "Open a terminal to sign in"
    override val finishInTerminal = "Finish the sign-in in the terminal. Mike checks every few seconds."
    override val terminalFailed = "Mike could not open a terminal."
}

object FirstRunStringsHe : FirstRunStrings {
    override fun stepOf(step: Int, steps: Int) = "שלב $step מתוך $steps"
    override val back = "חזרה"
    override val skipForNow = "דילוג בינתיים"

    override val welcomeTitle = "${RLM}Mike במחשב שלך."
    override val welcomeBody = "צ'אטים שמריצים את Codex או את Claude במחשב הזה, בתיקיות הפרויקטים שלך, עם המינויים שלך."
    override val getStarted = "התחלה"
    override val language = "שפה"
    override fun systemLanguage(name: String) = "לפי המערכת (${Bidi.auto(name, true)})"

    override val consentTitle = "לפני שמתחילים"
    override val consentHint = "יש לסמן כל אחד כדי להמשיך."
    override val consentRisk = "${RLM}Mike מריץ פקודות ומשנה קבצים בתיקיות שנותנים לו. זה סיכון אמיתי."
    override val consentMistakes = "${RLM}Mike יכול לטעות. עצירה מפסיקה את מה שבא אחריה. מה שכבר רץ נשאר כפי שהוא."
    override val consentData =
        "מה שנשלח עובר אל ${Bidi.ltr("OpenAI (Codex)", true)} או אל ${Bidi.ltr("Anthropic (Claude)", true)}, לפי התנאים שלהם. " +
            "ל-${Bidi.ltr("Hey Mike", true)} אין שרתים משלו."
    override val iAgree = "הסכמה"

    override val enginesTitle = "חיבור מנוע"
    override val enginesHint = "מנוע אחד מספיק כדי להתחיל. אפשר להוסיף את השני אחר כך בהגדרות."
    override val codex = "Codex"
    override val claude = "Claude"
    override fun preparingRuntime(percent: String) = "הכנת סביבת ההרצה · ${Bidi.ltr(percent, true)}"
    override val preparingRuntimeNoShare = "הכנת סביבת ההרצה"
    override val runtimeMissing = "סביבת ההרצה עדיין לא הורדה."
    override val download = "הורדה"
    override val downloadAgain = "הורדה מחדש"
    override val enterCode = "את הקוד הזה מזינים בדף הכניסה:"
    override val copyCode = "העתקת הקוד"
    override val openSignInPage = "פתיחת דף הכניסה"
    override val waitingForSignIn = "בהמתנה לכניסה…"
    override val pasteCode = "יש להדביק את הקוד שדף הכניסה נותן:"
    override val codePlaceholder = "קוד"
    override val vaultNote =
        "${RLM}Mike שומר את החשבון הזה בכספת משלו. הכניסה שלך ל-${Bidi.ltr("Codex CLI", true)} בתיקייה ${Bidi.ltr("~/.codex", true)} לא משתנה."
    override fun readySignedIn(engine: String) = "${Bidi.auto(engine, true)} מוכן · מחובר"
    override val signedIn = "מחובר"
    override val tryAgain = "ניסיון נוסף"
    override val unknownSignIn = "${RLM}Mike לא מזהה את מצב הכניסה הזה."
    override val unknownRuntime = "${RLM}Mike לא מזהה את המצב של המנוע הזה."
    override val claudeMissing = "${RLM}Claude Code לא מותקן במחשב הזה."
    override val claudeMissingNote = "אחרי ההתקנה נכנסים לחשבון בתוך Claude Code. ${RLM}Mike אף פעם לא קורא את קובצי הכניסה שלו."
    override val openInstallPage = "פתיחת דף ההתקנה"
    override val claudeSignIn = "נכנסים לחשבון בתוך Claude Code, ואז בודקים שוב."
    override val continueReason = "צריך מנוע אחד מחובר כדי להמשיך."

    override val tagReady = "מוכן"
    override val tagSignedOut = "לא מחובר"
    override val tagWaiting = "בהמתנה לכניסה"
    override val tagPreparing = "בהכנה"
    override val tagFailed = "הכניסה נכשלה"
    override val tagRuntimeError = "שגיאה בסביבת ההרצה"
    override val tagNotInstalled = "לא מותקן"
    override val tagUnknown = "לא ידוע"

    override val placeTitle = "איפה להתחיל?"
    override val noEngineYet = "עדיין אין מנוע מחובר. אפשר להתחבר אחר כך בהגדרות."
    override val places = "מקומות"
    override val recentFolders = "תיקיות אחרונות"
    override val chooseFolder = "בחירת תיקייה…"
    override val chooseFolderNote = "${RLM}Mike עובד על הקבצים שבה."
    override val generalChatNote = "שאלות, תכנון, כתיבה. בלי תיקייה."
    override val keepInTray = "להשאיר את Mike במגש כשסוגרים את החלון"
    override val startWithWindows = "להפעיל את Mike בכניסה ל-Windows"
    override val start = "התחלה"

    override val openTerminalToSignIn = "פתיחת מסוף להתחברות"
    override val finishInTerminal = "יש להשלים את ההתחברות במסוף. Mike בודק כל כמה שניות."
    override val terminalFailed = "${RLM}Mike לא הצליח לפתוח מסוף."
}
