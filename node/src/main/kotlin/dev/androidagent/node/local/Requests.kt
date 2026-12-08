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

import dev.androidagent.node.UiRequest
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/**
 * What the node asks a UI to do (`MikeNode.requests`). A request has an id and stays pending
 * until a UI performs `AcknowledgeRequest` with it. A collector first gets what is pending,
 * oldest first, then each request sent after; every collector gets each request once. A request
 * sent with the id of a pending one takes its place and reaches every collector again. At most
 * [MAX_PENDING] are pending: the oldest is dropped for a new one.
 *
 * State: [sends] and the list in [pending] are changed only under [lock]; collectors read the
 * list through the state flow and keep their own record of what they emitted.
 */
internal class Requests(private val clock: () -> Long) {
    private val lock = Any()
    private var sends = 0L
    private var notices = 0L
    /** The pending requests, oldest first, each with the number of the send that made it. */
    private val pending = MutableStateFlow<List<Pair<Long, UiRequest>>>(emptyList())

    /** What is pending, then what comes. */
    val flow: Flow<UiRequest> = flow {
        val emitted = HashSet<Long>()
        pending.collect { list ->
            emitted.retainAll(list.map { it.first }.toSet())
            for ((send, request) in list) if (emitted.add(send)) emit(request)
        }
    }

    /** The requests not acknowledged yet, oldest first. */
    val pendingNow: List<UiRequest> get() = pending.value.map { it.second }

    fun send(request: UiRequest) {
        synchronized(lock) {
            val entry = ++sends to request
            val list = pending.value
            val index = list.indexOfFirst { it.second.id == request.id }
            val next = if (index < 0) list + entry else list.toMutableList().also { it[index] = entry }
            pending.value = next.takeLast(MAX_PENDING)
        }
    }

    /** Ends the request [requestId]; false when none with that id is pending. */
    fun acknowledge(requestId: String): Boolean = synchronized(lock) {
        val list = pending.value
        val next = list.filterNot { it.second.id == requestId }
        pending.value = next
        next.size != list.size
    }

    /** Send a [UiRequest.Notice] with an id of its own; answers it. [message] is one or two plain sentences. */
    fun notice(message: String, chatId: String? = null, intentId: String? = null): UiRequest.Notice {
        val id = synchronized(lock) { "notice-${clock()}-${++notices}" }
        return UiRequest.Notice(id, message, chatId, intentId).also(::send)
    }

    internal companion object {
        const val MAX_PENDING = 50
    }
}
