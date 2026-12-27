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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** [CHECKING]: does the chat's model listen itself? Only when it does not is the recording written down. */
enum class VoiceNoteState { CHECKING, TRANSCRIBING, SENDING, FAILED }

/** A voice message that is not in its chat yet. */
@Serializable
data class VoiceNote(
    val id: String,
    val sessionId: String,
    val path: String,
    val millis: Long,
    val createdAt: Long,
    /** The model, level and mode of the chat when the recording was sent; its prompt is still empty. */
    val turn: QueuedTurn,
    val state: VoiceNoteState = VoiceNoteState.CHECKING,
    /** What was said, once known. Kept when the delivery fails, so that a retry does not listen again. */
    val transcript: String? = null,
    val problem: String? = null,
    /** [ChatStops.stopsOf] when the recording was sent, in this run of the app. */
    @Transient val seenStops: Long? = null,
)

/** Where voice messages go; [ChatVoiceNotes] in the app. */
interface VoiceNoteTarget {
    /** The chat holds this message already, or it waits in its queue. */
    suspend fun has(note: VoiceNote): Boolean
    /** The chat is still there. */
    suspend fun exists(note: VoiceNote): Boolean
    /** The model that will answer takes the recording itself. */
    suspend fun hears(note: VoiceNote): Boolean = false
    /** Returns once the chat or its queue holds the message; throws the reason it does not. Without [text] the recording goes to the model. */
    suspend fun deliver(note: VoiceNote, text: String?)
}

/**
 * Voice messages on their way into a chat: written down unless the chat's model
 * listens itself, then delivered to the chat they were recorded in, whichever
 * chat is open by then.
 *
 * A message leaves [pending] only when the chat or its queue holds it. Until
 * then it is saved in [file], and one that fails stays, with its recording,
 * for [retry] or [discard]. After a restart nothing is sent on its own: what
 * was under way waits as failed. The messages of one chat arrive in the order
 * they were recorded.
 */
