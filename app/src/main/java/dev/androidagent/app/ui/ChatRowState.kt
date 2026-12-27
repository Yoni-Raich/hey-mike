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

package dev.androidagent.app.ui

import androidx.compose.ui.graphics.Color
import dev.androidagent.app.ui.theme.MikeColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What a chat's row says at its end while something is open there. A word always, its colour beside it. */
internal enum class ChatRowState(val word: String, val color: Color) {
    NEEDS_YOU("Needs you", MikeColors.needs),
    WORKING("Working", MikeColors.working),
    HELD("Held", MikeColors.needs),
    QUEUED("Queued", MikeColors.text2),
}

/** The state of [sessionId]'s row, or null when it only has a time to show. */
internal fun chatRowState(state: AgentUiState, sessionId: String): ChatRowState? {
    val run = state.runs[sessionId]
    return when {
        run != null && (run.approval != null || run.question != null || run.panel != null) -> ChatRowState.NEEDS_YOU
        run?.active == true -> ChatRowState.WORKING
        state.queuedTurns.none { it.sessionId == sessionId } -> null
        sessionId in state.queueHolds -> ChatRowState.HELD
        else -> ChatRowState.QUEUED
    }
}

/** When a chat was last active, as short as its day heading allows: `14:05`, `Tue`, `3 Nov`, `3 Nov 2025`. */
internal fun chatRowTime(updatedAt: Long, now: Long, hours24: Boolean, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(updatedAt).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val pattern = when {
        ChronoUnit.DAYS.between(at.toLocalDate(), today) <= 1 -> if (hours24) "HH:mm" else "h:mm a"
        ChronoUnit.DAYS.between(at.toLocalDate(), today) < 7 -> "EEE"
        at.year == today.year -> "d MMM"
        else -> "d MMM yyyy"
    }
    return at.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}
