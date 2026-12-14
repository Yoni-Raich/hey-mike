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
package dev.androidagent.desktopapp.update

import dev.androidagent.node.AppUpdate
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.local.NodeUpdater
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class UpdateScheduleTest {
    private val day = 86_400_000L

    /** Records the virtual time of each check. */
    private class FakeUpdater(private val scope: TestScope, phase: UpdatePhase = UpdatePhase.IDLE) : NodeUpdater {
        val checks = mutableListOf<Long>()
        val flow = MutableStateFlow(AppUpdate(phase))
        var throwOnCheck = false
        override val state: StateFlow<AppUpdate> = flow
        override suspend fun check() {
            checks += scope.testScheduler.currentTime
            if (throwOnCheck) error("boom")
        }
        override suspend fun download() = Unit
        override suspend fun install() = Unit
    }

    @Test
    fun `the first check is at 30 s, then every 24 h`() = runTest {
        val updater = FakeUpdater(this)
        val schedule = UpdateSchedule(updater, backgroundScope)
        schedule.start()
        advanceTimeBy(29_999)
        runCurrent()
        assertEquals(emptyList<Long>(), updater.checks)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(30_000L), updater.checks)
        advanceTimeBy(day - 1)
        runCurrent()
        assertEquals(listOf(30_000L), updater.checks)
        advanceTimeBy(1)
        runCurrent()
        advanceTimeBy(day)
        runCurrent()
        assertEquals(listOf(30_000L, 30_000L + day, 30_000L + 2 * day), updater.checks)
        schedule.stop()
    }

    @Test
    fun `stop cancels the next one`() = runTest {
        val updater = FakeUpdater(this)
        val schedule = UpdateSchedule(updater, backgroundScope)
        schedule.start()
        advanceTimeBy(30_001)
        assertEquals(1, updater.checks.size)
        schedule.stop()
        advanceTimeBy(10 * day)
        runCurrent()
        assertEquals(1, updater.checks.size)
    }

    @Test
    fun `stop before the first check means no check, and start twice is one schedule`() = runTest {
        val updater = FakeUpdater(this)
        val schedule = UpdateSchedule(updater, backgroundScope, firstDelayMillis = 1_000, everyMillis = 5_000)
        schedule.start()
        schedule.start()
        advanceTimeBy(999)
        schedule.stop()
        advanceTimeBy(60_000)
        runCurrent()
        assertEquals(emptyList<Long>(), updater.checks)
        schedule.start()
        advanceTimeBy(1_001)
        assertEquals(listOf(61_999L), updater.checks)
        schedule.stop()
    }

    @Test
    fun `a check that throws does not end the schedule`() = runTest {
        val updater = FakeUpdater(this).apply { throwOnCheck = true }
        val schedule = UpdateSchedule(updater, backgroundScope, firstDelayMillis = 1_000, everyMillis = 5_000)
        schedule.start()
        advanceTimeBy(11_001)
        assertEquals(listOf(1_000L, 6_000L, 11_000L), updater.checks)
        schedule.stop()
    }

    @Test
    fun `a READY update is not checked again, so its file stays`() = runTest {
        val updater = FakeUpdater(this, UpdatePhase.READY)
        val schedule = UpdateSchedule(updater, backgroundScope, firstDelayMillis = 1_000, everyMillis = 5_000)
        schedule.start()
        advanceTimeBy(6_001)
        assertEquals(emptyList<Long>(), updater.checks)
        updater.flow.value = AppUpdate(UpdatePhase.FAILED, message = "x")
        advanceTimeBy(5_000)
        assertEquals(listOf(11_000L), updater.checks)
        schedule.stop()
    }
}
