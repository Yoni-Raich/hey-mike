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
 * The test tags of the list footer, usage, node phases, no chat open and engine notices (task B2): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word.
 */
object StatusTags {
    /** The root of [ListFooter]. */
    const val listFooter = "status:listFooter"

    /** The root of what [StatusSurfaces] draws. */
    const val statusSurfaces = "status:surfaces"

    /** The root of [NodePhaseScreen]. */
    const val nodePhaseScreen = "status:nodePhase"

    /** The root of [NoChatScreen]. */
    const val noChatScreen = "status:noChat"

    /** The root of the [EngineNotice] of [chatId]. */
    fun engineNotice(chatId: String): String = "status:engineNotice:$chatId"

    // The footer.

    /** The account and usage button of the footer; the usage popover is anchored to it. */
    const val footerAccount = "status:footerAccount"

    /** The footer's second line: the usage text, `Signed out`, or `Usage not read yet`. */
    const val footerUsage = "status:footerUsage"

    /** The refresh button shown while no usage is read. */
    const val footerRefresh = "status:footerRefresh"

    /** The Settings gear. */
    const val footerSettings = "status:footerSettings"

    /** The update pill above the footer, in any phase that shows one. */
    const val updatePill = "status:updatePill"

    // The usage popover and the restart dialog.

    /** The usage popover. */
    const val usagePopover = "status:usagePopover"

    /** The block of [engine] (its enum name) in the usage popover. */
    fun usageEngine(engine: String): String = "status:usageEngine:$engine"

    /** The Refresh button of the block of [engine]. */
    fun usageRefresh(engine: String): String = "status:usageRefresh:$engine"

    /** The row of the saved Codex account [accountId]. */
    fun usageAccount(accountId: String): String = "status:usageAccount:$accountId"

    /** The dialog `Restart to update?`. */
    const val restartDialog = "status:restartDialog"

    // The node's phases and no chat open.

    /** The row of [engine] (its enum name) on the starting screen. */
    fun phaseEngine(engine: String): String = "status:phaseEngine:$engine"

    /** The node's problem text on the failed screen. */
    const val phaseProblem = "status:phaseProblem"

    /** `Copy details` on the failed screen. */
    const val phaseCopy = "status:phaseCopy"

    /** The link `2 chats need you.` of the no-chat screen. */
    const val noChatNeedsLink = "status:noChatNeedsLink"

    /** `New chat` and `Open folder` of the no-chat screen. */
    const val noChatNewChat = "status:noChatNewChat"
    const val noChatOpenFolder = "status:noChatOpenFolder"

    // The engine notice of a chat.

    /** The notice's first line, its sentence. */
    fun noticeText(chatId: String): String = "status:noticeText:$chatId"

    /** The node's own message in a runtime-error notice. */
    fun noticeMessage(chatId: String): String = "status:noticeMessage:$chatId"

    /** `Sign in`. */
    fun noticeSignIn(chatId: String): String = "status:noticeSignIn:$chatId"

    /** `Use Claude for this chat` (or Codex, for a Claude chat). */
    fun noticeUseOther(chatId: String): String = "status:noticeUseOther:$chatId"

    /** `Download again`. */
    fun noticeDownload(chatId: String): String = "status:noticeDownload:$chatId"
}
