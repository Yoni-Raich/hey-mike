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
import dev.androidagent.core.QueuedTurn
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Engine
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RunResult
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The skeleton's wiring, driven below the intents (which later tasks write): a turn put in the
 * queue runs on the engine of its chat, through the router, and the chat's state follows it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class NodeWiringTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    private suspend fun LocalNodeHarness.chatOn(kind: EngineKind, id: String): String {
        quiet()
        store.createSession(kind, id)
        quiet()
        return id
    }

    @Test
    fun `at start each engine of the platform shows its sign-in and models, so a chat can run`() = runTest {
        val h = harness()
        h.quiet()
        val engines = h.node.state.value.engines
        assertEquals(listOf(Engine.CODEX, Engine.CLAUDE), engines.map { it.kind })
        assertTrue(engines.all { it.ready && it.signIn == SignIn.SignedIn("${it.kind.name.lowercase()}-test-account") })
        assertEquals(listOf("claude-large", "claude-small"), engines.single { it.kind == Engine.CLAUDE }.models.map { it.id })
    }

    @Test
    fun `a queued turn runs on its chat's engine and the chat shows it start, work and end`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CLAUDE, "claude-chat")
        h.script(chatId, ScriptedRun.build { thinking(60_000); reply("All done", chunks = 4) })
        h.node.core.queue.submit(QueuedTurn("t1", chatId, "Do it"))
        h.advance(1_000)
        val working = h.node.chat(chatId).first()
        assertTrue(working.run.active)
        assertEquals(ChatStatus.WORKING, working.summary!!.status)
        assertEquals(working.summary, h.node.state.value.chats.single { it.id == chatId })

        h.quiet()
        val done = h.node.chat(chatId).first()
        assertEquals(ChatStatus.DONE, done.summary!!.status)
        assertEquals(RunResult.COMPLETED, done.run.result)
        assertTrue(done.messages.any { it.role == MessageRole.ASSISTANT && it.text == "All done" })
        assertEquals(listOf("Do it"), h.claude.turns.map { it.prompt })
        assertTrue(h.codex.turns.isEmpty())
        assertEquals(PermissionLevel.ASK, done.permission)
        assertFalse("An ASK chat opens with fullAccess false", h.claude.opened.single().chat!!.fullAccess)
        assertEquals(emptyList<String>(), nodeViolations(h.node.state.value, listOf(done)))
    }

    @Test
    fun `an approval shows as a card with the engine's tagged id, and its waitingSince does not move`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "codex-chat")
        h.script(chatId, ScriptedRun.build { approval("Run the tests", "gradle test") })
        h.node.core.queue.submit(QueuedTurn("t1", chatId, "Test it"))
        h.quiet()
        val first = h.node.chat(chatId).first()
        assertEquals(ChatStatus.NEEDS_APPROVAL, first.summary!!.status)
        val card = first.run.approval!!
        assertTrue(card.id.startsWith("codex|"))
        assertEquals("gradle test", card.command)
        h.advance(30_000)
        h.quiet()
        assertEquals(card.waitingSince, h.node.chat(chatId).first().run.approval!!.waitingSince)
        // Answered through the runs, it reaches the engine that asked, with its own id.
        h.node.core.runs.approve(card.id, true)
        h.quiet()
        assertEquals(listOf(card.id.removePrefix("codex|") to true), h.codex.approvalAnswers)
        assertEquals(ChatStatus.DONE, h.node.chat(chatId).first().summary!!.status)
    }

    @Test
    fun `a chat whose permission is signed FULL opens its thread with fullAccess true`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "full-chat")
        h.store.update(chatId) { it.copy(permission = h.node.core.seal.sign(chatId, PermissionLevel.FULL)) }
        h.node.core.queue.submit(QueuedTurn("t1", chatId, "Go"))
        h.quiet()
        assertTrue(h.codex.opened.single().chat!!.fullAccess)
        assertEquals(PermissionLevel.FULL, h.node.chat(chatId).first().permission)
    }

    @Test
    fun `a steered message is marked, the latest 200 kept`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "steered")
        repeat(201) { h.node.core.runIntents.onSteered(chatId, "m$it") }
        val steered = h.store.meta.value.getValue(chatId).steered
        assertEquals(200, steered.size)
        assertEquals("m1", steered.first())
        assertEquals("m200", steered.last())
    }
}
