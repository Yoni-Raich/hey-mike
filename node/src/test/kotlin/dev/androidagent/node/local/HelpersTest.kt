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

import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.SetPermission
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.ToolCallingEngine
import dev.androidagent.node.conformance.tool
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Helper chats on the node. Each parent's turn calls `session_agents` (a [ToolCallingEngine] turns
 * the script's call into the real tool call); the fake engine plays the helper's turn, which takes
 * the next script of that engine that no thread holds.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class HelpersTest : SubmitNodeTest() {
    private fun TestScope.helpers(): LocalNodeHarness = harness(wrap = { ToolCallingEngine(it) })

    private fun startHelper(requestId: String, vararg extra: Pair<String, String>): JsonObject = buildJsonObject {
        put("mode", "start")
        put("title", "Helper $requestId")
        put("task", "Do part $requestId")
        put("requestId", requestId)
        for ((key, value) in extra) put(key, value)
    }

    private fun LocalNodeHarness.childrenOf(parent: String): List<ChatSession> = store.sessions.value.filter { it.parentSessionId == parent }

    private fun LocalNodeHarness.threadOf(chatId: String): String? = store.sessions.value.single { it.id == chatId }.engineThreadId

    private suspend fun LocalNodeHarness.send(chatId: String, text: String = "Go") {
        accepted(Submit(id(), chatId, text, Delivery.SEND))
    }

    /** Let [millis] of virtual time pass, a second at a time, and settle: a waiting approval does not time out. */
    private suspend fun TestScope.pass(h: LocalNodeHarness, millis: Long = 5_000) {
        repeat((millis / 1_000).toInt()) { h.advance(1_000) }
        settle(h)
    }

    @Test
    fun `a helper chat is created with the parent as parent, runs in the parent's folder, and its result reaches the parent`() = runTest {
        val h = helpers()
        val project = File(root, "הפרויקט שלי").apply { mkdirs() }
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.store.update(parent) { it.copy(folder = project.absolutePath) }
        h.script(parent, ScriptedRun.build { tool("session_agents", startHelper("r1")); reply("A helper is on it") })
        h.codex.script(null, ScriptedRun.build { reply("The bug is in line 3") })
        h.send(parent)
        h.quiet()

        val child = h.childrenOf(parent).single()
        assertEquals(project.absolutePath, h.store.meta.value[child.id]?.folder)
        val opened = h.codex.opened.first { it.chat?.sessionId == child.id }
        assertEquals(project.canonicalFile, opened.workspace.canonicalFile)
        val helper = h.chat(parent).helpers.single()
        assertEquals(child.id, helper.chatId)
        assertEquals(HelperStatus.COMPLETED, helper.status)
        assertEquals("The bug is in line 3", helper.result)
        assertFalse(helper.active)
        // The result came back to the parent as a turn of its own.
        val parentThread = h.threadOf(parent)
        assertTrue(h.codex.turns.toString(), h.codex.turns.any { it.threadId == parentThread && it.prompt.contains("The bug is in line 3") })
        assertEquals(1, h.listed(parent).helperCount)
    }

    @Test
    fun `a helper of a FULL chat opens with fullAccess true, of an ASK chat false`() = runTest {
        val h = helpers()
        val full = h.chatOn(EngineKind.CODEX, "full")
        h.accepted(SetPermission(id(), full, PermissionLevel.FULL))
        h.script(full, ScriptedRun.build { tool("session_agents", startHelper("f1")); reply("Started") })
        h.codex.script(null, ScriptedRun.build { reply("Done in full") })
        h.send(full)
        h.quiet()
        val ask = h.chatOn(EngineKind.CODEX, "ask")
        h.script(ask, ScriptedRun.build { tool("session_agents", startHelper("a1")); reply("Started") })
        h.codex.script(null, ScriptedRun.build { reply("Done in ask") })
        h.send(ask)
        h.quiet()

        val fullChild = h.childrenOf(full).single().id
        val askChild = h.childrenOf(ask).single().id
        assertEquals(true, h.codex.opened.first { it.chat?.sessionId == fullChild }.chat!!.fullAccess)
        assertEquals(false, h.codex.opened.first { it.chat?.sessionId == askChild }.chat!!.fullAccess)
        assertEquals(PermissionLevel.FULL, h.chat(fullChild).permission)
        assertEquals(PermissionLevel.ASK, h.chat(askChild).permission)

        // A helper never has more than its family gave: the FULL its parent holds does not verify for it.
        val copied = h.store.meta.value[full]!!.permission
        h.store.update(askChild) { it.copy(permission = copied) }
        h.quiet()
        assertEquals(PermissionLevel.ASK, h.chat(askChild).permission)
        assertEquals(PermissionLevel.ASK, h.node.core.permissionOf(askChild))
    }

    @Test
    fun `a helper waiting for an approval shows NEEDS_APPROVAL on the parent with fromHelper, and answering it on the helper clears both`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build { tool("session_agents", startHelper("r1")); reply("A helper is on it") })
        h.codex.script(null, ScriptedRun.build { approval("Build the app", "make"); reply("Built") })
        h.send(parent)
        pass(h)

        val child = h.childrenOf(parent).single().id
        val shown = h.listed(parent)
        assertEquals(ChatStatus.NEEDS_APPROVAL, shown.status)
        assertTrue(shown.fromHelper)
        assertEquals(HelperStatus.WAITING_FOR_USER, h.chat(parent).helpers.single().status)
        val card = h.chat(child).run.approval
        assertNotNull(card)
        assertEquals(ChatStatus.NEEDS_APPROVAL, h.listed(child).status)
        assertFalse(h.listed(child).fromHelper)

        // Answered on the helper.
        h.accepted(AnswerApproval(id(), child, card!!.id, ApprovalChoice.ALLOW))
        pass(h)

        assertNull(h.chat(child).run.approval)
        assertTrue(h.codex.approvalAnswers.single().second)
        val after = h.listed(parent)
        assertFalse(after.status == ChatStatus.NEEDS_APPROVAL)
        assertFalse(after.fromHelper)
        assertFalse(h.listed(child).status == ChatStatus.NEEDS_APPROVAL)
        assertEquals(HelperStatus.COMPLETED, h.chat(parent).helpers.single().status)
    }

    @Test
    fun `a task for another computer fails with the sentence and creates no chat`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build {
            tool("session_agents", startHelper("r1", "computer" to "Pc"))
            tool("session_agents", startHelper("r2", "project" to "D:\\work\\app"))
            reply("No helpers")
        })
        h.send(parent)
        h.quiet()

        val answers = h.codex.toolAnswers.map { it.second.text }
        assertEquals(2, answers.size)
        for (answer in answers) assertTrue(answer, answer.contains(Helpers.NO_COMPUTERS))
        assertEquals(emptyList<ChatSession>(), h.childrenOf(parent))
        assertEquals(listOf(parent), h.node.state.value.chats.map { it.id })
        assertEquals(listOf(HelperStatus.FAILED, HelperStatus.FAILED), h.chat(parent).helpers.map { it.status })
        // M8 of the review: the chat the check removed is not linked; a UI that opened it would find it gone.
        assertEquals(listOf(null, null), h.chat(parent).helpers.map { it.chatId })
    }

    @Test
    fun `a model the engine lacks fails with the phone's sentence`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build {
            tool("session_agents", startHelper("r1", "model" to "codex-huge"))
            tool("session_agents", startHelper("r2", "model" to "codex-large", "reasoningEffort" to "extreme"))
            tool("session_agents", startHelper("r3", "engine" to "antigravity"))
            reply("No helpers")
        })
        h.send(parent)
        h.quiet()

        val answers = h.codex.toolAnswers.map { it.second.text }
        assertTrue(answers[0], answers[0].contains("This target does not offer model 'codex-huge'. Use session_agents options for its exact model IDs."))
        assertTrue(answers[1], answers[1].contains("Model 'codex-large' does not offer 'extreme'. Use session_agents options for supported levels."))
        assertTrue(answers[2], answers[2].contains("Antigravity is not available on this computer."))
        assertEquals(emptyList<ChatSession>(), h.childrenOf(parent))
    }

    @Test
    fun `options lists the platform's engines with their models and efforts, and no computers`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build {
            tool("session_agents", buildJsonObject { put("mode", "options") })
            tool("session_agents", buildJsonObject { put("mode", "options"); put("computer", "Pc") })
            reply("Listed")
        })
        h.send(parent)
        h.quiet()

        val (listed, refused) = h.codex.toolAnswers.map { it.second.text }
        for (model in listOf("codex-large", "codex-small", "claude-large", "claude-small")) assertTrue(listed, listed.contains("\"$model\""))
        assertTrue(listed, listed.contains("\"reasoningEfforts\":[\"low\",\"medium\",\"high\"]"))
        assertTrue(refused, refused.contains(Helpers.NO_COMPUTERS))
    }

    @Test
    fun `stopping the parent stops the helper`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build { tool("session_agents", startHelper("r1")); thinking(600_000); reply("Parent done") })
        h.codex.script(null, ScriptedRun.build { thinking(600_000); reply("Child done") })
        h.send(parent)
        pass(h)
        val child = h.childrenOf(parent).single().id
        assertNotNull(h.node.core.runs.stateOf(child))
        val childThread = h.threadOf(child)

        // StopChat stops the chat, and with it its family.
        h.accepted(StopChat(id(), parent))
        h.quiet()

        assertNull(h.node.core.runs.stateOf(child))
        assertTrue(childThread in h.codex.interrupts)
        assertEquals(HelperStatus.CANCELLED, h.chat(parent).helpers.single().status)
        // The helpers' own stop fence held too: the helper's last news did not wake the stopped parent.
        val parentThread = h.threadOf(parent)
        assertEquals(1, h.codex.turns.count { it.threadId == parentThread })
    }

    @Test
    fun `after a restart an unfinished helper reads unknown and the parent is not stuck`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build { tool("session_agents", startHelper("r1")); reply("A helper is on it") })
        h.codex.script(null, ScriptedRun.build { thinking(600_000); reply("Child done") })
        h.send(parent)
        pass(h)
        val child = h.childrenOf(parent).single().id
        assertNotNull(h.node.core.runs.stateOf(child))

        h.restart()
        h.quiet()

        val helper = h.chat(parent).helpers.single()
        assertEquals(HelperStatus.UNKNOWN, helper.status)
        assertEquals(child, helper.chatId)
        val summary = h.listed(parent)
        assertFalse(summary.status.toString(), summary.status == ChatStatus.WORKING || summary.status == ChatStatus.STARTING)
        assertTrue(h.chat(parent).composer.canSubmit)
        h.script(parent, ScriptedRun.build { reply("Here again") })
        h.send(parent, "Still there?")
        h.quiet()
        assertTrue(h.chat(parent).messages.any { it.text == "Here again" })
    }

    @Test
    fun `nodeViolations is empty with three helpers in different states`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build {
            tool("session_agents", startHelper("r1"))
            tool("session_agents", startHelper("r2"))
            tool("session_agents", startHelper("r3"))
            reply("Three helpers")
        })
        h.codex.script(null, ScriptedRun.build { reply("First is done") })
        h.codex.script(null, ScriptedRun.build { approval("Delete the cache", "rm -r cache") })
        h.codex.script(null, ScriptedRun.build { thinking(600_000); reply("Third is done") })
        h.send(parent)
        pass(h)

        val helpers = h.chat(parent).helpers
        assertEquals(3, helpers.size)
        assertEquals(setOf(HelperStatus.COMPLETED, HelperStatus.WAITING_FOR_USER, HelperStatus.RUNNING), helpers.map { it.status }.toSet())
        assertTrue(h.listed(parent).fromHelper)
        val chats = h.node.state.value.chats.map { h.chat(it.id) }
        assertEquals(4, chats.size)
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, chats))
    }

    @Test
    fun `the node lists the helpers of every chat, and an ended one can be started again`() = runTest {
        val h = helpers()
        val first = h.chatOn(EngineKind.CODEX, "first")
        h.script(first, ScriptedRun.build { tool("session_agents", startHelper("r1")); reply("Started") })
        h.codex.script(null, ScriptedRun.build { reply("Found it") })
        h.send(first)
        h.quiet()
        val second = h.chatOn(EngineKind.CODEX, "second")
        h.script(second, ScriptedRun.build { tool("session_agents", startHelper("s1")); reply("Started") })
        h.codex.script(null, ScriptedRun.build { thinking(600_000); reply("Later") })
        h.send(second)
        pass(h)

        val (done, works) = h.node.state.value.helpers
        assertEquals(listOf(first, second), listOf(done.parentChatId, works.parentChatId))
        assertEquals(h.chat(first).helpers + h.chat(second).helpers, h.node.state.value.helpers)
        assertEquals(listOf(true, false), listOf(done.repeatable, works.repeatable))
        assertNotNull(done.endedAt)

        assertEquals(RefusalCode.CONFLICT, h.refusal(RepeatHelper(id(), second, works.id)))
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(RepeatHelper(id(), second, done.id)))
        h.codex.script(null, ScriptedRun.build { reply("Found it again") })
        h.accepted(RepeatHelper(id(), first, done.id))
        h.quiet()
        val again = h.chat(first).helpers
        assertEquals(listOf("Found it", "Found it again"), again.map { it.result })
        assertEquals(1, again.map { it.task }.toSet().size)
        assertEquals(2, again.map { it.chatId }.toSet().size)
    }

    @Test
    fun `a helper that waits for a place is stopped as one that runs`() = runTest {
        val h = helpers()
        val parent = h.chatOn(EngineKind.CODEX, "parent")
        h.script(parent, ScriptedRun.build { for (n in 1..7) tool("session_agents", startHelper("r$n")); reply("Seven") })
        repeat(6) { h.codex.script(null, ScriptedRun.build { thinking(600_000); reply("Done") }) }
        h.send(parent)
        pass(h)
        val waiting = h.chat(parent).helpers.single { it.status == HelperStatus.QUEUED }

        h.accepted(StopChat(id(), waiting.chatId!!))
        pass(h, 2_000)

        val helpers = h.chat(parent).helpers
        assertEquals(HelperStatus.CANCELLED, helpers.single { it.id == waiting.id }.status)
        assertEquals(6, helpers.count { it.status == HelperStatus.RUNNING })
    }

    private fun LocalNodeHarness.listed(chatId: String) = node.state.value.chats.single { it.id == chatId }
}
