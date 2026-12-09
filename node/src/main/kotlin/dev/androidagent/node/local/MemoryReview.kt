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

import dev.androidagent.core.ConsolidationOutput
import dev.androidagent.core.EngineKind
import dev.androidagent.core.SessionStore
import dev.androidagent.core.UserMemoryConsolidator
import dev.androidagent.core.UserMemoryStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The memory review: what the phone's `UserMemoryConsolidationKeeper` does that needs no Android,
 * written once. It picks the chats with new messages and builds the digest
 * ([UserMemoryConsolidator.buildDigest]), asks one engine one question, checks the reply
 * ([UserMemoryConsolidator.parseOutput]) and saves the result through [UserMemoryStore]
 * (`recordConsolidation`). An in-process timer runs it at the nightly hour; [runNow] runs it at
 * once.
 *
 * **The one turn is [runner]'s.** The keeper asks its question as an ephemeral, tool-less call with
 * system instructions (`CodexOneShotRunner` on a side Codex home, `ClaudeCodeEngine.runOneShot`).
 * `:core`'s `AgentEngine` has no such call: a chat turn makes a saved thread. So the review runs
 * only with a [runner]; with none, [runNow] answers [Start.UNSUPPORTED] and [nextRunAt] stays null.
 * The engines are asked in the default engine's order, the default first.
 *
 * State: [busy] and the claim on a run are one [AtomicBoolean] and its flow; the timer's job is
 * under [lock]. No lock is held across a suspension. Both run on [scope].
 */
internal class MemoryReview(
    private val scope: CoroutineScope,
    private val store: UserMemoryStore,
    private val sessions: SessionStore,
    private val runner: Runner?,
    /** The nightly review is off in the settings file (ruling 27). */
    private val nightlyOff: () -> Boolean,
    private val defaultEngine: () -> EngineKind,
    private val clock: () -> Long,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    /** Ask [engine] once, with [instructions] as its system prompt and no tools; its whole reply. Throws when the engine cannot answer. */
    fun interface Runner {
        suspend fun complete(engine: EngineKind, instructions: String, prompt: String): String
    }

    enum class Start { STARTED, BUSY, UNSUPPORTED }

    private val running = AtomicBoolean(false)
    private val mutableBusy = MutableStateFlow(false)

    /** A review runs. */
    val busy: StateFlow<Boolean> = mutableBusy.asStateFlow()

    private val mutableNext = MutableStateFlow<Long?>(null)

    /** When the timer runs the next review, epoch milliseconds; null when it will not. */
    val nextRunAt: StateFlow<Long?> = mutableNext.asStateFlow()

    private val lock = Any()
    private var timer: Job? = null
    private var closed = false

    /** Start a review now, whatever the hour and the switches, as the phone's "Run now" does. */
    fun runNow(): Start {
        val runner = runner ?: return Start.UNSUPPORTED
        return if (start(force = true, runner)) Start.STARTED else Start.BUSY
    }

    /** Set the timer again from the store's settings and the last run; call after either changes. */
    fun arm() {
        val at = runner?.let { planned() }?.let { maxOf(it, clock() + SOON_MILLIS) }
        synchronized(lock) {
            timer?.cancel()
            timer = null
            if (closed) return
            mutableNext.value = at
            if (at == null) return
            timer = scope.launch {
                delay(at - clock())
                runner?.let { start(force = false, it) }
            }
        }
    }

    fun close() {
        synchronized(lock) {
            closed = true
            timer?.cancel()
            timer = null
            mutableNext.value = null
        }
    }

    private fun planned(): Long? =
        if (nightlyOff()) null else UserMemoryConsolidator.nextRunAtMillis(store.config(), clock(), zone())

    /** False when a review already runs. The run ends by setting the timer again. */
    private fun start(force: Boolean, runner: Runner): Boolean {
        if (!running.compareAndSet(false, true)) return false
        mutableBusy.value = true
        val job = scope.launch { review(force, runner) }
        job.invokeOnCompletion {
            running.set(false)
            mutableBusy.value = false
            arm()
        }
        return true
    }

    /** The keeper's `run`, with the engine call given to [runner]. */
    private suspend fun review(force: Boolean, runner: Runner) {
        val config = store.config()
        if (!force) {
            if (!config.enabled || !config.autoLearn) return
            val due = UserMemoryConsolidator.nextRunAtMillis(config, clock(), zone()) ?: return
            if (due > clock() + DUE_SLACK_MILLIS) return
        }
        try {
            val digest = UserMemoryConsolidator.buildDigest(sessions, config.lastConsolidatedAt, emptySet(), zone())
            if (digest.isEmpty) {
                store.recordConsolidation(ok = true, summary = "Up to date · no new chats", processedChats = 0)
                return
            }
            val current = store.read()
            val reply = ask(runner, UserMemoryConsolidator.CONSOLIDATION_INSTRUCTIONS, UserMemoryConsolidator.buildPrompt(current, digest))
            when (val parsed = UserMemoryConsolidator.parseOutput(reply, current)) {
                ConsolidationOutput.NoChanges -> store.recordConsolidation(
                    ok = true,
                    summary = "Reviewed ${digest.chatCount} chat(s) · no durable changes",
                    processedChats = digest.chatCount,
                    newWatermark = digest.latestMessageAt,
                )
                is ConsolidationOutput.Updated -> store.recordConsolidation(
                    ok = true,
                    summary = "Updated from ${digest.chatCount} chat(s)",
                    processedChats = digest.chatCount,
                    newWatermark = digest.latestMessageAt,
                    updatedProfile = parsed.profile,
                )
                is ConsolidationOutput.Invalid -> store.recordConsolidation(ok = false, summary = parsed.reason, processedChats = digest.chatCount)
            }
        } catch (cancelled: CancellationException) {
            runCatching { store.recordConsolidation(ok = false, summary = "Stopped before finishing", processedChats = 0) }
            throw cancelled
        } catch (_: Exception) {
            // The engine's own message may name a path or an account: it is not kept.
            runCatching { store.recordConsolidation(ok = false, summary = FAILED, processedChats = 0) }
        }
    }

    /** The default engine first, then the other; the first reply wins. */
    private suspend fun ask(runner: Runner, instructions: String, prompt: String): String {
        val first = defaultEngine().takeIf { it == EngineKind.CLAUDE } ?: EngineKind.CODEX
        val order = listOf(first, if (first == EngineKind.CLAUDE) EngineKind.CODEX else EngineKind.CLAUDE)
        var last: Exception? = null
        for (engine in order) {
            try {
                return runner.complete(engine, instructions, prompt)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                last = failure
            }
        }
        throw last ?: IllegalStateException(FAILED)
    }

    private companion object {
        /** The keeper's: a timer never fires sooner than this, so a review that is due at once cannot spin. */
        const val SOON_MILLIS = 5_000L
        const val DUE_SLACK_MILLIS = 60_000L
        const val FAILED = "The review could not reach Codex or Claude."
    }
}
