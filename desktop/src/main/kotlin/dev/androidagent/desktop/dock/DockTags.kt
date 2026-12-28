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

/**
 * The test tags of the dock: approvals, questions, panels, limits, the queue (task B6): `<word>:<name>` or `<word>:<name>:<id>`, lower camel
 * case, ids last. A tag is written only here; `SlotsTest` checks that no other group's tags
 * start with the same word. Every tag but [approvalAllow] starts with `dock:`.
 */
object DockTags {
    /** The root of the [Dock] of the pane at [paneIndex]. */
    fun dock(paneIndex: Int): String = "dock:$paneIndex"

    // The approval card.
    const val approvalCard = "dock:approval"
    const val approvalHeader = "dock:approvalHeader"

    /** The node's own title of the approval, drawn for a tool, other and an unknown kind. */
    const val approvalTitle = "dock:approvalTitle"
    const val approvalSummary = "dock:approvalSummary"
    const val approvalCommand = "dock:approvalCommand"
    const val approvalFolder = "dock:approvalFolder"
    fun approvalFile(index: Int): String = "dock:approvalFile:$index"
    const val approvalReason = "dock:approvalReason"
    const val approvalTarget = "dock:approvalTarget"

    /** Allow on an approval card. */
    const val approvalAllow = "approval:allow"
    const val approvalDeny = "dock:approvalDeny"
    const val approvalAllowForChat = "dock:approvalAllowForChat"

    /** `Show all` and `Show less` of a folded approval. */
    const val showAll = "dock:showAll"

    /** `Or type your answer below`. */
    const val answerHint = "dock:answerHint"

    // The question card.
    const val questionCard = "dock:question"
    const val questionText = "dock:questionText"

    /** The option numbered [number], 1 to 9: the whole row, its number and its text. */
    fun option(number: Int): String = "dock:option:$number"
    fun optionNumber(number: Int): String = "dock:optionNumber:$number"
    fun optionText(number: Int): String = "dock:optionText:$number"
    const val otherAnswer = "dock:otherAnswer"
    const val skip = "dock:skip"
    const val questionHint = "dock:questionHint"
    const val questionHeading = "dock:questionHeading"

    // The panel card.
    const val panelCard = "dock:panel"
    const val panelText = "dock:panelText"

    /** A panel button that is not the primary one, by its id. */
    fun panelButton(id: String): String = "dock:panelButton:$id"

    /** The panel's primary button, by its id. */
    fun panelPrimary(id: String): String = "dock:panelPrimary:$id"

    // The limit card.
    const val limitCard = "dock:limit"
    const val limitTitle = "dock:limitTitle"
    fun limitOption(index: Int): String = "dock:limitOption:$index"
    const val limitClose = "dock:limitClose"
    const val dontWait = "dock:dontWait"
    const val limitNow = "dock:limitNow"
    const val limitOpenPlan = "dock:limitOpenPlan"

    // The limit plan.
    const val limitPlan = "dock:limitPlan"
    const val limitPlanWait = "dock:limitPlanWait"
    const val limitPlanOff = "dock:limitPlanOff"
    fun limitPlanOption(engine: String, account: String?): String = "dock:limitPlanOption:$engine:${account.orEmpty()}"

    // The stop-not-confirmed card.
    const val stopCard = "dock:stop"
    const val stopText = "dock:stopText"
    const val checkAgain = "dock:checkAgain"
    const val forceEnd = "dock:forceEnd"

    // The held banner.
    const val held = "dock:held"
    const val heldText = "dock:heldText"
    const val resume = "dock:resume"
    const val clear = "dock:clear"
    const val clearQuestion = "dock:clearQuestion"
    const val clearYes = "dock:clearYes"
    const val clearNo = "dock:clearNo"

    // Up next.
    const val queue = "dock:queue"
    const val queueHeader = "dock:queueHeader"

    /** The scrolling list of the queued items. */
    const val queueList = "dock:queueList"
    fun queueItem(id: String): String = "dock:queueItem:$id"
    fun queueText(id: String): String = "dock:queueText:$id"
    fun queueChip(id: String): String = "dock:queueChip:$id"
    fun queueAttachments(id: String): String = "dock:queueAttachments:$id"
    fun queueEdit(id: String): String = "dock:queueEdit:$id"
    fun queueSendNow(id: String): String = "dock:queueSendNow:$id"
    fun queueRemove(id: String): String = "dock:queueRemove:$id"
    fun queueField(id: String): String = "dock:queueField:$id"
    fun queueSave(id: String): String = "dock:queueSave:$id"
    fun queueCancel(id: String): String = "dock:queueCancel:$id"
}
