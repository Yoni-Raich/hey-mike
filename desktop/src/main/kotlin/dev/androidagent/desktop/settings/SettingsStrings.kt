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


package dev.androidagent.desktop.settings

import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.firstrun.FirstRunStringsEn
import dev.androidagent.desktop.firstrun.FirstRunStringsHe
import dev.androidagent.desktop.messages.MessagesStringsEn
import dev.androidagent.desktop.messages.MessagesStringsHe
import dev.androidagent.desktop.text.Bidi

/**
 * The texts of Settings (task B11), read through `LocalStrings.current.settings`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 * Values from the node (a version, a label, a key) come in as arguments; the Hebrew texts isolate
 * them left to right with `Bidi.ltr`.
 */
interface SettingsStrings {
    // The frame.
    val back: String
    val pages: String
    val general: String
    val chats: String
    val engines: String
    val memory: String
    val usage: String
    val keyboard: String
    val devices: String
    val privacy: String
    val about: String
    val advanced: String

    // General.
    val language: String
    val languageNote: String
    val followSystem: String
    val theme: String
    val themeNote: String
    val dark: String
    val light: String
    val textSize: String
    fun textSizeNote(zoomIn: String, zoomOut: String): String
    fun percent(n: Int): String
    val messageSize: String
    val closeButton: String
    val closeButtonNote: String
    val keepInTray: String
    val startWithWindows: String
    val startWithWindowsNote: String
    val notifications: String
    val notificationsNote: String
    val needsYouNote: String
    val finished: String

    // Chats.
    val whileWorking: String
    val enterDoes: String
    val enterDoesNote: String
    val steersRunningTurn: String
    val queuesNextTurn: String
    val sendWith: String
    val sendWithNote: String
    val showWork: String
    val showWorkNote: String
    val allSteps: String
    val summary: String
    val answersOnly: String
    val defaultPermission: String
    val defaultPermissionNote: String

    // Engines and accounts.
    val defaultEngine: String
    val defaultEngineNote: String
    val codex: String
    val claude: String
    fun codexRuntime(version: String): String
    fun claudeVersion(version: String): String
    fun preparing(percent: Int): String
    val preparingNoProgress: String
    val codexMissing: String
    val claudeMissing: String
    val runtimeUnknown: String
    val downloadRuntime: String
    val downloadAgain: String
    fun signedInAs(label: String): String
    val signedOut: String
    val signingIn: String
    fun signInCode(code: String): String
    val signInFailed: String
    val signInUnknown: String
    val signOut: String
    val codexNote: String
    val claudeNote: String
    val accounts: String
    val active: String
    val switchAccount: String
    val remove: String
    val addAccount: String
    val noAccounts: String
    fun resetsBanked(n: Int): String
    fun defaultModel(engine: String): String
    val defaultModelNote: String
    val engineDefault: String
    val effort: String
    val modelDefaultEffort: String
    val effortLow: String
    val effortMedium: String
    val effortHigh: String
    val effortExtraHigh: String
    val longContext: String
    val longContextNote: String
    fun signOutTitle(engine: String): String
    val signOutBody: String
    fun removeAccountTitle(label: String): String
    val removeAccountBody: String

    // Memory.
    val useMemory: String
    val useMemoryNote: String
    val autoLearn: String
    val autoLearnNote: String
    val nightlyReview: String
    val off: String
    fun nextReview(time: String): String
    val profile: String
    val profileEmpty: String
    val profileLoading: String
    val save: String
    val reviewNow: String
    val memoryBusy: String
    val clearMemory: String
    val clearMemoryTitle: String
    val clearMemoryBody: String
    val backups: String
    val noBackups: String
    fun backupSaved(time: String): String
    val restore: String
    val restoreTitle: String
    val restoreBody: String

    // Usage.
    val usageNote: String
    fun hours(n: Int): String
    val day: String
    val week: String
    fun left(percent: Int): String
    fun resets(time: String): String
    val unknownUse: String
    fun readAt(time: String): String
    val notReadYet: String
    val noUsage: String
    val refresh: String

    // Keyboard.
    val keyboardNote: String
    val searchKeys: String
    val resetAll: String
    val reset: String
    val pressKeys: String
    fun chordInUse(chord: String, command: String): String
    val noKeyMatches: String
    val scopeGlobal: String
    val scopePane: String
    val scopeComposer: String
    val scopeMessages: String
    val scopeCard: String
    val scopeList: String

    /** The name of every `Command`, in the order of `Command.entries`. */
    val commandNames: List<String>

    // Devices.
    val thisComputer: String
    val nodeNameLabel: String
    val nodeId: String
    val otherDevices: String
    val noDevices: String
    val pairedNote: String
    val reachable: String
    val notReachable: String
    val kindPhone: String
    val kindComputer: String
    val kindServer: String
    val kindUnknown: String

    // Privacy.
    val agreement: String
    val consentStatements: List<String>
    fun acceptedOn(date: String): String
    fun textVersion(n: Int): String
    val notAccepted: String
    val withdrawConsent: String
    val withdrawTitle: String
    val withdrawBody: String
    val storedWhere: String
    val storedNotes: List<String>

