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

package dev.androidagent.desktop.composer

import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.Submit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DraftSyncTest {
    private val performed = mutableListOf<Intent>()
    private var ids = 0

    private fun TestScope.sync() = DraftSync(backgroundScope, "chat", { "id-${++ids}" }, { intent, _ -> performed += intent })

    private fun TestScope.wait(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    private val saves get() = performed.filterIsInstance<SaveDraft>()

    @Test
    fun `one SaveDraft 150 ms after the last change, with the last text`() = runTest {
        val sync = sync()
        sync.changed("h")
        sync.changed("he")
        sync.changed("hel")
        wait(149)
        assertTrue("nothing before 150 ms", performed.isEmpty())
        wait(1)
        assertEquals(listOf("hel"), saves.map { it.text })
        assertEquals("chat", saves.single().chatId)
        wait(1_000)
        assertEquals("one save only", 1, saves.size)
    }

    @Test
    fun `typing again inside 150 ms restarts the wait`() = runTest {
        val sync = sync()
        sync.changed("a")
        wait(100)
        sync.changed("ab")
        wait(100)
        assertTrue("the second change started the wait again", performed.isEmpty())
        wait(50)
        assertEquals(listOf("ab"), saves.map { it.text })
    }

    @Test
    fun `a Submit drops the pending save - performed holds the Submit and no SaveDraft after it`() = runTest {
        val sync = sync()
        sync.changed("send me")
        wait(50)
        sync.submit(Submit("s1", "chat", "send me"))
        wait(1_000)
        assertEquals(listOf<Intent>(Submit("s1", "chat", "send me")), performed)
    }

    @Test
    fun `a save already sent before the Submit is not sent again after it`() = runTest {
        val sync = sync()
        sync.changed("saved")
        wait(150)
        sync.submit(Submit("s1", "chat", "saved"))
        wait(1_000)
        assertEquals(listOf("SaveDraft", "Submit"), performed.map { it::class.simpleName })
        assertTrue(performed.last() is Submit)
    }

    @Test
    fun `the Submit's result reaches its caller`() = runTest {
        var got: IntentResult? = null
        val sync = DraftSync(backgroundScope, "chat", { "x" }, { intent, onResult -> onResult(IntentResult.Accepted(intent.id)) })
        sync.submit(Submit("s1", "chat", "t")) { got = it }
        assertEquals(IntentResult.Accepted("s1"), got)
    }

    @Test
    fun `a draft version that differs replaces the field's text, an equal one never does`() = runTest {
        val sync = sync()
        assertEquals("the first draft fills an empty field", "seed", sync.arrived(Draft("seed", 4), fieldEmpty = true))
        assertNull("the same version again", sync.arrived(Draft("seed", 4), fieldEmpty = false))
        assertNull("the same version with another text (a save echoed)", sync.arrived(Draft("typed", 4), fieldEmpty = false))
        assertEquals("a higher version", "node text", sync.arrived(Draft("node text", 5), fieldEmpty = false))
        assertEquals("a lower version: inequality only (the node restarted)", "after restart", sync.arrived(Draft("after restart", 1), fieldEmpty = false))
        assertNull(sync.arrived(Draft("after restart", 1), fieldEmpty = false))
    }

    @Test
    fun `the first draft never overwrites text already in the field`() = runTest {
        val sync = sync()
        assertNull(sync.arrived(Draft("node", 2), fieldEmpty = false))
        assertNull("an empty draft gives nothing", sync().arrived(Draft("", 0), fieldEmpty = true))
    }

    @Test
    fun `a draft version that differs drops a pending save of older text`() = runTest {
        val sync = sync()
        sync.arrived(Draft("", 1), fieldEmpty = true)
        sync.changed("old")
        assertEquals("new", sync.arrived(Draft("new", 2), fieldEmpty = false))
        wait(1_000)
        assertTrue(saves.isEmpty())
    }

    @Test
    fun `the user's text typed after a seed is not overwritten by the same version arriving again`() = runTest {
        val sync = sync()
        sync.arrived(Draft("", 1), fieldEmpty = true)
        assertEquals("seeded", sync.arrived(Draft("seeded", 2), fieldEmpty = false))
        // The user types; the save is echoed back with the same version.
        sync.changed("seeded and more")
        wait(150)
        assertNull(sync.arrived(Draft("seeded and more", 2), fieldEmpty = false))
        assertNull(sync.arrived(Draft("seeded", 2), fieldEmpty = false))
    }

    @Test
    fun `leaving the pane sends the pending save at once`() = runTest {
        val sync = sync()
        sync.changed("half a thought")
        sync.flush()
        assertEquals(listOf("half a thought"), saves.map { it.text })
        wait(1_000)
        assertEquals("the wait was dropped", 1, saves.size)
        sync.flush()
        assertEquals("nothing pending, nothing sent", 1, saves.size)
    }
}
