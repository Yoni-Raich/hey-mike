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

import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class QueuedTurn(
    val id: String = UUID.randomUUID().toString(),
    val sessionId: String,
    val prompt: String,
    val imagePaths: List<String> = emptyList(),
    val model: String? = null,
    val effort: String? = null,
    val skill: AgentSkill? = null,
    /** Run in plan mode: agree a plan before acting. */
    val planMode: Boolean = false,
    /**
     * The engine [model] belongs to. The chat moves to it before the turn
     * runs, so a model picked for one engine is never sent to the other.
     * Null keeps the chat's own engine.
     */
    val engine: EngineKind? = null,
    /**
     * The user's earlier message this one takes the place of: that message and
     * everything after it are deleted as the turn starts. Such a turn is only
     * started in an idle chat; it never steers and never waits in the queue.
     */
    val replaces: String? = null,
    /** The user's original text when [prompt] also carries app-supplied context. */
    val displayPrompt: String? = null,
    /**
     * Epoch millis after which this turn is stale and must not start.
     *
     * Null for anything a person just sent: they are waiting for it, however
     * long the queue takes. A turn a rule queued is different — "post this at
     * 19:00" that finally reaches the device at 23:40 is not a late success,
     * it is the wrong action — so an automation sets a deadline and the queue
     * drops the turn rather than running it long after its moment.
     */
    val validUntil: Long? = null,
    /**
     * The user said this in a live call: the chat holds their words already and [prompt] tells them, from
     * the message of this time on. Nothing is added to the chat for it.
     */
    val spokenSince: Long? = null,
    /** App-supplied child context must never masquerade as the user's words or answer a gate. */
    val agentContext: Boolean = false,
    /** The recording [prompt] was written down from. The chat shows it; the engine gets only the words, unless [sendRecording]. */
    val recording: String? = null,
    /** The model hears [recording] itself: [prompt] only says that it is there, and the chat has no words for it. */
    val sendRecording: Boolean = false,
    /** A follow-up must stay behind the interrupted task across retries and restarts. */
    val afterLimit: Boolean = false,
    /** Recovery work loses permission after Stop or a restart; it must not be replayed. */
    val requiresLiveGuard: Boolean = false,
    @kotlinx.serialization.Transient val dispatchGuard: (() -> Boolean)? = null,
)

/** Why a chat's queued turns wait for the user; see [SessionRunQueue.holds]. */
enum class QueueHold { STOPPED, RESTARTED }

/**
 * Turns wait here only while every run is busy, or while their own chat is
 * still running; a chat that is free starts at once, beside the others.
 * FIFO otherwise. Restored work requires explicit Resume.
 *
 * Pausing (Stop, voice) holds the work that was already waiting. A message the
 * user submits afterwards is a request to run now, so it runs as soon as the
 * device is free even while the queue is paused; the held work still waits
 * for Resume.
 *
 * With `holdPerChat` a chat can be held instead ([hold], [holdAll]): its
 * queued turns, and any turn queued for it later, wait until [release] or
 * [sendNow], or until its last queued turn leaves the queue, while other chats
 * go on. Loading a saved queue then holds each chat with turns
 * ([QueueHold.RESTARTED]) and does not pause the whole queue. Holds are not
 * saved. Without `holdPerChat` there are no holds and loading pauses as above.
 */
