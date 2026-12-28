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

package dev.androidagent.problems

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps an uncaught error in [log], then lets [next] end the app as it always did. It hides nothing: a crash
 * stays a crash. An error while it is being kept, even a second crash, still reaches [next].
 */
class CrashRecorder(private val log: ProblemLog, private val next: Thread.UncaughtExceptionHandler?) : Thread.UncaughtExceptionHandler {
    private val writing = AtomicBoolean(false)

    override fun uncaughtException(thread: Thread, error: Throwable) {
        try {
            if (writing.compareAndSet(false, true)) {
                // Some libraries put an address in the thread's name, so only its first word is kept.
                try { log.recordError(ProblemKind.CRASH, "thread " + thread.name.takeWhile { it.isLetter() || it == '-' }, error) } finally { writing.set(false) }
            }
        } catch (_: Throwable) {
            // Out of memory, for one. The app ends below either way.
        } finally {
            next?.uncaughtException(thread, error)
        }
    }

    companion object {
        /** Puts a recorder in front of the handler that is there now. */
        fun install(log: ProblemLog): CrashRecorder =
            CrashRecorder(log, Thread.getDefaultUncaughtExceptionHandler()).also(Thread::setDefaultUncaughtExceptionHandler)
    }
}
