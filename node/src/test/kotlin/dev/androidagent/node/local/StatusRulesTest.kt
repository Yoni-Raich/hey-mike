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

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitReached
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.QueueHold
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.SavedResult
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.QueueHoldReason
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.inProgress
import dev.androidagent.node.needsYou
import dev.androidagent.node.testkit.chatViolations
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusRulesTest {
    private val idle = chatFacts()

    private fun status(facts: ChatFacts, helperNeeds: ChatStatus? = null): ChatStatus = statusOf(facts, helperNeeds).status

    @Test
    fun `the own status of a starting, working or stopping run`() {
        assertEquals(ChatStatus.STARTING, status(idle.copy(run = live(RunPhase.STARTING))))
        for (phase in listOf(RunPhase.THINKING, RunPhase.TOOL, RunPhase.CONTROLLING)) assertEquals(ChatStatus.WORKING, status(idle.copy(run = live(phase))))
        assertEquals(ChatStatus.STOPPING, status(idle.copy(run = live(RunPhase.STOPPING))))
        assertEquals(ChatStatus.STOPPING, status(idle.copy(run = live(RunPhase.STOPPING, stopConfirmed = true))))
        assertEquals(ChatStatus.STOP_UNCONFIRMED, status(idle.copy(run = live(RunPhase.STOPPING, stopConfirmed = false))))
        // A live run outranks a limit stop and an earlier result.
        assertEquals(ChatStatus.WORKING, status(idle.copy(run = live(RunPhase.THINKING), limit = limitStop(), outcome = failed())))
    }

    @Test
    fun `the own status of a limit stop`() {
        assertEquals(ChatStatus.LIMIT_REACHED, status(idle.copy(limit = limitStop())))
        assertEquals(ChatStatus.LIMIT_REACHED, status(idle.copy(limit = limitStop(LimitPhase.SWITCHING))))
        assertEquals(ChatStatus.LIMIT_REACHED, status(idle.copy(limit = limitStop(LimitPhase.CONTINUING))))
        assertEquals(ChatStatus.WAITING_FOR_RESET, status(idle.copy(limit = limitStop(LimitPhase.WAITING))))
        // A limit stop outranks the result of the run it ended.
        assertEquals(ChatStatus.LIMIT_REACHED, status(idle.copy(limit = limitStop(), outcome = failed())))
    }

    @Test
    fun `the own status of a result`() {
        assertEquals(ChatStatus.IDLE, status(idle))
        assertEquals(ChatStatus.DONE, status(idle.copy(outcome = completed())))
        assertEquals(ChatStatus.STOPPED, status(idle.copy(outcome = stopped())))
        val uncertain = RunState(phase = RunPhase.IDLE, runId = "run-1", outcomeUnknown = true)
        assertEquals(ChatStatus.STOPPED, status(idle.copy(outcome = uncertain)))
        assertEquals(ChatStatus.STOPPED, status(idle.copy(outcome = RunState(phase = RunPhase.IDLE, runId = "run-1", stopped = true, stopConfirmed = false))))
        assertEquals(ChatStatus.FAILED, status(idle.copy(outcome = failed())))
        // A run that never ran has no result.
        assertEquals(ChatStatus.IDLE, status(idle.copy(run = RunState())))
        // With no run since start-up the saved result speaks.
        assertEquals(ChatStatus.DONE, status(idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.COMPLETED, 700)))))
        assertEquals(ChatStatus.STOPPED, status(idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.UNKNOWN, 700, failure = "Mike closed while this ran.")))))
        // A run seen since start-up outranks the saved one.
        assertEquals(ChatStatus.DONE, status(idle.copy(outcome = completed(), meta = ChatMeta(lastResult = SavedResult(RunOutcome.STOPPED, 700)))))
    }

    @Test
    fun `a failed run shows FAILED at stage ERROR and IDLE after`() {
        assertEquals(ChatStatus.FAILED, status(idle.copy(outcome = failed())))
        assertEquals(ChatStatus.FAILED, status(idle.copy(run = failed())))
        // A run that a usage limit ended is FAILED at stage IDLE: once its stop is gone the chat is IDLE.
        val limited = failed("You've hit your usage limit.").copy(limit = LimitReached(resetsAt = 9, engine = EngineKind.CODEX))
        assertEquals(ChatStatus.LIMIT_REACHED, status(idle.copy(outcome = limited, limit = limitStop())))
        assertEquals(ChatStatus.IDLE, status(idle.copy(outcome = limited)))
        val view = runViewOf(idle.copy(outcome = limited), null)
        assertEquals(RunStage.IDLE, view.stage)
        assertEquals(RunResult.FAILED, view.result)
        // After a restart the failure is saved but no run is at ERROR: IDLE.
        val restarted = idle.copy(meta = ChatMeta(lastResult = SavedResult(RunOutcome.FAILED, 700, "run-1", "The engine failed.")))
        assertEquals(ChatStatus.IDLE, status(restarted))
        assertEquals(RunResult.FAILED, runViewOf(restarted, null).result)
        assertEquals(RunStage.IDLE, runViewOf(restarted, null).stage)
    }

    @Test
    fun `for each pair of statuses that can apply together, the earlier in ChatStatus wins`() {
        // The chat's own status, with how to make it and whether its run is live and takes cards.
        val owns: List<Triple<ChatStatus, ChatFacts, Boolean>> = listOf(
            Triple(ChatStatus.STARTING, idle.copy(run = live(RunPhase.STARTING)), true),
            Triple(ChatStatus.WORKING, idle.copy(run = live(RunPhase.THINKING)), true),
            Triple(ChatStatus.STOPPING, idle.copy(run = live(RunPhase.STOPPING)), false),
            Triple(ChatStatus.STOP_UNCONFIRMED, idle.copy(run = live(RunPhase.STOPPING, stopConfirmed = false)), false),
            Triple(ChatStatus.LIMIT_REACHED, idle.copy(limit = limitStop()), false),
            Triple(ChatStatus.WAITING_FOR_RESET, idle.copy(limit = limitStop(LimitPhase.WAITING)), false),
            Triple(ChatStatus.FAILED, idle.copy(outcome = failed()), false),
            Triple(ChatStatus.DONE, idle.copy(outcome = completed()), false),
            Triple(ChatStatus.STOPPED, idle.copy(outcome = stopped()), false),
            Triple(ChatStatus.IDLE, idle, false),
        )
        val cards = listOf(
            null to Cards(),
            ChatStatus.NEEDS_APPROVAL to Cards(approval = APPROVAL),
            ChatStatus.NEEDS_ANSWER to Cards(question = QUESTION),
            ChatStatus.NEEDS_PANEL to Cards(panel = PANEL),
        )
        val helperNeeds = listOf(null, ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL)
        val pairs = mutableSetOf<Pair<ChatStatus, ChatStatus>>()
        for ((own, base, takesCards) in owns) for ((card, cardFacts) in cards) for (held in listOf(false, true)) for (need in helperNeeds) {
            val live = base.run?.active == true
            val facts = base.copy(
                cards = cardFacts,
                queued = if (held) listOf(turn("t1")) else emptyList(),
                hold = QueueHold.STOPPED.takeIf { held },
                helpers = if (need != null) listOf(helper(HelperStatus.WAITING_FOR_USER)) else emptyList(),
            )
            // A held queue with turns shows, live run or not (a stop holds from the moment it is accepted).
            val chatOwn = listOfNotNull(own, card.takeIf { takesCards }, ChatStatus.QUEUE_HELD.takeIf { held })
            val applies = chatOwn + listOfNotNull(need)
            val expected = applies.minBy { it.ordinal }
            val shown = statusOf(facts, need)
            val what = "own $own, card $card, held $held, helper $need"
            assertEquals(what, expected, shown.status)
            // A tie between the chat's own need and a helper's is the chat's.
            assertEquals(what, need != null && need.ordinal < chatOwn.minOf { it.ordinal }, shown.fromHelper)
            assertTrue("$what: ${chatViolations(chatStateOf(facts, need))}", chatViolations(chatStateOf(facts, need)).isEmpty())
            for (a in applies) for (b in applies) if (a != b) pairs += a to b
        }
        // Every status that can stand beside another was met beside it at least once.
        val met = pairs.flatMap { listOf(it.first, it.second) }.toSet()
        assertEquals(ChatStatus.entries.toSet() - ChatStatus.UNKNOWN, met)
    }

    @Test
    fun `a helper's approval shows on its parent with fromHelper, and the parent's own approval wins a tie`() {
        val parent = idle.copy(run = live(RunPhase.THINKING), helpers = listOf(helper(HelperStatus.WAITING_FOR_USER)))
        val fromHelper = statusOf(parent, ChatStatus.NEEDS_APPROVAL)
        assertEquals(ShownStatus(ChatStatus.NEEDS_APPROVAL, fromHelper = true), fromHelper)
        val summary = summaryOf(parent, fromHelper, TitleView.of(parent.session))
        assertTrue(summary.fromHelper)
        assertEquals("Which file?", summary.statusDetail)
        assertTrue(chatViolations(chatStateOf(parent, ChatStatus.NEEDS_APPROVAL)).isEmpty())

        val own = parent.copy(cards = Cards(approval = APPROVAL))
        assertEquals(ShownStatus(ChatStatus.NEEDS_APPROVAL, fromHelper = false), statusOf(own, ChatStatus.NEEDS_APPROVAL))
        assertEquals("ls", summaryOf(own, statusOf(own, ChatStatus.NEEDS_APPROVAL), TitleView.of(own.session)).statusDetail)

        // No helper waits for the user: what the caller says of helpers is not shown.
        assertEquals(ShownStatus(ChatStatus.WORKING, fromHelper = false), statusOf(idle.copy(run = live(RunPhase.THINKING)), ChatStatus.NEEDS_APPROVAL))
        // A helper that waits, whose need the caller does not know, asks for an answer.
        assertEquals(ShownStatus(ChatStatus.NEEDS_ANSWER, fromHelper = true), statusOf(parent, null))
    }

    @Test
    fun `a held queue shows QUEUE_HELD when the queue is not empty, from the moment of the stop`() {
        val held = idle.copy(queued = listOf(turn("t1")), hold = QueueHold.RESTARTED)
        assertEquals(ChatStatus.QUEUE_HELD, status(held))
        assertEquals(QueueHoldReason.RESTARTED, queueHoldOf(held))
        // A hold with no turn behind it is not shown.
        assertEquals(ChatStatus.IDLE, status(held.copy(queued = emptyList())))
        assertNull(queueHoldOf(held.copy(queued = emptyList())))

        // As the fake and the conformance suite say: a stop holds the turns from the moment it is
        // accepted, so a stopping chat already shows them held, and QUEUE_HELD wins over STOPPING.
        val stopping = held.copy(run = live(RunPhase.STOPPING), hold = QueueHold.STOPPED)
        assertEquals(ChatStatus.QUEUE_HELD, status(stopping))
        assertEquals(QueueHoldReason.STOPPED, queueHoldOf(stopping))
        val state = chatStateOf(stopping)
        assertTrue(state.queueHeld)
        assertTrue(state.queued.all { it.held })
        // An unconfirmed stop needs the user more than a held queue does.
        assertEquals(ChatStatus.STOP_UNCONFIRMED, status(held.copy(run = live(RunPhase.STOPPING, stopConfirmed = false), hold = QueueHold.STOPPED)))
        // A held chat that sent a new turn shows its hold while that turn runs, and after.
        assertEquals(ChatStatus.QUEUE_HELD, status(held.copy(run = live(RunPhase.THINKING))))
        assertEquals(ChatStatus.QUEUE_HELD, status(held.copy(outcome = completed())))
        assertEquals(QueueHoldReason.STOPPED, queueHoldOf(held.copy(hold = QueueHold.STOPPED, outcome = stopped())))
    }

    @Test
    fun `needsYou and inProgress agree with the contract's own functions for every status`() {
        for (status in ChatStatus.entries) for (unread in listOf(false, true)) {
            val facts = idle.copy(meta = ChatMeta(markedUnread = unread))
            val summary = summaryOf(facts, ShownStatus(status, fromHelper = false), TitleView.of(facts.session))
            assertEquals(status, summary.status)
            assertEquals(unread, summary.unread)
            assertEquals("$status unread $unread", status.needsYou(unread), summary.needsYou)
            assertEquals("$status", status.inProgress, summary.inProgress)
        }
    }

    @Test
    fun `unread is the mark or a result newer than seen`() {
        fun unread(meta: ChatMeta) = summaryOf(idle.copy(meta = meta), statusOf(idle, null), TitleView.of(idle.session)).unread
        assertFalse(unread(ChatMeta()))
        assertTrue(unread(ChatMeta(markedUnread = true, seenUntil = 900)))
        assertTrue(unread(ChatMeta(lastResult = SavedResult(RunOutcome.COMPLETED, 800), seenUntil = 700)))
        assertFalse(unread(ChatMeta(lastResult = SavedResult(RunOutcome.COMPLETED, 800), seenUntil = 800)))
    }
}
