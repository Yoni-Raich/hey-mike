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

package dev.androidagent.uilogic

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** `14:30` today, `Tue 09:00` within the week, else the date. */
fun resetClock(atMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = Instant.ofEpochMilli(atMillis).atZone(zone)
    val now = Instant.ofEpochMilli(nowMillis).atZone(zone)
    val pattern = when {
        at.toLocalDate() == now.toLocalDate() -> "HH:mm"
        kotlin.math.abs(atMillis - nowMillis) < 6 * 24 * 3_600_000L -> "EEE HH:mm"
        else -> "d MMM, HH:mm"
    }
    return at.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
}

/** The time in Codex's "try again at 1:58 AM" or "try again at Dec 27th, 2026 1:58 AM", in epoch millis. */
fun limitResetIn(text: String, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): Long? {
    val (month, day, year, clock) = TRY_AGAIN.find(text)?.destructured ?: return null
    return runCatching {
        val date = if (month.isEmpty()) Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
            else LocalDate.parse("$month $day $year", DateTimeFormatter.ofPattern("MMM d yyyy", Locale.ENGLISH))
        val time = LocalTime.parse(clock.uppercase(), DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH))
        date.atTime(time).atZone(zone).toInstant().toEpochMilli()
    }.getOrNull()
}

private val TRY_AGAIN = Regex("try again at (?:([A-Z][a-z]{2}) (\\d{1,2})(?:st|nd|rd|th), (\\d{4}) )?(\\d{1,2}:\\d{2} [AaPp][Mm])")

/** `2h 14m`, `12m`, `under a minute`. */
fun limitTimeLeft(millis: Long): String {
    val minutes = (millis.coerceAtLeast(0) + 59_999) / 60_000
    return when {
        millis <= 60_000 -> "under a minute"
        minutes < 60 -> "${minutes}m"
        minutes < 48 * 60 -> "${minutes / 60}h ${(minutes % 60).toString().padStart(2, '0')}m"
        else -> "${minutes / (24 * 60)}d ${(minutes % (24 * 60)) / 60}h"
    }
}

/** When the usage of a stopped chat comes back: `resets at 14:30, in 2h 05m`, or `reset at 14:30` once it has. */
fun limitResetNote(resetsAt: Long?, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String = when {
    resetsAt == null -> "reset time not reported"
    resetsAt <= nowMillis -> "reset at ${resetClock(resetsAt, nowMillis, zone)}"
    else -> "resets at ${resetClock(resetsAt, nowMillis, zone)}, in ${limitTimeLeft(resetsAt - nowMillis)}"
}
