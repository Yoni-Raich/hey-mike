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

package dev.androidagent.devicetools

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class LocationFallbackTest {
    private val providers = listOf("fused", "network", "gps")

    @Test fun fallsBackAfterTimeoutAndMissingProvider() = runTest {
        val fix = firstLiveLocation(providers, 900) {
            when (it) {
                "fused" -> awaitCancellation()
                "network" -> throw IllegalArgumentException()
                else -> "fix"
            }
        }
        assertEquals("fix", fix)
        assertEquals(300L, testScheduler.currentTime)
    }

    @Test fun allProvidersShareOneDeadline() = runTest {
        assertNull(firstLiveLocation<String>(providers, 900) { awaitCancellation() })
        assertEquals(900L, testScheduler.currentTime)
    }

    @Test fun nullAdvancesAndSuccessStops() = runTest {
        val seen = mutableListOf<String>()
        val fix = firstLiveLocation(providers, 900) {
            seen += it
            it.takeIf { it == "network" }
        }
        assertEquals("network", fix)
        assertEquals(providers.take(2), seen)
    }
}