class VoiceMessages(
    private val scope: CoroutineScope,
    private val file: File,
    private val transcribe: suspend (recording: File, millis: Long) -> String?,
    private val target: VoiceNoteTarget,
) {
    private val notes = MutableStateFlow<List<VoiceNote>>(emptyList())
    val pending = notes.asStateFlow()
    private val lock = Any()
    private val jobs = mutableMapOf<String, Job>()
    private val lastOfChat = mutableMapOf<String, Job>()
    private val saving = Mutex()
    private val loaded = scope.launch {
        val saved = runCatching { JSON.decodeFromString<List<VoiceNote>>(file.readText()) }.getOrDefault(emptyList())
            .filter { target.exists(it) && !target.has(it) }
            .map { if (it.state == VoiceNoteState.FAILED) it else it.copy(state = VoiceNoteState.FAILED, problem = CLOSED) }
        notes.update { now -> saved.filter { old -> now.none { it.id == old.id } } + now }
    }

    fun send(note: VoiceNote) {
        notes.update { it + note.copy(state = VoiceNoteState.CHECKING, problem = null) }
        start(note)
    }

    /** Try a failed message again, from where it failed. */
    fun retry(id: String) {
        val note = synchronized(lock) {
            val failed = find(id)?.takeIf { it.state == VoiceNoteState.FAILED } ?: return
            // A Stop pressed before this tap was for what ran then.
            failed.copy(state = if (failed.transcript == null) VoiceNoteState.CHECKING else VoiceNoteState.SENDING, problem = null, seenStops = null)
                .also { change(id) { _ -> it } }
        }
        start(note)
    }

    /** Delete a message and its recording. False when it is being handed to the chat, or is there already. */
    fun discard(id: String): Boolean {
        val note = synchronized(lock) {
            val note = find(id)?.takeIf { it.state != VoiceNoteState.SENDING } ?: return false
            drop(id)
            note
        }
        VoiceNotes.delete(File(note.path))
        scope.launch { save() }
        return true
    }

    /** Forget the messages of a chat that is being deleted. */
    fun discardChat(sessionId: String) {
        synchronized(lock) { notes.value.filter { it.sessionId == sessionId }.forEach { drop(it.id) } }
        scope.launch { save() }
    }

    private fun start(note: VoiceNote) {
        synchronized(lock) {
            val before = lastOfChat[note.sessionId]
            val job = scope.launch(start = CoroutineStart.LAZY) {
                before?.join()
                run(note.id)
            }
            jobs[note.id] = job
            lastOfChat[note.sessionId] = job
            job.invokeOnCompletion {
                synchronized(lock) {
                    jobs.remove(note.id, job)
                    lastOfChat.remove(note.sessionId, job)
                }
            }
            job
        }.start()
    }

    private suspend fun run(id: String) {
        try {
            save()
            val note = find(id) ?: return
            if (!target.has(note)) {
                val text = note.transcript ?: if (hears(note)) null else {
                    synchronized(lock) { change(id) { it.copy(state = VoiceNoteState.TRANSCRIBING) } }
                    checkNotNull(transcribe(File(note.path), note.millis)) { SILENT }
                }
                val sending = synchronized(lock) {
                    change(id) { it.copy(state = VoiceNoteState.SENDING, transcript = text) }
                    find(id)
                } ?: return
                save()
                target.deliver(sending, text)
            }
            synchronized(lock) { notes.update { all -> all.filterNot { it.id == id } } }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            synchronized(lock) {
                change(id) { it.copy(state = VoiceNoteState.FAILED, problem = error.message?.takeIf(String::isNotBlank) ?: "The voice message was not sent.") }
            }
        }
        save()
    }

    /** An engine that cannot say it now gets the words, as one that cannot listen. */
    private suspend fun hears(note: VoiceNote): Boolean = try {
        withTimeoutOrNull(HEARS_MS) { target.hears(note) } ?: false
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private fun find(id: String) = notes.value.firstOrNull { it.id == id }
    private fun change(id: String, with: (VoiceNote) -> VoiceNote) = notes.update { all -> all.map { if (it.id == id) with(it) else it } }
    private fun drop(id: String) {
        notes.update { all -> all.filterNot { it.id == id } }
        jobs.remove(id)?.cancel()
    }

    private suspend fun save() {
        loaded.join()
        // Without the file a message still goes; only a restart would lose track of it.
        saving.withLock { runCatching { AtomicFiles.writeText(file, JSON.encodeToString(notes.value)) } }
    }

    companion object {
        private val JSON = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        const val CLOSED = "Mike was closed before this was sent."
        const val SILENT = "No words were heard."
        private const val HEARS_MS = 15_000L
    }
}

/** Hands a voice message to its chat as a turn of its own, never as steering input for a run. */
class ChatVoiceNotes(
    private val sessions: SessionStore,
    private val queue: SessionRunQueue,
    private val stops: ChatStops,
    /** Waits until the chat can take a turn, and throws why it cannot. */
    private val ready: suspend (VoiceNote) -> Unit = {},
    /** The chat waits for a usage limit: what is sent now goes after the task that stopped. */
    private val afterLimit: (sessionId: String) -> Boolean = { false },
    /** Says whether the chat's model listens; without one every recording is written down. */
    private val engine: AgentEngine? = null,
) : VoiceNoteTarget {
    override suspend fun exists(note: VoiceNote) = sessions.getSession(note.sessionId) != null

    override suspend fun has(note: VoiceNote): Boolean {
        queue.awaitLoaded()
        return inQueue(queue.turns.value, note) || inChat(sessions.messages(note.sessionId).first(), note)
    }

    override suspend fun hears(note: VoiceNote): Boolean {
        val chat = sessions.getSession(note.sessionId) ?: return false
        val kind = note.turn.engine ?: chat.engine
        val thread = if (kind == chat.engine) chat.engineThreadId else chat.parked[kind]?.threadId
        return engine?.hears(kind, sessions.workspace(chat.id), thread, note.turn.model, File(note.path)) == true
    }

    override suspend fun deliver(note: VoiceNote, text: String?) {
        check(exists(note)) { "Chat no longer exists." }
        ready(note)
        stops.sendAsTurn(note.turn.copy(id = note.id, sessionId = note.sessionId, prompt = text ?: VoiceNotes.NOTE,
            displayPrompt = if (text == null) "" else note.turn.displayPrompt, recording = note.path, sendRecording = text == null,
            afterLimit = afterLimit(note.sessionId)),
            note.seenStops ?: stops.stopsOf(note.sessionId))
        val there = withTimeoutOrNull(LANDING_MS) {
            combine(queue.turns, sessions.messages(note.sessionId)) { turns, messages -> inQueue(turns, note) || inChat(messages, note) }.first { it }
        }
        check(there == true) { "The message did not reach the chat." }
    }

    private fun inQueue(turns: List<QueuedTurn>, note: VoiceNote) = turns.any { it.id == note.id }
    private fun inChat(messages: List<ChatMessage>, note: VoiceNote) = messages.any { note.path in it.attachmentPaths }

    private companion object { const val LANDING_MS = 60_000L }
}
