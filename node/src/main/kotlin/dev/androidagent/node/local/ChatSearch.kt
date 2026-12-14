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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.SessionStore
import dev.androidagent.node.ChatHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/**
 * Chat search, a scan (ruling 25): titles first, then the messages of the [RECENT_CHATS] most
 * recent chats, without letter case, stopping at the limit. No index and no change to the store.
 *
 * - Blank text finds nothing. The limit is clamped to `1..`[MAX_LIMIT].
 * - Each chat is one hit at most. A title hit has no `messageId` and no snippet; a message hit
 *   names the newest message that matches and a snippet of at most [SNIPPET] characters around
 *   the match, on one line.
 * - Within each part, the most recently active chat comes first. Only chats the store lists now
 *   are read, so a deleted chat is never a hit.
 */
internal class ChatSearch(private val sessions: SessionStore) {
    suspend fun find(text: String, limit: Int): List<ChatHit> {
        val needle = text.trim()
        if (needle.isEmpty()) return emptyList()
        val most = limit.coerceIn(1, MAX_LIMIT)
        val chats = sessions.sessions.value.sortedByDescending { it.updatedAt }
        val hits = ArrayList<ChatHit>()
        val found = HashSet<String>()
        for (chat in chats) {
            if (hits.size >= most) return hits
            if (chat.title.contains(needle, ignoreCase = true)) {
                hits += ChatHit(chat.id, chat.title)
                found += chat.id
            }
        }
        for (chat in chats.take(RECENT_CHATS)) {
            if (hits.size >= most) break
            if (chat.id in found) continue
            val messages = messagesOf(chat.id) ?: continue
            for (message in messages.asReversed()) {
                val at = message.text.indexOf(needle, ignoreCase = true)
                if (at < 0) continue
                hits += ChatHit(chat.id, chat.title, snippetOf(message.text, at, needle.length), message.id)
                break
            }
        }
        return hits
    }

    /** Null when the chat went while it was read. */
    private suspend fun messagesOf(chatId: String): List<ChatMessage>? = try {
        sessions.messages(chatId).first()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        const val MAX_LIMIT = 100
        const val RECENT_CHATS = 200
        const val SNIPPET = 160

        /**
         * At most [SNIPPET] characters of [text] around the match at [at] of [length], on one
         * line (each line break or tab is a space). The match is whole in it unless it is itself
         * longer than [SNIPPET]; then the snippet is its start. A pair of UTF-16 halves is never cut.
         */
        fun snippetOf(text: String, at: Int, length: Int): String {
            var start: Int
            var end: Int
            if (length >= SNIPPET) {
                start = at
                end = at + SNIPPET
            } else {
                val room = SNIPPET - length
                start = (at - room / 2).coerceAtLeast(0)
                end = minOf(text.length, start + SNIPPET)
                start = (end - SNIPPET).coerceAtLeast(0)
            }
            if (start > 0 && start < text.length && text[start].isLowSurrogate()) start++
            if (end in 1 until text.length && text[end - 1].isHighSurrogate()) end--
            return buildString(end - start) {
                for (index in start until end) {
                    val char = text[index]
                    append(if (char == '\n' || char == '\r' || char == '\t') ' ' else char)
                }
            }
        }
    }
}
