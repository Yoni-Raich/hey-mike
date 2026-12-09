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
import dev.androidagent.core.RunState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * `NodeState.chats`, rebuilt only for the chats whose facts changed (ruling 21).
 *
 * Each chat's facts are first cut down to what a summary reads: of a run, its phase, id, tool,
 * screen control, stop and start; never its text, so a reply streamed in 200 pieces changes no
 * summary. A chat whose cut-down facts (and its helpers' needs) are what they were keeps the very
 * same summary instance (`===`), and when no summary changed the list itself is the same
 * instance, so the flow emits nothing.
 *
 * The list is in order of latest activity first, as `NodeState.chats` says; pinning moves no chat
 * in it, the UI orders its pinned section by `pinOrder`. Chats with the same activity keep the
 * newest created first, then their ids.
 *
 * State: [cache], [last], [built] and [pairs] are written only inside the one `map` of [chats], which runs its calls
 * one after another, so they need no lock.
 */
internal class ChatListProjector(scope: CoroutineScope, facts: Flow<Map<String, ChatFacts>>) {
    private class Entry(val key: ChatFacts, val need: ChatStatus?, val summary: ChatSummary)

    private val cache = HashMap<String, Entry>()
    private var last: List<ChatSummary> = emptyList()

    /** How many summaries were built, for tests: one per chat whose facts changed. */
    @Volatile
    var built: Int = 0
        private set

    /** A value of [chats] with the facts it was built from. */
    class Projected(val facts: Map<String, ChatFacts>, val chats: List<ChatSummary>)

    private val pairs = MutableStateFlow(Projected(emptyMap(), emptyList()))

    /**
     * Each value of [chats] with the facts it was built from, set in the same step as [chats]: a
     * reader that needs a chat's facts and its summary (`ChatState`) never pairs new facts with
     * an old summary (task 16).
     */
    val projected: StateFlow<Projected> = pairs.asStateFlow()

    val chats: StateFlow<List<ChatSummary>> =
        facts.map { all -> project(all).also { pairs.value = Projected(all, it) } }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private fun project(all: Map<String, ChatFacts>): List<ChatSummary> {
        val keys = all.mapValues { (_, facts) -> keyOf(facts) }
        val shown = HashMap<String, ShownStatus>()
        val visiting = HashSet<String>()

        // A chat's status, with the needs of its helpers' own chats; a loop of helpers is cut.
        fun shownOf(id: String): ShownStatus? {
            shown[id]?.let { return it }
            val facts = keys[id] ?: return null
            if (!visiting.add(id)) return null
            val result = statusOf(facts, needOf(facts, ::shownOf))
            visiting.remove(id)
            shown[id] = result
            return result
        }

        cache.keys.retainAll(keys.keys)
        val summaries = keys.map { (id, key) ->
            val need = needOf(key, ::shownOf)
            val old = cache[id]
            if (old != null && old.key == key && old.need == need) {
                old.summary
            } else {
                val status = shownOf(id) ?: statusOf(key, need)
                built++
                summaryOf(key, status, TitleView.of(key.session)).also { cache[id] = Entry(key, need, it) }
            }
        }.sortedWith(compareByDescending<ChatSummary> { it.lastActivityAt }.thenByDescending { it.createdAt }.thenBy { it.id })

        if (summaries.size == last.size && summaries.indices.all { summaries[it] === last[it] }) return last
        last = summaries
        return summaries
    }

    /** The card status of the first helper's own chat that waits for the user, earliest declared first. */
    private fun needOf(facts: ChatFacts, shownOf: (String) -> ShownStatus?): ChatStatus? =
        facts.helpers.filter { it.state == AgentTaskStatus.WAITING_FOR_USER }
            .mapNotNull { helper -> helper.sessionId?.let(shownOf)?.status?.takeIf { it in CARD_STATUSES } }
            .minByOrNull { it.ordinal }

    private companion object {
        /** [facts] with what no summary reads taken out: the runs keep only their key. */
        fun keyOf(facts: ChatFacts): ChatFacts = facts.copy(run = facts.run?.let(::runKey), outcome = facts.outcome?.let(::runKey))

        /**
         * The part of a run a summary reads. A live run's text is dropped; an ended run keeps its
         * status, which is its failure sentence and does not stream.
         */
        fun runKey(run: RunState): RunState = RunState(
            phase = run.phase,
            status = if (run.active) "" else run.status,
            controlling = run.controlling,
            toolName = run.tool,
            stopConfirmed = run.stopConfirmed,
            outcomeUnknown = run.outcomeUnknown,
            runId = run.runId,
            limit = run.limit,
            stopped = run.stopped,
            startedAt = run.startedAt,
        )
    }
}
