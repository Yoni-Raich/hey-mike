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


package dev.androidagent.desktopapp

import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Language

/**
 * Every text the product draws outside `:desktop`'s screens (ruling 20): the tray menu, the crash and start
 * dialogs, the second-start message. English and Hebrew; Hebrew follows plan 2D's glossary (action nouns, no
 * gendered address) and is a draft until the user reads it. Texts with a value in them are functions; a [reason]
 * is wrapped with [Bidi.ltr] so a path reads left to right in either language.
 */
interface ProductStrings {
    val trayOpen: String
    val trayNeedsYou: String
    fun trayWorking(n: Int): String
    val trayStopAll: String
    val trayPause: String
    val trayResume: String
    val traySettings: String
    val trayQuit: String
    val crashTitle: String
    val crashBody: String
    val openLogFolder: String
    val close: String
    val cannotStartTitle: String
    fun rootProblem(reason: String): String
    val noAnswer: String

    companion object {
        fun of(language: Language): ProductStrings = when (language) {
            Language.ENGLISH -> En
            Language.HEBREW -> He
        }
    }

    object En : ProductStrings {
        override val trayOpen = "Open Mike"
        override val trayNeedsYou = "Needs you"
        override fun trayWorking(n: Int) = "Working · $n"
        override val trayStopAll = "Stop all…"
        override val trayPause = "Pause notifications for 1 hour"
        override val trayResume = "Turn notifications back on"
        override val traySettings = "Settings"
        override val trayQuit = "Quit Mike"
        override val crashTitle = "Mike stopped"
        override val crashBody = "Mike stopped because of an error. Chats that were working were stopped; " +
            "steps that already ran stay as they are. The details are in the log."
        override val openLogFolder = "Open log folder"
        override val close = "Close"
        override val cannotStartTitle = "Mike could not start"
        override fun rootProblem(reason: String) = "Mike could not use its folder. ${Bidi.ltr(reason, Language.ENGLISH)}"
        override val noAnswer = "Mike is already running, but it did not answer. Try again in a moment."
    }

    object He : ProductStrings {
        override val trayOpen = "פתיחת Mike"
        override val trayNeedsYou = "צריך אותך"
        override fun trayWorking(n: Int) = "עובד · $n"
        override val trayStopAll = "עצירת הכול…"
        override val trayPause = "השהיית ההתראות לשעה"
        override val trayResume = "חידוש ההתראות"
        override val traySettings = "הגדרות"
        override val trayQuit = "יציאה מ-Mike"
        override val crashTitle = "Mike נעצר"
        override val crashBody = "Mike נעצר בגלל שגיאה. צ'אטים שעבדו נעצרו; צעדים שכבר רצו נשארים כפי שהם. " +
            "הפרטים ביומן."
        override val openLogFolder = "פתיחת תיקיית היומן"
        override val close = "סגירה"
        override val cannotStartTitle = "Mike לא הצליח להתחיל"
        override fun rootProblem(reason: String) = "Mike לא הצליח להשתמש בתיקייה שלו. ${Bidi.ltr(reason, Language.HEBREW)}"
        override val noAnswer = "Mike כבר פועל, אבל לא ענה. כדאי לנסות שוב בעוד רגע."
    }
}
