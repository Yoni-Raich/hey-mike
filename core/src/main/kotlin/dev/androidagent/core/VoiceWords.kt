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
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The words of recordings a model listened to itself. They are written down
 * only when a model that cannot hear them goes on with the chat.
 */
class VoiceWords(private val writeDown: suspend (recording: File, millis: Long) -> String?) {
    /** Failed tries by message, so a recording nobody can write down does not delay every turn. */
    private val failed = ConcurrentHashMap<String, Int>()

    /** What is said in [recording], or null when no words are. Throws why it cannot be known now. */
    suspend fun of(recording: File): String? = writeDown(recording, VoiceNotes.shape(recording)?.millis ?: VoiceNotes.MAX_MILLIS)

    /**
     * The words of [messages] by id, the newest first and as many as can be had
     * in [WAIT_MS]. A failure ends it: the turn that waits for this goes on
     * without the rest.
     */
    suspend fun of(messages: List<ChatMessage>): Map<String, String> {
        val words = ConcurrentHashMap<String, String>()
        withTimeoutOrNull(WAIT_MS) {
            for (message in messages.sortedByDescending(ChatMessage::createdAt)) {
                if ((failed[message.id] ?: 0) >= TRIES) continue
                val path = VoiceNotes.of(message) ?: continue
                try {
                    val said = of(File(path))
                    if (said == null) failed[message.id] = TRIES else words[message.id] = said
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    failed.merge(message.id, 1, Int::plus)
                    break
                }
            }
        }
        return words
    }

    companion object {
        const val WAIT_MS = 60_000L
        private const val TRIES = 2

        /** In front of the prompt: what was said in recordings the thread holds but this model cannot hear. */
        fun told(messages: List<ChatMessage>, words: Map<String, String>): String = buildString {
            append("[Voice messages in this chat that you cannot hear, written down]\n")
            messages.sortedBy(ChatMessage::createdAt).forEach { message -> words[message.id]?.let { append("User: ").append(it).append('\n') } }
            append("[End of voice messages]\n\n")
        }
    }
}
