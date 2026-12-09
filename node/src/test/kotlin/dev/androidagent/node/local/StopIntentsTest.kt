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

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckStop
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.ForceStop
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.conformance.FakeAgentEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `StopChat`, `CheckStop`, `ForceStop` and `StopAll` (task 11). */
@OptIn(ExperimentalCoroutinesApi::class)
class StopIntentsTest : RunNodeTest() {
    /** [chatId] runs on [kind], its stop is not confirmed, and it holds [queued]. */
    private suspend fun LocalNodeHarness.unconfirmed(kind: EngineKind, chatId: String, vararg queued: String): String {
        running(kind, chatId)
        for (text in queued) queue(chatId, text)
        stopConfirms = false
        accepted(StopChat(id(), chatId))
        quiet()
        val chat = chat(chatId)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, chat.summary!!.status)
        assertEquals(false, chat.run.stopConfirmed)
        return chatId
    }

    @Test
    fun `stop with two waiting turns - they do not start after the run ends, hold reason STOPPED`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "two-waiting")
        h.queue(chatId, "One")
        h.queue(chatId, "Two")
        h.accepted(StopChat(id(), chatId))
        h.quiet()
        h.advance(60 * 60_000)
        h.quiet()

        val after = h.chat(chatId)
        assertEquals(RunResult.STOPPED, after.run.result)
        assertEquals(true, after.run.stopConfirmed)
        assertEquals(listOf("One", "Two"), after.queued.map { it.text })
        assertTrue(after.queued.all { it.held })
        assertEquals(QueueHoldReason.STOPPED, after.queueHoldReason)
        assertEquals(ChatStatus.QUEUE_HELD, after.summary!!.status)
        assertEquals(listOf("Go"), after.userTexts())
        assertEquals(listOf("Go"), h.codex.turns.map { it.prompt })
        assertFalse(after.replied("Finished"))
    }

    @Test
    fun `a turn queued while the chat is stopping is held too`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "queued-while-stopping")
        h.accepted(StopChat(id(), chatId))
        val stopping = h.chat(chatId)
        assertEquals(RunStage.STOPPING, stopping.run.stage)
        assertFalse("Nothing waits yet, so no hold shows", stopping.queueHeld)

        val item = h.queue(chatId, "While it stops")
        assertTrue(item.held)
        assertEquals(QueueHoldReason.STOPPED, h.chat(chatId).queueHoldReason)
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(RunResult.STOPPED, after.run.result)
        assertEquals(listOf("While it stops"), after.queued.map { it.text })
        assertTrue(after.queued.single().held)
        assertNull(after.user("While it stops"))
        assertEquals(1, h.codex.turns.size)
    }

    @Test
    fun `stop with nothing waiting leaves no hold`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "nothing-waiting")
        h.accepted(StopChat(id(), chatId))
        // The hold is there while the run stops, so a turn queued then would wait.
        assertEquals(QueueHold.STOPPED, h.node.core.queue.holds.value[chatId])
        h.quiet()

        val after = h.chat(chatId)
        assertEquals(ChatStatus.STOPPED, after.summary!!.status)
        assertFalse(after.queueHeld)
        assertNull(h.node.core.queue.holds.value[chatId])
        // A turn sent now starts at once, and the queue the stop held is free.
        h.script(chatId, slow())
        h.accepted(dev.androidagent.node.Submit(id(), chatId, "Next"))
        h.advance(1_000)
        assertTrue(h.chat(chatId).run.active)
        assertEquals(listOf("Go", "Next"), h.chat(chatId).userTexts())
    }

    @Test
    fun `an unconfirmed stop - the next queued turn of that chat does not start, another chat's does`() = runTest {
        val h = harness()
        val stuck = h.running(EngineKind.CODEX, "stuck")
        h.queue(stuck, "Stuck next")
        val other = h.running(EngineKind.CODEX, "other")
        h.queue(other, "Other next")
        h.stopConfirms = false
        h.accepted(StopChat(id(), stuck))
        h.quiet()
        h.advance(60 * 60_000)
        h.quiet()

        val held = h.chat(stuck)
        assertEquals(ChatStatus.STOP_UNCONFIRMED, held.summary!!.status)
        assertEquals(RunStage.STOPPING, held.run.stage)
        assertEquals(listOf("Stuck next"), held.queued.map { it.text })
        assertNull(held.user("Stuck next"))
        val went = h.chat(other)
        assertEquals(listOf("Go", "Other next"), went.userTexts())
        assertTrue(went.queued.isEmpty())
        assertEquals(RunResult.COMPLETED, went.run.result)
    }

    @Test
    fun `CheckStop after the engine finished the turn by itself - STOPPED, confirmed`() = runTest {
        val h = harness()
        // The engine says, by itself, that the turn ended: the stop is confirmed with no CheckStop.
        val told = h.unconfirmed(EngineKind.CODEX, "told")
        val thread = h.chat(told).engineThreadId!!
        val turn = h.codex.openTurns.single()
        h.codex.emit(EngineEvent.TurnFinished("completed", threadId = thread, turnId = turn))
        h.quiet()
        val confirmed = h.chat(told)
        assertEquals(ChatStatus.STOPPED, confirmed.summary!!.status)
        assertEquals(RunResult.STOPPED, confirmed.run.result)
        assertEquals(true, confirmed.run.stopConfirmed)
        // Nothing is left to check.
        assertEquals(RefusalCode.CONFLICT, h.refusal(CheckStop(id(), told)))

        // The engine finished the turn without a word and answers again: CheckStop confirms it.
        val silent = h.unconfirmed(EngineKind.CLAUDE, "silent")
        h.claude.close()
        h.stopConfirms = true
        h.accepted(CheckStop(id(), silent))
        h.quiet()
        val checked = h.chat(silent)
        assertEquals(ChatStatus.STOPPED, checked.summary!!.status)
        assertEquals(RunResult.STOPPED, checked.run.result)
        assertEquals(true, checked.run.stopConfirmed)
        assertFalse(checked.run.active)
    }

    @Test
    fun `ForceStop on a Claude chat ends only that chat's process`() = runTest {
        val h = harness()
        val stuck = h.unconfirmed(EngineKind.CLAUDE, "claude-stuck")
        val thread = h.chat(stuck).engineThreadId!!
        val other = h.running(EngineKind.CLAUDE, "claude-other")
        h.accepted(ForceStop(id(), stuck))
        h.quiet()

        assertEquals(listOf(thread), h.claude.ended)
        val forced = h.chat(stuck)
        assertEquals(ChatStatus.STOPPED, forced.summary!!.status)
        assertEquals(RunResult.UNCERTAIN, forced.run.result)
        assertEquals(false, forced.run.stopConfirmed)
        assertFalse(forced.run.active)
        val goesOn = h.chat(other)
        assertTrue(goesOn.replied("Finished"))
        assertEquals(RunResult.COMPLETED, goesOn.run.result)
    }

    @Test
    fun `ForceStop on a Codex chat ends the other running Codex chat as UNCERTAIN with the sentence, and a Claude chat goes on`() = runTest {
        // Codex runs every chat in one app-server: ending it ends every Codex turn, without a word.
        val ended = mutableListOf<String>()
        val h = harness(wrap = { fake -> if (fake.kind == EngineKind.CODEX) SharedProcess(fake, ended) else fake })
        val stuck = h.unconfirmed(EngineKind.CODEX, "codex-stuck")
        val thread = h.chat(stuck).engineThreadId!!
        h.stopConfirms = true
        val codexOther = h.running(EngineKind.CODEX, "codex-other")
        val claude = h.running(EngineKind.CLAUDE, "claude-goes-on")
        h.accepted(ForceStop(id(), stuck))
        h.quiet()

        assertEquals(listOf(thread), ended)
        val forced = h.chat(stuck)
        assertEquals(RunResult.UNCERTAIN, forced.run.result)
        assertEquals(false, forced.run.stopConfirmed)
        assertEquals(ChatStatus.STOPPED, forced.summary!!.status)

        val lost = h.chat(codexOther)
        assertFalse(lost.run.active)
        assertEquals(RunResult.UNCERTAIN, lost.run.result)
        assertEquals(false, lost.run.stopConfirmed)
        assertEquals(ChatStatus.STOPPED, lost.summary!!.status)
        assertEquals(RunStops.OTHER_CHAT_FORCED, lost.run.failure)
        assertTrue(lost.messages.any { it.text == RunStops.OTHER_CHAT_FORCED })
        assertFalse(lost.replied("Finished"))

        val goesOn = h.chat(claude)
        assertTrue(goesOn.replied("Finished"))
        assertEquals(RunResult.COMPLETED, goesOn.run.result)
    }

    @Test
    fun `StopAll stops three running chats and holds a fourth that only has waiting turns`() = runTest {
        val h = harness()
        val first = h.running(EngineKind.CODEX, "first")
        h.queue(first, "First later")
        val second = h.running(EngineKind.CLAUDE, "second")
        val third = h.running(EngineKind.CODEX, "third")
        val fourth = h.newChat(EngineKind.CODEX, "fourth")
        h.node.core.queue.hold(fourth, QueueHold.RESTARTED)
        h.node.core.queue.enqueue(QueuedTurn(sessionId = fourth, prompt = "Fourth waits"))
        h.advance(0)
        h.node.settled()
        assertEquals(QueueHoldReason.RESTARTED, h.chat(fourth).queueHoldReason)

        h.accepted(StopAll(id()))
        h.quiet()
        for (chatId in listOf(first, second, third)) {
            val chat = h.chat(chatId)
            assertFalse(chat.run.active)
            assertEquals(RunResult.STOPPED, chat.run.result)
            assertFalse(chat.replied("Finished"))
        }
        assertEquals(QueueHoldReason.STOPPED, h.chat(first).queueHoldReason)
        assertEquals(listOf("First later"), h.chat(first).queued.map { it.text })
        assertFalse(h.chat(second).queueHeld)
        assertFalse(h.chat(third).queueHeld)
        val held = h.chat(fourth)
        assertEquals(QueueHoldReason.STOPPED, held.queueHoldReason)
        assertEquals(listOf("Fourth waits"), held.queued.map { it.text })
        assertTrue(held.queued.single().held)
        assertNull(held.user("Fourth waits"))
    }

    @Test
    fun `StopChat answers before the engine confirms`() = runTest {
        val answer = CompletableDeferred<Unit>()
        val h = harness(wrap = { GatedEngine(it, interruptGate = { answer }, gate = { null }) })
        val chatId = h.running(EngineKind.CODEX, "slow-engine")
        h.accepted(StopChat(id(), chatId))

        // Answered while the engine has not been asked yet.
        val stopping = h.chat(chatId)
        assertEquals(RunStage.STOPPING, stopping.run.stage)
        assertEquals(ChatStatus.STOPPING, stopping.summary!!.status)
        assertNotEquals(false, stopping.run.stopConfirmed)
        assertFalse(stopping.composer.canStop)
        assertTrue(h.codex.interrupts.isEmpty())
        // Inside the stop's grace there is nothing to check or force.
        assertEquals(RefusalCode.CONFLICT, h.refusal(CheckStop(id(), chatId)))
        assertEquals(RefusalCode.CONFLICT, h.refusal(ForceStop(id(), chatId)))

        answer.complete(Unit)
        h.quiet()
        val stopped = h.chat(chatId)
        assertEquals(RunResult.STOPPED, stopped.run.result)
        assertEquals(true, stopped.run.stopConfirmed)
    }

    @Test
    fun `a failure that names no chat during an unconfirmed stop ends it not confirmed, never confirmed`() = runTest {
        val h = harness()
        val chatId = h.unconfirmed(EngineKind.CODEX, "engine-died")
        h.codex.emit(EngineEvent.Failure("The connection to Codex was lost.", threadId = null))
        h.quiet()

        val after = h.chat(chatId)
        assertFalse(after.run.active)
        assertEquals(RunResult.UNCERTAIN, after.run.result)
        assertEquals(false, after.run.stopConfirmed)
        assertEquals(ChatStatus.STOPPED, after.summary!!.status)
    }

    @Test
    fun `deleting an idle Claude chat ends its process before the platform forgets the chat`() = runTest {
        lateinit var h: LocalNodeHarness
        val forgottenAtEnd = mutableListOf<List<Pair<EngineKind, String>>>()
        h = harness(wrap = { fake ->
            if (fake.kind != EngineKind.CLAUDE) fake else object : AgentEngine by fake {
                override suspend fun endProcess(threadId: String) {
                    forgottenAtEnd += h.forgotten.toList()
                    fake.endProcess(threadId)
                }
            }
        })
        val chatId = h.running(EngineKind.CLAUDE, "to-delete", run = dev.androidagent.node.testkit.ScriptedRun.build { reply("Done") })
        h.quiet()
        val thread = h.chat(chatId).engineThreadId!!

        h.accepted(DeleteChat(id(), chatId))
        h.quiet()
        assertEquals(listOf(thread), h.claude.ended)
        assertEquals("The process ended before anything of the chat was forgotten", listOf(emptyList<Pair<EngineKind, String>>()), forgottenAtEnd)
        assertEquals(listOf(EngineKind.CLAUDE to chatId), h.forgotten.toList())
    }

    /** Codex's one app-server for every chat: ending it for one thread ends every open turn of the engine, with no event. */
    private class SharedProcess(private val fake: FakeAgentEngine, private val ended: MutableList<String>) : AgentEngine by fake {
        override suspend fun endProcess(threadId: String) {
            ended += threadId
            fake.close()
        }
    }
}
