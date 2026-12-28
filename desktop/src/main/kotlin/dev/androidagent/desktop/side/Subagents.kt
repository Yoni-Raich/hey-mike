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

import androidx.compose.ui.graphics.Color
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.Intent
import dev.androidagent.node.StopChat

/*
 * What a subagent (`HelperView`) reads as, in one place: the Subagents tab and the rows in its
 * parent's pane say the same, and the same as the phone's overview.
 */

/** The groups of the Subagents tab, in the order they are listed. */
enum class SubagentGroup { NEEDS_YOU, WORKING, WAITING, ENDED }

private val ENDED = setOf(HelperStatus.COMPLETED, HelperStatus.FAILED, HelperStatus.CANCELLED, HelperStatus.UNKNOWN)
private val STOPPABLE = setOf(HelperStatus.QUEUED, HelperStatus.STARTING, HelperStatus.RUNNING, HelperStatus.WAITING_FOR_USER)

/** A status no build knows counts as work in progress while the node calls it active. */
val HelperView.group: SubagentGroup get() = when {
    continuesAt != null || status == HelperStatus.QUEUED -> SubagentGroup.WAITING
    checking -> SubagentGroup.WORKING
    status == HelperStatus.WAITING_FOR_USER -> SubagentGroup.NEEDS_YOU
    status in ENDED -> SubagentGroup.ENDED
    active || status in STOPPABLE || status == HelperStatus.STOPPING -> SubagentGroup.WORKING
    else -> SubagentGroup.ENDED
}

/** What ends it now, or null when there is nothing to stop. A status no build knows offers no Stop. */
internal fun HelperView.stopIntent(id: String): Intent? {
    val chat = chatId ?: return null
    return when {
        continuesAt != null -> CancelLimitWait(id, chat)
        status in STOPPABLE -> StopChat(id, chat)
        else -> null
    }
}

val HelperView.stoppable: Boolean get() = stopIntent("") != null

/** Its state in a word or two. */
fun subagentState(helper: HelperView, strings: MikeStrings): String = when {
    helper.continuesAt != null -> strings.side.waitsForLimit
    helper.checking -> strings.side.checking
    else -> when (helper.status) {
        HelperStatus.QUEUED -> strings.side.waiting
        HelperStatus.STARTING -> strings.core.starting
        HelperStatus.RUNNING -> strings.core.working
        HelperStatus.WAITING_FOR_USER -> strings.core.needsYou
        HelperStatus.STOPPING -> strings.core.stopping
        HelperStatus.COMPLETED -> strings.core.done
        HelperStatus.FAILED -> strings.core.failed
        HelperStatus.CANCELLED -> strings.core.stopped
        HelperStatus.UNKNOWN -> strings.side.checkChat
        else -> strings.side.statusUnknown
    }
}

internal fun subagentColor(helper: HelperView, colors: MikeColors): Color = when {
    helper.continuesAt != null || helper.checking -> colors.needs
    else -> when (helper.status) {
        HelperStatus.WAITING_FOR_USER, HelperStatus.UNKNOWN, HelperStatus.STOPPING -> colors.needs
        HelperStatus.STARTING, HelperStatus.RUNNING -> colors.working
        HelperStatus.COMPLETED -> colors.done
        HelperStatus.FAILED -> colors.failed
        else -> colors.text3
    }
}

/** The list's glyph for its state, so a subagent looks like its own row in the list. */
internal fun subagentGlyph(helper: HelperView): ChatStatus = when {
    helper.continuesAt != null -> ChatStatus.LIMIT_REACHED
    helper.checking -> ChatStatus.STOPPING
    else -> when (helper.status) {
        HelperStatus.QUEUED -> ChatStatus.WAITING_FOR_RESET
        HelperStatus.STARTING -> ChatStatus.STARTING
        HelperStatus.RUNNING -> ChatStatus.WORKING
        HelperStatus.WAITING_FOR_USER -> ChatStatus.NEEDS_ANSWER
        HelperStatus.STOPPING -> ChatStatus.STOPPING
        HelperStatus.COMPLETED -> ChatStatus.DONE
        HelperStatus.FAILED -> ChatStatus.FAILED
        HelperStatus.CANCELLED -> ChatStatus.STOPPED
        HelperStatus.UNKNOWN -> ChatStatus.STOP_UNCONFIRMED
        else -> ChatStatus.UNKNOWN
    }
}

/** The last thing it did, what it asks or waits for, or how it ended; null when there is nothing to say. */
internal fun subagentStep(helper: HelperView, now: Long, formats: Formats, strings: MikeStrings): String? {
    val limit = helper.continuesAt
    return when {
        limit != null -> strings.side.goesOnAt(formats.resetTime(limit, now))
        helper.status == HelperStatus.COMPLETED -> helper.result?.let(::firstLine)?.takeIf { it.isNotEmpty() } ?: helper.progress
        else -> helper.progress
    }?.takeIf { it.isNotBlank() }
}

/** Its turn still counts up: the node saw it begin and it has not ended. */
internal val HelperView.counting: Boolean get() = active && !checking && startedAt != null && endedAt == null

/** How long its turn took, or has taken so far; null when it has not begun or nobody saw it end. */
internal fun subagentTime(helper: HelperView, now: Long, formats: Formats): String? {
    val from = helper.startedAt ?: return null
    val to = helper.endedAt ?: if (helper.counting) now else return null
    return formats.elapsed(to - from)
}

/** The subagents of [chatId], their own subagents included. */
internal fun subagentsOf(chatId: String?, all: List<HelperView>): List<HelperView> {
    if (chatId == null) return emptyList()
    val family = mutableSetOf(chatId)
    while (family.addAll(all.filter { it.parentChatId in family }.mapNotNull { it.chatId })) Unit
    return all.filter { it.parentChatId in family }
}

/** How many ended ones the tab keeps. Older ones stay in their chats. */
private const val ENDED_SHOWN = 20

/** The groups that have a row: what has waited longest first, and what ended last first. */
internal fun subagentGroups(helpers: List<HelperView>): List<Pair<SubagentGroup, List<HelperView>>> =
    helpers.groupBy { it.group }.toSortedMap().map { (group, rows) ->
        group to if (group == SubagentGroup.ENDED) rows.sortedByDescending { it.endedAt ?: it.createdAt }.take(ENDED_SHOWN)
            else rows.sortedBy { it.createdAt }
    }

/** `1 needs you · 3 working · 2 waiting`, or how many ended. */
internal fun subagentSummary(helpers: List<HelperView>, strings: MikeStrings): String {
    val count = helpers.groupingBy { it.group }.eachCount()
    val live = listOfNotNull(
        count[SubagentGroup.NEEDS_YOU]?.let(strings.core::needYou),
        count[SubagentGroup.WORKING]?.let(strings.side::workingCount),
        count[SubagentGroup.WAITING]?.let(strings.side::waitingCount),
    )
    return if (live.isEmpty()) strings.side.endedCount(helpers.size) else live.joinToString(" · ")
}
