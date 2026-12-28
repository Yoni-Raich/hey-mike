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
import dev.androidagent.core.UsageLimitRecovery
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.Delivery
import dev.androidagent.node.Engine
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.LimitStage
import dev.androidagent.node.MovePin
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RunResult
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetPermission
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.ToolCallingEngine
import dev.androidagent.node.conformance.tool
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A node with one of each thing that must outlive Mike's window is closed and opened again on
 * the same folders, and each reads as the rulings say (rulings 9, 12, 16, 22, 28; tasks 9, 12, 15).
 * The harness closes node, then store, and runs what the closed node still writes before the
 * store closes (commit 44f4bf6b).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestartTest : RunNodeTest() {
    private val hour = 3_600_000L

    /** A turn that thinks far longer than the test: it is still running when Mike closes. */
    private fun longRun() = ScriptedRun.build { thinking(6 * hour); reply("Done") }

    @Test
    fun `a node closed and opened again keeps what the rulings say`() = runTest {
        val h = harness(wrap = { ToolCallingEngine(it) })
        h.quiet()

        // Running when Mike closes.
        val running = h.running(EngineKind.CODEX, "running", longRun())

        // A queue held by a stop.
        val held = h.running(EngineKind.CODEX, "held", longRun())
        h.queue(held, "After the stop")
        h.accepted(StopChat(id(), held))
        settle(h)
        assertEquals(QueueHoldReason.STOPPED, h.chat(held).queueHoldReason)

        // A pick for another engine, waiting for the run to end.
        val picking = h.running(EngineKind.CODEX, "picking", longRun())
        h.accepted(PickModel(id(), picking, Engine.CLAUDE, "claude-small"))
        assertTrue(h.chat(picking).selection.pending!!.waitsForIdle)

        // A usage limit whose reset is waited for (on Claude, an hour away).
        val limited = h.newChat(EngineKind.CLAUDE, "limited")
        val resetsAt = (h.now() + hour) / 1_000 * 1_000
        h.script(limited, ScriptedRun.build { thinking(10); limitReached(resetsAt) })
        h.accepted(Submit(id(), limited, "Keep going", Delivery.SEND))
        h.advance(1_000)
        settle(h)
        h.accepted(ContinueAtReset(id(), limited))
        val continueAt = h.chat(limited).limit!!.stop!!.continueAt!!
        assertEquals(LimitStage.WAITING, h.chat(limited).limit!!.stop!!.stage)

        // A chat whose finished run was not seen.
        val unread = h.newChat(EngineKind.CLAUDE, "unread")
        h.script(unread, ScriptedRun.build { reply("Here it is") })
        h.accepted(Submit(id(), unread, "Tell me", Delivery.SEND))
        h.advance(1_000)
        settle(h)
        assertTrue(h.listed(unread).unread)

        // A draft, a FULL chat, and a parent whose helper is still at work.
        val drafted = h.newChat(EngineKind.CODEX, "drafted")
        h.accepted(SaveDraft(id(), drafted, "Half a thought"))
        val full = h.newChat(EngineKind.CLAUDE, "full")
        h.accepted(SetPermission(id(), full, PermissionLevel.FULL))
        h.script(full, ScriptedRun.build { reply("Full access") })
        h.accepted(Submit(id(), full, "Do it", Delivery.SEND))
        h.advance(1_000)
        settle(h)

        // Two pinned chats, the second moved before the first. (A chat with nothing sent would go at start-up: these have messages.)
        val pinA = unread
        val pinB = full
        h.accepted(PinChat(id(), pinA, true))
        h.accepted(PinChat(id(), pinB, true))
        h.accepted(MovePin(id(), pinB, pinA))
        val parent = h.newChat(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build { tool("session_agents", startHelper()); reply("A helper is on it") })
        h.codex.script(null, longRun())
        h.accepted(Submit(id(), parent, "Split the work", Delivery.SEND))
        repeat(5) { h.advance(1_000) }
        settle(h)
        val child = h.store.sessions.value.single { it.parentSessionId == parent }.id
        assertNotNull(h.node.core.runs.stateOf(child))

        h.advance(1_000)
        settle(h)
        val before = h.node.state.value.chats.associateBy { it.id }
        val draftBefore = h.chat(drafted).draft
        assertEquals("Half a thought", draftBefore.text)
        assertEquals(ChatStatus.WORKING, before.getValue(running).status)

        // Mike closes, a minute passes, and Mike opens again.
        h.restartAfter(60_000)
        h.quiet()

        // Ruling 12: a run Mike closed under ends UNCERTAIN and is not live.
        val ran = h.chat(running)
        assertEquals(RunResult.UNCERTAIN, ran.run.result)
        assertEquals("Mike closed while this ran.", ran.run.failure)
        assertNotEquals(ChatStatus.WORKING, ran.summary!!.status)
        assertEquals(RunResult.UNCERTAIN, h.chat(picking).run.result)
        // Ruling 9: the held queue is still held, now RESTARTED.
        val stillHeld = h.chat(held)
        assertEquals(listOf("After the stop"), stillHeld.queued.map { it.text })
        assertTrue(stillHeld.queueHeld)
        assertEquals(QueueHoldReason.RESTARTED, stillHeld.queueHoldReason)
        // Ruling 28: the saved pick outlived Mike; its chat is free with an empty queue, so it applied at start, once.
        val picked = h.chat(picking).selection
        assertEquals(Engine.CLAUDE, picked.engine)
        assertEquals("claude-small", picked.model)
        assertEquals(null, picked.pending)
        assertEquals(null, h.platform.meta.meta.value[picking]?.pendingPick)
        // Task 12: the wait is armed again, beside the platform's wake.
        val stop = h.chat(limited).limit!!.stop!!
        assertEquals(LimitStage.WAITING, stop.stage)
        assertEquals(continueAt, stop.continueAt)
        assertEquals(NodeLimitHost.WAKE_ID to continueAt, h.wakes.last())
        // Pins keep their order.
        val after = h.node.state.value.chats.associateBy { it.id }
        assertEquals(before.getValue(pinA).pinOrder, after.getValue(pinA).pinOrder)
        assertEquals(before.getValue(pinB).pinOrder, after.getValue(pinB).pinOrder)
        assertTrue(after.getValue(pinA).pinOrder != 0L && after.getValue(pinB).pinOrder != 0L)
        assertEquals(
            listOf(pinA, pinB).sortedBy { before.getValue(it).pinOrder },
            listOf(pinA, pinB).sortedBy { after.getValue(it).pinOrder },
        )
        // Ruling 22: still unread.
        assertTrue(after.getValue(unread).unread)
        // The draft's text comes back, at the new start's version.
        val draftAfter = h.chat(drafted).draft
        assertEquals("Half a thought", draftAfter.text)
        assertNotEquals(draftBefore.version, draftAfter.version)
        // Ruling 16: FULL reads FULL with the same key.
        assertEquals(PermissionLevel.FULL, h.chat(full).permission)
        // Task 15: the helper's run is gone with Mike; it reads unknown, and its parent is not stuck.
        val helper = h.chat(parent).helpers.single()
        assertEquals(HelperStatus.UNKNOWN, helper.status)
        assertTrue(h.chat(parent).composer.canSubmit)

        val all = h.node.state.value.chats.map { it.id }
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, all.map { h.chat(it) }))

        // The armed wait is a real timer, not one the harness merely never reaches: at the reset the chat continues once.
        assertFalse(continues(h, limited))
        h.advance(continueAt - h.now() + 1_000)
        h.quiet()
        assertTrue(continues(h, limited))
    }

    private fun LocalNodeHarness.listed(chatId: String) = node.state.value.chats.single { it.id == chatId }

    private fun continues(h: LocalNodeHarness, chatId: String): Boolean {
        val session = h.store.sessions.value.single { it.id == chatId }
        val threads = (listOfNotNull(session.engineThreadId) + session.parked.values.map { it.threadId }).toSet()
        return (h.codex.turns + h.claude.turns).any { it.threadId in threads && UsageLimitRecovery.CONTINUE_PROMPT in it.prompt }
    }

    private fun startHelper() = buildJsonObject {
        put("mode", "start")
        put("title", "Helper")
        put("task", "Do part one")
        put("requestId", "r1")
    }
}