    // About and updates.
    val version: String
    val updates: String
    val updateIdle: String
    val checkForUpdates: String
    val updateChecking: String
    fun updateAvailable(version: String): String
    val updateAvailableAny: String
    val download: String
    fun downloading(version: String, percent: Int): String
    val downloadingAny: String
    fun updateReady(version: String): String
    val updateReadyAny: String
    val restartToUpdate: String
    val updateFailed: String
    val tryAgain: String
    val releaseNotes: String
    val notices: String
    fun noticesNote(file: String): String
    val fonts: String
    val libraries: String

    // Engines: Claude's sign-in in a terminal (plan 2E), first run's words.
    val openTerminalToSignIn: String
    val finishInTerminal: String
    val terminalFailed: String

    // Advanced (plan 2E).
    val logsTitle: String
    val openFolder: String
    val diagnosticsTitle: String
    val diagnosticsNote: String
    val makeDiagnostics: String
    fun diagnosticsSaved(path: String): String
    val diagnosticsFailed: String
    val showInFolder: String
    val firstRunSteps: String
    val showAgain: String
}

/** The name of [command] in [this] language. */
fun SettingsStrings.commandName(command: Command): String = commandNames[command.ordinal]

object SettingsStringsEn : SettingsStrings {
    override val back = "Back to chats"
    override val pages = "Settings pages"
    override val general = "General"
    override val chats = "Chats"
    override val engines = "Engines and accounts"
    override val memory = "Memory"
    override val usage = "Usage"
    override val keyboard = "Keyboard"
    override val devices = "Devices"
    override val privacy = "Privacy"
    override val about = "About and updates"
    override val advanced = "Advanced"

    override val language = "Language"
    override val languageNote = "The whole window mirrors for Hebrew. Messages always follow their own text."
    override val followSystem = "System"
    override val theme = "Theme"
    override val themeNote = "Follows Windows unless you choose."
    override val dark = "Dark"
    override val light = "Light"
    override val textSize = "Text size"
    override fun textSizeNote(zoomIn: String, zoomOut: String) = "The whole window. $zoomIn and $zoomOut change it too."
    override fun percent(n: Int) = "$n%"
    override val messageSize = "Message text size"
    override val closeButton = "Close button"
    override val closeButtonNote = "Chats keep running while the window is closed."
    override val keepInTray = "Keep in tray"
    override val startWithWindows = "Start with Windows"
    override val startWithWindowsNote = "Useful once a phone is paired."
    override val notifications = "Notifications"
    override val notificationsNote = "Only when Mike is not in front"
    override val needsYouNote = "Approvals, questions, usage limits."
    override val finished = "Finished"

    override val whileWorking = "While a chat works"
    override val enterDoes = "Enter…"
    override val enterDoesNote = "Ctrl+Enter always does the other one."
    override val steersRunningTurn = "Steers the running turn"
    override val queuesNextTurn = "Queues the next turn"
    override val sendWith = "Send with"
    override val sendWithNote = "The other key makes a new line."
    override val showWork = "Show work"
    override val showWorkNote = "Approvals, questions and errors always show."
    override val allSteps = "All steps"
    override val summary = "Summary"
    override val answersOnly = "Answers only"
    override val defaultPermission = "Default permission for new chats"
    override val defaultPermissionNote = "Each chat can change its own."

    override val defaultEngine = "Default engine for new chats"
    override val defaultEngineNote = "Each chat keeps the engine it was started with until you change it."
    override val codex = "Codex"
    override val claude = "Claude"
    override fun codexRuntime(version: String) = "Runtime $version · sha256 verified"
    override fun claudeVersion(version: String) = "Claude Code $version"
    override fun preparing(percent: Int) = "Preparing · $percent%"
    override val preparingNoProgress = "Preparing…"
    override val codexMissing = "The Codex runtime is not on this computer yet."
    override val claudeMissing = "Claude Code is not installed on this computer."
    override val runtimeUnknown = "Mike does not know this state of the engine."
    override val downloadRuntime = "Download runtime"
    override val downloadAgain = "Download again"
    override fun signedInAs(label: String) = "Signed in · $label"
    override val signedOut = "Signed out"
    override val signingIn = "Signing in…"
    override fun signInCode(code: String) = "Code $code"
    override val signInFailed = "The sign-in did not finish."
    override val signInUnknown = "Sign-in not known yet"
    override val signOut = "Sign out"
    override val codexNote = "Your own Codex CLI sign-in is not used or changed."
    override val claudeNote = "Mike runs your own Claude Code and never reads its sign-in files."
    override val accounts = "Accounts in Mike's vault"
    override val active = "Active"
    override val switchAccount = "Switch"
    override val remove = "Remove"
    override val addAccount = "Add account"
    override val noAccounts = "No Codex account yet."
    override fun resetsBanked(n: Int) = if (n == 1) "1 reset banked" else "$n resets banked"
    override fun defaultModel(engine: String) = "$engine default model"
    override val defaultModelNote = "Used for new chats; each chat keeps its own pick."
    override val engineDefault = "Engine default"
    override val effort = "Effort"
    override val modelDefaultEffort = "Model default"
    override val effortLow = "Low"
    override val effortMedium = "Medium"
    override val effortHigh = "High"
    override val effortExtraHigh = "Extra High"
    override val longContext = "Long context"
    override val longContextNote = "For the models that have it."
    override fun signOutTitle(engine: String) = "Sign out of $engine?"
    override val signOutBody = "Chats on this engine wait until it is signed in again."
    override fun removeAccountTitle(label: String) = "Remove $label?"
    override val removeAccountBody = "Mike forgets this sign-in. You can add the account again later."

