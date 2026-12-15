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

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Per-chat text and delayed writes. Changes share the coordinator's lifecycle lock. */
internal class AssistantResponseBuffer(
    private val scope: CoroutineScope,
    private val lifecycleLock: Any,
    private val epoch: () -> Long,
    private val write: suspend (String, String, String) -> Unit,
    private val speakOnOverlay: (String) -> Unit,
) {
    private val flushLock = Mutex()
    private val content = StringBuilder()
    private var itemId: String? = null
    private var revision = 0L
    private var flushJob: Job? = null
    var id: String? = null
        private set
    val text: String get() = content.toString()
    var outcome = "complete"
    private var tracedId: String? = null
    private var tracedText: String? = null

    fun traceType(messageId: String, value: String): String? = when {
        value.isBlank() -> null
        messageId != tracedId -> "assistant"
        value != tracedText -> "assistant_revision"
        else -> null
    }

    fun markTraced(messageId: String, value: String) {
        tracedId = messageId
        tracedText = value
    }

    fun start(messageId: String, item: String?) {
        id = messageId
        itemId = item
        tracedId = null
        tracedText = null
    }

    fun changesItem(item: String?) = item != null && itemId != null && item != itemId

    fun append(delta: String) {
        content.append(delta)
        revision++
    }

    /** A complete item replaces partial deltas. A different item first needs a flush. */
    fun needsCompletion(item: String, fullText: String): Boolean {
        if (item != itemId) return true
        if (text == fullText) return false
        content.clear()
        revision++
        return true
    }

    fun clearSegment() {
        id = null
        itemId = null
        content.clear()
        revision = 0
    }

    fun reset() {
        clearSegment()
        outcome = "complete"
    }

    fun cancelFlush(): Job? = flushJob.also { it?.cancel(); flushJob = null }

    suspend fun save(messageId: String, value: String, status: String) {
        flushLock.withLock { write(messageId, value, status) }
    }

    private data class Snapshot(val revision: Long, val text: String)

    fun scheduleFlush() {
        synchronized(lifecycleLock) {
            val messageId = id ?: return
            if (flushJob != null) return
            val token = epoch()
            val job = scope.launch(start = CoroutineStart.LAZY) {
                while (isActive) {
                    delay(75)
                    val snapshot = synchronized(lifecycleLock) {
                        if (epoch() != token || id != messageId) null
                        else Snapshot(revision, text)
                    } ?: return@launch
                    runCatching {
                        save(messageId, snapshot.text, "streaming")
                    }
                    speakOnOverlay(snapshot.text)
                    val settled = synchronized(lifecycleLock) {
                        epoch() == token && id == messageId && revision == snapshot.revision
                    }
                    if (settled) return@launch
                }
            }
            flushJob = job
            job.invokeOnCompletion {
                synchronized(lifecycleLock) { if (flushJob === job) flushJob = null }
            }
            job.start()
        }
    }
}
