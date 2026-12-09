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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LiveRun
import dev.androidagent.core.RunOutcome
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PickEffort
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RenameChat
import dev.androidagent.node.RunResult
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.UiRequest
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class LocalMikeNodeStartTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    /** Three chats in the store, with their last activity at [times] (by id), and a node opened on them. */
    private suspend fun LocalNodeHarness.withChats(times: Map<String, Long>) {
        // The first node starts before the chats are written: at start-up it removes the blank chats it finds.
        quiet()
        for ((id, at) in times) {
            store.createSession(EngineKind.CODEX, id)
            store.append(ChatMessage("m-$id", id, "user", "Hello from $id", createdAt = at))
        }
        restart()
        quiet()
    }

    private suspend fun LocalNodeHarness.chatIds() = node.state.value.chats.map { it.id }

    @Test
    fun `the node becomes READY and lists the store's chats, latest activity first`() = runTest {
        val h = harness()
        h.withChats(mapOf("older" to 2_000L, "newest" to 3_000L, "oldest" to 1_000L))
        assertEquals(NodePhase.READY, h.node.state.value.phase)
        assertEquals(listOf("newest", "older", "oldest"), h.chatIds())
        val chats = h.chatIds().map { h.node.chat(it).first() }
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, chats))
        assertEquals(listOf("Hello from newest"), chats.first().messages.map { it.text })
    }

    @Test
    fun `the node is STARTING until its first projection, then READY`() = runTest {
        val h = harness()
        assertEquals(NodePhase.STARTING, h.node.state.value.phase)
        h.quiet()
        assertEquals(NodePhase.READY, h.node.state.value.phase)
    }

    @Test
    fun `info is the platform's`() = runTest {
        val h = harness()
        assertEquals(h.info, h.node.info)
    }

    @Test
    fun `a chat that was running when Mike closed reads STOPPED with result UNCERTAIN and is not live`() = runTest {
        val h = harness()
        // Started first, so the node's start-up does not find the chat blank before its run is written.
        h.quiet()
        h.store.createSession(EngineKind.CLAUDE, "was-running")
        h.store.update("was-running") { it.copy(liveRun = LiveRun("run-7", startedAt = 4_000)) }
        h.restart()
        h.quiet()
        val chat = h.node.chat("was-running").first()
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
        assertEquals(RunResult.UNCERTAIN, chat.run.result)
        assertFalse(chat.run.active)
        assertEquals("Mike closed while this ran.", chat.run.failure)
        assertEquals("run-7", chat.run.runId)
        val meta = h.store.meta.value.getValue("was-running")
        assertNull(meta.liveRun)
        assertEquals(RunOutcome.UNKNOWN, meta.lastResult!!.outcome)
        assertEquals(4_000L, meta.lastResult!!.at)
        // The result is the chat's latest, so it reads unread, and it stays so after another restart.
        assertTrue(chat.summary!!.unread)
        h.restart()
        h.quiet()
        assertEquals(ChatStatus.STOPPED, h.node.chat("was-running").first().summary!!.status)
    }

    @Test
    fun `each intent not built yet answers UNSUPPORTED`() = runTest {
        val h = harness()
        h.withChats(mapOf("c1" to 1_000L))
        val oneOfEachFile: List<Intent> = listOf(
            Submit("i2", "c1", "Hello"), // SubmitIntents.kt
            StopChat("i3", "c1"), // RunIntents.kt
            PickEffort("i4", "c1", "high"), // PickLimitIntents.kt
            RefreshModels("i5"), // EngineIntents.kt
            CheckForUpdate("i6"), // OtherIntents.kt
        )
        for (intent in oneOfEachFile) {
            assertEquals(IntentResult.Refused(intent.id, RefusalCode.UNSUPPORTED, "Not built yet."), h.node.perform(intent))
        }
        // NodeQueries.kt: every query but Outcome.
        for (query in listOf(Query.Files("c1", FileRoot.CHAT), Query.MemoryProfile, Query.SearchChats("hello"))) {
            assertEquals(QueryResult.Failed(RefusalCode.UNSUPPORTED, "Not built yet."), h.node.ask(query))
        }
    }

    @Test
    fun `an intent about a chat that does not exist is NOT_FOUND`() = runTest {
        val h = harness()
        h.quiet()
        assertEquals(RefusalCode.NOT_FOUND, (h.node.perform(RenameChat("i1", "nobody", "Title")) as IntentResult.Refused).code)
    }

    @Test
    fun `Outcome of an unknown id is null`() = runTest {
        val h = harness()
        h.quiet()
        assertEquals(QueryResult.Outcome(null), h.node.ask(Query.Outcome("never-sent")))
        val result = h.node.perform(RefreshModels("sent"))
        assertEquals(QueryResult.Outcome(result), h.node.ask(Query.Outcome("sent")))
    }

    @Test
    fun `an unknown chat gives one gone state and ends`() = runTest {
        val h = harness()
        h.quiet()
        val states = h.node.chat("nobody").toList()
        assertEquals(1, states.size)
        assertTrue(states.single().gone)
    }

    @Test
    fun `after close, perform answers Refused(FAILED) and nothing hangs`() = runTest {
        val h = harness()
        h.withChats(mapOf("c1" to 1_000L))
        h.node.close()
        val result = h.node.perform(RenameChat("late", "c1", "Title"))
        assertEquals(RefusalCode.FAILED, (result as IntentResult.Refused).code)
        assertEquals("late", result.intentId)
        // Closing again is harmless, and the engines were closed with it.
        h.node.close()
    }

    @Test
    fun `a lost key sends one Notice`() = runTest {
        val h = harness()
        h.quiet()
        assertTrue("A key that opens sends no notice", h.node.core.requests.pendingNow.isEmpty())
        h.secrets = FakeSecretBox(broken = true)
        h.restart()
        h.quiet()
        val notices = h.node.core.requests.pendingNow.filterIsInstance<UiRequest.Notice>()
        assertEquals(1, notices.size)
        assertEquals(NodeCore.KEY_LOST, notices.single().message)
        assertEquals(notices.single(), h.node.requests.first())
        assertTrue(h.node.core.seal.keyWasLost)
    }

    @Test
    fun `settings that cannot be read send one Notice`() = runTest {
        val h = harness()
        h.quiet()
        java.io.File(h.dataRoot, "settings.json").writeText("not json", Charsets.UTF_8)
        h.restart()
        h.quiet()
        val notices = h.node.core.requests.pendingNow.filterIsInstance<UiRequest.Notice>()
        assertEquals(listOf(NodeCore.SETTINGS_RESET), notices.map { it.message })
    }
}