    override val useMemory = "Use memory"
    override val useMemoryNote = "Mike keeps a short profile of what it should remember about you."
    override val autoLearn = "Learn from chats"
    override val autoLearnNote = "Mike adds to the profile on its own."
    override val nightlyReview = "Nightly review"
    override val off = "Off"
    override fun nextReview(time: String) = "Next review $time"
    override val profile = "Profile"
    override val profileEmpty = "Nothing in the profile yet."
    override val profileLoading = "Reading the profile…"
    override val save = "Save"
    override val reviewNow = "Review now"
    override val memoryBusy = "Memory is being updated…"
    override val clearMemory = "Clear memory"
    override val clearMemoryTitle = "Clear memory?"
    override val clearMemoryBody = "The profile becomes empty."
    override val backups = "Backups"
    override val noBackups = "No backups yet."
    override fun backupSaved(time: String) = "Saved $time"
    override val restore = "Restore"
    override val restoreTitle = "Restore this backup?"
    override val restoreBody = "It takes the place of the profile you have now."

    override val usageNote = "Per engine, as the engine reports it."
    override fun hours(n: Int) = if (n == 1) "1 hour" else "$n hours"
    override val day = "Day"
    override val week = "Week"
    override fun left(percent: Int) = "$percent% left"
    override fun resets(time: String) = "resets $time"
    override val unknownUse = "Not known"
    override fun readAt(time: String) = "Read at $time"
    override val notReadYet = "Not read yet."
    override val noUsage = "The engine gave no usage windows."
    override val refresh = "Refresh"

    override val keyboardNote = "Click a key to change it. Esc keeps it as it was."
    override val searchKeys = "Search keys"
    override val resetAll = "Reset all"
    override val reset = "Reset"
    override val pressKeys = "Press keys…"
    override fun chordInUse(chord: String, command: String) = "$chord is used by $command."
    override val noKeyMatches = "No key matches."
    override val scopeGlobal = "Everywhere"
    override val scopePane = "Chat pane"
    override val scopeComposer = "Message field"
    override val scopeMessages = "Messages"
    override val scopeCard = "Approval and question cards"
    override val scopeList = "Chat list"
    override val commandNames: List<String> = Command.entries.map(::englishName)

    override val thisComputer = "This computer"
    override val nodeNameLabel = "Name other devices will see"
    override val nodeId = "Node id"
    override val otherDevices = "Other devices"
    override val noDevices = "No other devices yet"
    override val pairedNote = "Paired phones will be listed here, with what each may do on this computer."
    override val reachable = "Reachable"
    override val notReachable = "Not reachable"
    override val kindPhone = "Phone"
    override val kindComputer = "Computer"
    override val kindServer = "Server"
    override val kindUnknown = "Device"

    override val agreement = "What you agreed to"
    override val consentStatements = listOf(
        "Mike runs commands and changes files in the folders you give it. That is a real risk.",
        "Mike can make mistakes. Stop keeps what is next from running. Steps that already ran are not undone.",
        "What you send goes to OpenAI (Codex) or Anthropic (Claude), under their terms. Hey Mike has no servers of its own.",
    )
    override fun acceptedOn(date: String) = "Accepted $date"
    override fun textVersion(n: Int) = "Text version $n"
    override val notAccepted = "Not accepted."
    override val withdrawConsent = "Withdraw consent"
    override val withdrawTitle = "Withdraw consent?"
    override val withdrawBody = "Mike shows the first steps again before anything else. Your chats stay on this computer."
    override val storedWhere = "What is stored where"
    override val storedNotes = listOf(
        "Chats, drafts and settings: in Mike's folder on this computer.",
        "Codex accounts: in Mike's own vault on this computer. Your own Codex sign-in is not changed.",
        "Claude: Claude Code keeps its own sign-in. Mike never reads it.",
    )

