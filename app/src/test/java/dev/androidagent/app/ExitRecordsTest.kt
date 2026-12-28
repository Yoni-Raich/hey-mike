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

import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import dev.androidagent.problems.ProblemKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExitRecordsTest {
    private fun exit(reason: Int, importance: Int = RunningAppProcessInfo.IMPORTANCE_FOREGROUND) =
        ExitRecords.Exit(1, reason, importance, 6, "dev.androidagent.app", "private words")

    @Test
    fun `crashes, hangs and a kill during work are problems`() {
        assertEquals(ProblemKind.CRASH, ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_CRASH)))
        assertEquals(ProblemKind.NATIVE_CRASH, ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_CRASH_NATIVE)))
        assertEquals(ProblemKind.NOT_RESPONDING, ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_ANR)))
        assertEquals(ProblemKind.LOW_MEMORY, ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_LOW_MEMORY, RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE)))
        assertEquals(ProblemKind.SYSTEM_STOP, ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_SIGNALED)))
    }

    @Test
    fun `an idle app cleared away, a user's own close and an update are not`() {
        val idle = RunningAppProcessInfo.IMPORTANCE_CACHED
        assertNull(ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_LOW_MEMORY, idle)))
        assertNull(ExitRecords.kindOf(exit(ApplicationExitInfo.REASON_SIGNALED, idle)))
        for (reason in listOf(ApplicationExitInfo.REASON_USER_REQUESTED, ApplicationExitInfo.REASON_USER_STOPPED, ApplicationExitInfo.REASON_EXIT_SELF, ApplicationExitInfo.REASON_PERMISSION_CHANGE, ApplicationExitInfo.REASON_OTHER, 16))
            assertNull("$reason", ExitRecords.kindOf(exit(reason)))
    }

    @Test
    fun `facts hold codes only, and a trace gives the main thread's frames only`() {
        assertEquals(listOf("reason=6 status=6 importance=100", "process=main"), ExitRecords.factsOf(exit(ApplicationExitInfo.REASON_ANR)))
        val trace = "Subject: private words\n\"Signal Catcher\" daemon\n  at a.B.c(B.kt:1)\n\n\"main\" prio=5 tid=1 Blocked\n  | group=\"main\"\n" +
            "  at dev.androidagent.app.Main.onCreate(Main.kt:12)\n  - locked <0x01> (a private lock)\n  at android.os.Looper.loop(Looper.java:9)\n\n\"other\"\n  at x.Y.z(Y.kt:3)\n"
        assertEquals(listOf("at dev.androidagent.app.Main.onCreate(Main.kt:12)", "at android.os.Looper.loop(Looper.java:9)"), ExitRecords.mainThreadIn(trace))
    }
}
