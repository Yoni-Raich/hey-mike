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

import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueueHold
import dev.androidagent.core.RunPhase
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ForceStop
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * `StopChat`, `CheckStop`, `ForceStop` and `StopAll` (rows 18–21; rulings 7, 8 and 9).
 *
 * - **Stop.** No live run, or one already stopping: accepted, no effect. Else the chat's queue is
 *   held first (`STOPPED`), then the run stops. From that moment the chat's waiting turns, and
 *   any turn queued for it later, read held. When the run has ended the hold is dropped if no
 *   turn waits ([RunBookkeeping.releaseWhenEnded]). The answer does not wait for the engine: the
 *   run shows STOPPING at once, then STOPPED, or STOP_UNCONFIRMED when the engine did not confirm.
 * - **Check and force** are only for a stop that was not confirmed: anything else (no run, a
 *   run, a stop still inside its grace) is `CONFLICT`. Both answer at once and act in the node's
 *   scope. A force ends the engine process of the chat (`AgentEngine.endProcess`) and the run
 *   ends `UNCERTAIN`, not confirmed. On Codex that process is the one app-server of every Codex
 *   chat: each other Codex chat that runs ends too, `UNCERTAIN`, with [OTHER_CHAT_FORCED] as its
 *   failure, sent to its run as an uncertain failure of its thread before the process ends.
 *   Claude has one process per chat, so only that chat ends.
 * - **Stop all** holds every chat that has waiting turns, then holds and stops each running chat
 *   as a stop does.
 * - A stop that stopped a run forgets the usage-limit stops of the chat and its family, and stop
 *   all those of every chat (`PickLimitIntents.forgetStopped`), before the answer: a limit
 *   recovery never continues a chat the person stopped.
 *
 * No state of its own. These four run in the gate's stop lane, beside the intent of the main lane
 * (`IntentGate`): they touch only the queue, the runs and the limit recovery, which guard
 * themselves, and a stop that overtook an intent about its chat runs again after it.
 */
internal class RunStops(private val core: NodeCore, private val bookkeeping: RunBookkeeping) {
    suspend fun stopChat(intent: StopChat): IntentResult {
        // The limit stops of the chat and its family are forgotten (the stop hook began it); shown before the answer.
        if (stop(intent.chatId)) core.pickLimitIntents.forgetStopped(intent.chatId)
        // A helper that waits for a place has no run to stop: its request is taken back here.
        core.helpers.agents.stop(intent.chatId)
        return IntentResult.Accepted(intent.id)
    }

    suspend fun stopAll(intent: StopAll): IntentResult {
        core.queue.holdAll(QueueHold.STOPPED)
        for (session in core.platform.sessions.sessions.value) stop(session.id)
        core.helpers.agents.stop(null)
        // Every chat's: a limit recovery does not continue a chat after "Stop all".
        core.pickLimitIntents.forgetStopped(null)
        return IntentResult.Accepted(intent.id)
    }

    fun checkStop(intent: CheckStop): IntentResult {
        if (!stopUnconfirmed(intent.chatId)) return noStop(intent)
        core.scope.launch { quietly { core.runs.checkStop(intent.chatId) } }
        return IntentResult.Accepted(intent.id)
    }

    fun forceStop(intent: ForceStop): IntentResult {
        val chatId = intent.chatId
        if (!stopUnconfirmed(chatId)) return noStop(intent)
        val session = core.platform.sessions.sessions.value.firstOrNull { it.id == chatId }
        if (session?.engine == EngineKind.CODEX) {
            // Codex's one app-server ends with this chat's run: the other Codex chats that run lose
            // it too. Their runs end now, as runs whose end is not known, each saying why.
            for (thread in otherCodexThreads(chatId)) {
                core.router.inject(EngineEvent.Failure(OTHER_CHAT_FORCED, thread, turnId = null, uncertain = true))
            }
        }
        // Always carried out once begun, bounded by the coordinator (ruling 8).
        core.scope.launch { quietly { core.runs.forceStop(chatId) } }
        return IntentResult.Accepted(intent.id)
    }

    /**
     * Hold [chatId]'s queue, then stop its run, when it (or a helper of its family) has one that
     * is not already stopping. False when there was nothing to stop.
     */
    private fun stop(chatId: String): Boolean {
        val running = core.runs.family(chatId).mapNotNull { core.runs.stateOf(it) }
        if (running.none { it.phase != RunPhase.STOPPING }) return false
        core.queue.hold(chatId, QueueHold.STOPPED)
        bookkeeping.releaseWhenEnded(chatId)
        core.runs.stop(chatId)
        return true
    }

    /** The chat's run is STOPPING and its stop was not confirmed (not one still inside its grace). */
    private fun stopUnconfirmed(chatId: String): Boolean {
        val run = core.runs.stateOf(chatId) ?: return false
        return run.phase == RunPhase.STOPPING && run.stopConfirmed == false
    }

    /** The threads of every Codex chat but [chatId] whose run is live. */
    private fun otherCodexThreads(chatId: String): List<String> =
        core.platform.sessions.sessions.value
            .filter { it.id != chatId && it.engine == EngineKind.CODEX && core.runs.stateOf(it.id) != null }
            .mapNotNull { it.engineThreadId }

    private fun noStop(intent: Intent) = IntentResult.Refused(intent.id, RefusalCode.CONFLICT, NO_UNCONFIRMED_STOP)

    private suspend fun quietly(block: suspend () -> Unit) {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }

    internal companion object {
        const val OTHER_CHAT_FORCED = "Stopped because another chat's stuck run was ended."
        const val NO_UNCONFIRMED_STOP = "This chat has no stop that waits to be confirmed."
    }
}