    override val version = "Version"
    override val updates = "Updates"
    override val updateIdle = "No update is waiting."
    override val checkForUpdates = "Check for updates"
    override val updateChecking = "Checking for updates…"
    override fun updateAvailable(version: String) = "Version $version is available."
    override val updateAvailableAny = "An update is available."
    override val download = "Download"
    override fun downloading(version: String, percent: Int) = "Downloading version $version · $percent%"
    override val downloadingAny = "Downloading the update…"
    override fun updateReady(version: String) = "Version $version is ready to install."
    override val updateReadyAny = "The update is ready to install."
    override val restartToUpdate = "Restart to update"
    override val updateFailed = "The update did not finish."
    override val tryAgain = "Try again"
    override val releaseNotes = "Release notes"
    override val notices = "Third-party notices"
    override fun noticesNote(file: String) = "The full texts are in $file."
    override val fonts = "Fonts"
    override val libraries = "Libraries"

    override val openTerminalToSignIn get() = FirstRunStringsEn.openTerminalToSignIn
    override val finishInTerminal get() = FirstRunStringsEn.finishInTerminal
    override val terminalFailed get() = FirstRunStringsEn.terminalFailed

    override val logsTitle = "Logs"
    override val openFolder = "Open folder"
    override val diagnosticsTitle = "Diagnostics file"
    override val diagnosticsNote = "A file with Mike's logs and versions, for a bug report. It holds no chat text and no sign-in details."
    override val makeDiagnostics = "Make the file"
    override fun diagnosticsSaved(path: String) = "Saved: ${Bidi.ltr(path, rtl = false)}"
    override val diagnosticsFailed = "Mike could not make the file."
    override val showInFolder get() = MessagesStringsEn.showInFolder
    override val firstRunSteps = "First-run steps"
    override val showAgain = "Show again"
}

object SettingsStringsHe : SettingsStrings {
    private fun ltr(text: String) = Bidi.ltr(text, rtl = true)

    // A sentence that starts with a Latin name starts with RLM, so it reads right to left (DESIGN §5.10).

    override val back = "חזרה לצ'אטים"
    override val pages = "דפי ההגדרות"
    override val general = "כללי"
    override val chats = "צ'אטים"
    override val engines = "מנועים וחשבונות"
    override val memory = "זיכרון"
    override val usage = "שימוש"
    override val keyboard = "מקלדת"
    override val devices = "מכשירים"
    override val privacy = "פרטיות"
    override val about = "אודות ועדכונים"
    override val advanced = "מתקדם"

    override val language = "שפה"
    override val languageNote = "בעברית כל החלון מתהפך. הודעות תמיד הולכות לפי הטקסט שלהן."
    override val followSystem = "לפי המערכת"
    override val theme = "ערכת צבעים"
    override val themeNote = "לפי Windows, אלא אם בוחרים אחרת."
    override val dark = "כהה"
    override val light = "בהירה"
    override val textSize = "גודל הטקסט"
    override fun textSizeNote(zoomIn: String, zoomOut: String) = "כל החלון. גם ${ltr(zoomIn)} ו־${ltr(zoomOut)} משנים אותו."
    override fun percent(n: Int) = "$n%"
    override val messageSize = "גודל הטקסט בהודעות"
    override val closeButton = "כפתור הסגירה"
    override val closeButtonNote = "הצ'אטים ממשיכים לרוץ כשהחלון סגור."
    override val keepInTray = "השארה במגש"
    override val startWithWindows = "הפעלה עם Windows"
    override val startWithWindowsNote = "שימושי כשיש טלפון מצומד."
    override val notifications = "התראות"
    override val notificationsNote = "רק כש־Mike לא בחזית"
    override val needsYouNote = "אישורים, שאלות, מגבלות שימוש."
    override val finished = "הסתיים"

    override val whileWorking = "בזמן שצ'אט עובד"
    override val enterDoes = "מקש ${ltr("Enter")}…"
    override val enterDoesNote = "${ltr("Ctrl+Enter")} עושה תמיד את הפעולה השנייה."
    override val steersRunningTurn = "מכוון את הריצה הנוכחית"
    override val queuesNextTurn = "מכניס לתור לריצה הבאה"
    override val sendWith = "שליחה עם"
    override val sendWithNote = "המקש השני פותח שורה חדשה."
    override val showWork = "הצגת העבודה"
    override val showWorkNote = "אישורים, שאלות ושגיאות מוצגים תמיד."
    override val allSteps = "כל השלבים"
    override val summary = "סיכום"
    override val answersOnly = "רק תשובות"
    override val defaultPermission = "הרשאת ברירת המחדל לצ'אטים חדשים"
    override val defaultPermissionNote = "כל צ'אט יכול לשנות את שלו."

