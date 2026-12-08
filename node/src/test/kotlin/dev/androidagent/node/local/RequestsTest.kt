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


package dev.androidagent.node.local

import dev.androidagent.node.UiRequest
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RequestsTest {
    private val requests = Requests { 7 }

    private fun open(id: String) = UiRequest.OpenChat(id, "chat-$id")

    @Test
    fun `a pending request reaches a collector that starts later`() = runTest {
        requests.send(open("r1"))
        requests.send(open("r2"))
        assertEquals(listOf(open("r1"), open("r2")), requests.flow.take(2).toList())
        // A second collector gets them too, oldest first.
        assertEquals(open("r1"), requests.flow.first())
    }

    @Test
    fun `an acknowledged one does not`() = runTest {
        requests.send(open("r1"))
        requests.send(open("r2"))
        assertTrue(requests.acknowledge("r1"))
        assertEquals(open("r2"), requests.flow.first())
        // One collecting meanwhile gets what comes after, once.
        val seen = mutableListOf<UiRequest>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { requests.flow.collect { seen += it } }
        requests.send(open("r3"))
        assertTrue(requests.acknowledge("r2"))
        assertEquals(listOf(open("r2"), open("r3")), seen)
    }

    @Test
    fun `acknowledging an unknown id is false`() {
        assertFalse(requests.acknowledge("nothing"))
        requests.send(open("r1"))
        assertTrue(requests.acknowledge("r1"))
        assertFalse(requests.acknowledge("r1"))
    }

    @Test
    fun `the 51st pending request drops the oldest`() = runTest {
        repeat(51) { requests.send(open("r$it")) }
        assertEquals(Requests.MAX_PENDING, requests.pendingNow.size)
        assertEquals((1..50).map { "r$it" }, requests.pendingNow.map { it.id })
        assertEquals(open("r1"), requests.flow.first())
    }

    @Test
    fun `a notice has an id of its own and waits like any request`() = runTest {
        val first = requests.notice("One thing.")
        val second = requests.notice("Another thing.", chatId = "c1")
        assertTrue(first.id != second.id)
        assertEquals(listOf(first, second), requests.flow.take(2).toList())
    }
}
