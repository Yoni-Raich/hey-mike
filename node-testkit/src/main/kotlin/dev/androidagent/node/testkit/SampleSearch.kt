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

package dev.androidagent.node.testkit

import dev.androidagent.node.ChatHit
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import kotlinx.coroutines.flow.first

/**
 * Makes a node answer `Query.SearchChats` from chat titles and message text, case-insensitively.
 * One hit per chat, in the list's order: a chat whose title holds the text is a hit with no
 * message; otherwise its first message that holds the text is the hit, with that message's id
 * and a snippet around the match. Empty text finds nothing. At most `limit` hits.
 */
object SampleSearch {
    private const val BEFORE = 30
    private const val AFTER = 60

    fun install(node: ScriptedNode) {
        node.onQuery { query ->
            if (query !is Query.SearchChats) return@onQuery null
            val text = query.text.trim()
            if (text.isEmpty() || query.limit <= 0) return@onQuery QueryResult.Chats(emptyList())
            val hits = mutableListOf<ChatHit>()
            for (summary in state.value.chats) {
                if (hits.size >= query.limit) break
                if (summary.title.contains(text, ignoreCase = true)) {
                    hits += ChatHit(chatId = summary.id, title = summary.title)
                    continue
                }
                val chat = chat(summary.id).first()
                val message = chat.messages.firstOrNull { it.text.contains(text, ignoreCase = true) } ?: continue
                hits += ChatHit(chatId = summary.id, title = summary.title, snippet = snippet(message.text, text), messageId = message.id)
            }
            QueryResult.Chats(hits)
        }
    }

    private fun snippet(text: String, found: String): String {
        val at = text.indexOf(found, ignoreCase = true)
        val start = (at - BEFORE).coerceAtLeast(0)
        val end = (at + found.length + AFTER).coerceAtMost(text.length)
        val middle = text.substring(start, end).replace('\n', ' ').trim()
        return (if (start > 0) "…" else "") + middle + (if (end < text.length) "…" else "")
    }
}