    override val defaultEngine = "מנוע ברירת המחדל לצ'אטים חדשים"
    override val defaultEngineNote = "כל צ'אט נשאר עם המנוע שבו התחיל, עד שמחליפים אותו."
    override val codex = "Codex"
    override val claude = "Claude"
    override fun codexRuntime(version: String) = "זמן ריצה ${ltr(version)} · ${ltr("sha256")} נבדק"
    override fun claudeVersion(version: String) = "\u200FClaude Code ${ltr(version)}"
    override fun preparing(percent: Int) = "בהכנה · $percent%"
    override val preparingNoProgress = "בהכנה…"
    override val codexMissing = "זמן הריצה של Codex עוד לא נמצא במחשב הזה."
    override val claudeMissing = "\u200FClaude Code לא מותקן במחשב הזה."
    override val runtimeUnknown = "\u200FMike לא מכיר את המצב הזה של המנוע."
    override val downloadRuntime = "הורדת זמן הריצה"
    override val downloadAgain = "הורדה חוזרת"
    override fun signedInAs(label: String) = "מחובר · ${ltr(label)}"
    override val signedOut = "לא מחובר"
    override val signingIn = "מתחבר…"
    override fun signInCode(code: String) = "קוד ${ltr(code)}"
    override val signInFailed = "ההתחברות לא הושלמה."
    override val signInUnknown = "מצב ההתחברות עוד לא ידוע"
    override val signOut = "התנתקות"
    override val codexNote = "ההתחברות שלך ב־${ltr("Codex CLI")} לא בשימוש ולא משתנה."
    override val claudeNote = "\u200FMike מפעיל את Claude Code שלך ואף פעם לא קורא את קובצי ההתחברות שלו."
    override val accounts = "חשבונות בכספת של Mike"
    override val active = "פעיל"
    override val switchAccount = "מעבר"
    override val remove = "הסרה"
    override val addAccount = "הוספת חשבון"
    override val noAccounts = "עוד אין חשבון Codex."
    override fun resetsBanked(n: Int) = if (n == 1) "איפוס אחד שמור" else "$n איפוסים שמורים"
    override fun defaultModel(engine: String) = "מודל ברירת המחדל של $engine"
    override val defaultModelNote = "לצ'אטים חדשים; כל צ'אט שומר על הבחירה שלו."
    override val engineDefault = "ברירת המחדל של המנוע"
    override val effort = "מאמץ"
    override val modelDefaultEffort = "ברירת המחדל של המודל"
    override val effortLow = "נמוך"
    override val effortMedium = "בינוני"
    override val effortHigh = "גבוה"
    override val effortExtraHigh = "גבוה מאוד"
    override val longContext = "הקשר ארוך"
    override val longContextNote = "למודלים שתומכים בזה."
    override fun signOutTitle(engine: String) = "להתנתק מ־$engine?"
    override val signOutBody = "צ'אטים על המנוע הזה ימתינו עד להתחברות מחדש."
    override fun removeAccountTitle(label: String) = "להסיר את ${ltr(label)}?"
    override val removeAccountBody = "\u200FMike ישכח את ההתחברות הזאת. אפשר להוסיף את החשבון שוב בהמשך."

    override val useMemory = "שימוש בזיכרון"
    override val useMemoryNote = "\u200FMike שומר פרופיל קצר של מה שכדאי לו לזכור עליך."
    override val autoLearn = "למידה מהצ'אטים"
    override val autoLearnNote = "\u200FMike מוסיף לפרופיל בעצמו."
    override val nightlyReview = "סקירה לילית"
    override val off = "כבוי"
    override fun nextReview(time: String) = "הסקירה הבאה ${ltr(time)}"
    override val profile = "פרופיל"
    override val profileEmpty = "הפרופיל עוד ריק."
    override val profileLoading = "קורא את הפרופיל…"
    override val save = "שמירה"
    override val reviewNow = "סקירה עכשיו"
    override val memoryBusy = "הזיכרון מתעדכן…"
    override val clearMemory = "מחיקת הזיכרון"
    override val clearMemoryTitle = "למחוק את הזיכרון?"
    override val clearMemoryBody = "הפרופיל יתרוקן."
    override val backups = "גיבויים"
    override val noBackups = "עוד אין גיבויים."
    override fun backupSaved(time: String) = "נשמר ${ltr(time)}"
    override val restore = "שחזור"
    override val restoreTitle = "לשחזר את הגיבוי הזה?"
    override val restoreBody = "הוא יבוא במקום הפרופיל הנוכחי."

    override val usageNote = "לפי מנוע, כפי שהמנוע מדווח."
    override fun hours(n: Int) = when (n) { 1 -> "שעה אחת"; 2 -> "שעתיים"; else -> "$n שעות" }
    override val day = "יום"
    override val week = "שבוע"
    override fun left(percent: Int) = "נשארו $percent%"
    override fun resets(time: String) = "מתאפס ב־${ltr(time)}"
    override val unknownUse = "לא ידוע"
    override fun readAt(time: String) = "נקרא ב־${ltr(time)}"
    override val notReadYet = "עוד לא נקרא."
    override val noUsage = "המנוע לא מסר נתוני שימוש."
    override val refresh = "רענון"

    override val keyboardNote = "לחיצה על מקש משנה אותו. ${ltr("Esc")} משאיר אותו כפי שהיה."
    override val searchKeys = "חיפוש מקשים"
    override val resetAll = "איפוס הכול"
    override val reset = "איפוס"
    override val pressKeys = "ממתין למקשים…"
    override fun chordInUse(chord: String, command: String) = "${ltr(chord)} כבר בשימוש: $command."
    override val noKeyMatches = "אין מקש מתאים."
    override val scopeGlobal = "בכל מקום"
    override val scopePane = "חלונית הצ'אט"
    override val scopeComposer = "שדה ההודעה"
    override val scopeMessages = "הודעות"
    override val scopeCard = "כרטיסי אישור ושאלה"
    override val scopeList = "רשימת הצ'אטים"
    override val commandNames: List<String> = Command.entries.map(::hebrewName)

