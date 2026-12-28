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

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class AssistantResponseBufferTest {
    @Test fun completionReplacesDeltasWithoutRepeatingText() = runTest {
        val buffer = AssistantResponseBuffer(this, Any(), { 1L }, { _, _, _ -> }, {})
        buffer.start("message", "item")
        buffer.append("partial")
        assertFalse(buffer.needsCompletion("item", "partial"))
        assertTrue(buffer.needsCompletion("item", "corrected"))
        buffer.append("corrected")
        assertTrue(buffer.changesItem("next"))
        assertTrue(buffer.needsCompletion("next", "other"))
        assertEquals("corrected", buffer.text)
    }

    @Test fun stopKeepsPartialTextAndCancelsTheDelayedWrite() = runTest {
        val writes = mutableListOf<String>()
        val buffer = AssistantResponseBuffer(this, Any(), { 1L }, { _, text, state -> writes.add("$state $text") }, {})
        buffer.start("message", "item")
        buffer.append("partial")
        buffer.scheduleFlush()
        buffer.cancelFlush()?.join()
        buffer.save("message", buffer.text, "interrupted")
        assertEquals(listOf("interrupted partial"), writes)
    }

    @Test fun oldTimerCannotWriteIntoAnotherRun() = runTest {
        var token = 1L
        val writes = mutableListOf<String>()
        val buffer = AssistantResponseBuffer(this, Any(), { token }, { _, text, _ -> writes.add(text) }, {})
        buffer.start("message", "item")
        buffer.append("old")
        buffer.scheduleFlush()
        token++
        testScheduler.advanceUntilIdle()
        assertTrue(writes.isEmpty())
    }
}
