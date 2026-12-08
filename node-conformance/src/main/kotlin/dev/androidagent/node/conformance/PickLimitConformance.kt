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

package dev.androidagent.node.conformance

import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.LimitStage
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Model picks during a run, and usage limits. Spec: "Model and engine change during a run"; contract: `PendingPickView`, `LimitView`. */
abstract class PickLimitConformance : NodeConformance() {
    /** A chat its run left stopped at a usage limit that resets in an hour; answers the chat and the reset, epoch milliseconds. */
    private suspend fun NodeHarness.limited(): Pair<String, Long> {
        val chatId = newChat()
        val resetsAt = (now() / 1_000 + 3_600) * 1_000
        script(chatId, ScriptedRun.build { thinking(10); limitReached(resetsAt) })
        accepted(Submit(id(), chatId, "Keep going"))
        quiet()
        return chatId to resetsAt
    }

    @Test
    fun `a pick for the same engine applies to the next message`() = runTest {
        val h = open()
        val chatId = h.newChat()
        val engine = h.chat(chatId).selection.engine
        val models = h.modelsOf(engine)
        assertTrue("The node lists two models of $engine", models.size >= 2)
        h.accepted(PickModel(id(), chatId, engine, models[1].id))
        val idle = h.chat(chatId).selection
        assertEquals(models[1].id, idle.model)
        assertNull(idle.pending)

        h.start(chatId)
        h.accepted(PickModel(id(), chatId, engine, models[0].id))
        val during = h.chat(chatId).selection
        assertEquals(engine, during.engine)
        assertNotEquals(true, during.pending?.waitsForIdle)
        assertEquals(models[0].id, during.pending?.model ?: during.model)
        val next = h.queue(chatId, "Next message")
        assertEquals(engine, next.engine)
        assertEquals(models[0].id, next.model)

        h.quiet()
        val after = h.chat(chatId).selection
        assertEquals(models[0].id, after.model)
        assertNull(after.pending)
        h.quietAndConsistent()
    }

    @Test
    fun `a pick for another engine on a running chat waits (pendingPick, waitsForIdle) and applies when the run ends and the queue is empty`() = runTest {
        val h = open()
        val chatId = h.newChat()
        val engine = h.chat(chatId).selection.engine
        val other = h.node.state.value.engines.firstOrNull { it.kind != engine && it.ready && it.models.isNotEmpty() }
        assertNotNull("The node has a second engine that is ready", other)
        val otherModel = other!!.models.first().id

        h.start(chatId)
        h.script(chatId, slow())
        val queued = h.queue(chatId, "On the first engine")
        h.accepted(PickModel(id(), chatId, other.kind, otherModel))
        val during = h.chat(chatId)
        assertEquals(engine, during.selection.engine)
        assertEquals(engine, during.summary!!.engine)
        val pending = during.selection.pending!!
        assertEquals(other.kind, pending.engine)
        assertEquals(otherModel, pending.model)
        assertTrue(pending.waitsForIdle)
        assertEquals(engine, queued.engine)

        // The first run ends, but a queued turn still runs: the pick waits on.
        h.advance(60_000)
        val between = h.chat(chatId)
        assertTrue(between.run.active)
        assertTrue(between.user("On the first engine") != null)
        assertEquals(engine, between.selection.engine)
        assertTrue(between.selection.pending!!.waitsForIdle)

        h.quiet()
        val after = h.chat(chatId)
        assertTrue(after.queued.isEmpty())
        assertEquals(other.kind, after.selection.engine)
        assertEquals(otherModel, after.selection.model)
        assertNull(after.selection.pending)
        assertEquals(other.kind, after.summary!!.engine)
        h.quietAndConsistent()
    }

    @Test
    fun `a limit stop shows LIMIT_REACHED and its options - SwitchAfterLimit to a target that was not offered is INVALID`() = runTest {
        val h = open()
        val (chatId, resetsAt) = h.limited()
        val chat = h.chat(chatId)
        val stop = chat.limit!!.stop!!
        assertEquals(ChatStatus.LIMIT_REACHED, chat.status())
        assertTrue(chat.summary!!.needsYou)
        assertFalse(chat.run.active)
        assertEquals(resetsAt, stop.resetsAt)
        assertEquals(resetsAt, chat.summary!!.resumesAt)
        assertEquals(chat.selection.engine, stop.target.engine)
        val others = h.node.state.value.engines.filter { it.ready && it.kind != chat.selection.engine }.map { it.kind }
        assertTrue("The node has a second engine that is ready", others.isNotEmpty())
        for (other in others) assertTrue("$other is offered", chat.limit!!.options.any { it.target.engine == other })

        val notOffered = SwitchTarget(chat.selection.engine, accountId = "no-such-account")
        assertTrue(chat.limit!!.options.none { it.target == notOffered })
        assertEquals(RefusalCode.INVALID, h.refusal(SwitchAfterLimit(id(), chatId, notOffered)))
        val still = h.chat(chatId)
        assertEquals(ChatStatus.LIMIT_REACHED, still.status())
        assertEquals(stop, still.limit!!.stop)
        h.quietAndConsistent()
    }

    @Test
    fun `ContinueAtReset shows WAITING_FOR_RESET, CancelLimitWait goes back`() = runTest {
        val h = open()
        val (chatId, resetsAt) = h.limited()
        h.accepted(ContinueAtReset(id(), chatId))
        val waiting = h.chat(chatId)
        assertEquals(ChatStatus.WAITING_FOR_RESET, waiting.status())
        assertEquals(LimitStage.WAITING, waiting.limit!!.stop!!.stage)
        assertEquals(resetsAt, waiting.summary!!.resumesAt)
        assertTrue(waiting.summary!!.inProgress)

        h.accepted(CancelLimitWait(id(), chatId))
        val back = h.chat(chatId)
        assertEquals(ChatStatus.LIMIT_REACHED, back.status())
        assertEquals(LimitStage.STOPPED, back.limit!!.stop!!.stage)
        assertNull(back.limit!!.stop!!.continueAt)
        h.quiet()
        assertEquals(ChatStatus.LIMIT_REACHED, h.chat(chatId).status())
        h.quietAndConsistent()
    }

    @Test
    fun `DismissLimit clears it`() = runTest {
        val h = open()
        val (chatId, _) = h.limited()
        h.accepted(DismissLimit(id(), chatId))
        val after = h.chat(chatId)
        assertNull(after.limit?.stop)
        assertNotEquals(ChatStatus.LIMIT_REACHED, after.status())
        assertNotEquals(ChatStatus.WAITING_FOR_RESET, after.status())
        assertNull(after.summary!!.resumesAt)
        assertFalse(after.summary!!.needsYou)
        h.quietAndConsistent()
    }
}