    override val thisComputer = "המחשב הזה"
    override val nodeNameLabel = "השם שמכשירים אחרים יראו"
    override val nodeId = "מזהה הצומת"
    override val otherDevices = "מכשירים אחרים"
    override val noDevices = "עוד אין מכשירים אחרים"
    override val pairedNote = "טלפונים מצומדים יופיעו כאן, עם מה שכל אחד מהם רשאי לעשות במחשב הזה."
    override val reachable = "זמין"
    override val notReachable = "לא זמין"
    override val kindPhone = "טלפון"
    override val kindComputer = "מחשב"
    override val kindServer = "שרת"
    override val kindUnknown = "מכשיר"

    override val agreement = "ההסכמה"
    override val consentStatements = listOf(
        "\u200FMike מריץ פקודות ומשנה קבצים בתיקיות שנותנים לו. זה סיכון אמיתי.",
        "\u200FMike יכול לטעות. עצירה מונעת את מה שעוד לא רץ. מה שכבר רץ נשאר כפי שהוא.",
        "מה שנשלח עובר ל־OpenAI (Codex) או ל־Anthropic (Claude), לפי התנאים שלהן. ל־Mike אין שרתים משלו.",
    )
    override fun acceptedOn(date: String) = "התקבלה ${ltr(date)}"
    override fun textVersion(n: Int) = "גרסת הנוסח $n"
    override val notAccepted = "לא התקבלה."
    override val withdrawConsent = "ביטול ההסכמה"
    override val withdrawTitle = "לבטל את ההסכמה?"
    override val withdrawBody = "\u200FMike יציג שוב את שלבי ההתחלה לפני כל דבר אחר. הצ'אטים נשארים במחשב הזה."
    override val storedWhere = "מה נשמר ואיפה"
    override val storedNotes = listOf(
        "צ'אטים, טיוטות והגדרות: בתיקייה של Mike במחשב הזה.",
        "חשבונות Codex: בכספת של Mike במחשב הזה. ההתחברות שלך ל־Codex לא משתנה.",
        "\u200FClaude: ההתחברות נשמרת ב־Claude Code, ו־Mike אף פעם לא קורא אותה.",
    )

    override val version = "גרסה"
    override val updates = "עדכונים"
    override val updateIdle = "אין עדכון שממתין."
    override val checkForUpdates = "בדיקת עדכונים"
    override val updateChecking = "בודק אם יש עדכונים…"
    override fun updateAvailable(version: String) = "גרסה ${ltr(version)} זמינה."
    override val updateAvailableAny = "יש עדכון זמין."
    override val download = "הורדה"
    override fun downloading(version: String, percent: Int) = "מוריד את גרסה ${ltr(version)} · $percent%"
    override val downloadingAny = "מוריד את העדכון…"
    override fun updateReady(version: String) = "גרסה ${ltr(version)} מוכנה להתקנה."
    override val updateReadyAny = "העדכון מוכן להתקנה."
    override val restartToUpdate = "הפעלה מחדש לעדכון"
    override val updateFailed = "העדכון לא הושלם."
    override val tryAgain = "ניסיון נוסף"
    override val releaseNotes = "מה חדש"
    override val notices = "הודעות צד שלישי"
    override fun noticesNote(file: String) = "הנוסח המלא נמצא ב־${ltr(file)}."
    override val fonts = "גופנים"
    override val libraries = "ספריות"

    override val openTerminalToSignIn get() = FirstRunStringsHe.openTerminalToSignIn
    override val finishInTerminal get() = FirstRunStringsHe.finishInTerminal
    override val terminalFailed get() = FirstRunStringsHe.terminalFailed

    override val logsTitle = "יומנים"
    override val openFolder = "פתיחת התיקייה"
    override val diagnosticsTitle = "קובץ אבחון"
    override val diagnosticsNote = "קובץ עם היומנים והגרסאות של Mike, לדיווח על תקלה. אין בו תוכן צ'אטים ולא פרטי התחברות."
    override val makeDiagnostics = "יצירת הקובץ"
    override fun diagnosticsSaved(path: String) = "נשמר: ${ltr(path)}"
    override val diagnosticsFailed = "\u200FMike לא הצליח ליצור את הקובץ."
    override val showInFolder get() = MessagesStringsHe.showInFolder
    override val firstRunSteps = "שלבי הפתיחה"
    override val showAgain = "הצגה מחדש"
}

