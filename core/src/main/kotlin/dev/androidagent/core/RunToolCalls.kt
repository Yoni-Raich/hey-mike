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

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Serial tool work for one chat. Stop takes the jobs before waiting for them. */
internal class RunToolCalls(
    private val scope: CoroutineScope,
    private val lifecycleLock: Any,
    private val reply: suspend (String, ToolResult) -> Unit,
) {
    private val serial = Mutex()
    private val jobs = mutableSetOf<Job>()
    private val calls = ConcurrentHashMap<String, InFlightCall>()

    fun launch(
        event: EngineEvent.ToolCall,
        onFinish: suspend (InFlightCall) -> Unit,
        work: suspend (InFlightCall) -> Unit,
    ) {
        val call = InFlightCall(event.requestId, event.threadId.orEmpty(), event.turnId.orEmpty(), reply)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                serial.withLock { work(call) }
            } finally {
                calls.remove(event.requestId, call)
                withContext(NonCancellable) { onFinish(call) }
            }
        }
        call.job = job
        synchronized(lifecycleLock) {
            jobs.add(job)
            calls[event.requestId] = call
        }
        job.invokeOnCompletion {
            // A lazy job cancelled before it starts never enters the finally block.
            calls.remove(event.requestId, call)
            synchronized(lifecycleLock) { jobs.remove(job) }
        }
        job.start()
    }

    /** Called under the lifecycle lock for both voice and text Stop. */
    fun cancelJobs(): List<Job> = jobs.toList().also { active ->
        active.forEach { it.cancel() }
        jobs.clear()
    }

    fun cancel(event: EngineEvent.ApprovalResolved) {
        calls[event.requestId]?.takeIf {
            it.threadId == event.threadId.orEmpty() && it.turnId == event.turnId.orEmpty()
        }?.close(InFlightCall.CANCELLED_BY_ENGINE)
    }

    fun endTurn() = calls.values.forEach { it.close("turn_ended") }
}

internal class InFlightCall(
    private val requestId: String,
    val threadId: String,
    val turnId: String,
    private val reply: suspend (String, ToolResult) -> Unit,
) {
    companion object {
        const val CANCELLED_BY_ENGINE = "engine_cancelled"
    }

    private val settled = AtomicBoolean(false)
    @Volatile var job: Job? = null
    /** The user could see it: a chat panel or question. */
    @Volatile var shown = false
    /** Why it ended with no answer, when the app gave up on it. */
    @Volatile var closedBy: String? = null
    /** A chat panel that closed unanswered and left an "Expired, not sent" receipt. */
    @Volatile var expiredInChat = false

    fun close(reason: String) {
        if (!settled.compareAndSet(false, true)) return
        closedBy = reason
        job?.cancel()
    }

    suspend fun answer(result: ToolResult): Boolean {
        if (!settled.compareAndSet(false, true)) return false
        reply(requestId, result)
        return true
    }

    suspend fun answerMissing(name: String) {
        runCatching {
            answer(ToolResult(
                "Hey Mike ended this $name call without a result. Nothing it would have created exists. " +
                    "If it was a device action, it may or may not have run: check before you repeat it.",
                success = false,
            ))
        }
    }
}
