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

import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.StageFiles
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.chatViolations
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sending: delivery, the composer, capture at submit, steering, skills and commands. Spec: "Delivery", "Capture at submit", "Built-in commands". */
abstract class SubmitConformance : NodeConformance() {
    @Test
    fun `SEND on an idle chat appends the user message, clears the draft and the staged files, and the chat goes STARTING then WORKING then DONE`() = runTest {
        val h = open()
        val chatId = h.newChat()
        val file = temp.newFolder("הקבצים שלי").resolve("notes one.txt").apply { writeText("Buy milk") }
        h.accepted(SaveDraft(id(), chatId, "Read my notes"))
        h.accepted(StageFiles(id(), chatId, listOf(file.absolutePath)))
        assertEquals(1, h.chat(chatId).staged.size)
        val seen = record(h, chatId)

        h.script(chatId, ScriptedRun.build { thinking(1_000); reply("Done reading") })
        h.accepted(Submit(id(), chatId, "Read my notes", Delivery.SEND))
        h.quiet()

        val chat = h.chat(chatId)
        val message = chat.user("Read my notes")!!
        assertFalse(message.steered)
        assertEquals(listOf("notes one.txt"), message.attachments.map { it.name })
        assertEquals(listOf("Read my notes"), chat.userTexts())
        assertEquals("", chat.draft.text)
        assertTrue(chat.staged.isEmpty())
        assertTrue(chat.replied("Done reading"))
        assertEquals(RunResult.COMPLETED, chat.run.result)
        assertEquals(ChatStatus.DONE, chat.status())
        assertInOrder(listOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.DONE), statuses(seen))
        h.quietAndConsistent()
    }

    @Test
    fun `the composer in each stage has no violations and the choices the spec lists`() = runTest {
        val h = open()
        val chatId = h.newChat()
        val idle = h.chat(chatId).composer
        assertEquals(setOf(Delivery.SEND), idle.choices)
        assertEquals(Delivery.SEND, idle.delivery)
        assertNull(idle.forced)
        assertFalse(idle.canStop)
        val seen = record(h, chatId)

        h.script(chatId, ScriptedRun.build { thinking(1_000); reply("Never") })
        h.accepted(Submit(id(), chatId, "Go"))
        h.advance(100)
        h.accepted(StopChat(id(), chatId))
        h.quiet()

        for (state in seen) assertEquals(emptyList<String>(), chatViolations(state))
        val starting = seen.filter { it.run.stage == RunStage.STARTING }
        val running = seen.filter { it.run.stage == RunStage.THINKING || it.run.stage == RunStage.TOOL }
        val stopping = seen.filter { it.run.stage == RunStage.STOPPING }
        assertTrue("The run was seen starting", starting.isNotEmpty())
        assertTrue("The run was seen running", running.isNotEmpty())
        assertTrue("The run was seen stopping", stopping.isNotEmpty())
        for (composer in starting.map { it.composer }) {
            assertEquals(setOf(Delivery.QUEUE), composer.choices)
            assertEquals(Delivery.QUEUE, composer.delivery)
            assertEquals(DeliveryForce.RUN_STARTING, composer.forced)
        }
        for (composer in running.map { it.composer }) {
            assertEquals(setOf(Delivery.STEER, Delivery.QUEUE), composer.choices)
            assertNull(composer.forced)
            assertTrue(composer.canStop)
        }
        for (composer in stopping.map { it.composer }) {
            assertEquals(setOf(Delivery.QUEUE), composer.choices)
            assertEquals(Delivery.QUEUE, composer.delivery)
            assertEquals(DeliveryForce.STOPPING, composer.forced)
            assertFalse(composer.canStop)
        }
        val after = h.chat(chatId).composer
        assertEquals(setOf(Delivery.SEND), after.choices)
        assertNull(after.forced)
        assertFalse(after.canStop)
        h.quietAndConsistent()
    }

    @Test
    fun `AUTO takes the composer's delivery`() = runTest {
        val h = open()
        val chatId = h.newChat()
        assertEquals(Delivery.SEND, h.chat(chatId).composer.delivery)
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "First", Delivery.AUTO))
        h.advance(10)
        assertNotNull(h.chat(chatId).user("First"))
        assertTrue(h.chat(chatId).queued.isEmpty())
        assertTrue(h.chat(chatId).run.active)

        val delivery = h.chat(chatId).composer.delivery
        h.accepted(Submit(id(), chatId, "Second", Delivery.AUTO))
        val chat = h.chat(chatId)
        when (delivery) {
            Delivery.STEER -> assertTrue(chat.user("Second")!!.steered)
            Delivery.QUEUE -> {
                assertEquals(listOf("Second"), chat.queued.map { it.text })
                assertNull(chat.user("Second"))
            }
            else -> throw AssertionError("A running chat delivers $delivery")
        }
        h.quietAndConsistent()
    }

    @Test
    fun `a delivery the composer does not offer is INVALID`() = runTest {
        val h = open()
        val chatId = h.newChat()
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Steer nothing", Delivery.STEER)))
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Queue behind nothing", Delivery.QUEUE)))
        val idle = h.chat(chatId)
        assertTrue(idle.userTexts().isEmpty())
        assertTrue(idle.queued.isEmpty())
        assertFalse(idle.run.active)

        h.start(chatId)
        assertFalse(Delivery.SEND in h.chat(chatId).composer.choices)
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "A second turn at once", Delivery.SEND)))
        val running = h.chat(chatId)
        assertNull(running.user("A second turn at once"))
        assertTrue(running.queued.none { it.text == "A second turn at once" })
        h.quietAndConsistent()
    }

    @Test
    fun `a queued turn keeps the model, effort and plan mode of the moment it was sent, after the pick changes`() = runTest {
        val h = open()
        val chatId = h.newChat()
        val engine = h.chat(chatId).selection.engine
        val models = h.modelsOf(engine)
        assertTrue("The node lists two models of $engine", models.size >= 2)
        h.accepted(PickModel(id(), chatId, engine, models[0].id))
        h.accepted(PickEffort(id(), chatId, "high"))
        h.accepted(SetPlanMode(id(), chatId, on = true))
        h.start(chatId)
        val item = h.queue(chatId, "Then write the summary")

        h.accepted(PickModel(id(), chatId, engine, models[1].id))
        h.accepted(PickEffort(id(), chatId, "low"))
        h.accepted(SetPlanMode(id(), chatId, on = false))
        val kept = h.chat(chatId).queued.single { it.id == item.id }
        assertEquals(engine, kept.engine)
        assertEquals(models[0].id, kept.model)
        assertEquals("high", kept.effort)
        assertTrue(kept.planMode)
        assertEquals(kept, h.node.state.value.queue.single { it.id == item.id })
        h.quietAndConsistent()
    }

    @Test
    fun `a steer during a run appends a steered message`() = runTest {
        val h = open()
        val chatId = h.newChat()
        h.start(chatId, text = "Fix the build")
        h.accepted(Submit(id(), chatId, "Also run the tests", Delivery.STEER))
        val chat = h.chat(chatId)
        val steered = chat.user("Also run the tests")!!
        assertTrue(steered.steered)
        assertFalse(chat.user("Fix the build")!!.steered)
        assertTrue(chat.queued.isEmpty())
        h.quiet()
        assertTrue(h.chat(chatId).user("Also run the tests")!!.steered)
        h.quietAndConsistent()
    }

    @Test
    fun `a skill the chat does not have is INVALID`() = runTest {
        val h = open()
        val chatId = h.newChat()
        assertTrue(h.chat(chatId).skills.none { it.name == "no-such-skill" })
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Use it", skill = "no-such-skill")))
        val chat = h.chat(chatId)
        assertTrue(chat.userTexts().isEmpty())
        assertFalse(chat.run.active)
        h.quietAndConsistent()
    }

    @Test
    fun `slash compact on an idle chat compacts, and is BUSY on a running one`() = runTest {
        val h = open()
        val chatId = h.newChat()
        h.accepted(Submit(id(), chatId, "Hello"))
        h.quiet()
        assertTrue(h.chat(chatId).commands.any { it.name.removePrefix("/") == "compact" })
        val seen = record(h, chatId)

        h.accepted(Submit(id(), chatId, "/compact"))
        h.quiet()
        assertTrue("The chat was seen compacting", seen.any { it.compactingSince != null })
        val compacted = h.chat(chatId)
        assertNull(compacted.compactingSince)
        assertTrue(compacted.composer.canSubmit)
        assertEquals(listOf("Hello"), compacted.userTexts())

        h.start(chatId)
        assertEquals(RefusalCode.BUSY, h.refusal(Submit(id(), chatId, "/compact")))
        val running = h.chat(chatId)
        assertNull(running.compactingSince)
        assertTrue(running.messages.none { it.role == MessageRole.USER && it.text == "/compact" })
        assertTrue(running.queued.none { it.text == "/compact" })
        h.quietAndConsistent()
    }
}
