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

package dev.androidagent.node

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A read a UI asks of the node. It changes nothing. */
@Serializable
sealed interface Query {
    /**
     * What happened to an intent this caller sent. The node remembers results as [Intent]
     * says: for at least ten minutes and at least its latest 1,000 intents. After a restart of
     * the node, or past that, an older id answers null, and the caller reads the state to learn
     * what happened.
     */
    @Serializable @SerialName("outcome") data class Outcome(val intentId: String) : Query
    /** The entries of [folder], relative to [root] of the chat; "" is the root itself. [folder] follows [requireRelativePath]. */
    @Serializable @SerialName("files") data class Files(val chatId: String, val root: FileRoot, val folder: String = "") : Query {
        init {
            requireRelativePath(folder)
        }
    }
    /** The memory profile and its backups. */
    @Serializable @SerialName("memoryProfile") data object MemoryProfile : Query
    /** Chats whose title or messages hold [text], at most [limit] of them. */
    @Serializable @SerialName("searchChats") data class SearchChats(val text: String, val limit: Int = 20) : Query
}

/** A saved copy of the memory profile. [savedAt] is epoch milliseconds. */
@Serializable data class MemoryBackup(val id: String, val savedAt: Long)

/** A chat that matched a search; [messageId] is the matching message, when the match is in one. */
@Serializable data class ChatHit(val chatId: String, val title: String, val snippet: String? = null, val messageId: String? = null)

/** The node's answer to [MikeNode.ask]. */
@Serializable
sealed interface QueryResult {
    /** [result] is null when the node never saw that intent. */
    @Serializable @SerialName("outcome") data class Outcome(val result: IntentResult?) : QueryResult
    /** [truncated] is true when the folder holds more entries than were sent. */
    @Serializable @SerialName("files") data class Files(val entries: List<FileEntry>, val truncated: Boolean = false) : QueryResult
    @Serializable @SerialName("memoryProfile") data class MemoryProfile(val text: String, val backups: List<MemoryBackup> = emptyList()) : QueryResult
    @Serializable @SerialName("chats") data class Chats(val hits: List<ChatHit>) : QueryResult
    /** The query could not be answered. [message] is a sentence for the user, in English. */
    @Serializable @SerialName("failed") data class Failed(val code: RefusalCode, val message: String) : QueryResult
    /** A kind this reader does not know. */
    @Serializable @SerialName("unrecognized") data object Unrecognized : QueryResult
}
