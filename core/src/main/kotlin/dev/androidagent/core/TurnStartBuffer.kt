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

/** One per coordinator. All access is under its lifecycle lock. */
internal class TurnStartBuffer {
    private var events: MutableList<EngineEvent>? = null
    val pending: Boolean get() = events != null

    fun begin() {
        events = mutableListOf()
    }

    fun reset() {
        events = null
    }

    /** True means the caller must defer handling until the start reply. */
    fun offer(thread: String?, event: EngineEvent): Boolean {
        val buffer = events ?: return false
        // A disconnect can lose the start reply itself. Handle it immediately.
        if (event is EngineEvent.Failure && event.uncertain) return false
        if (thread.isNullOrBlank() || TurnEvents.threadIdOf(event) != thread ||
            TurnEvents.turnIdOf(event).isNullOrBlank()) return false
        buffer.add(event)
        return true
    }

    fun drain(confirmedTurn: String): List<EngineEvent> {
        val buffer = events ?: return emptyList()
        reset()
        return buffer.filter { TurnEvents.turnIdOf(it) == confirmedTurn }
    }
}
