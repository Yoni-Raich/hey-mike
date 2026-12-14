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

import dev.androidagent.core.AgentSkill
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.capabilities
import dev.androidagent.node.CommandView
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Draft
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunStage
import dev.androidagent.node.SkillView
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Submit: the order of its checks, what it captures, delivery, steering and the commands (task 10). */
@OptIn(ExperimentalCoroutinesApi::class)
class SubmitIntentsTest : SubmitNodeTest() {
    private fun slow() = ScriptedRun.build { thinking(60_000); reply("Finished") }

    private fun notes(): File = File(temp.newFolder("הקבצים שלי"), "notes one.txt").apply { writeText("Buy milk") }

    @Test
    fun `the turn the engine gets carries the prompt, model, effort, plan mode and skill of the moment of submit`() = runTest {
        val h = harness()
        h.codex.skills = listOf(AgentSkill("deploy", "Deploy the app", "/skills/deploy/SKILL.md", "user"))
        val chatId = h.chatOn(EngineKind.CODEX, "captured")
        h.node.core.engineIntents.skills.value = mapOf(chatId to listOf(SkillView("deploy", "Deploy", "Deploy the app")))
        h.store.setModelChoice(chatId, "codex-small", "high")
        h.store.update(chatId) { it.copy(planMode = true) }
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "First", Delivery.SEND))
        h.advance(1_000)

        h.script(chatId, ScriptedRun.build { reply("Deployed") })
        h.accepted(Submit(id(), chatId, "Then deploy", Delivery.QUEUE, skill = "deploy"))
        // The pick changes while the turn waits.
        h.store.setModelChoice(chatId, "codex-large", "low")
        h.store.update(chatId) { it.copy(planMode = false) }
        h.quiet()

        val turn = h.codex.turns.last()
        assertEquals("Then deploy", turn.prompt)
        assertEquals("codex-small", turn.model)
        assertEquals("high", turn.effort)
        assertTrue(turn.planMode)
        assertEquals("deploy", turn.skill)
        assertEquals(2, h.codex.turns.size)
    }

    @Test
    fun `a refused submit leaves draft and staged files`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "refused")
        h.node.core.chatIntents.drafts.value = mapOf(chatId to Draft("My own words", version = 3))
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        val staged = h.chat(chatId).staged
        assertEquals(1, staged.size)

        // An idle chat takes no steer.
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Something else", Delivery.STEER)))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(Draft("My own words", version = 3), after.draft)
        assertEquals(staged, after.staged)
        assertNotNull(h.node.localFile(staged.single()))
        assertTrue(after.messages.isEmpty())
        assertTrue(h.codex.turns.isEmpty())
    }

    @Test
    fun `typed 'yes' on a waiting approval answers it and starts no turn`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "approval")
        h.script(chatId, ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") })
        h.accepted(Submit(id(), chatId, "Test it"))
        h.quiet()
        val waiting = h.chat(chatId)
        assertEquals(ChatStatus.NEEDS_APPROVAL, waiting.summary!!.status)
        assertTrue(waiting.composer.answersRequest)

        h.accepted(Submit(id(), chatId, "yes"))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(1, h.codex.approvalAnswers.size)
        assertTrue(h.codex.approvalAnswers.single().second)
        assertEquals(1, h.codex.turns.size)
        assertEquals(listOf("Test it"), after.userTexts())
        assertTrue(after.queued.isEmpty())
        assertTrue(after.messages.any { it.role == MessageRole.ASSISTANT && it.text == "All green" })
    }

    @Test
    fun `typed text with a file staged does not answer the request, it is queued`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "approval-with-file")
        h.script(chatId, ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") })
        h.accepted(Submit(id(), chatId, "Test it"))
        h.quiet()
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        val waiting = h.chat(chatId)
        assertFalse(waiting.composer.answersRequest)
        assertEquals(DeliveryForce.ATTACHMENTS, waiting.composer.forced)

        h.accepted(Submit(id(), chatId, "yes"))
        h.quiet()
        val after = h.chat(chatId)
        assertTrue(h.codex.approvalAnswers.isEmpty())
        assertNotNull(after.run.approval)
        assertEquals(listOf("yes"), after.queued.map { it.text })
        assertEquals(listOf("notes one.txt"), after.queued.single().attachments.map { it.name })
        assertTrue(after.staged.isEmpty())
    }

    @Test
    fun `a steer during STARTING is queued, with forced RUN_STARTING, and the engine got no steer`() = runTest {
        var gate: CompletableDeferred<Unit>? = CompletableDeferred()
        val h = harness(wrap = { GatedEngine(it) { gate } })
        val chatId = h.chatOn(EngineKind.CODEX, "starting")
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "First"))
        h.advance(1_000)
        val starting = h.chat(chatId)
        assertEquals(RunStage.STARTING, starting.run.stage)
        assertEquals(DeliveryForce.RUN_STARTING, starting.composer.forced)

        h.accepted(Submit(id(), chatId, "Also this"))
        assertEquals(listOf("Also this"), h.chat(chatId).queued.map { it.text })
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Steer anyway", Delivery.STEER)))

        gate!!.complete(Unit)
        gate = null
        h.quiet()
        assertTrue(h.codex.steers.isEmpty())
        assertEquals(listOf("First", "Also this"), h.chat(chatId).userTexts())
    }

    @Test
    fun `the same during STOPPING`() = runTest {
        // An engine that does not answer the interrupt: the stop stays under way.
        val h = harness(wrap = { GatedEngine(it, interruptGate = { CompletableDeferred() }) { null } })
        val chatId = h.chatOn(EngineKind.CODEX, "stopping")
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "First"))
        h.advance(1_000)
        h.node.core.runs.stop(chatId)
        h.advance(100)
        val stopping = h.chat(chatId)
        assertEquals(RunStage.STOPPING, stopping.run.stage)
        assertEquals(DeliveryForce.STOPPING, stopping.composer.forced)

        h.accepted(Submit(id(), chatId, "Next"))
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Steer anyway", Delivery.STEER)))
        assertEquals(listOf("Next"), h.chat(chatId).queued.map { it.text })
        h.advance(10_000)
        assertEquals(RunStage.STOPPING, h.chat(chatId).run.stage)
        assertEquals(listOf("Next"), h.chat(chatId).queued.map { it.text })
        assertTrue(h.codex.steers.isEmpty())
        assertNull(h.chat(chatId).user("Next"))
    }

    @Test
    fun `the same on an engine that cannot steer`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "no-steer")
        h.node.core.engineIntents.capabilities.value += EngineKind.CODEX to EngineKind.CODEX.capabilities.copy(supportsSteer = false)
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "First"))
        h.advance(1_000)
        assertEquals(DeliveryForce.ENGINE_CANNOT_STEER, h.chat(chatId).composer.forced)

        h.accepted(Submit(id(), chatId, "Next"))
        assertEquals(RefusalCode.INVALID, h.refusal(Submit(id(), chatId, "Steer anyway", Delivery.STEER)))
        assertEquals(listOf("Next"), h.chat(chatId).queued.map { it.text })
        h.quiet()
        assertTrue(h.codex.steers.isEmpty())
        assertEquals(listOf("First", "Next"), h.chat(chatId).userTexts())
    }

    @Test
    fun `a steered message is marked steered in ChatState, and still after a restart`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "steered")
        h.script(chatId, slow())
        h.accepted(Submit(id(), chatId, "Fix the build"))
        h.advance(1_000)
        h.accepted(Submit(id(), chatId, "Also run the tests", Delivery.STEER))
        h.advance(0)
        val chat = h.chat(chatId)
        assertTrue(chat.user("Also run the tests")!!.steered)
        assertFalse(chat.user("Fix the build")!!.steered)
        assertTrue(chat.queued.isEmpty())
        assertEquals(listOf("Also run the tests"), h.codex.steers.map { it.second })
        h.quiet()

        h.restart()
        h.quiet()
        val again = h.chat(chatId)
        assertTrue(again.user("Also run the tests")!!.steered)
        assertFalse(again.user("Fix the build")!!.steered)
    }

    @Test
    fun `a held chat that is idle takes a SEND at once, and its held turn stays held`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "held")
        h.node.core.queue.hold(chatId, QueueHold.STOPPED)
        h.node.core.queue.enqueue(QueuedTurn(sessionId = chatId, prompt = "Waiting turn"))
        h.quiet()
        assertTrue(h.chat(chatId).queueHeld)

        h.script(chatId, ScriptedRun.build { reply("Fresh answer") })
        h.accepted(Submit(id(), chatId, "Fresh question"))
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(listOf("Fresh question"), after.userTexts())
        assertTrue(after.messages.any { it.role == MessageRole.ASSISTANT && it.text == "Fresh answer" })
        assertEquals(listOf("Waiting turn"), after.queued.map { it.text })
        assertTrue(after.queueHeld)
        assertEquals(listOf("Fresh question"), h.codex.turns.map { it.prompt })
    }

    @Test
    fun `slash plan toggles plan mode and sends no turn`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "plan")
        h.accepted(Submit(id(), chatId, "/plan"))
        h.quiet()
        assertTrue(h.chat(chatId).planMode)
        h.accepted(Submit(id(), chatId, "/plan"))
        h.quiet()
        val after = h.chat(chatId)
        assertFalse(after.planMode)
        assertTrue(after.messages.isEmpty())
        assertTrue(h.codex.turns.isEmpty())
    }

    @Test
    fun `slash rename new name renames`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "rename")
        h.accepted(Submit(id(), chatId, "/rename  Trip to Eilat "))
        h.quiet()
        val summary = h.chat(chatId).summary!!
        assertEquals("Trip to Eilat", summary.title)
        assertFalse(summary.titlePending)
        assertTrue(h.codex.turns.isEmpty())
    }

    @Test
    fun `slash rename alone is INVALID`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "rename-alone")
        val refused = h.refused(Submit(id(), chatId, "/rename"))
        assertEquals(RefusalCode.INVALID, refused.code)
        assertEquals("Type the new name after /rename.", refused.message)
    }

    @Test
    fun `slash status posts one note`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "status")
        h.store.setModelChoice(chatId, "codex-large", "high")
        h.accepted(Submit(id(), chatId, "/status"))
        h.quiet()
        val messages = h.chat(chatId).messages
        assertEquals(1, messages.size)
        val note = messages.single()
        assertEquals(MessageRole.NOTE, note.role)
        for (part in listOf("Codex", "codex-large", "high", "Plan mode: off", "Permission", "Folder", "Turns waiting: 0", "Context")) {
            assertTrue("The note names $part: ${note.text}", part in note.text)
        }
        assertFalse(note.text.contains("phone", ignoreCase = true))
        assertTrue(h.codex.turns.isEmpty())
    }

    @Test
    fun `slash limits is accepted and nothing changes`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "limits")
        val before = h.chat(chatId)
        h.accepted(Submit(id(), chatId, "/limits"))
        h.quiet()
        assertEquals(before, h.chat(chatId))
        assertTrue(h.codex.turns.isEmpty())
    }

    @Test
    fun `an engine command goes to the engine as text`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "engine-command")
        h.node.core.engineIntents.commands.value = mapOf(chatId to listOf(CommandView("review", "Review the changes")))
        h.accepted(Submit(id(), chatId, "/review the last commit"))
        h.quiet()
        assertEquals(listOf("/review the last commit"), h.codex.turns.map { it.prompt })
    }

    @Test
    fun `slash nothing here is plain text`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "plain")
        h.accepted(Submit(id(), chatId, "/nothing here"))
        h.quiet()
        assertEquals(listOf("/nothing here"), h.codex.turns.map { it.prompt })
        assertEquals(listOf("/nothing here"), h.chat(chatId).userTexts())
    }

    @Test
    fun `plan mode with no model is NOT_READY`() = runTest {
        val h = harness()
        h.codex.models = emptyList()
        val chatId = h.chatOn(EngineKind.CODEX, "plan-no-model")
        h.store.update(chatId) { it.copy(planMode = true) }
        val refused = h.refused(Submit(id(), chatId, "Plan the trip"))
        assertEquals(RefusalCode.NOT_READY, refused.code)
        assertEquals("Pick a model before you use plan mode.", refused.message)
        h.quiet()
        assertTrue(h.codex.turns.isEmpty())
        assertTrue(h.chat(chatId).messages.isEmpty())
    }

    @Test
    fun `a project folder deleted since the last intent is noticed at Submit - NOT_READY and no turn`() = runTest {
        val h = harness()
        val project = temp.newFolder("פרויקט שימחק")
        val chatId = h.chatOn(EngineKind.CODEX, "folder-gone")
        h.store.update(chatId) { it.copy(folder = project.canonicalPath) }
        h.quiet()
        assertNull(h.chat(chatId).composer.blocked)

        // Deleted outside Mike, with no intent about this chat between: Submit itself looks.
        assertTrue(project.delete())
        val refused = h.refused(Submit(id(), chatId, "Hello"))
        assertEquals(RefusalCode.NOT_READY, refused.code)
        val chat = h.chat(chatId)
        assertTrue(chat.summary!!.folder!!.missing)
        assertEquals(dev.androidagent.node.ComposerBlock.FOLDER_MISSING, chat.composer.blocked)
        h.quiet()
        assertTrue(h.codex.turns.isEmpty())
        assertTrue(h.codex.opened.isEmpty())
    }

    @Test
    fun `a message's attachments carry their sha256, also after a restart`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "hashed")
        h.accepted(StageFiles(id(), chatId, listOf(notes().absolutePath)))
        val staged = h.chat(chatId).staged.single()
        val expected = java.security.MessageDigest.getInstance("SHA-256").digest("Buy milk".toByteArray())
            .joinToString("") { "%02x".format(it) }
        assertEquals(expected, staged.sha256)

        h.accepted(Submit(id(), chatId, "Read my notes"))
        h.quiet()
        val sent = h.chat(chatId).user("Read my notes")!!.attachments.single()
        assertEquals(expected, sent.sha256)
        assertEquals(staged.copy(sha256 = null), sent.copy(sha256 = null))

        h.restart()
        h.quiet()
        assertEquals(expected, h.chat(chatId).user("Read my notes")!!.attachments.single().sha256)
    }

    @Test
    fun `no consent - NOT_ALLOWED`() = runTest {
        val h = harness(consent = false)
        val chatId = h.chatOn(EngineKind.CODEX, "no-consent")
        val refused = h.refused(Submit(id(), chatId, "Hello"))
        assertEquals(RefusalCode.NOT_ALLOWED, refused.code)
        assertEquals("Accept the terms first.", refused.message)
        h.quiet()
        assertTrue(h.codex.turns.isEmpty())
    }
}