private fun englishName(command: Command): String = when (command) {
    Command.PALETTE -> "Command palette"
    Command.NEW_CHAT -> "New chat"
    Command.NEW_CHAT_HERE -> "New chat in this chat's folder"
    Command.NEW_CHAT_IN_FOLDER -> "New chat in a folder"
    Command.GO_TO_WAITING -> "Go to the oldest waiting chat"
    Command.NEXT_CHAT -> "Next chat"
    Command.PREVIOUS_CHAT -> "Previous chat"
    Command.RECENT_NEXT -> "Recent chats"
    Command.RECENT_PREVIOUS -> "Recent chats, back"
    Command.OPEN_CHAT_1, Command.OPEN_CHAT_2, Command.OPEN_CHAT_3, Command.OPEN_CHAT_4, Command.OPEN_CHAT_5,
    Command.OPEN_CHAT_6, Command.OPEN_CHAT_7, Command.OPEN_CHAT_8, Command.OPEN_CHAT_9,
    -> "Open chat ${Command.openChat.indexOf(command) + 1} of the list"
    Command.TOGGLE_LIST -> "Show or hide the chat list"
    Command.TOGGLE_SIDE -> "Show or hide the side area"
    Command.SIDE_ACTIVITY -> "Side area: Activity"
    Command.SIDE_FILES -> "Side area: Files"
    Command.SIDE_DETAILS -> "Side area: Details"
    Command.OPEN_IN_NEW_PANE -> "Open a chat in a new pane"
    Command.CLOSE_PANE -> "Close the pane"
    Command.FOCUS_NEXT_REGION -> "Next region"
    Command.FOCUS_PREVIOUS_REGION -> "Previous region"
    Command.STOP_ALL -> "Stop all working chats"
    Command.SETTINGS -> "Settings"
    Command.KEY_MAP -> "Keyboard map"
    Command.KEY_MAP_ALT -> "Keyboard map, second key"
    Command.ZOOM_IN -> "Zoom in"
    Command.ZOOM_OUT -> "Zoom out"
    Command.ZOOM_RESET -> "Reset zoom"
    Command.QUIT -> "Quit"
    Command.FOCUS_COMPOSER -> "Focus the composer"
    Command.STOP_CHAT -> "Stop this chat"
    Command.MODEL_MENU -> "Model, effort and engine"
    Command.PLAN_MODE -> "Plan mode on or off"
    Command.ATTACH_FILES -> "Attach files"
    Command.FIND -> "Find in chat"
    Command.FIND_NEXT -> "Next match"
    Command.FIND_PREVIOUS -> "Previous match"
    Command.RENAME_CHAT -> "Rename chat"
    Command.COPY_LAST_REPLY -> "Copy the last reply"
    Command.SEND -> "Send"
    Command.SEND_OTHER -> "Send the other way"
    Command.EDIT_LAST_QUEUED -> "Edit the last queued message"
    Command.RECALL_LAST -> "Bring back your last message"
    Command.STOP_BY_ESCAPE -> "Stop with Esc twice"
    Command.SLASH_MENU -> "Skills and commands"
    Command.SCROLL_TOP -> "To the top"
    Command.SCROLL_LATEST -> "To the latest"
    Command.TOGGLE_GROUP -> "Expand or collapse steps"
    Command.ALLOW -> "Allow"
    Command.DENY -> "Deny"
    Command.ALLOW_FOR_CHAT -> "Allow for this chat"
    Command.OPTION_1, Command.OPTION_2, Command.OPTION_3, Command.OPTION_4, Command.OPTION_5,
    Command.OPTION_6, Command.OPTION_7, Command.OPTION_8, Command.OPTION_9,
    -> "Answer ${Command.options.indexOf(command) + 1}"
    Command.OTHER_ANSWER -> "Other answer"
    Command.SKIP -> "Skip the question"
    Command.CARD_BACK -> "Back to typing"
    Command.LIST_UP -> "Up"
    Command.LIST_DOWN -> "Down"
    Command.LIST_FIRST -> "First chat"
    Command.LIST_LAST -> "Last chat"
    Command.LIST_OPEN -> "Open"
    Command.LIST_OPEN_NEW_PANE -> "Open in new pane"
    Command.LIST_RENAME -> "Rename"
    Command.LIST_PIN -> "Pin or unpin"
    Command.LIST_MARK_UNREAD -> "Mark unread"
    Command.LIST_DELETE -> "Delete"
    Command.LIST_MENU -> "Context menu"
    Command.LIST_MENU_KEY -> "Context menu, Menu key"
    Command.LIST_EXPAND -> "Show helpers"
    Command.LIST_COLLAPSE -> "Hide helpers"
}

