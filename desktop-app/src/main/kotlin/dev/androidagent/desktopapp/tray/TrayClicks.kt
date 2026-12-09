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

package dev.androidagent.desktopapp.tray

import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/**
 * The click rule of the tray icon: a double click (which AWT reports as two clicks and an action event) must not also
 * count as a single click. [click] runs [delayMillis] later unless a second click comes first.
 * [schedule] runs a task after a delay and returns a handle that cancels it; the default is one daemon thread.
 */
class TrayClicks(
    private val delayMillis: Long = 250,
    private val schedule: (Long, () -> Unit) -> AutoCloseable = ::scheduleOnDaemon,
) {
    private val lock = Any()
    private var pending: AutoCloseable? = null
    private var generation = 0L

    /** A first click schedules [single] after delayMillis; a second click inside the delay cancels it. */
    fun click(single: () -> Unit) {
        synchronized(lock) {
            val waiting = pending
            if (waiting != null) {
                pending = null
                generation++
                waiting.close()
                return
            }
            val mine = ++generation
            pending = schedule(delayMillis) {
                val run = synchronized(lock) {
                    if (generation == mine && pending != null) { pending = null; true } else false
                }
                if (run) single()
            }
        }
    }

    private companion object {
        private val executor: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "mike-tray-clicks").apply { isDaemon = true }
            }
        }

        fun scheduleOnDaemon(delay: Long, task: () -> Unit): AutoCloseable {
            val future = executor.schedule(task, delay, TimeUnit.MILLISECONDS)
            return AutoCloseable { future.cancel(false) }
        }
    }
}
