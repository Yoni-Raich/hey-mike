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

import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunState
import dev.androidagent.core.SessionRunQueue
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.Delivery
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SendQueuedNow

/**
 * `CancelQueued`, `EditQueued`, `SendQueuedNow` and `ResumeQueue` (rows 22–25; ruling 9).
 *
 * - A turn is found by its id among the chat's own waiting turns; one that is not there (never
 *   was, another chat's, or started already) is `NOT_FOUND`.
 * - **Edit** keeps the turn's id, place, engine, model, effort, skill, plan mode and files; blank
 *   text on a turn with no file is `INVALID` (`SessionRunQueue.edit` refuses it).
 * - **Send now** on a chat with no run starts the turn ahead of the chat's other turns and ends
 *   the chat's hold. On a running chat it steers the run only where the composer offers a steer
 *   and the steer loses nothing: the run waits on no card, the turn carries no file, no skill, and
 *   the engine and model it was queued with are the running turn's (a steer carries only text).
 *   The turn leaves the queue only once the run took the steer; else `CONFLICT` and it stays.
 * - **Resume** ends the chat's hold; a chat that is not held is accepted with no effect.
 * - While the chat compacts, send now and resume are `BUSY`: no turn starts under a compaction.
 * - While Codex switches accounts, send now of a Codex turn is `BUSY` (it would start despite the paused queue).
 *
 * No state of its own: intents run one at a time in the gate.
 */
internal class QueueIntents(private val core: NodeCore) {
    suspend fun cancel(intent: CancelQueued): IntentResult {
        waiting(intent.chatId, intent.itemId) ?: return noSuchTurn(intent)
        core.queue.cancel(intent.itemId)
        return IntentResult.Accepted(intent.id)
    }

    suspend fun edit(intent: EditQueued): IntentResult {
        waiting(intent.chatId, intent.itemId) ?: return noSuchTurn(intent)
        val edited = try {
            core.queue.edit(intent.itemId, intent.text)
        } catch (_: IllegalStateException) {
            return IntentResult.Refused(intent.id, RefusalCode.INVALID, "Type a message to queue.")
        }
        return if (edited) IntentResult.Accepted(intent.id) else noSuchTurn(intent)
    }

    suspend fun sendNow(intent: SendQueuedNow): IntentResult {
        val chatId = intent.chatId
        val turn = waiting(chatId, intent.itemId) ?: return noSuchTurn(intent)
        if (compacting(chatId)) return compactingNow(intent)
        // A turn sent now starts even while the queue is paused: not on Codex while its account is swapped.
        val engine = turn.engine ?: core.platform.sessions.getSession(chatId)?.engine
        if (engine == EngineKind.CODEX && core.engineIntents.switchingAccount()) {
            return IntentResult.Refused(intent.id, RefusalCode.BUSY, SWITCHING)
        }
        val run = core.runs.stateOf(chatId)
        if (run != null) steerRefusal(chatId, turn, run)?.let { return IntentResult.Refused(intent.id, RefusalCode.CONFLICT, it) }
        return when (core.queue.sendNow(intent.itemId)) {
            SessionRunQueue.SentNow.STARTED, SessionRunQueue.SentNow.STEERED -> IntentResult.Accepted(intent.id)
            SessionRunQueue.SentNow.CANNOT_NOW -> IntentResult.Refused(intent.id, RefusalCode.CONFLICT, CANNOT_NOW)
            SessionRunQueue.SentNow.GONE -> noSuchTurn(intent)
        }
    }

    fun resume(intent: ResumeQueue): IntentResult {
        if (core.queue.holds.value[intent.chatId] == null) return IntentResult.Accepted(intent.id)
        if (compacting(intent.chatId)) return compactingNow(intent)
        core.queue.release(intent.chatId)
        return IntentResult.Accepted(intent.id)
    }

    /**
     * Why [turn] cannot steer [run] now; null when it can. A steer passes only text into the
     * running turn, so a turn that carries more, or was queued for another engine or model, waits.
     */
    private fun steerRefusal(chatId: String, turn: QueuedTurn, run: RunState): String? {
        val facts = core.states.factsNow(chatId) ?: return CANNOT_NOW
        if (Delivery.STEER !in composerOf(facts).choices) return CANNOT_NOW
        if (run.waitingForUser) return "Answer the card first: the run waits for it."
        if (turn.imagePaths.isNotEmpty()) return "A message with files waits for the run to end."
        if (turn.skill != null || turn.agentContext || turn.requiresLiveGuard) return CANNOT_NOW
        val session = facts.session
        if ((turn.engine ?: session.engine) != session.engine) return OTHER_MODEL
        val thread = session.engineThreadId ?: return CANNOT_NOW
        val (known, model) = core.router.modelOf(thread)
        if (!known || model != turn.model) return OTHER_MODEL
        return null
    }

    /** The waiting turn [itemId] of [chatId]; null when the chat has none such. */
    private fun waiting(chatId: String, itemId: String): QueuedTurn? =
        core.queue.turns.value.firstOrNull { it.id == itemId && it.sessionId == chatId }

    private fun compacting(chatId: String): Boolean = chatId in core.runIntents.compacting.value

    private fun compactingNow(intent: Intent) = IntentResult.Refused(intent.id, RefusalCode.BUSY, "Wait for the chat to finish compacting.")

    private fun noSuchTurn(intent: Intent) = IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "No waiting message has that id.")

    private companion object {
        const val CANNOT_NOW = "This run cannot take that message now. It waits for the run to end."
        const val OTHER_MODEL = "This message was queued for another model. It waits for the run to end."
        const val SWITCHING = "Codex is switching accounts. Send it again when that is done."
    }
}
