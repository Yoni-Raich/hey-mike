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

package dev.androidagent.core

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What [ChatStops] needs from the runs; [AgentRuns] on the phone. */
interface StoppableRuns : TurnRunner {
    /** [sessionId] and every chat below it. */
    fun family(sessionId: String): List<String>
    fun ancestorsOf(sessionId: String): List<String>
    /** The chats with a run that has not ended, read now. */
    fun runningChats(): List<String>
    fun stop(sessionId: String)
    fun stop()
}

/**
 * Stop and the queue, chat by chat: a Stop holds what waits in the chat it was
 * pressed in, and no other chat's queue. The queue must be made with
 * `holdPerChat`.
 *
 * - A message sent after a Stop runs at once, beside the held ones, which wait
 *   for [resume]. This also holds for a chat held because the app restarted.
 * - A chat stopped with nothing queued is held only until its run has ended, so
 *   a turn queued while it stops does not start on its own.
 * - A Stop pressed while a turn is still being prepared holds that turn; see
 *   [enqueue].
 */
class ChatStops(
    scope: CoroutineScope,
    private val queue: SessionRunQueue,
    private val runs: StoppableRuns,
) {
    private val everyStop = AtomicLong()
    private val chatStops = ConcurrentHashMap<String, AtomicLong>()

    init {
        // A missed emission only leaves a hold on an empty queue, which the next message drops.
        scope.launch { runs.freed.collect { queue.holds.value.keys.forEach(::dropIfOver) } }
    }

    /** How often [sessionId] was stopped, alone or with all; see [enqueue]. */
    fun stopsOf(sessionId: String): Long = everyStop.get() + (chatStops[sessionId]?.get() ?: 0L)

    /** Hold [sessionId]'s queue, then stop its run and those of its children. */
    fun stop(sessionId: String) {
        chatStops.computeIfAbsent(sessionId) { AtomicLong() }.incrementAndGet()
        // Held first: the end of the run must not start the next turn.
        if (runs.family(sessionId).any { runs.phaseOf(it).let { phase -> phase != null && phase != RunPhase.STOPPING } }) {
            queue.hold(sessionId, QueueHold.STOPPED)
        }
        runs.stop(sessionId)
    }

    /** Hold and stop every chat. */
    fun stopAll() {
        everyStop.incrementAndGet()
        queue.holdAll(QueueHold.STOPPED)
        runs.runningChats().flatMap { listOf(it) + runs.ancestorsOf(it) }.distinct()
            .forEach { queue.hold(it, QueueHold.STOPPED) }
        runs.stop()
    }

    /** Run [turn] now, or steer it into its chat's run. Turns already held in its chat stay held. */
    suspend fun send(turn: QueuedTurn) {
        queue.awaitLoaded()
        val chat = turn.sessionId
        dropIfOver(chat)
        if (queue.holds.value[chat] != null && runs.phaseOf(chat) == null && turn.dispatchAllowed() && runs.start(turn)) return
        queue.submit(turn)
    }

    /**
     * Queue [turn] behind its chat's run. [seenStops] is [stopsOf] when the user
     * tapped Queue: preparing the turn can take a while, and a Stop pressed
     * meanwhile holds it too.
     */
    suspend fun enqueue(turn: QueuedTurn, seenStops: Long = stopsOf(turn.sessionId)) {
        queue.awaitLoaded()
        val chat = turn.sessionId
        if (seenStops == stopsOf(chat)) dropIfOver(chat) else queue.hold(chat, QueueHold.STOPPED)
        queue.enqueue(turn)
    }

    /**
     * Run [turn] now when its chat is idle, beside the held ones as [send]
     * does, or else as a turn of its own behind that chat's run: it never
     * steers. A turn that waits for a usage limit always queues. [seenStops] as in [enqueue].
     */
    suspend fun sendAsTurn(turn: QueuedTurn, seenStops: Long = stopsOf(turn.sessionId)) {
        queue.awaitLoaded()
        val chat = turn.sessionId
        if (!turn.afterLimit && seenStops == stopsOf(chat)) {
            dropIfOver(chat)
            if (queue.holds.value[chat] != null && runs.phaseOf(chat) == null && runs.start(turn)) return
        }
        enqueue(turn, seenStops)
    }

    /** Resume the queue of [open] when it is held; with nothing held there, that of every other chat. */
    fun resume(open: String?) {
        val held = queue.holds.value.keys
        if (open != null && open in held && queue.turns.value.any { it.sessionId == open }) queue.release(open)
        else held.forEach(queue::release)
    }

    private fun dropIfOver(chat: String) {
        if (runs.family(chat).none { runs.phaseOf(it) != null }) queue.releaseIfEmpty(chat)
    }
}
