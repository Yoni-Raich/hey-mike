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

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/** What the node keeps about a chat beside its [ChatSession]. Every field has a default, so an old or empty payload reads. */
@Serializable
data class ChatMeta(
    val pinned: Boolean = false,
    /** Order among pinned chats, lowest first. */
    val pinOrder: Long = 0,
    val planMode: Boolean = false,
    /** Absolute path of the project folder the chat works in, on this node. Null for a general chat. */
    val folder: String? = null,
    /** A model picked for another engine, waiting until the chat is free. */
    val pendingPick: PendingPick? = null,
    /** The user has seen this chat up to this time, epoch millis. */
    val seenUntil: Long = 0,
    /** The chat's permission level with its signature. The node owns the format; the store only keeps it. */
    val permission: String? = null,
    /** The user marked the chat unread; cleared when it is seen. */
    val markedUnread: Boolean = false,
    /** How the chat's last run ended. */
    val lastResult: SavedResult? = null,
    /** A run that started and has not ended yet. Found set at start-up, Mike closed while it ran. */
    val liveRun: LiveRun? = null,
    /** Ids of the user messages that were steering, the latest last. The node keeps how many. */
    val steered: List<String> = emptyList(),
)

@Serializable
data class PendingPick(val engine: EngineKind, val model: String? = null, val effort: String? = null)

/** How a run ended, kept after it: [at] is epoch millis, [failure] a short sentence for the user. */
@Serializable
data class SavedResult(val outcome: RunOutcome, val at: Long, val runId: String? = null, val failure: String? = null)

/** A run that is going on: its id and its start, epoch millis. */
@Serializable
data class LiveRun(val runId: String, val startedAt: Long)

interface ChatMetaStore {
    /** Every chat that has data, by chat id. A chat with none is absent and reads as `ChatMeta()`. */
    val meta: StateFlow<Map<String, ChatMeta>>
    /** Change one chat's data and answer the new value. Fails when the chat does not exist. */
    suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta
}
