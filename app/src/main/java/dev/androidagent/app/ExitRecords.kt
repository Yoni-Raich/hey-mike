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

package dev.androidagent.app

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import dev.androidagent.problems.ProblemKind
import dev.androidagent.problems.ProblemLog

/**
 * Reads from Android why the app ended since the last start, for the ends the app cannot record itself:
 * a native crash, no response, no memory left. Runs once per start, off the main thread.
 */
internal object ExitRecords {
    private const val LAST_SEEN = "last_exit_seen"
    private const val TRACE = 6_000

    /** One end as Android keeps it, apart from Android's own class so that a test can make one. */
    data class Exit(val at: Long, val reason: Int, val importance: Int, val status: Int, val process: String, val description: String?)

    fun collect(context: Context, log: ProblemLog) {
        try {
            val seen = context.getSharedPreferences("problems", 0)
            val since = seen.getLong(LAST_SEEN, 0)
            val manager = context.getSystemService(ActivityManager::class.java) ?: return
            val fresh = manager.getHistoricalProcessExitReasons(context.packageName, 0, 16).filter { it.timestamp > since }
            for (info in fresh.sortedBy { it.timestamp }) {
                val exit = Exit(info.timestamp, info.reason, info.importance, info.status, info.processName, info.description)
                val kind = kindOf(exit) ?: continue
                // The handler already kept this crash, with more in it.
                if (kind == ProblemKind.CRASH && log.entries().any { it.kind == ProblemKind.CRASH && it.at in exit.at - 30_000..exit.at + 5_000 }) continue
                val trace = if (kind == ProblemKind.NOT_RESPONDING) mainThreadOf(info) else emptyList()
                log.record(kind, "Android exit record", facts = factsOf(exit) + trace, detail = exit.description.orEmpty(), at = exit.at)
            }
            fresh.maxOfOrNull { it.timestamp }?.let { seen.edit().putLong(LAST_SEEN, it).apply() }
        } catch (_: Exception) {
            // Without the system's records the app's own still stand.
        }
    }

    /** What to tell the user, or null for an end that is no problem: an update, a closed app, an idle app cleared away. */
    fun kindOf(exit: Exit): ProblemKind? {
        val working = exit.importance <= RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
        return when (exit.reason) {
            ApplicationExitInfo.REASON_CRASH, ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> ProblemKind.CRASH
            ApplicationExitInfo.REASON_CRASH_NATIVE -> ProblemKind.NATIVE_CRASH
            ApplicationExitInfo.REASON_ANR -> ProblemKind.NOT_RESPONDING
            ApplicationExitInfo.REASON_LOW_MEMORY -> ProblemKind.LOW_MEMORY.takeIf { working }
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE, ApplicationExitInfo.REASON_SIGNALED,
            ApplicationExitInfo.REASON_DEPENDENCY_DIED -> ProblemKind.SYSTEM_STOP.takeIf { working }
            else -> null
        }
    }

    fun factsOf(exit: Exit): List<String> = listOf(
        "reason=${exit.reason} status=${exit.status} importance=${exit.importance}",
        "process=${exit.process.substringAfter(':', "main")}",
    )

    /** The main thread's frames from the trace of an app that did not respond. Only code names: the rest is left out. */
    private fun mainThreadOf(info: ApplicationExitInfo): List<String> {
        val text = info.traceInputStream?.use { input ->
            val bytes = ByteArray(256 * 1024)
            var size = 0
            while (size < bytes.size) { val read = input.read(bytes, size, bytes.size - size); if (read < 0) break; size += read }
            String(bytes, 0, size)
        } ?: return emptyList()
        return mainThreadIn(text)
    }

    fun mainThreadIn(trace: String): List<String> {
        var left = TRACE
        return trace.lineSequence().dropWhile { !it.startsWith("\"main\"") }.drop(1).takeWhile { it.isNotBlank() }
            .map { it.trim() }.filter { FRAME.matches(it) }.takeWhile { left -= it.length; left > 0 }.toList()
    }

    private val FRAME = Regex("at [A-Za-z0-9_.$<>-]+\\([^)]*\\)")
}
