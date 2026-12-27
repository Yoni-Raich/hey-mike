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

import kotlinx.coroutines.delay

/** What a computer's own records say about work this app started there and then lost sight of. */
sealed interface EarlierWork {
    /** The records name this very message and say that its turn ended well. */
    data class Finished(val result: String) : EarlierWork
    data class Failed(val reason: String) : EarlierWork
    /** Nothing works on it any more, and its turn has no end. Some of it may be done. */
    data object Stopped : EarlierWork
    data object Running : EarlierWork
    data object Unreachable : EarlierWork
    /** No later look can say more. The outcome stays unknown. */
    data class Unclear(val reason: String) : EarlierWork
}

/** Reads only. Looking at earlier work never starts, continues or ends anything. */
interface EarlierWorkSource {
    /** Whether [sessionId]'s work ran in a place that outlives this app. */
    fun covers(sessionId: String): Boolean
    suspend fun look(sessionId: String, message: String): EarlierWork
    /** Ends what still works on [sessionId]. False when that could not be confirmed. */
    suspend fun end(sessionId: String): Boolean
    /** [sessionId] is settled, so its computer is free for new work. */
    suspend fun settled(sessionId: String) = Unit

    companion object {
        /**
         * Looks until there is an answer: often at first, then less. A computer that
         * stays out of reach is left alone after a while; the next use of it looks again.
         * [look] gives null when there is nothing left to ask.
         */
        suspend fun follow(look: suspend () -> EarlierWork?, seen: suspend (EarlierWork) -> Unit = {}): EarlierWork? {
            var wait = FIRST_MS
            var missed = 0
            while (true) {
                val found = look() ?: return null
                if (found == EarlierWork.Unreachable) { if (++missed >= MAX_MISSED) return found } else missed = 0
                if (found != EarlierWork.Running && found != EarlierWork.Unreachable) return found
                seen(found)
                delay(wait)
                wait = (wait * 2).coerceAtMost(if (missed > 0) FAR_MS else NEAR_MS)
            }
        }

        private const val FIRST_MS = 5_000L
        private const val NEAR_MS = 30_000L
        private const val FAR_MS = 5 * 60_000L
        private const val MAX_MISSED = 20
    }
}
