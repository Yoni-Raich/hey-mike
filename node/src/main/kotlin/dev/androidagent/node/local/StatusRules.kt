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

package dev.androidagent.node.local

import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.LimitPhase
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou
import java.io.File

/** The statuses of a live run; for them `statusSince` is when the run started. */
private val RUN_STATUSES = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING)

/** The statuses a card shows; a helper that waits for the user shows one of them on its parent. */
internal val CARD_STATUSES = setOf(ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)

/**
 * The status of the chat's own run, its limit stop and the result of its last run, before cards,
 * a held queue and helpers have their say. As the fake's `ownStatus`: a FAILED result shows
 * FAILED only at stage ERROR; a run a usage limit ended, or a failure read back after a restart,
 * is IDLE once nothing else applies.
 */
internal fun ownStatusOf(facts: ChatFacts): ChatStatus {
    val stage = facts.stage
    val stop = facts.limit
    return when {
        stage == RunStage.STARTING -> ChatStatus.STARTING
        stage == RunStage.STOPPING -> if (facts.liveRun?.stopConfirmed == false) ChatStatus.STOP_UNCONFIRMED else ChatStatus.STOPPING
        facts.liveRun != null -> ChatStatus.WORKING
        stop != null -> if (stop.phase == LimitPhase.WAITING) ChatStatus.WAITING_FOR_RESET else ChatStatus.LIMIT_REACHED
        else -> when (facts.result) {
            RunResult.COMPLETED -> ChatStatus.DONE
            RunResult.STOPPED, RunResult.UNCERTAIN -> ChatStatus.STOPPED
            RunResult.FAILED -> if (stage == RunStage.ERROR) ChatStatus.FAILED else ChatStatus.IDLE
            RunResult.UNKNOWN, null -> ChatStatus.IDLE
        }
    }
}

/**
 * Why the chat's queue is held, as a UI reads it; null when it is not. As the fake and the
 * conformance suite say: a stop holds the chat's queued turns from the moment it is accepted, so
 * a stopping chat already shows its hold (and QUEUE_HELD, declared before STOPPING), and a held
 * chat that sent a new turn shows its hold while that turn runs. A hold with no turn behind it
 * (a stop of a chat with an empty queue) is not shown: it only waits to hold a turn queued
 * during the stop.
 */
internal fun queueHoldOf(facts: ChatFacts): QueueHoldReason? = facts.hold?.takeIf { facts.queued.isNotEmpty() }?.toReason()

/** The chat has a helper that waits for the user. */
private val ChatFacts.helperWaits: Boolean get() = helpers.any { it.state == AgentTaskStatus.WAITING_FOR_USER }

/**
 * The status the list shows: the first in `ChatStatus` order among the chat's own status, its
 * cards, a held queue that is not empty, and a helper's need. [helperNeeds] is the card status of
 * a helper's own chat that waits for the user; it counts only while one of [ChatFacts.helpers]
 * waits for the user, and a helper that waits with no card known asks for an answer. The chat's
 * own need wins a tie with a helper's.
 */
internal fun statusOf(facts: ChatFacts, helperNeeds: ChatStatus?): ShownStatus {
    val cards = facts.waitingCards
    val own = listOfNotNull(
        ownStatusOf(facts),
        ChatStatus.NEEDS_APPROVAL.takeIf { cards.approval != null },
        ChatStatus.NEEDS_ANSWER.takeIf { cards.question != null },
        ChatStatus.NEEDS_PANEL.takeIf { cards.panel != null },
        ChatStatus.QUEUE_HELD.takeIf { queueHoldOf(facts) != null && facts.queued.isNotEmpty() },
    ).minBy { it.ordinal }
    val need = if (facts.helperWaits) helperNeeds?.takeIf { it in CARD_STATUSES } ?: ChatStatus.NEEDS_ANSWER else null
    return if (need != null && need.ordinal < own.ordinal) ShownStatus(need, fromHelper = true) else ShownStatus(own, fromHelper = false)
}

/**
 * The chat as the list shows it, with [shown] from [statusOf] and the chat's [title]. Reads no
 * streamed text: a live run gives its stage, tool and cards, never its words.
 */
internal fun summaryOf(facts: ChatFacts, shown: ShownStatus, title: TitleView): ChatSummary {
    val session = facts.session
    val meta = facts.meta
    val status = shown.status
    val unread = meta.markedUnread || (meta.lastResult?.at ?: Long.MIN_VALUE) > meta.seenUntil
    val stop = facts.limit
    return ChatSummary(
        id = session.id,
        title = title.title,
        homeNodeId = facts.homeNodeId,
        engine = session.engine.toEngine(),
        createdAt = session.createdAt,
        lastActivityAt = session.updatedAt,
        titlePending = title.pending,
        folder = meta.folder?.let { ChatFolder(it, File(it).name.ifEmpty { it }, missing = facts.folderMissing) },
        parentChatId = session.parentSessionId,
        pinned = meta.pinned,
        pinOrder = meta.pinOrder,
        blank = !facts.hasMessages && session.engineThreadId == null && session.parked.isEmpty() &&
            session.parentSessionId == null && facts.queued.isEmpty(),
        status = status,
        statusDetail = detailOf(facts, shown),
        statusSince = if (status in RUN_STATUSES) facts.liveRun?.startedAt else facts.statusSince,
        // When the limit resets (the contract); a wait whose reset nobody said shows when it looks again.
        resumesAt = stop?.takeIf { status == ChatStatus.LIMIT_REACHED || status == ChatStatus.WAITING_FOR_RESET }
            ?.let { it.resetsAt ?: if (it.phase == LimitPhase.WAITING) it.continueAt else null },
        fromHelper = shown.fromHelper,
        unread = unread,
        preview = facts.preview,
        queuedCount = facts.queued.size,
        helperCount = facts.helpers.size,
        needsYou = status.needsYou(unread),
        inProgress = status.inProgress,
    )
}

/** What the status is about: the command, the question, the failure, the tool. Never a sentence of the run's text. */
private fun detailOf(facts: ChatFacts, shown: ShownStatus): String? {
    if (shown.fromHelper) {
        val helper = facts.helpers.firstOrNull { it.state == AgentTaskStatus.WAITING_FOR_USER }
        return helper?.question ?: helper?.title
    }
    val cards = facts.waitingCards
    return when (shown.status) {
        ChatStatus.NEEDS_APPROVAL -> cards.approval?.let { it.command ?: it.title }
        ChatStatus.NEEDS_ANSWER -> cards.question?.question
        ChatStatus.NEEDS_PANEL -> cards.panel?.title
        ChatStatus.WORKING -> facts.liveRun?.tool
        ChatStatus.FAILED -> runViewOf(facts, null).failure
        ChatStatus.LIMIT_REACHED, ChatStatus.WAITING_FOR_RESET -> facts.limit?.reason
        else -> null
    }
}
