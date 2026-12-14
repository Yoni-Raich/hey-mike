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

package dev.androidagent.desktop.text

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

/**
 * Times, sizes and amounts in [language], in [zone]. Pure: the time always comes in as an
 * argument (from `AppEnvironment.clock`), never from the system clock or the system locale.
 * Numbers use Western digits and a dot in both languages.
 */
class Formats(val language: Language, val zone: ZoneId) {
    private val words: CoreStrings = MikeStrings.of(language).core

    /** `14:20`, 24 hours. */
    fun clock(atMillis: Long): String {
        val t = at(atMillis)
        return "${two(t.hour)}:${two(t.minute)}"
    }

    /** When a limit resets: `14:20` today, `Tue 14:20` within the coming week, else `25 Dec, 14:20`. */
    fun resetTime(atMillis: Long, nowMillis: Long): String {
        val days = ChronoUnit.DAYS.between(date(nowMillis), date(atMillis))
        val time = clock(atMillis)
        return when (days) {
            0L -> time
            in 1L..6L -> "${words.dayNames[at(atMillis).dayOfWeek.ordinal]} $time"
            else -> "${shortDate(atMillis, nowMillis)}, $time"
        }
    }

    /** How long ago: `now`, `12 min`, `3 h` (today), `Yesterday`, `3 Dec`, `5 Nov 2024`. */
    fun ago(atMillis: Long, nowMillis: Long): String {
        val millis = nowMillis - atMillis
        if (millis < MINUTE) return words.now
        if (millis < HOUR) return words.minutesAgo(millis / MINUTE)
        val days = ChronoUnit.DAYS.between(date(atMillis), date(nowMillis))
        return when (days) {
            0L -> words.hoursAgo(millis / HOUR)
            1L -> words.yesterday
            else -> shortDate(atMillis, nowMillis)
        }
    }

    /** A running time: `3:12`, `1:03:12`. */
    fun elapsed(millis: Long): String {
        val seconds = millis.coerceAtLeast(0) / 1000
        val h = seconds / 3600
        val m = seconds / 60 % 60
        val s = seconds % 60
        return if (h > 0) "$h:${two(m.toInt())}:${two(s.toInt())}" else "$m:${two(s.toInt())}"
    }

    /** `62%`, rounded to a whole percent. */
    fun percent(fraction: Double): String = "${(fraction * 100).roundToLong()}%"

    /** `512 B`, `48 KB`, `1.5 MB`, `2 GB`, in steps of 1024. */
    fun size(bytes: Long): String {
        if (bytes < KIB) return words.bytes(bytes.coerceAtLeast(0).toString())
        val units = listOf(words::kilobytes, words::megabytes, words::gigabytes)
        var value = bytes / 1024.0
        var unit = 0
        while (unit < units.lastIndex && short(value).toDouble() >= 1024) {
            value /= 1024
            unit++
        }
        return units[unit](short(value))
    }

    /** `950`, `1.5k`, `241k`, `1.2M`. */
    fun tokens(count: Long): String = when {
        count < 1_000 -> count.toString()
        short(count / 1_000.0).toDouble() < 1_000 -> words.thousands(short(count / 1_000.0))
        else -> words.millions(short(count / 1_000_000.0))
    }

    private fun shortDate(atMillis: Long, nowMillis: Long): String {
        val t = at(atMillis)
        val date = words.shortDate(t.dayOfMonth, t.monthValue - 1)
        return if (t.year == at(nowMillis).year) date else "$date ${t.year}"
    }

    private fun at(millis: Long): ZonedDateTime = Instant.ofEpochMilli(millis).atZone(zone)

    private fun date(millis: Long): LocalDate = at(millis).toLocalDate()

    private fun two(n: Int): String = n.toString().padStart(2, '0')

    private companion object {
        const val MINUTE = 60_000L
        const val HOUR = 60 * MINUTE
        const val KIB = 1024L

        /** One decimal below 10 (`1.5`), whole numbers from 10 (`48`); never `2.0`. */
        fun short(value: Double): String {
            if (value >= 9.95) return value.roundToLong().toString()
            val tenths = (value * 10).roundToLong()
            return if (tenths % 10 == 0L) (tenths / 10).toString() else "${tenths / 10}.${tenths % 10}"
        }
    }
}
