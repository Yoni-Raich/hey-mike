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

package dev.androidagent.node.testkit

import dev.androidagent.node.AccountView
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Draft
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SignIn
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where the conformance suite (`:node-conformance`) found the fake apart from the specs, and the fake was put right. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpecCorrectionsTest {
    private val watched = mutableListOf<List<String>>()

    @After
    fun everyStateWasConsistent() {
        assertEquals(emptyList<String>(), watched.flatten())
    }

    private fun ScriptedNode.watched(): ScriptedNode = also { watched += it.watchViolations() }

    /** Spec, "Draft restore"; DESIGN 5.1: on a refusal the text comes back, unless the user typed something new. */
    @Test
    fun aRefusedSubmitGivesItsTextBackAsTheDraftUnlessTheUserTypedSince() = runTest {
        val node = ScriptedNode().watched()
        node.setChat("c") { it }
        val before = node.c("c").draft
        assertEquals(RefusalCode.INVALID, node.perform(Submit("i1", "c", "Keep me", delivery = Delivery.STEER)).code())
        assertEquals(Draft(text = "Keep me", version = before.version + 1), node.c("c").draft)

        node.perform(SaveDraft("i2", "c", "Typed since"))
        assertEquals(RefusalCode.INVALID, node.perform(Submit("i3", "c", "Lost?", delivery = Delivery.QUEUE)).code())
        assertEquals(Draft(text = "Typed since", version = before.version + 1), node.c("c").draft)
        assertTrue(node.c("c").messages.isEmpty())
    }

    /** Spec, "Built-in commands": the node lists them; /compact, /plan, /rename and /status are intents. */
    @Test
    fun aNewChatListsTheBuiltInCommandsAndPlanRenameAndStatusAct() = runTest {
        val node = ScriptedNode().watched()
        val chatId = (node.perform(CreateChat("i1")) as IntentResult.Accepted).value!!
        val commands = node.c(chatId).commands
        assertEquals(listOf("compact", "plan", "rename", "status", "limits", "new", "model"), commands.map { it.name })
        assertTrue(commands.all { it.builtIn })

        assertTrue(node.perform(Submit("i2", chatId, "/plan")) is IntentResult.Accepted)
        assertTrue(node.c(chatId).planMode)
        assertTrue(node.perform(Submit("i3", chatId, "/rename  Garden plans ")) is IntentResult.Accepted)
        assertEquals("Garden plans", node.c(chatId).summary!!.title)
        assertEquals(RefusalCode.INVALID, node.perform(Submit("i4", chatId, "/rename")).code())
        assertEquals("Garden plans", node.c(chatId).summary!!.title)
        assertTrue(node.perform(Submit("i5", chatId, "/status")) is IntentResult.Accepted)
        val chat = node.c(chatId)
        assertEquals(listOf(MessageRole.NOTE), chat.messages.map { it.role })
        assertTrue(chat.messages.single().text.startsWith("Engine: CODEX"))
    }

    /** Spec, "Model and engine change during a run": a pick for the same engine applies to the next message. */
    @Test
    fun aSameEnginePickDuringARunAppliesToTheNextMessage() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        node.setLive("c")
        node.perform(PickModel("i1", "c", Engine.CODEX, "codex-small"))
        node.perform(PickEffort("i2", "c", "low"))
        val selection = node.c("c").selection
        assertEquals("codex-small", selection.model)
        assertEquals("low", selection.effort)
        assertNull(selection.pending)
        node.perform(Submit("i3", "c", "Next", delivery = Delivery.QUEUE))
        val item = node.c("c").queued.single()
        assertEquals("codex-small", item.model)
        assertEquals("low", item.effort)
    }

    /** Spec, "Model and engine change during a run": another engine's pick waits until the chat is free and its queue empty. */
    @Test
    fun anotherEnginesPickWaitsUntilTheRunEndsAndTheQueueIsEmpty() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        val play = launch { node.play("c", ScriptedRun.build { thinking(1_000); reply("Done") }) }
        advanceTimeBy(10)
        node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "Later"))) }
        node.perform(PickModel("i1", "c", Engine.CLAUDE, "claude-large"))
        val pending = node.c("c").selection.pending!!
        assertEquals(Engine.CLAUDE, pending.engine)
        assertTrue(pending.waitsForIdle)
        play.join()
        val ended = node.c("c")
        assertEquals(Engine.CODEX, ended.selection.engine)
        assertTrue(ended.selection.pending!!.waitsForIdle)

        node.perform(CancelQueued("i2", "c", "q1"))
        val free = node.c("c")
        assertEquals(Engine.CLAUDE, free.selection.engine)
        assertEquals("claude-large", free.selection.model)
        assertNull(free.selection.pending)
        assertEquals(Engine.CLAUDE, free.summary!!.engine)

        // On an idle chat with a held queue the pick waits too.
        node.setLive("d") { it.copy(queued = listOf(QueuedItem("q2", "d", "Held"))) }
        node.perform(StopChat("i3", "d"))
        node.settle("d")
        node.perform(PickModel("i4", "d", Engine.CLAUDE, null))
        assertTrue(node.c("d").selection.pending!!.waitsForIdle)
        assertEquals(Engine.CODEX, node.c("d").selection.engine)
    }

    /** `LimitView`: its options always list what the chat could switch to. */
    @Test
    fun aLimitStopOffersTheOtherReadyEnginesAndTheOtherSavedCodexAccounts() = runTest {
        fun ready(kind: Engine) = EngineState(kind, runtime = RuntimeView(stage = RuntimeStage.READY), signIn = SignIn.SignedIn("me"))
        val accounts = CodexAccounts(
            accounts = listOf(AccountView("work", "Work", addedAt = 1), AccountView("home", "Home", addedAt = 2)),
            activeId = "work",
        )
        val initial = NodeState(
            phase = NodePhase.READY,
            engines = listOf(ready(Engine.CODEX), ready(Engine.CLAUDE), EngineState(Engine.ANTIGRAVITY)),
            codexAccounts = accounts,
        )
        val node = ScriptedNode(initial = initial, clock = { testScheduler.currentTime }).watched()
        node.play("c", ScriptedRun.build { limitReached(resetsAt = 60_000) })
        val options = node.c("c").limit!!.options
        assertEquals(listOf(SwitchTarget(Engine.CODEX, "home"), SwitchTarget(Engine.CLAUDE)), options.map { it.target })
        assertEquals("Home", options.first().account)
        assertFalse(options.any { it.target.engine == Engine.ANTIGRAVITY })
        assertNotEquals(SwitchTarget(Engine.CODEX, "work"), options.first().target)
    }
}
