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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkUnread
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The node answers an intent only once its state shows what the intent changed, for every group
 * at once (`NodeCore`), and a projection that is stuck does not hang the intent.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AnswerShownTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    private suspend fun LocalNodeHarness.chat(id: String): String {
        quiet()
        store.createSession(EngineKind.CODEX, id)
        quiet()
        return id
    }

    @Test
    fun `with a slow projection the answer comes only after the state shows the change`() = runTest {
        val h = harness()
        val chatId = h.chat("slow")
        h.node.core.states.beforeBuild = { repeat(500) { yield() } }

        assertTrue(h.node.perform(MarkUnread("i1", chatId)) is IntentResult.Accepted)
        // Read at once, with nothing run in between.
        assertTrue(h.node.state.value.chats.single { it.id == chatId }.unread)
        assertTrue(h.node.chat(chatId).first().summary!!.unread)
    }

    @Test
    fun `a stuck projection does not hang the intent - it is answered after the bound`() = runTest {
        val h = harness()
        val chatId = h.chat("stuck")
        val stuck = CompletableDeferred<Unit>()
        h.node.core.states.beforeBuild = { stuck.await() }

        assertTrue(h.node.perform(MarkUnread("i1", chatId)) is IntentResult.Accepted)
        assertFalse("The state could not show it yet", h.node.state.value.chats.single { it.id == chatId }.unread)

        // Once the projection moves again, the change shows.
        stuck.complete(Unit)
        h.quiet()
        assertTrue(h.node.state.value.chats.single { it.id == chatId }.unread)
        assertEquals(IntentResult.Accepted("i1"), h.node.core.outcomeOf("i1"))
    }
}