private fun hebrewName(command: Command): String = when (command) {
    Command.PALETTE -> "לוח הפקודות"
    Command.NEW_CHAT -> "צ'אט חדש"
    Command.NEW_CHAT_HERE -> "צ'אט חדש בתיקייה של הצ'אט הזה"
    Command.NEW_CHAT_IN_FOLDER -> "צ'אט חדש בתיקייה"
    Command.GO_TO_WAITING -> "מעבר לצ'אט שממתין הכי הרבה זמן"
    Command.NEXT_CHAT -> "הצ'אט הבא"
    Command.PREVIOUS_CHAT -> "הצ'אט הקודם"
    Command.RECENT_NEXT -> "צ'אטים אחרונים"
    Command.RECENT_PREVIOUS -> "צ'אטים אחרונים, אחורה"
    Command.OPEN_CHAT_1, Command.OPEN_CHAT_2, Command.OPEN_CHAT_3, Command.OPEN_CHAT_4, Command.OPEN_CHAT_5,
    Command.OPEN_CHAT_6, Command.OPEN_CHAT_7, Command.OPEN_CHAT_8, Command.OPEN_CHAT_9,
    -> "פתיחת צ'אט ${Command.openChat.indexOf(command) + 1} ברשימה"
    Command.TOGGLE_LIST -> "הצגה או הסתרה של רשימת הצ'אטים"
    Command.TOGGLE_SIDE -> "הצגה או הסתרה של האזור הצדדי"
    Command.SIDE_ACTIVITY -> "אזור צדדי: פעילות"
    Command.SIDE_FILES -> "אזור צדדי: קבצים"
    Command.SIDE_DETAILS -> "אזור צדדי: פרטים"
    Command.OPEN_IN_NEW_PANE -> "פתיחת צ'אט בחלונית חדשה"
    Command.CLOSE_PANE -> "סגירת החלונית"
    Command.FOCUS_NEXT_REGION -> "האזור הבא"
    Command.FOCUS_PREVIOUS_REGION -> "האזור הקודם"
    Command.STOP_ALL -> "עצירת כל הצ'אטים שעובדים"
    Command.SETTINGS -> "הגדרות"
    Command.KEY_MAP -> "מפת המקשים"
    Command.KEY_MAP_ALT -> "מפת המקשים, מקש נוסף"
    Command.ZOOM_IN -> "הגדלה"
    Command.ZOOM_OUT -> "הקטנה"
    Command.ZOOM_RESET -> "גודל רגיל"
    Command.QUIT -> "יציאה"
    Command.FOCUS_COMPOSER -> "מעבר לשדה ההודעה"
    Command.STOP_CHAT -> "עצירת הצ'אט הזה"
    Command.MODEL_MENU -> "מודל, מאמץ ומנוע"
    Command.PLAN_MODE -> "הפעלה או כיבוי של מצב תכנון"
    Command.ATTACH_FILES -> "צירוף קבצים"
    Command.FIND -> "חיפוש בצ'אט"
    Command.FIND_NEXT -> "ההתאמה הבאה"
    Command.FIND_PREVIOUS -> "ההתאמה הקודמת"
    Command.RENAME_CHAT -> "שינוי שם הצ'אט"
    Command.COPY_LAST_REPLY -> "העתקת התשובה האחרונה"
    Command.SEND -> "שליחה"
    Command.SEND_OTHER -> "שליחה בדרך השנייה"
    Command.EDIT_LAST_QUEUED -> "עריכת ההודעה האחרונה בתור"
    Command.RECALL_LAST -> "ההודעה האחרונה שלך בחזרה לשדה"
    Command.STOP_BY_ESCAPE -> "עצירה בשתי לחיצות ${Bidi.ltr("Esc", rtl = true)}"
    Command.SLASH_MENU -> "מיומנויות ופקודות"
    Command.SCROLL_TOP -> "לראש הצ'אט"
    Command.SCROLL_LATEST -> "להודעה האחרונה"
    Command.TOGGLE_GROUP -> "פתיחה או סגירה של השלבים"
    Command.ALLOW -> "אישור"
    Command.DENY -> "דחייה"
    Command.ALLOW_FOR_CHAT -> "אישור לצ'אט הזה"
    Command.OPTION_1, Command.OPTION_2, Command.OPTION_3, Command.OPTION_4, Command.OPTION_5,
    Command.OPTION_6, Command.OPTION_7, Command.OPTION_8, Command.OPTION_9,
    -> "תשובה ${Command.options.indexOf(command) + 1}"
    Command.OTHER_ANSWER -> "תשובה אחרת"
    Command.SKIP -> "דילוג על השאלה"
    Command.CARD_BACK -> "חזרה להקלדה"
    Command.LIST_UP -> "למעלה"
    Command.LIST_DOWN -> "למטה"
    Command.LIST_FIRST -> "הצ'אט הראשון"
    Command.LIST_LAST -> "הצ'אט האחרון"
    Command.LIST_OPEN -> "פתיחה"
    Command.LIST_OPEN_NEW_PANE -> "פתיחה בחלונית חדשה"
    Command.LIST_RENAME -> "שינוי שם"
    Command.LIST_PIN -> "הצמדה או ביטול הצמדה"
    Command.LIST_MARK_UNREAD -> "סימון כלא נקרא"
    Command.LIST_DELETE -> "מחיקה"
    Command.LIST_MENU -> "תפריט הקשר"
    Command.LIST_MENU_KEY -> "תפריט הקשר, מקש התפריט"
    Command.LIST_EXPAND -> "הצגת העוזרים"
    Command.LIST_COLLAPSE -> "הסתרת העוזרים"
}
