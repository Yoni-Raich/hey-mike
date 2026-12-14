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

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestDispatcher
import java.util.Collections
import kotlin.coroutines.CoroutineContext

/**
 * A test dispatcher that also knows the timers set on it, so a harness can run what is due within
 * a horizon and stop short of a timer that stands for a wait on the user (the 8 minutes core gives
 * an `ask_user` question): `advanceUntilIdle` would jump to it and end the wait.
 *
 * Everything runs on [inner], on the test's virtual time; only the deadlines are noted here.
 * State: [timers] is a synchronized list; a timer's [Timer.done] is volatile.
 */
@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
internal class TimedTestDispatcher(private val inner: TestDispatcher, private val scheduler: TestCoroutineScheduler) : CoroutineDispatcher(), Delay {
    private class Timer(val at: Long, val alive: () -> Boolean)

    private val timers: MutableList<Timer> = Collections.synchronizedList(mutableListOf())

    override fun isDispatchNeeded(context: CoroutineContext): Boolean = inner.isDispatchNeeded(context)

    override fun dispatch(context: CoroutineContext, block: Runnable) = inner.dispatch(context, block)

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        timers += Timer(deadline(timeMillis)) { continuation.isActive }
        inner.scheduleResumeAfterDelay(timeMillis, continuation)
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle {
        val done = java.util.concurrent.atomic.AtomicBoolean(false)
        timers += Timer(deadline(timeMillis)) { !done.get() }
        val handle = inner.invokeOnTimeout(timeMillis, Runnable { done.set(true); block.run() }, context)
        return DisposableHandle {
            done.set(true)
            handle.dispose()
        }
    }

    /** The earliest deadline of a timer that has not fired nor been cancelled; null when none waits. */
    fun nextDeadline(): Long? = synchronized(timers) {
        timers.removeAll { !it.alive() }
        timers.minOfOrNull { it.at }
    }

    private fun deadline(timeMillis: Long): Long {
        val now = scheduler.currentTime
        return if (timeMillis >= Long.MAX_VALUE - now) Long.MAX_VALUE else now + timeMillis.coerceAtLeast(0)
    }
}
