// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.voice

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull

/** The media connection of a call, after it was up once. */
enum class MediaConnection { CONNECTED, INTERRUPTED, LOST }

/**
 * Decides when a call whose connection broke is over. WebRTC repairs a short break by itself, such as a
 * change from Wi-Fi to mobile data, so a break ends the call only when it lasts longer than [graceMs].
 */
internal class VoiceConnectionWatch(
    private val scope: CoroutineScope,
    private val graceMs: Long = 8_000,
    /** True while the connection is broken and may still come back. */
    private val interrupted: (Boolean) -> Unit,
    private val lost: suspend () -> Unit,
) {
    private var waiting: Job? = null
    private var ended = false

    @Synchronized fun changed(state: MediaConnection) {
        if (ended) return
        when (state) {
            MediaConnection.CONNECTED -> if (waiting != null) {
                waiting?.cancel()
                waiting = null
                interrupted(false)
            }
            MediaConnection.INTERRUPTED -> if (waiting == null) {
                interrupted(true)
                waiting = scope.launch { delay(graceMs); end() }
            }
            MediaConnection.LOST -> {
                waiting?.cancel()
                waiting = null
                scope.launch { end() }
            }
        }
    }

    private suspend fun end() {
        synchronized(this) { if (ended) return; ended = true }
        lost()
    }

    @Synchronized fun close() {
        ended = true
        waiting?.cancel()
        waiting = null
    }
}

/**
 * Wait until the offer has an address the service can answer. Gathering ends only when every network
 * interface was tried, and one that does not answer keeps it open for many seconds; the addresses found
 * [settleMs] after the first one are enough for a call.
 */
internal suspend fun awaitLocalCandidates(
    first: CompletableDeferred<Unit>,
    complete: CompletableDeferred<Unit>,
    settleMs: Long = 1_000,
    limitMs: Long = 15_000,
) {
    withTimeout(limitMs) { select { first.onAwait {}; complete.onAwait {} } }
    withTimeoutOrNull(settleMs) { complete.await() }
}

/** How long each step of a voice start took, for the log. No text or audio of the call. */
internal class VoiceTimings(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private val began = now()
    private val steps = mutableListOf<Pair<String, Long>>()

    @Synchronized fun mark(step: String) { if (steps.none { it.first == step }) steps += step to now() - began }

    @Synchronized override fun toString(): String = steps.joinToString { (step, at) -> "$step $at ms" }
}
