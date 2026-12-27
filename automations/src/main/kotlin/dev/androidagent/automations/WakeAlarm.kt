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

package dev.androidagent.automations

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import android.util.Log

/** The one way Mike asks Android to wake it at a time. */
object WakeAlarm {
    /** False on Android 12+ until the user allows exact alarms. */
    fun canScheduleExact(context: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) true
        else context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true
    }.getOrDefault(false)

    /**
     * Arms [pending] for [atMillis], exact when allowed. Returns why nothing was armed, or null.
     * allowWhileIdle, so Doze does not swallow the one wake-up the caller depends on.
     */
    fun arm(context: Context, atMillis: Long, pending: PendingIntent?): Throwable? {
        val manager = context.getSystemService(AlarmManager::class.java) ?: return IllegalStateException("This phone has no alarm service.")
        if (pending == null) return IllegalStateException("The alarm could not be made.")
        if (canScheduleExact(context)) {
            val refused = runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending) }.exceptionOrNull() ?: return null
            // The permission can go between the check and the call. A late wake-up is better than none.
            Log.w("WakeAlarm", "Exact alarm refused, falling back to inexact", refused)
        }
        return runCatching { manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMillis, pending) }.exceptionOrNull()
    }
}
