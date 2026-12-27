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

package dev.androidagent.uilogic

import dev.androidagent.core.VoiceNotes
import java.io.File
import java.util.UUID
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable

/** The microphone. Its calls come one at a time, and never on the main thread. */
interface RecordingDevice {
    fun start(file: File)
    fun pause()
    fun resume()
    /** The loudest reading since the last call, 0..32767. */
    fun amplitude(): Int
    /** Ends the recording; its file is complete then. */
    fun finish()
    /** Ends the recording, in whatever state it is. */
    fun abort()
}

enum class RecordingPhase {
    /** The finger is on the button: letting go sends. */
    HOLDING,
    /** Goes on without the finger. */
    LOCKED,
    PAUSED,
}

/** The recording under way, for the chat [sessionId]. */
data class Recording(
    val id: String,
    val sessionId: String,
    val phase: RecordingPhase = RecordingPhase.HOLDING,
    /** As long as a voice message can be: it can be sent, not continued. */
    val full: Boolean = false,
) {
    val running: Boolean get() = phase != RecordingPhase.PAUSED
}

/** What a recording shows while it runs: its length, and the last readings of the microphone from 0 to 100. */
data class RecordingMeter(val millis: Long = 0, val levels: List<Int> = emptyList())

/** A finished recording. [file] still lies in the recorder's own folder. */
class Recorded(val id: String, val sessionId: String, val file: File, val millis: Long, val levels: List<Int>)

/**
 * One voice message being recorded, from the press to Send or Delete.
 *
 * It never sends by itself: whatever interrupts a recording pauses it, and
 * only the user's release or tap finishes it. Its functions are for the main
 * thread and change [state] at once; the microphone follows in the same order.
 */
class VoiceRecorder(
    private val scope: CoroutineScope,
    /** Runs one thing at a time, in order. */
    private val io: CoroutineContext,
    private val folder: File,
    private val device: RecordingDevice,
    private val now: () -> Long,
    private val tick: suspend () -> Unit = { delay(TICK_MS) },
) {
    private val current = MutableStateFlow<Recording?>(null)
    val state = current.asStateFlow()
    /** Long enough to be a message. */
    val holdsAWord: Boolean get() = millis() >= MIN_MS
    private val reading = MutableStateFlow(RecordingMeter())
    val meter = reading.asStateFlow()
    private val failures = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** What went wrong with the microphone, to tell the user. */
    val problems = failures.asSharedFlow()
    private val levels = mutableListOf<Int>()
    private var before = 0L
    private var since: Long? = null
    private var ticking: Job? = null

    init {
        // A recording the app was closed in has no end, so it cannot be played or sent.
        onDevice { folder.listFiles()?.forEach { it.delete() } }
    }

    /** False when a recording is under way already. */
    fun start(sessionId: String): Boolean {
        if (current.value != null) return false
        val take = Recording(UUID.randomUUID().toString(), sessionId)
        levels.clear(); before = 0; since = null
        reading.value = RecordingMeter()
        current.value = take
        val started = onDevice { folder.mkdirs(); device.start(fileOf(take.id)) }
        ticking = scope.launch {
            val failure = started.await().exceptionOrNull()
            if (current.value?.id != take.id) return@launch
            if (failure != null) {
                close(take.id)
                failures.tryEmit("The microphone could not be used. Another app may be using it.")
                return@launch
            }
            // The clock starts with the microphone, not with the finger.
            if (current.value?.running == true) since = now()
            while (true) { tick(); read(take.id) }
        }
        return true
    }

    private suspend fun read(id: String) {
        if (since == null) return
        val loud = onDevice { device.amplitude() }.await().getOrDefault(0)
        if (current.value?.id != id || since == null) return
        levels += VoiceNotes.level(loud)
        reading.value = RecordingMeter(millis(), levels.takeLast(SHOWN))
        if (millis() >= MAX_MS) { halt(full = true) }
    }

    /** The finger let the recording go on without it. */
    fun lock() = change(RecordingPhase.HOLDING) { it.copy(phase = RecordingPhase.LOCKED) }

    fun pause() { if (current.value?.phase == RecordingPhase.LOCKED) halt() }

    fun resume() {
        val take = current.value?.takeIf { it.phase == RecordingPhase.PAUSED && !it.full } ?: return
        current.value = take.copy(phase = RecordingPhase.LOCKED)
        since = now()
        val resumed = onDevice { device.resume() }
        scope.launch {
            if (resumed.await().isFailure && current.value?.id == take.id) { halt(); failures.tryEmit("The recording could not go on. You can still send what there is.") }
        }
    }

    /** The app left the screen, a call came in, the touch was taken away: keep what was said and wait. */
    fun interrupt() {
        val take = current.value ?: return
        if (take.phase == RecordingPhase.HOLDING && !holdsAWord) cancel() else if (take.running) halt()
    }

    /** Delete the recording. */
    fun cancel() { current.value?.let { close(it.id) } }

    /** End the recording to send it. Null, and nothing is kept, when it is too short to hold a word. Throws when it could not be written. */
    suspend fun finish(): Recorded? {
        val take = current.value ?: return null
        val length = millis()
        if (!holdsAWord) { close(take.id); return null }
        val heard = levels.toList()
        end()
        val finished = onDevice { device.finish() }
        withContext(NonCancellable) { finished.await() }.onFailure {
            onDevice { fileOf(take.id).delete() }
            error("The recording could not be saved.")
        }
        return Recorded(take.id, take.sessionId, fileOf(take.id), length, heard)
    }

    private fun halt(full: Boolean = false) {
        val take = current.value ?: return
        before = millis(); since = null
        current.value = take.copy(phase = RecordingPhase.PAUSED, full = full)
        reading.value = RecordingMeter(before, levels.takeLast(SHOWN))
        onDevice { device.pause() }
    }

    private fun close(id: String) {
        end()
        onDevice { try { device.abort() } finally { fileOf(id).delete() } }
    }

    private fun end() {
        ticking?.cancel(); ticking = null
        since = null
        current.value = null
    }

    private fun change(from: RecordingPhase, to: (Recording) -> Recording) { current.value?.takeIf { it.phase == from }?.let { current.value = to(it) } }
    private fun millis(): Long = before + (since?.let { now() - it } ?: 0)
    private fun fileOf(id: String) = VoiceNotes.file(folder, id)
    private fun <T> onDevice(block: () -> T): Deferred<Result<T>> = scope.async(io) { runCatching(block) }

    companion object {
        /** Shorter than this is a tap, not a message. */
        const val MIN_MS = 500L
        /** As much as the model that listens takes. */
        const val MAX_MS = 20 * 60_000L
        const val TICK_MS = 80L
        /** As many readings as the widest waveform draws. */
        const val SHOWN = 96
    }
}
