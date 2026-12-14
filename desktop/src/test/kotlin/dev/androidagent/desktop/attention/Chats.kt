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

package dev.androidagent.desktop.attention

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou

/** Chats and node states for the attention tests, made as the node makes them (`needsYou`, `inProgress` from the status). */
internal object Chats {
    const val T0 = 1_800_000_000_000L

    fun chat(
        id: String,
        status: ChatStatus = ChatStatus.IDLE,
        title: String = "Chat $id",
        detail: String? = null,
        parent: String? = null,
        since: Long = T0,
        unread: Boolean = status == ChatStatus.DONE || status == ChatStatus.FAILED,
        engine: Engine = Engine.CODEX,
        queued: Int = 0,
        preview: String? = null,
        resumesAt: Long? = null,
    ) = ChatSummary(
        id = id, title = title, homeNodeId = "node", engine = engine, createdAt = T0 - 60_000, lastActivityAt = since,
        parentChatId = parent, status = status, statusDetail = detail, statusSince = since, unread = unread,
        queuedCount = queued, preview = preview, resumesAt = resumesAt,
        needsYou = status.needsYou(unread), inProgress = status.inProgress,
    )

    fun node(vararg chats: ChatSummary) = NodeState(phase = NodePhase.READY, chats = chats.toList())

    /** [state] with chat [id] replaced by [change] of it. */
    fun NodeState.with(id: String, change: (ChatSummary) -> ChatSummary): NodeState =
        copy(chats = chats.map { if (it.id == id) change(it) else it })

    /** [state] with chat [id] in [status], its fields made as the node makes them. */
    fun NodeState.set(id: String, status: ChatStatus, detail: String? = null, since: Long = T0, unread: Boolean? = null): NodeState =
        with(id) {
            val read = unread ?: (status == ChatStatus.DONE || status == ChatStatus.FAILED)
            it.copy(
                status = status, statusDetail = detail, statusSince = since, unread = read,
                needsYou = status.needsYou(read), inProgress = status.inProgress,
            )
        }
}