class SessionRunQueue(
    private val scope: CoroutineScope,
    private val coordinator: TurnRunner,
    private val store: SessionStore,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Told about a turn dropped for being stale, so it is reported rather than vanishing. */
    private val onExpired: (QueuedTurn) -> Unit = {},
    /** Hold chats one by one instead of pausing the whole queue when a saved queue is loaded. */
    private val holdPerChat: Boolean = false,
    private val lastRun: (String) -> RunState? = { null },
) {
    private val lock = Mutex()
    private val pending = MutableStateFlow<List<QueuedTurn>>(emptyList())
    val turns = pending.asStateFlow()
    private val pausedState = MutableStateFlow(false)
    val paused = pausedState.asStateFlow()

    // Guards the holds together with the in-memory queue, so a hold is
    // dropped, or kept, in one step with the check of the chat's turns.
    private val holdLock = Any()
    private val holdState = MutableStateFlow<Map<String, QueueHold>>(emptyMap())
    /** The chats whose queued turns wait for the user, with why. Always empty when `holdPerChat` is false. */
    val holds = holdState.asStateFlow()
    // The turn dispatch took out of the list to start, until that start is
    // decided. It still counts as queued for the holds, so a start that fails
    // and puts it back never finds its chat's hold judged by the gap.
    private var inFlight: QueuedTurn? = null

    // Turns submitted since the last pause, which that pause does not hold
    // back. Not persisted: after a restart everything waits for Resume again.
    private val submittedNow: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
    private val loaded = scope.launch {
        lock.withLock {
            pending.value = store.loadQueuedTurns()
            if (holdPerChat) {
                // Each chat with saved turns waits for the user, not the whole queue.
                synchronized(holdLock) {
                    holdState.value = pending.value.associate { it.sessionId to QueueHold.RESTARTED } + holdState.value
                }
            } else if (pending.value.isNotEmpty()) {
                pausedState.value = true
            }
        }
    }

    init {
        scope.launch {
            loaded.join()
            coordinator.freed.collect { dispatch() }
        }
    }

    /** Returns once the saved queue was read, with its holds. */
    suspend fun awaitLoaded() = loaded.join()

    suspend fun submit(request: QueuedTurn) {
        loaded.join()
        lock.withLock {
            if (!request.dispatchAllowed()) return
            check(store.getSession(request.sessionId) != null) { "Chat no longer exists." }
            val phase = coordinator.phaseOf(request.sessionId)
            if (phase != null && !request.requiresLiveGuard) {
                check(phase != RunPhase.STARTING && phase != RunPhase.STOPPING) { "Wait for the current turn to start or stop." }
                check(request.imagePaths.isEmpty() && !request.sendRecording) { "Send attachments after this run finishes." }
                coordinator.steer(request.sessionId, request.prompt)
                return
            }
            // Leave room for the continuation even when all slots are waiting on it.
            val sameChat = pending.value.filter { it.sessionId == request.sessionId }
            val unblocks = sameChat.isNotEmpty() && sameChat.all { it.afterLimit } && !request.afterLimit
            check(unblocks || pending.value.size < MAX_QUEUED) { "The queue is full. Cancel a queued task first." }
            submittedNow += request.id
            save(pending.value + request)
        }
        dispatch()
    }

    /**
     * Queue [request] as a turn of its own, even while its chat is running: it
     * starts when that run ends, never as steering input for it. Steering is
     * [submit]'s job. The user asked for this turn after any earlier pause, so
     * that pause does not hold it; Stop on the run it waits for does.
     *
     * [seenPauses] is [pauses] when the user tapped Queue. Preparing the turn
     * can take a while (a file copied to a computer), and a Stop pressed
     * meanwhile must hold it too, not let it start the moment the run ends.
     */
    suspend fun enqueue(request: QueuedTurn, seenPauses: Long = pauses) {
        loaded.join()
        lock.withLock {
            check(request.dispatchAllowed()) { "This task can no longer start." }
            check(request.prompt.isNotBlank() || request.imagePaths.isNotEmpty()) { "Type a message to queue." }
            check(store.getSession(request.sessionId) != null) { "Chat no longer exists." }
            check(pending.value.size < MAX_QUEUED) { "The queue is full. Cancel a queued task first." }
            if (seenPauses == pauses) submittedNow += request.id
            save(pending.value + request)
        }
        dispatch()
    }

    /**
     * Run [block] only while [sessionId] is not running and has nothing queued,
     * and start no queued turn until it returns. A model picked for the next
     * message, on the other engine, moves the chat with this: never under a
     * running turn, never ahead of a turn that was queued with its own model.
     * False when the chat was busy and [block] did not run.
     */
    suspend fun ifIdle(sessionId: String, block: suspend () -> Unit): Boolean {
        loaded.join()
        return lock.withLock {
            if (coordinator.phaseOf(sessionId) != null || pending.value.any { it.sessionId == sessionId }) return@withLock false
            block()
            true
        }
    }

    private val pauseCount = java.util.concurrent.atomic.AtomicLong()
    /** How many times the queue was paused; see [enqueue]. */
    val pauses: Long get() = pauseCount.get()

    /** Hold everything waiting now; only turns submitted after this may start until [resume]. */
    fun pause() {
        pauseCount.incrementAndGet()
        submittedNow.clear()
        pausedState.value = true
    }
    suspend fun resume() { loaded.join(); pausedState.value = false; dispatch() }
    suspend fun cancel(id: String) { loaded.join(); lock.withLock { save(pending.value.filterNot { it.id == id }) } }
    suspend fun cancelSession(id: String) { loaded.join(); lock.withLock { save(pending.value.filterNot { it.sessionId == id }) } }

    /**
     * Hold [sessionId]'s queued turns, and any turn queued for it later. Kept
     * also when it has none yet, so a turn queued while a stop is under way
     * cannot start the moment that run ends. Does nothing without `holdPerChat`.
     */
    fun hold(sessionId: String, reason: QueueHold) {
        if (!holdPerChat) return
        synchronized(holdLock) { holdState.value = holdState.value + (sessionId to reason) }
        redispatch()
    }

    /** Hold every chat that has queued turns. Does nothing without `holdPerChat`. */
    fun holdAll(reason: QueueHold) {
        if (!holdPerChat) return
        synchronized(holdLock) {
            val chats = pending.value.map { it.sessionId } + listOfNotNull(inFlight?.sessionId)
            holdState.value = holdState.value + chats.distinct().associateWith { reason }
        }
        redispatch()
    }

    /** End [sessionId]'s hold, so its queued turns may start again. Does nothing without `holdPerChat`. */
    fun release(sessionId: String) {
        if (!holdPerChat) return
        synchronized(holdLock) { holdState.value = holdState.value - sessionId }
        redispatch()
    }

    /** Drop the hold when the chat has no queued turn, in one step with the check. True when it was dropped. */
    fun releaseIfEmpty(sessionId: String): Boolean = synchronized(holdLock) {
        if (sessionId !in holdState.value || pending.value.any { it.sessionId == sessionId } ||
            inFlight?.sessionId == sessionId
        ) return@synchronized false
        holdState.value = holdState.value - sessionId
        true
    }

    /**
     * Replace the text of a waiting turn. Its id, place, model, effort,
     * engine, skill and plan mode stay; the shown text is the new text, and a
     * recording that says something else goes.
     * False when it is gone or has started. Throws [IllegalStateException]
     * ("Type a message to queue."), as [enqueue] does, when [prompt] is blank
     * and the turn carries no images; the turn is then left unchanged.
     */
    suspend fun edit(id: String, prompt: String): Boolean {
        loaded.join()
        return lock.withLock {
            val at = pending.value.indexOfFirst { it.id == id }
            if (at < 0) return@withLock false
            check(prompt.isNotBlank() || pending.value[at].imagePaths.isNotEmpty()) { "Type a message to queue." }
            save(pending.value.toMutableList().apply { this[at] = this[at].copy(prompt = prompt, displayPrompt = null, recording = null, sendRecording = false) })
            true
        }
    }

    enum class SentNow {
        /**
         * Moved to the front of its chat's turns and released; it starts as
         * soon as a run is free. Also while the whole queue is paused, and
         * also when no run is free at this moment.
         */
        STARTED,
        /** The chat's run took it as steering, and it left the queue. */
        STEERED,
        /** Its chat runs and cannot take it as steering now; it stays queued where it was. */
        CANNOT_NOW,
        /** No waiting turn has this id. */
        GONE,
    }

    /**
     * Start a waiting turn ahead of its chat's other turns, or steer it into
     * the chat's run. A chat that is not running loses its hold and the turn
     * goes first among its turns ([SentNow.STARTED]). A running chat takes it
     * as steering when it can: not starting or stopping, no images, no app
     * context, no live guard, and the runner confirms the steer
     * ([TurnRunner.trySteer]); else [SentNow.CANNOT_NOW] and the turn stays
     * where it was, its chat's hold untouched.
     *
     * The turn leaves the queue only after the steer was confirmed. A crash
     * between that and the save can deliver its text a second time after a
     * restart: a duplicate, never a loss.
     */
    suspend fun sendNow(id: String): SentNow {
        loaded.join()
        val sent = lock.withLock {
            val turn = pending.value.firstOrNull { it.id == id } ?: return@withLock SentNow.GONE
            val phase = coordinator.phaseOf(turn.sessionId)
            if (phase == null) {
                val list = pending.value.toMutableList()
                val front = list.indexOfFirst { it.sessionId == turn.sessionId }
                list.removeAt(list.indexOfFirst { it.id == id })
                list.add(front, turn)
                save(list)
                synchronized(holdLock) { holdState.value = holdState.value - turn.sessionId }
                submittedNow += turn.id
                return@withLock SentNow.STARTED
            }
            // As in submit: a turn that needs a live guard is never steered, and
            // app-supplied context never passes as the user's words.
            if (phase == RunPhase.STARTING || phase == RunPhase.STOPPING || turn.imagePaths.isNotEmpty() ||
                turn.requiresLiveGuard || turn.agentContext || turn.sendRecording
            ) return@withLock SentNow.CANNOT_NOW
            if (!coordinator.trySteer(turn.sessionId, turn.prompt)) return@withLock SentNow.CANNOT_NOW
            save(pending.value.filterNot { it.id == id })
            SentNow.STEERED
        }
        if (sent == SentNow.STARTED) dispatch()
        return sent
    }

    private fun redispatch() { scope.launch { loaded.join(); dispatch() } }

    /**
     * Write [value] as the queue. [starting] is the turn dispatch takes out to
     * start: until [settled] it still counts as queued for the holds.
     */
    private suspend fun save(value: List<QueuedTurn>, starting: QueuedTurn? = null) {
        store.saveQueuedTurns(value)
        synchronized(holdLock) {
            // A hold ends when its chat's last turn leaves the queue. A turn out
            // only to be started is not gone yet.
            if (holdState.value.isNotEmpty()) {
                val before = pending.value.mapTo(HashSet()) { it.sessionId }
                inFlight?.let { before += it.sessionId }
                val after = value.mapTo(HashSet()) { it.sessionId }
                starting?.let { after += it.sessionId }
                val left = before - after
                if (left.isNotEmpty()) holdState.value = holdState.value - left
            }
            inFlight = starting
            pending.value = value
        }
    }

    /**
     * The start of the turn in flight is decided (started, refused and put
     * back, or failed). When it did not go back, its
     * chat's hold, if any, was placed after the turn was chosen (a held chat's
     * turn is never chosen), so it stays, as a hold on a chat with no turns.
     */
    private fun settled() = synchronized(holdLock) { inFlight = null }

    private suspend fun dispatch() = lock.withLock {
        // One turn per free run, until the runs or the startable turns run out.
        val refused = mutableSetOf<String>()
        while (coordinator.canStart()) {
            // Stale turns are dropped before anything is chosen, so an expired one
            // at the head cannot hold up the turn behind it.
            val now = clock()
            val permitted = pending.value.filter { it.dispatchAllowed() }
            if (permitted.size != pending.value.size) save(permitted)
            val fresh = permitted.filter { it.validUntil == null || it.validUntil >= now }
            if (fresh.size != pending.value.size) {
                val dropped = pending.value - fresh.toSet()
                save(fresh)
                dropped.forEach { onExpired(it) }
            }
            // While paused, only turns submitted since the pause may start. A
            // chat still running keeps its next turn until that run ends; a
            // held chat keeps all of its turns.
            // Read the runner directly. The recovery observer can lag behind the free slot.
            // Save the hold across a second limit, a failed retry or a restart.
            val ready = fresh.map { turn ->
                if (!turn.afterLimit) return@map turn
                val result = lastRun(turn.sessionId)
                if (result?.outcome == RunOutcome.COMPLETED && result.limit == null) {
                    turn.copy(afterLimit = false)
                } else turn
            }
            if (ready != fresh) save(ready)
            val held = holdState.value
            val next = ready.firstOrNull { turn ->
                !turn.afterLimit &&
                turn.sessionId !in refused && turn.sessionId !in held && (!pausedState.value || turn.id in submittedNow) &&
                    coordinator.phaseOf(turn.sessionId) == null
            } ?: return@withLock
            // Dequeue durably before starting, so a process crash cannot replay side effects.
            val at = pending.value.indexOf(next)
            save(pending.value - next, starting = next)
            // Whatever happens from here (a guard or a write that throws), the
            // turn is no longer in flight once this pass over it ends.
            try {
                if (!next.dispatchAllowed()) { submittedNow -= next.id; continue }
                if (coordinator.start(next)) { submittedNow -= next.id; continue }
                // Its chat started some other way since it was chosen (a child's
                // update, a recovery). The turn goes back where it was and waits
                // for that run, instead of joining it as an instruction.
                save(pending.value.toMutableList().apply { add(at.coerceIn(0, size), next) })
                refused += next.sessionId
            } finally {
                settled()
            }
        }
    }

    companion object {
        const val MAX_QUEUED = 32
    }
}

internal fun QueuedTurn.dispatchAllowed(): Boolean = !requiresLiveGuard || dispatchGuard?.invoke() == true
