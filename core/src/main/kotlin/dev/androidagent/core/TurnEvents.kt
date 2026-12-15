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

/** Identity rules only. The coordinator checks run lifetime under its lock. */
internal object TurnEvents {
    fun matches(thread: String?, turn: String?, event: EngineEvent): Boolean {
        val eventThread = threadIdOf(event)
        val eventTurn = turnIdOf(event)
        return when (event) {
            // A global failure can arrive before the start reply. A lost
            // connection may also identify just the affected thread.
            is EngineEvent.Failure ->
                (eventThread.isNullOrBlank() && eventTurn.isNullOrBlank()) ||
                    (eventThread == thread && (eventTurn == turn || (event.uncertain && eventTurn.isNullOrBlank())))
            is EngineEvent.Activity ->
                eventThread == null || (eventThread == thread &&
                    (eventTurn == turn || (event.connectionStatus && eventTurn == null)))
            else -> !eventThread.isNullOrBlank() && !eventTurn.isNullOrBlank() &&
                eventThread == thread && eventTurn == turn
        }
    }

    fun threadIdOf(event: EngineEvent): String? = when (event) {
        is EngineEvent.TurnStarted -> event.threadId
        is EngineEvent.TextDelta -> event.threadId
        is EngineEvent.ToolCall -> event.threadId
        is EngineEvent.TurnFinished -> event.threadId
        is EngineEvent.Approval -> event.threadId
        is EngineEvent.ApprovalResolved -> event.threadId
        is EngineEvent.Failure -> event.threadId
        is EngineEvent.MessageCompleted -> event.threadId
        is EngineEvent.GeneratedImage -> event.threadId
        is EngineEvent.Activity -> event.threadId
        is EngineEvent.ItemActivity -> event.threadId
        is EngineEvent.UsageChanged, is EngineEvent.AccountChanged, EngineEvent.SkillsChanged -> null
    }

    fun turnIdOf(event: EngineEvent): String? = when (event) {
        is EngineEvent.TurnStarted -> event.turnId
        is EngineEvent.TextDelta -> event.turnId
        is EngineEvent.ToolCall -> event.turnId
        is EngineEvent.TurnFinished -> event.turnId
        is EngineEvent.Approval -> event.turnId
        is EngineEvent.ApprovalResolved -> event.turnId
        is EngineEvent.Failure -> event.turnId
        is EngineEvent.MessageCompleted -> event.turnId
        is EngineEvent.GeneratedImage -> event.turnId
        is EngineEvent.Activity -> event.turnId
        is EngineEvent.ItemActivity -> event.turnId
        is EngineEvent.UsageChanged, is EngineEvent.AccountChanged, EngineEvent.SkillsChanged -> null
    }
}
