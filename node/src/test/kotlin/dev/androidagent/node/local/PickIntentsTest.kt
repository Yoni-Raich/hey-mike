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

import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.capabilities
import dev.androidagent.node.Delivery
import dev.androidagent.node.Engine
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `PickModel` and `PickEffort` (ruling 28): a pick for the chat's engine at once, one for another engine when the chat is free. */
@OptIn(ExperimentalCoroutinesApi::class)
class PickIntentsTest : RunNodeTest() {
    @Test
    fun `a same-engine pick changes the next turn and not a waiting one`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "chat")
        val waiting = h.queue(chatId, "Queued before the pick")
        assertNull(waiting.model)

        h.accepted(PickModel(id(), chatId, Engine.CODEX, "codex-small"))
        h.accepted(PickEffort(id(), chatId, "high"))
        val chat = h.chat(chatId)
        assertEquals("codex-small", chat.selection.model)
        assertEquals("high", chat.selection.effort)
        assertNull("A pick for the chat's own engine does not wait", chat.selection.pending)
        // The turn queued before the pick keeps what it was queued with.
        val still = chat.queued.single { it.id == waiting.id }
        assertNull(still.model)
        assertNull(still.effort)
        val next = h.queue(chatId, "Queued after the pick")
        assertEquals("codex-small", next.model)
        assertEquals("high", next.effort)

        h.quiet()
        val turns = h.codex.turns
        assertEquals(3, turns.size)
        assertEquals(null, turns[1].effort)
        assertEquals("codex-small" to "high", turns[2].model to turns[2].effort)
    }

    @Test
    fun `a pick for the other engine on an idle chat with an empty queue applies at once and the next turn opens on that engine`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "chat")
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, "claude-small"))
        val chat = h.chat(chatId)
        assertEquals(Engine.CLAUDE, chat.selection.engine)
        assertEquals("claude-small", chat.selection.model)
        assertNull(chat.selection.pending)
        assertEquals(Engine.CLAUDE, chat.summary!!.engine)
        assertNull(h.platform.meta.meta.value[chatId]?.pendingPick)

        h.accepted(Submit(id(), chatId, "Hello", Delivery.SEND))
        h.quiet()
        assertTrue(h.codex.turns.isEmpty())
        assertEquals(listOf("claude-small"), h.claude.opened.map { it.model })
        assertEquals(1, h.claude.turns.size)
    }

    @Test
    fun `the same on a running chat waits, is in ChatMeta, survives a restart, and applies when the run ends and the queue is empty`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "chat", ScriptedRun.build { thinking(600_000); reply("Done") })
        h.queue(chatId, "Still on Codex")
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, "claude-small"))
        val waiting = h.chat(chatId).selection
        assertEquals(Engine.CODEX, waiting.engine)
        assertEquals(Engine.CLAUDE, waiting.pending!!.engine)
        assertEquals("claude-small", waiting.pending!!.model)
        assertTrue(waiting.pending!!.waitsForIdle)
        assertEquals(EngineKind.CLAUDE, h.platform.meta.meta.value[chatId]?.pendingPick?.engine)

        // Mike closes under the run: the pick is kept, and the queued turn waits held (RESTARTED).
        h.restart()
        h.quiet()
        val after = h.chat(chatId)
        assertEquals(Engine.CODEX, after.selection.engine)
        assertTrue(after.selection.pending!!.waitsForIdle)
        assertEquals(1, after.queued.size)

        // The queue empties: its turn (a minute long) runs on Codex, and only then the chat moves.
        h.script(chatId, slow())
        h.accepted(dev.androidagent.node.ResumeQueue(id(), chatId))
        h.advance(1_000)
        assertEquals(Engine.CODEX, h.chat(chatId).selection.engine)
        h.quiet()
        val moved = h.chat(chatId).selection
        assertEquals(Engine.CLAUDE, moved.engine)
        assertEquals("claude-small", moved.model)
        assertNull(moved.pending)
        assertNull(h.platform.meta.meta.value[chatId]?.pendingPick)
        assertEquals(1, h.codex.turns.count { it.prompt == "Still on Codex" })
        // Applied once: one move, one note.
        h.advance(60_000)
        h.quiet()
        assertEquals(1, h.chat(chatId).messages.count { it.role == MessageRole.NOTE && it.text.startsWith("Switched to Claude") })
        assertTrue(h.claude.turns.isEmpty())
    }

    @Test
    fun `a second waiting pick replaces the first`() = runTest {
        val h = harness()
        val chatId = h.running(EngineKind.CODEX, "chat")
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, "claude-large"))
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, "claude-small"))
        h.accepted(PickEffort(id(), chatId, "low"))
        val pending = h.chat(chatId).selection.pending!!
        assertEquals("claude-small" to "low", pending.model to pending.effort)
        // A pick for the chat's own engine replaces it too: the latest pick wins.
        h.accepted(PickModel(id(), chatId, Engine.CODEX, "codex-small"))
        val now = h.chat(chatId).selection
        assertNull(now.pending)
        assertEquals("codex-small", now.model)
        h.quiet()
        assertEquals(Engine.CODEX, h.chat(chatId).selection.engine)
    }

    @Test
    fun `a pick never changes NodeSettings defaultEngine`() = runTest {
        val h = harness()
        h.quiet()
        h.accepted(SetDefaultEngine(id(), Engine.CODEX))
        val chatId = h.chatOn(EngineKind.CODEX, "chat")
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, null))
        h.quiet()
        assertEquals(Engine.CLAUDE, h.chat(chatId).selection.engine)
        assertEquals(Engine.CODEX, h.node.state.value.settings.defaultEngine)
    }

    @Test
    fun `an unknown model, an effort the model lacks, and Antigravity are refused with INVALID, INVALID, UNSUPPORTED`() = runTest {
        val h = harness()
        h.codex.models = listOf(
            AgentModel("codex-large", "Codex Large", reasoningEfforts = listOf("low", "medium", "high").map { ReasoningEffortOption(it) }, engine = EngineKind.CODEX),
            AgentModel("codex-mini", "Codex Mini", reasoningEfforts = listOf(ReasoningEffortOption("low")), engine = EngineKind.CODEX),
        )
        val chatId = h.chatOn(EngineKind.CODEX, "chat")
        assertEquals(RefusalCode.INVALID, h.refusal(PickModel(id(), chatId, Engine.CODEX, "no-such-model")))
        assertEquals(RefusalCode.INVALID, h.refusal(PickModel(id(), chatId, Engine.CLAUDE, "codex-large")))
        h.accepted(PickModel(id(), chatId, Engine.CODEX, "codex-mini"))
        assertEquals(RefusalCode.INVALID, h.refusal(PickEffort(id(), chatId, "high")))
        h.accepted(PickEffort(id(), chatId, "low"))
        assertEquals(RefusalCode.UNSUPPORTED, h.refusal(PickModel(id(), chatId, Engine.ANTIGRAVITY, null)))
        // Nothing a refusal named was kept.
        val chat = h.chat(chatId).selection
        assertEquals(Engine.CODEX to "codex-mini", chat.engine to chat.model)
        assertEquals("low", chat.effort)
        assertNull(chat.pending)
        // A model with fewer efforts drops an effort it does not offer.
        h.accepted(PickModel(id(), chatId, Engine.CODEX, "codex-large"))
        h.accepted(PickEffort(id(), chatId, "high"))
        h.accepted(PickModel(id(), chatId, Engine.CODEX, "codex-mini"))
        assertNull(h.chat(chatId).selection.effort)
    }

    @Test
    fun `moving to an engine that cannot plan turns plan mode off`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "chat")
        h.accepted(SetPlanMode(id(), chatId, true))
        assertTrue(h.chat(chatId).planMode)
        val caps = h.node.core.engineIntents.capabilities
        caps.value = caps.value + (EngineKind.CLAUDE to EngineKind.CLAUDE.capabilities.copy(supportsPlanMode = false))
        h.accepted(PickModel(id(), chatId, Engine.CLAUDE, null))
        val chat = h.chat(chatId)
        assertEquals(Engine.CLAUDE, chat.selection.engine)
        assertFalse(chat.planMode)
        assertFalse(h.platform.meta.meta.value[chatId]?.planMode ?: false)
    }
}
