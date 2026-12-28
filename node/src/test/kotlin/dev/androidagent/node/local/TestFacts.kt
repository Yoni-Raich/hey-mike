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
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitStop
import dev.androidagent.core.LimitTarget
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.ApprovalKind
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.LimitView
import dev.androidagent.node.PanelCard
import dev.androidagent.node.QuestionCard

// Facts of one chat for the tests of the rules, and the chat a node would build from them.

internal const val NODE_ID = "node-1"

internal fun chatFacts(id: String = "c1", updatedAt: Long = 1_000, engine: EngineKind = EngineKind.CODEX): ChatFacts = ChatFacts(
    session = ChatSession(id, "Chat $id", createdAt = 500, updatedAt = updatedAt, engine = engine, hasMessages = false),
    meta = ChatMeta(),
    run = null,
    outcome = null,
    queued = emptyList(),
    hold = null,
    limit = null,
    helpers = emptyList(),
    engineReady = true,
    engineCanSteer = true,
    engineCanPlan = true,
    engineCanCompact = true,
    staged = 0,
    compactingSince = null,
    loading = false,
    folderMissing = false,
    hasMessages = false,
    cards = Cards(),
    statusSince = 100,
    homeNodeId = NODE_ID,
)

/** A live run of [phase], started at [startedAt]. */
internal fun live(phase: RunPhase, startedAt: Long = 200, stopConfirmed: Boolean? = null, tool: String? = null): RunState =
    RunState(phase = phase, sessionId = "c1", status = "Working", runId = "run-1", startedAt = startedAt, stopConfirmed = stopConfirmed, toolName = tool)

internal fun completed(runId: String = "run-1"): RunState = RunState(phase = RunPhase.IDLE, status = "Done", runId = runId)

internal fun stopped(): RunState = RunState(phase = RunPhase.IDLE, status = "Stopped", runId = "run-1", stopped = true, stopConfirmed = true)

internal fun failed(status: String = "The engine stopped answering."): RunState = RunState(phase = RunPhase.ERROR, status = status, runId = "run-1")

internal fun turn(id: String, chatId: String = "c1"): QueuedTurn = QueuedTurn(id = id, sessionId = chatId, prompt = "Do $id")

internal fun limitStop(phase: LimitPhase = LimitPhase.STOPPED, chatId: String = "c1"): LimitStop =
    LimitStop(chatId, LimitTarget(EngineKind.CODEX), resetsAt = 9_000, stoppedAt = 800, phase = phase, continueAt = 9_500L.takeIf { phase == LimitPhase.WAITING })

internal fun helper(status: String, chatId: String? = "h1", parent: String = "c1"): SessionAgentTask = SessionAgentTask(
    id = "task-$chatId", requestId = "req", parentSessionId = parent, title = "Helper", task = "Look", engine = EngineKind.CODEX,
    sessionId = chatId, createdAt = 1, status = status, question = "Which file?".takeIf { status == "waiting_for_user" },
)

internal val APPROVAL = ApprovalCard("a1", ApprovalKind.COMMAND, "Run this on the computer?", "Command: ls", command = "ls", waitingSince = 300)
internal val QUESTION = QuestionCard("q1", "Which one?", listOf("a", "b"))
internal val PANEL = PanelCard("p1", "Pick a colour", "Red or blue")

/** The chat as a node puts it together from [facts]: what task 8 does, with the rules of this task. */
internal fun chatStateOf(facts: ChatFacts, helperNeeds: ChatStatus? = null, limitFailure: String? = null): ChatState {
    val shown = statusOf(facts, helperNeeds)
    val hold = queueHoldOf(facts)
    return ChatState(
        chatId = facts.session.id,
        loading = facts.loading,
        summary = summaryOf(facts, shown, TitleView.of(facts.session)),
        run = runViewOf(facts, limitFailure),
        composer = composerOf(facts),
        queued = facts.queued.map { it.toItem(held = hold != null) { null } },
        queueHeld = hold != null,
        queueHoldReason = hold,
        compactingSince = facts.compactingSince,
        helpers = facts.helpers.map { it.toView() },
        limit = facts.limit?.let { LimitView(stop = it.toView()) },
        engineThreadId = facts.session.engineThreadId,
    )
}
