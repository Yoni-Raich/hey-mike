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

import java.util.concurrent.ConcurrentHashMap
import org.junit.Test
import org.junit.Assert.assertEquals

class SnapshotTest {
    /** As a concurrent map's values look when the last entry goes between the question for the size and the copy. */
    private class JustEmptied : AbstractMutableCollection<String>() {
        override val size = 1
        override fun iterator() = mutableListOf<String>().iterator()
        override fun add(element: String) = false
    }

    @Test fun aCollectionThatEmptiesDuringTheCopyGivesNothingAndDoesNotThrow() {
        assertEquals(emptyList<String>(), JustEmptied().snapshot())
    }

    @Test fun theCopyDoesNotFollowLaterChanges() {
        val map = ConcurrentHashMap(mapOf("a" to 1))
        val copy = map.values.snapshot()
        map.clear()
        assertEquals(listOf(1), copy)
    }
}
