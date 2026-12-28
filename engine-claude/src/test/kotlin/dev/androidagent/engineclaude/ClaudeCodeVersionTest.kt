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
package dev.androidagent.engineclaude

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClaudeCodeVersionTest {
    @Test
    fun `the pinned version is the protocol's`() {
        assertEquals("2.1.293", ClaudeCodeVersion.PINNED)
        assertEquals(ClaudeProtocol.PINNED_VERSION, ClaudeCodeVersion.PINNED)
    }

    @Test
    fun `new enough`() {
        listOf("2.1.293", "2.1.337", "2.2.0", "2.1.1000").forEach { assertTrue(it, ClaudeCodeVersion.isAtLeast(it)) }
    }

    @Test
    fun `too old or not a version`() {
        listOf("2.1.292", "2.0.999", "", "abc", "2.1").forEach { assertFalse(it, ClaudeCodeVersion.isAtLeast(it)) }
    }

    @Test
    fun `another floor`() {
        assertTrue(ClaudeCodeVersion.isAtLeast("3.0.0", floor = "2.9.9"))
        assertFalse(ClaudeCodeVersion.isAtLeast("2.9.8", floor = "2.9.9"))
    }
}
