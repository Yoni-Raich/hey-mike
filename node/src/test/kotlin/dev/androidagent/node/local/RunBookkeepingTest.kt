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
import dev.androidagent.core.RunOutcome
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RunResult
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the node keeps about runs as they start and end (task 11, ruling 12). */
@OptIn(ExperimentalCoroutinesApi::class)
class RunBookkeepingTest : RunNodeTest() {
    /** Every `needsYou` call: chat, title and status. */
    private class Told : NodeNotifier {
        val calls = java.util.Collections.synchronizedList(mutableListOf<Triple<String, String, ChatStatus>>())
        override fun needsYou(chatId: String, title: String, status: ChatStatus) {
            calls += Triple(chatId, title, status)
        }
    }

    @Test
    fun `a finished run's result is in ChatMeta and reads the same after a restart`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "finished", ScriptedRun.build { thinking(1_000); reply("All done here.\nSecond line") })
        h.quiet()
        val before = h.chat(chatId)
        assertEquals(RunResult.COMPLETED, before.run.result)
        val saved = h.store.meta.value.getValue(chatId).lastResult!!
        assertEquals(RunOutcome.COMPLETED, saved.outcome)
        assertEquals(before.run.runId, saved.runId)
        assertEquals("All done here.", before.summary!!.preview)

        h.restart()
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(before.run.result, after.run.result)
        assertEquals(before.run.runId, after.run.runId)
        assertEquals(before.summary!!.status, after.summary!!.status)
        assertEquals(before.summary!!.unread, after.summary!!.unread)
        assertEquals("The preview is read again at start-up", "All done here.", after.summary!!.preview)
        assertNull(h.store.meta.value.getValue(chatId).liveRun)
    }

    @Test
    fun `a reply that arrives with no run here becomes the preview`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "synced", ScriptedRun.build { reply("From this computer") })
        h.quiet()
        assertEquals("From this computer", h.chat(chatId).summary!!.preview)
        // As chat sync writes it: straight to the store. The run's own messages carry the real clock's time.
        h.store.append(ChatMessage("synced-1", chatId, MessageRole.ASSISTANT, "\nFrom **the** `phone`\nMore", System.currentTimeMillis() + 1_000))
        h.quiet()
        assertEquals("From the phone", h.chat(chatId).summary!!.preview)
    }

    @Test
    fun `liveRun is set while it runs and null after`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CLAUDE, "live")
        h.node.settled()
        val live = h.store.meta.value.getValue(chatId).liveRun
        assertNotNull(live)
        val chat = h.chat(chatId)
        assertEquals(chat.run.runId, live!!.runId)
        assertEquals(chat.run.startedAt, live.startedAt)
        assertNull(h.store.meta.value.getValue(chatId).lastResult)

        h.quiet()
        val meta = h.store.meta.value.getValue(chatId)
        assertNull(meta.liveRun)
        assertEquals(live.runId, meta.lastResult!!.runId)
    }

    @Test
    fun `a failed run keeps its failure sentence`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "failed", ScriptedRun.build { fail("The model is overloaded. Try again later.\n\tat X.run(X.kt:1)") })
        h.quiet()
        val saved = h.store.meta.value.getValue(chatId).lastResult!!
        assertEquals(RunOutcome.FAILED, saved.outcome)
        assertEquals("The model is overloaded.", saved.failure)
    }

    @Test
    fun `the notifier is called once for a waiting approval and not again for the same card`() = runTest {
        val told = Told()
        val h = harness(notifier = told)
        val chatId = h.running(EngineKind.CODEX, "asks", ScriptedRun.build {
            approval("Run the tests", "gradle test")
            approval("Deploy", "gradle deploy")
            reply("Done")
        })
        h.quiet()
        assertEquals(listOf(ChatStatus.NEEDS_APPROVAL), told.calls.filter { it.first == chatId }.map { it.third })
        // Time passes, the state is built again: the same card is not told again.
        h.advance(60_000)
        h.quiet()
        assertEquals(1, told.calls.count { it.first == chatId })

        // A new card is.
        val first = h.chat(chatId).run.approval!!
        h.accepted(AnswerApproval(id(), chatId, first.id, ApprovalChoice.ALLOW))
        h.quiet()
        val second = h.chat(chatId).run.approval!!
        assertTrue(second.id != first.id)
        assertEquals(2, told.calls.count { it.first == chatId && it.third == ChatStatus.NEEDS_APPROVAL })
    }

    @Test
    fun `the 201st steer drops the oldest mark`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "steers")
        repeat(201) { h.node.core.runIntents.onSteered(chatId, "m$it") }
        val steered = h.store.meta.value.getValue(chatId).steered
        assertEquals(200, steered.size)
        assertEquals("m1", steered.first())
        assertEquals("m200", steered.last())
        // A mark seen again moves to the end, once.
        h.node.core.runIntents.onSteered(chatId, "m1")
        val again = h.store.meta.value.getValue(chatId).steered
        assertEquals(200, again.size)
        assertEquals("m1", again.last())
        assertEquals(1, again.count { it == "m1" })
    }
}
