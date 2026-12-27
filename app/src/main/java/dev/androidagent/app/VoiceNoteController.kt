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

package dev.androidagent.app

import dev.androidagent.app.ui.AgentUiState
import dev.androidagent.app.ui.RecordingControls
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RecordingShape
import dev.androidagent.core.VoiceNote
import dev.androidagent.core.VoiceNotes
import dev.androidagent.uilogic.Recorded
import dev.androidagent.uilogic.RecordingPhase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Voice messages on the chat page: the hold on the voice button, and the
 * bubbles that are not in their chat yet. What is sent goes to the chat it was
 * recorded in, with the model that chat had then, also when another is open.
 */
internal class VoiceNoteController(
    private val graph: AgentGraph,
    private val mutable: MutableStateFlow<AgentUiState>,
    scope: CoroutineScope,
    /** The chat's next turn, with no words yet. Null, with the reason shown, when it cannot go. */
    private val turnOf: (chat: String) -> QueuedTurn?,
    /** Throws while the chat's conversation is held open on its computer. */
    private val checkFree: suspend (VoiceNote) -> Unit,
    private val applyNextPick: suspend (chat: String) -> Unit,
) : RecordingControls {
    private val recorder get() = graph.recorder
    override val meter get() = recorder.meter
    private var turn: QueuedTurn? = null
    /** Recordings that are being written to their chat's folder, by chat. */
    private val ending = mutableMapOf<String, String>()
    private val waitUntilReady: suspend (VoiceNote) -> Unit = { ready(it) }

    init {
        graph.voiceNoteReady = waitUntilReady
        scope.launch { recorder.state.collect { now -> mutable.update { it.copy(recording = now) } } }
        scope.launch { recorder.problems.collect(::show) }
        scope.launch { graph.voicePlayerProblems.collect(::show) }
        scope.launch {
            graph.voiceMessages.pending.collectLatest { now ->
                val gone = mutable.value.voiceNotes.filter { old -> now.none { it.id == old.id } }
                mutable.update { it.copy(voiceNotes = (gone + now).sortedBy(VoiceNote::createdAt)) }
                if (gone.isEmpty()) return@collectLatest
                // The chat's own copy comes through its store: the bubble stays until then.
                delay(HANDOVER_MS)
                mutable.update { it.copy(voiceNotes = now) }
            }
        }
        // A recording belongs to the chat on screen, and a call needs the microphone.
        scope.launch {
            mutable.map { it.activeSessionId }.filterNotNull().distinctUntilChanged().collect { open ->
                if (recorder.state.value?.let { it.sessionId != open } == true) recorder.interrupt()
            }
        }
        scope.launch { graph.voice.state.map { it.active }.distinctUntilChanged().collect { if (it) { recorder.interrupt(); graph.voicePlayer.pause() } } }
    }

    fun close() { if (graph.voiceNoteReady === waitUntilReady) graph.voiceNoteReady = {} }

    /** The chat has a recording that is not a message yet. */
    fun uses(chat: String): Boolean = chat in ending || recorder.state.value?.sessionId == chat || graph.voiceMessages.pending.value.any { it.sessionId == chat }

    /** The chat is being deleted. */
    fun forget(chat: String) {
        if (recorder.state.value?.sessionId == chat) recorder.cancel()
        graph.voiceMessages.discardChat(chat)
    }

    override fun start(): Boolean {
        val chat = mutable.value.activeSessionId ?: return false
        recorder.state.value?.let { other ->
            val title = mutable.value.sessions.firstOrNull { it.id == other.sessionId }?.title
            if (other.sessionId != chat) show("A recording waits in “${title ?: "another chat"}”. Send or delete it first.")
            return false
        }
        if (graph.voice.state.value.active) { show("End the voice conversation first."); return false }
        if (mutable.value.accountStatus?.signedIn == false && !codexElsewhere(chat)) { show(VoiceNoteTranscriber.SIGN_IN); return false }
        turn = turnOf(chat) ?: return false
        graph.voicePlayer.pause()
        return recorder.start(chat)
    }

    override fun release(): Boolean {
        if (recorder.state.value?.phase != RecordingPhase.HOLDING) return true
        return recorder.holdsAWord.also { send() }
    }

    override fun lock() = recorder.lock()
    override fun cancel() = recorder.cancel()
    override fun pause() = recorder.pause()
    override fun interrupt() = recorder.interrupt()

    override fun resume() {
        if (graph.voice.state.value.active) { show("End the voice conversation first."); return }
        graph.voicePlayer.pause()
        recorder.resume()
    }

    override fun send() {
        val take = recorder.state.value ?: return
        val chat = take.sessionId
        if (ending[chat] == take.id) return
        // The model may have been changed while this was recorded.
        val turn = turnOf(chat) ?: turn?.takeIf { it.sessionId == chat } ?: run { recorder.interrupt(); return }
        val seenStops = graph.stops.stopsOf(chat)
        ending[chat] = take.id
        // Not the page's scope: closing the page must not lose what was said.
        graph.scope.launch {
            try {
                val made = recorder.finish() ?: return@launch
                val path = keep(made).absolutePath
                graph.voiceMessages.send(VoiceNote(made.id, chat, path, made.millis, System.currentTimeMillis(), turn, seenStops = seenStops))
            } catch (failure: Exception) {
                show(failure.message ?: "The recording could not be saved.")
            } finally {
                ending.remove(chat, take.id)
            }
        }
    }

    /** A Codex on a computer has its own sign-in, and its model may listen with nothing written down. */
    private fun codexElsewhere(chat: String): Boolean = mutable.value.let {
        chat in it.remoteBindings && it.sessions.firstOrNull { row -> row.id == chat }?.engine == EngineKind.CODEX
    }

    /** The run a voice message started failed, and nobody wrote down what it says: the same recording goes as a new message. */
    override fun sendAgain(chat: String, path: String) {
        val turn = turnOf(chat) ?: return
        val seenStops = graph.stops.stopsOf(chat)
        graph.scope.launch {
            try {
                val id = java.util.UUID.randomUUID().toString()
                val old = File(path)
                val (file, millis) = withContext(Dispatchers.IO) {
                    check(old.isFile) { "The recording is gone." }
                    val shape = VoiceNotes.shape(old)
                    val copy = VoiceNotes.file(checkNotNull(old.parentFile), id)
                    old.copyTo(copy)
                    shape?.let { VoiceNotes.saveShape(copy, it) }
                    copy to (shape?.millis ?: 0L)
                }
                graph.voiceMessages.send(VoiceNote(id, chat, file.absolutePath, millis, System.currentTimeMillis(), turn, seenStops = seenStops))
            } catch (failure: Exception) {
                show(failure.message ?: "The recording could not be sent again.")
            }
        }
    }

    override fun retry(id: String) = graph.voiceMessages.retry(id)

    override fun discard(id: String) {
        val path = mutable.value.voiceNotes.firstOrNull { it.id == id }?.path
        if (path != null && graph.voicePlayer.now.value?.path == path) graph.voicePlayer.pause()
        // Out of view first, or it would stay for the moment a delivered one stays.
        mutable.update { it.copy(voiceNotes = it.voiceNotes.filterNot { note -> note.id == id }) }
        if (!graph.voiceMessages.discard(id)) mutable.update { it.copy(voiceNotes = graph.voiceMessages.pending.value) }
    }

    private suspend fun keep(made: Recorded): File = withContext(Dispatchers.IO) {
        try {
            checkNotNull(graph.sessions.getSession(made.sessionId)) { "The chat of this recording was deleted." }
            val folder = File(graph.sessions.workspace(made.sessionId), "attachments").apply { mkdirs() }
            val file = VoiceNotes.file(folder, made.id)
            if (!made.file.renameTo(file)) made.file.copyTo(file, overwrite = true)
            VoiceNotes.saveShape(file, RecordingShape(made.millis, VoiceNotes.bars(made.levels, SAVED_BARS)))
            file
        } finally { made.file.delete() }
    }

    private suspend fun ready(note: VoiceNote) = withContext(Dispatchers.Main) {
        val chat = note.sessionId
        withTimeoutOrNull(BUSY_WAIT_MS) { mutable.first { chat !in it.compacting && chat !in it.pcSyncing && chat !in it.pcDesktopOpening } }
            ?: error("This chat is still busy. Try again in a moment.")
        check(!graph.voice.state.value.active || graph.voiceConversation.sessionId.value != chat) { "End the voice conversation in this chat, then try again." }
        if (!graph.waitsForLimit(chat)) checkFree(note)
        applyNextPick(chat)
    }

    private fun show(problem: String) = mutable.update { it.copy(errorMessage = problem) }

    private companion object {
        const val HANDOVER_MS = 300L
        const val BUSY_WAIT_MS = 120_000L
        const val SAVED_BARS = 64
    }
}
