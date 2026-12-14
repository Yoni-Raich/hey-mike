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


package dev.androidagent.desktop.messages

import dev.androidagent.desktop.text.Bidi

/**
 * The texts of the messages of a chat (task B5), read through `LocalStrings.current.messages`. A member is
 * added to the interface and to both objects at once; `StringsTest` checks them. A text with a
 * number in it is a function. Product names in Latin letters are listed in `text/LatinNames.kt`.
 * Words the glossary has (`Copy`, `Retry`, `Copy details`, `Details`, `N steps`, the stop
 * sentence) come from `CoreStrings`.
 */
interface MessagesStrings {
    /** The name of the message list, for a screen reader. */
    val messages: String

    /** The tag under a user message that joined a running turn (DESIGN §5.2). */
    val steered: String

    /** Under a reply a Stop ended. */
    val interrupted: String

    /** After the title of a panel that closed before it was used (`MessageState.EXPIRED`). */
    val expired: String

    /** After the title of a panel that closed after the user used it (`EXPIRED_AFTER_TAPS`). */
    val expiredAfterTaps: String

    /** The role names on the quiet lines of remote activity and helper messages. */
    val roleComputer: String
    val roleHelper: String

    /** The thinking line while the run's stage is THINKING. */
    val thinking: String

    /** The line of the step that runs now; [what] is the node's text, shown left to right. */
    fun running(what: String): String

    /** The header of an activity group says whether its steps show, for a screen reader. */
    val stepsShown: String
    val stepsHidden: String

    /** The error block of a failed turn (DESIGN §4.2). */
    val turnFailed: String

    /** The block of a run whose outcome is unknown (ruling 11). */
    val outcomeUnknown: String

    /** The hover actions of a message (DESIGN §4.2). */
    val copyAsMarkdown: String
    val quoteInReply: String

    /** The jump button; [count] messages arrived below the view (0: none). */
    fun jumpToLatest(count: Int): String

    /** The tooltip of an attachment chip on a local node. */
    val showInFolder: String
}

object MessagesStringsEn : MessagesStrings {
    override val messages = "Messages"
    override val steered = "Steered"
    override val interrupted = "Interrupted"
    override val expired = "Expired, not sent."
    override val expiredAfterTaps = "Expired, not sent. Choices already made stay done."
    override val roleComputer = "Computer"
    override val roleHelper = "Helper"
    override val thinking = "Thinking…"
    override fun running(what: String) = "Running ${Bidi.ltr(what, false)}"
    override val stepsShown = "Steps shown"
    override val stepsHidden = "Steps hidden"
    override val turnFailed = "This turn failed"
    override val outcomeUnknown = "Ended. The outcome of the last step is unknown."
    override val copyAsMarkdown = "Copy as Markdown"
    override val quoteInReply = "Quote in reply"
    override fun jumpToLatest(count: Int) = if (count <= 0) "Jump to latest" else "Jump to latest ($count)"
    override val showInFolder = "Show in folder"
}

object MessagesStringsHe : MessagesStrings {
    override val messages = "הודעות"
    override val steered = "הכוונה"
    override val interrupted = "נקטע"
    override val expired = "פג תוקף, לא נשלח."
    override val expiredAfterTaps = "פג תוקף, לא נשלח. מה שכבר נבחר נשאר כפי שהוא."
    override val roleComputer = "מחשב"
    override val roleHelper = "עוזר"
    override val thinking = "חושב…"
    override fun running(what: String) = "מריץ ${Bidi.ltr(what, true)}"
    override val stepsShown = "השלבים מוצגים"
    override val stepsHidden = "השלבים מוסתרים"
    override val turnFailed = "הסבב הזה נכשל"
    override val outcomeUnknown = "הסתיים. התוצאה של השלב האחרון לא ידועה."
    override val copyAsMarkdown = "העתקה כ-Markdown"
    override val quoteInReply = "ציטוט בתשובה"
    override fun jumpToLatest(count: Int) = if (count <= 0) "מעבר להודעות האחרונות" else "מעבר להודעות האחרונות ($count)"
    override val showInFolder = "הצגה בתיקייה"
}
