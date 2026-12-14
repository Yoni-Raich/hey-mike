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

import dev.androidagent.core.SessionStore
import dev.androidagent.node.Draft
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Each chat's unsent text (`ChatState.draft`, task 9), kept in [drafts] and written to the store
 * through `SessionStore.saveComposerDraft` once the text has been quiet for [QUIET_MILLIS], and
 * at once on [flush].
 *
 * `Draft.version` starts at the node's start time ([load]) and goes up by one each time the node
 * itself sets the text ([setByNode]); text the user saves ([save]) keeps it.
 *
 * State: [pending] and [writes] are guarded by [lock]; [drafts] is a state flow changed with
 * `update`; [startVersion] is written once by [load], before any intent. No lock is held across a
 * suspension. The writes run in [scope], the node's own; [flush] writes on the caller's thread
 * and never waits on [scope].
 */
internal class ChatDrafts(
    private val scope: CoroutineScope,
    private val sessions: SessionStore,
    /** Each chat's draft, as `ChatState.draft` shows it. */
    val drafts: MutableStateFlow<Map<String, Draft>>,
) {
    private val lock = Any()
    private val pending = HashMap<String, String>()
    private val writes = HashMap<String, Job>()

    @Volatile
    private var startVersion = 0L

    /** At start-up: each of [chatIds] with its saved text, or none, at version [startedAt]. */
    suspend fun load(chatIds: Collection<String>, startedAt: Long) {
        startVersion = startedAt
        val loaded = chatIds.associateWith { chatId -> Draft(runCatching { sessions.composerDraft(chatId) }.getOrNull().orEmpty(), startedAt) }
        drafts.update { it + loaded }
    }

    /** A new chat: an empty draft at the start version, so the user's first save does not move the version. */
    fun add(chatId: String) {
        drafts.update { if (chatId in it) it else it + (chatId to Draft(version = startVersion)) }
    }

    /** The draft the chat shows now; a chat with no entry shows `Draft()`, as `ChatStates` does. */
    fun of(chatId: String): Draft = drafts.value[chatId] ?: Draft()

    /** The user's text: the version stays. */
    fun save(chatId: String, text: String) {
        drafts.update { all -> all + (chatId to Draft(text, all[chatId]?.version ?: 0)) }
        schedule(chatId, text)
    }

    /** Text the node sets, as a refused message given back: the version goes up by one. */
    fun setByNode(chatId: String, text: String) {
        drafts.update { all -> all + (chatId to Draft(text, (all[chatId]?.version ?: startVersion) + 1)) }
        schedule(chatId, text)
    }

    /** The chat is gone: its draft, its waiting write and its saved row go. */
    suspend fun forget(chatId: String) {
        synchronized(lock) {
            pending.remove(chatId)
            writes.remove(chatId)
        }?.cancel()
        drafts.update { it - chatId }
        runCatching { sessions.saveComposerDraft(chatId, "") }
    }

    /** Write every waiting draft now, on the caller's thread; for the node's close. */
    suspend fun flush() {
        val waiting = synchronized(lock) {
            writes.values.forEach { it.cancel() }
            writes.clear()
            pending.toMap().also { pending.clear() }
        }
        for ((chatId, text) in waiting) runCatching { sessions.saveComposerDraft(chatId, text) }
    }

    private fun schedule(chatId: String, text: String) {
        synchronized(lock) {
            pending[chatId] = text
            writes.remove(chatId)?.cancel()
            writes[chatId] = scope.launch {
                delay(QUIET_MILLIS)
                val now = synchronized(lock) { pending[chatId] } ?: return@launch
                try {
                    // Once taken, the write is finished even when the node closes meanwhile.
                    withContext(NonCancellable) { sessions.saveComposerDraft(chatId, now) }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A failed write keeps the text in memory; the next change or the close tries again.
                    return@launch
                }
                synchronized(lock) {
                    if (pending[chatId] == now) pending.remove(chatId)
                    if (writes[chatId] === coroutineContext[Job]) writes.remove(chatId)
                }
            }
        }
    }

    companion object {
        /** How long the text must be quiet before it is written (as the phone's composer). */
        const val QUIET_MILLIS = 150L
    }
}
