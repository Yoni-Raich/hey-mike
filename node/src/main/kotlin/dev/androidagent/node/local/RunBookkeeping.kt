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

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.LiveRun
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.SavedResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.uilogic.plainText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the node keeps about runs as they start and end (ruling 12), and what a run's end leaves.
 *
 * - **A run starts:** `ChatMeta.liveRun` = its id and start.
 * - **A run ends:** `ChatMeta.lastResult` = its outcome, the time, its id and, for a failed or
 *   uncertain one, its failure sentence; `liveRun` is cleared; the chat's preview is the first
 *   line of its last reply. A chat that changes with no run here (it synced from the phone) gets its
 *   preview from [followPreviews]. `statusSince` is kept by `ChatStates`. A run whose start was not seen
 *   (it started and ended between two looks) still has its result written, from `AgentRuns.outcomes`.
 * - **A stop's hold** ([releaseWhenEnded]) is dropped once the chat's run (and its helpers') has
 *   ended, if no turn waits behind it: a chat with nothing waiting is not left held.
 * - **The notifier** (`NodePlatform.notifier`) is told when a chat's shown status comes to need
 *   the user (`ChatSummary.needsYou`), once per status and card, and not when a UI has marked the
 *   chat seen since that status began. The statuses at start-up are the baseline: none is told.
 *
 * State: [releaseAtEnd] is guarded by [lock]. [live], [recorded], [notified] and [baselined] are
 * touched only by the coroutines [start] launches: [live] and [recorded] by the runs' collector,
 * [notified] and [baselined] by the state's. No lock is held across a suspension or a callback.
 */
internal class RunBookkeeping(private val core: NodeCore, private val previews: MutableStateFlow<Map<String, String>>) {
    private val lock = Any()
    private val releaseAtEnd = HashSet<String>()
    /** Each chat's live run, by id, as written to `liveRun`. */
    private val live = HashMap<String, String>()
    /** The run id of each chat's last written result. */
    private val recorded = HashMap<String, String>()
    /** Each chat's last need the notifier was told of, or that was there at start-up. */
    private val notified = HashMap<String, String>()
    private var baselined = false

    /** [chatId] was held by a stop: drop the hold once its run has ended, if no turn waits. */
    fun releaseWhenEnded(chatId: String) {
        synchronized(lock) { releaseAtEnd += chatId }
    }

    fun start() {
        for ((chatId, meta) in core.platform.meta.meta.value) meta.lastResult?.runId?.let { recorded[chatId] = it }
        core.scope.launch {
            combine(core.runs.sessionStates, core.runs.outcomes) { states, outcomes -> states to outcomes }
                .collect { (states, outcomes) -> onRuns(states, outcomes) }
        }
        core.scope.launch { core.states.state.collect(::onState) }
        core.scope.launch { followPreviews() }
    }

    // ---- Runs ----

    private suspend fun onRuns(states: Map<String, RunState>, outcomes: Map<String, RunState>) {
        // Ends first: a chat whose run ended and whose next one started since the last look has both.
        for ((chatId, runId) in live.toList()) {
            val current = states[chatId]
            if (current != null && current.active && current.runId == runId) continue
            live.remove(chatId)
            val end = listOfNotNull(outcomes[chatId], current).firstOrNull { !it.active && it.runId == runId && it.outcome != null }
            if (end != null) record(chatId, end) else edit(chatId) { it.copy(liveRun = it.liveRun?.takeIf { run -> run.runId != runId }) }
        }
        for ((chatId, state) in states) {
            val runId = state.runId ?: continue
            if (!state.active || live[chatId] == runId) continue
            live[chatId] = runId
            edit(chatId) { it.copy(liveRun = LiveRun(runId, state.startedAt ?: core.clock())) }
        }
        for ((chatId, end) in outcomes) {
            val runId = end.runId ?: continue
            if (end.active || end.outcome == null || recorded[chatId] == runId || chatId in live) continue
            record(chatId, end)
        }
        val ended = synchronized(lock) {
            releaseAtEnd.filter { chatId -> core.runs.family(chatId).none { core.runs.stateOf(it) != null } }
                .also { releaseAtEnd.removeAll(it.toSet()) }
        }
        for (chatId in ended) core.queue.releaseIfEmpty(chatId)
    }

    /** The run [end] of [chatId] ended: its result, no live run, and the preview of its last reply. */
    private suspend fun record(chatId: String, end: RunState) {
        val runId = end.runId ?: return
        val outcome = end.outcome ?: return
        recorded[chatId] = runId
        if (end.phase == RunPhase.ERROR) {
            core.platform.onRunFailed(end, core.platform.sessions.sessions.value.firstOrNull { it.id == chatId }?.engine)
        }
        val failure = if (outcome == RunOutcome.FAILED || outcome == RunOutcome.UNKNOWN) sentence(end.status) else null
        edit(chatId) { meta ->
            // The result comes after every time the chat was marked seen so far, so it reads unread (ruling 22).
            val at = maxOf(core.clock(), meta.seenUntil + 1)
            meta.copy(lastResult = SavedResult(outcome, at, runId, failure), liveRun = meta.liveRun?.takeIf { run -> run.runId != runId })
        }
        takePreview(chatId)
    }

    private suspend fun edit(chatId: String, change: (ChatMeta) -> ChatMeta) {
        if (!core.chatExists(chatId)) return
        try {
            core.editMeta(chatId, change)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The chat was deleted meanwhile.
        }
    }

    // ---- Previews ----

    /**
     * The previews of the most recent chats at start-up, then of each chat that changes without a run here:
     * messages that sync from the phone reach the store with no run, and [record] never sees them.
     */
    private suspend fun followPreviews() {
        val seen = HashMap<String, Long>()
        for (session in core.platform.sessions.sessions.value) seen[session.id] = session.updatedAt
        for (id in seen.entries.sortedByDescending { it.value }.take(PREVIEWS_AT_START).map { it.key }) takePreview(id)
        core.platform.sessions.sessions.collect { sessions ->
            for (session in sessions) {
                if (seen.put(session.id, session.updatedAt) == session.updatedAt) continue
                // A chat that runs here gets its preview when the run ends.
                if (core.runs.stateOf(session.id) == null) takePreview(session.id)
            }
            if (seen.size > sessions.size) seen.keys.retainAll(sessions.mapTo(HashSet()) { it.id })
        }
    }

    private suspend fun takePreview(chatId: String) {
        val messages = try {
            core.platform.sessions.messages(chatId).first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return
        }
        val line = messages.lastOrNull { it.role == MessageRole.ASSISTANT }?.text
            ?.let(::plainText)?.lineSequence()?.map { it.trim() }?.firstOrNull { it.isNotEmpty() }
            ?.let { if (it.length <= MAX_PREVIEW) it else it.take(MAX_PREVIEW - 1).trimEnd() + "…" }
            ?: return
        if (core.chatExists(chatId)) previews.update { it + (chatId to line) }
    }

    // ---- The notifier ----

    private fun onState(node: NodeState) {
        if (node.phase != NodePhase.READY) return
        val metas = core.platform.meta.meta.value
        val ids = HashSet<String>()
        for (summary in node.chats) {
            ids += summary.id
            if (!summary.needsYou) {
                notified.remove(summary.id)
                continue
            }
            val card = if (summary.status in CARD_STATUSES && !summary.fromHelper) {
                core.states.factsNow(summary.id)?.waitingCards?.let { it.approval?.id ?: it.question?.id ?: it.panel?.id }
            } else {
                null
            }
            val since = summary.statusSince ?: 0L
            val need = "${summary.status}|$card|$since"
            if (notified.put(summary.id, need) == need || !baselined) continue
            // A UI that marked the chat seen after this status began has shown it.
            if ((metas[summary.id]?.seenUntil ?: 0L) > since) continue
            try {
                core.platform.notifier.needsYou(summary.id, summary.title, summary.status)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
            }
        }
        notified.keys.retainAll(ids)
        baselined = true
    }

    private companion object {
        /** Chats whose preview is read at start-up, the most recent first. */
        const val PREVIEWS_AT_START = 200

        /** Longest preview; a longer first line is cut. */
        const val MAX_PREVIEW = 160
    }
}
