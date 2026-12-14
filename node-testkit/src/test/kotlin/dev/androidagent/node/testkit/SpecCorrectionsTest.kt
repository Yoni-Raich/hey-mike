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
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CheckStop
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.Draft
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.ForceStop
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SignIn
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchTarget
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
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

    /** Spec, "Draft restore"; `Draft.version`: the text the UI saved and then sent is not something new, so it comes back with a new version. */
    @Test
    fun aRefusedSubmitOfTheSavedDraftGivesItBackWithANewVersion() = runTest {
        val node = ScriptedNode().watched()
        node.setChat("c") { it }
        node.perform(SaveDraft("i1", "c", "Send this"))
        val saved = node.c("c").draft
        assertEquals(RefusalCode.INVALID, node.perform(Submit("i2", "c", "Send this", delivery = Delivery.STEER)).code())
        assertEquals(Draft(text = "Send this", version = saved.version + 1), node.c("c").draft)
    }

    /** Spec, "Stop": stopping a chat first holds its queued turns; `StopChat`: "Stop the chat's run and hold its queued turns". */
    @Test
    fun aStopHoldsTheQueueFromTheMomentItIsAsked() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        node.setLive("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "Later"))) }
        node.perform(StopChat("i1", "c"))
        val stopping = node.c("c")
        assertEquals(RunStage.STOPPING, stopping.run.stage)
        assertHeldByStop(stopping, "Later")
        assertEquals(ChatStatus.QUEUE_HELD, stopping.summary!!.status)
        assertTrue(node.state.value.queue.all { it.held })

        // A turn queued while the stop is under way joins the hold, also when the queue was empty at the stop.
        node.perform(Submit("i2", "c", "Also later", delivery = Delivery.QUEUE))
        assertHeldByStop(node.c("c"), "Later", "Also later")
        node.setLive("d")
        node.perform(StopChat("i3", "d"))
        assertFalse(node.c("d").queueHeld)
        node.perform(Submit("i4", "d", "After the stop", delivery = Delivery.QUEUE))
        assertHeldByStop(node.c("d"), "After the stop")

        // A stop that is not confirmed holds the queue as well.
        node.stopConfirms = false
        node.settle("c")
        val unconfirmed = node.c("c")
        assertEquals(ChatStatus.STOP_UNCONFIRMED, unconfirmed.summary!!.status)
        assertHeldByStop(unconfirmed, "Later", "Also later")
    }

    /** `RunView.stopConfirmed`: "False when a Stop could not be confirmed"; a force stop ends `UNCERTAIN` and shows `STOPPED`. */
    @Test
    fun aForceStopEndsUncertainWithStopConfirmedFalse() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        node.stopConfirms = false
        node.setLive("c")
        node.perform(StopChat("i1", "c"))
        node.settle("c")
        assertTrue(node.perform(ForceStop("i2", "c")) is IntentResult.Accepted)
        val chat = node.c("c")
        assertEquals(RunResult.UNCERTAIN, chat.run.result)
        assertEquals(false, chat.run.stopConfirmed)
        assertFalse(chat.run.active)
        assertEquals(ChatStatus.STOPPED, chat.summary!!.status)
    }

    /** Spec, amendment 9: `CheckStop` and `ForceStop` are for a stop that could not be confirmed; inside the grace both are CONFLICT. */
    @Test
    fun forceStopAndCheckStopInsideTheGraceAreConflict() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        node.stopConfirms = false
        node.setLive("c")
        node.perform(StopChat("i1", "c"))
        val stopping = node.c("c")
        assertEquals(RunStage.STOPPING, stopping.run.stage)
        assertEquals(RefusalCode.CONFLICT, node.perform(ForceStop("i2", "c")).code())
        assertEquals(RefusalCode.CONFLICT, node.perform(CheckStop("i3", "c")).code())
        assertEquals(stopping, node.c("c"))
        node.settle("c")
        assertEquals(ChatStatus.STOP_UNCONFIRMED, node.c("c").summary!!.status)
        assertTrue(node.perform(ForceStop("i4", "c")) is IntentResult.Accepted)
        assertEquals(RunResult.UNCERTAIN, node.c("c").run.result)
    }

    /** Plan ruling 9: a hold ends on `ResumeQueue`, on `SendQueuedNow`, or when the queue empties. */
    @Test
    fun sendQueuedNowEndsTheHold() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }, scope = this).watched()
        node.autoReply = { _, text -> ScriptedRun.build { reply("Re: $text") } }
        node.setChat("c") { node.held(it.copy(queued = listOf(QueuedItem("q1", "c", "one"), QueuedItem("q2", "c", "two")))) }
        assertTrue(node.perform(SendQueuedNow("i1", "c", "q2")) is IntentResult.Accepted)
        val sent = node.c("c")
        assertFalse(sent.queueHeld)
        assertNull(sent.queueHoldReason)
        assertEquals(listOf(QueuedItem("q1", "c", "one")), sent.queued)
        assertEquals(ChatStatus.STARTING, sent.summary!!.status)
        advanceUntilIdle()
        val chat = node.c("c")
        assertEquals(listOf("two", "Re: two", "one", "Re: one"), chat.messages.map { it.text })
        assertTrue(chat.queued.isEmpty())

        // Steered into a live run, it ends the hold too.
        node.setLive("d") { node.held(it.copy(queued = listOf(QueuedItem("q3", "d", "three"), QueuedItem("q4", "d", "four")))) }
        assertTrue(node.perform(SendQueuedNow("i2", "d", "q3")) is IntentResult.Accepted)
        val steered = node.c("d")
        assertTrue(steered.messages.single().steered)
        assertFalse(steered.queueHeld)
        assertEquals(listOf(QueuedItem("q4", "d", "four")), steered.queued)
    }

    /** Spec, "Model and engine change during a run": a waiting pick applies once the chat is free and its queue empty, however the queue empties. */
    @Test
    fun aWaitingPickAppliesWhenSendQueuedNowEmptiesTheQueueOfAnIdleChat() = runTest {
        val node = ScriptedNode(clock = { testScheduler.currentTime }).watched()
        node.setChat("c") { it.copy(queued = listOf(QueuedItem("q1", "c", "Later"))) }
        node.perform(PickModel("i1", "c", Engine.CLAUDE, "claude-large"))
        assertTrue(node.c("c").selection.pending!!.waitsForIdle)
        assertTrue(node.perform(SendQueuedNow("i2", "c", "q1")) is IntentResult.Accepted)
        val free = node.c("c")
        assertTrue(free.queued.isEmpty())
        assertFalse(free.run.active)
        assertEquals(Engine.CLAUDE, free.selection.engine)
        assertEquals("claude-large", free.selection.model)
        assertNull(free.selection.pending)
        assertEquals(Engine.CLAUDE, free.summary!!.engine)
    }

    /** `PendingPickView.waitsForIdle`; spec: a pick for another engine waits until the chat is free and has nothing queued. */
    @Test
    fun aPendingPickForAnotherEngineThatDoesNotWaitOnABusyChatIsAViolation() {
        val pick = PendingPickView(engine = Engine.CLAUDE, model = "claude-large")
        val running = ChatState(
            chatId = "c",
            run = RunView(stage = RunStage.THINKING, runId = "r", startedAt = 1),
            selection = ModelSelection(engine = Engine.CODEX, pending = pick),
        )
        val queued = ChatState(chatId = "c", queued = listOf(QueuedItem("q1", "c", "Later")), selection = ModelSelection(engine = Engine.CODEX, pending = pick))
        fun ChatState.pickViolations() = chatViolations(this).filter { "pending pick" in it }
        assertEquals(1, running.pickViolations().size)
        assertEquals(1, queued.pickViolations().size)
        val waiting = pick.copy(waitsForIdle = true)
        assertEquals(emptyList<String>(), running.copy(selection = running.selection.copy(pending = waiting)).pickViolations())
        assertEquals(emptyList<String>(), queued.copy(selection = queued.selection.copy(pending = waiting)).pickViolations())
        // A pick for the chat's own engine, or on a free chat, is not this rule's business.
        assertEquals(emptyList<String>(), running.copy(selection = running.selection.copy(pending = pick.copy(engine = Engine.CODEX))).pickViolations())
        assertEquals(emptyList<String>(), queued.copy(queued = emptyList()).pickViolations())
        // The sample of a running chat with a queued turn and a pick for Claude keeps the rule.
        assertEquals(true, SampleChats.busy().single { it.chatId == "chat-working" }.selection.pending?.waitsForIdle)
    }

    private fun assertHeldByStop(chat: ChatState, vararg texts: String) {
        assertTrue(chat.queueHeld)
        assertEquals(QueueHoldReason.STOPPED, chat.queueHoldReason)
        assertEquals(texts.toList(), chat.queued.map { it.text })
        assertTrue(chat.queued.all { it.held })
    }
}
