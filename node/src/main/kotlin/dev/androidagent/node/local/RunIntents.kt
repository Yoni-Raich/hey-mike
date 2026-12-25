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

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.CheckStop
import dev.androidagent.node.Compact
import dev.androidagent.node.EditQueued
import dev.androidagent.node.ForceStop
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Stops, the queue, the cards and compaction, rows 16 and 18–28 of facts §1, and the run
 * bookkeeping of ruling 12 (task 11). Each part is a class of its own, in a file beside this one:
 * [RunStops] (`StopChat`, `CheckStop`, `ForceStop`, `StopAll`), [QueueIntents] (`CancelQueued`,
 * `EditQueued`, `SendQueuedNow`, `ResumeQueue`), [CardIntents] (`AnswerApproval`,
 * `AnswerQuestion`; `AnswerPanel` is `Panels.answer`), [Compaction] (`Compact`) and [RunBookkeeping] (`liveRun`,
 * `lastResult`, the preview, the notifier, the hold a stop leaves).
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it:
 * [compacting] is each chat's `compactingSince` (the `COMPACTING` block), [previews] each chat's
 * `ChatSummary.preview`. `statusSince` is kept by `ChatStates` from the statuses it shows.
 * [onSteered] is the coordinator's `onSteered` (wired in [NodeCore]).
 */
internal class RunIntents(private val core: NodeCore) {
    /** The chats whose history is being compacted, with when it began, epoch milliseconds. */
    val compacting = MutableStateFlow<Map<String, Long>>(emptyMap())

    /** The first line of each chat's last reply, taken when a run ends; never streamed text. */
    val previews = MutableStateFlow<Map<String, String>>(emptyMap())

    private val bookkeeping = RunBookkeeping(core, previews)
    private val stops = RunStops(core, bookkeeping)
    private val queue = QueueIntents(core)
    private val cards = CardIntents(core)

    /** For `Submit`'s typed answer: wait, bounded, until [chatId]'s run no longer shows the card [cardId] it answered. */
    suspend fun awaitCardGone(chatId: String, cardId: String?) = cards.awaitGone(chatId, cardId)
    private val compaction = Compaction(core, compacting)

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() = bookkeeping.start()

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    /**
     * A steer appended the user message [messageId] to [chatId]: the mark of ruling 11, the latest
     * [MAX_STEERED] per chat in `ChatMeta.steered`. It returns as soon as the mark is written: the
     * coordinator waits for it, and must not wait on the queue.
     */
    suspend fun onSteered(chatId: String, messageId: String) {
        core.editMeta(chatId) { meta -> meta.copy(steered = (meta.steered - messageId + messageId).takeLast(MAX_STEERED)) }
    }

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is StopChat -> stops.stopChat(intent)
        is CheckStop -> stops.checkStop(intent)
        is ForceStop -> stops.forceStop(intent)
        is StopAll -> stops.stopAll(intent)
        is RepeatHelper -> core.helpers.startAgain(intent)
        is CancelQueued -> queue.cancel(intent)
        is EditQueued -> queue.edit(intent)
        is SendQueuedNow -> queue.sendNow(intent)
        is ResumeQueue -> queue.resume(intent)
        is AnswerApproval -> cards.answer(intent)
        is AnswerQuestion -> cards.answer(intent)
        is Compact -> compaction.compact(intent)
        else -> notThisGroup(intent)
    }

    internal companion object {
        /** Steered marks kept per chat (ruling 11). */
        const val MAX_STEERED = 200
    }
}
