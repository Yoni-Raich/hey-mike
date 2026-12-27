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

import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.ApprovalChoice
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.ChatState
import dev.androidagent.node.CheckStop
import dev.androidagent.node.Compact
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.ContinueInNewChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Delivery
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.EditAndRun
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Engine
import dev.androidagent.node.ForceStop
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MovePin
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.PinChat
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.RenameChat
import dev.androidagent.node.ResumeQueue
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.StopAll
import dev.androidagent.node.StopChat
import dev.androidagent.node.Submit
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.node.testkit.nodeViolations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.random.Random

/**
 * A walk of [STEPS] steps with a fixed [SEED] over five chats. Each step is one of forty-two intents,
 * valid or not for the moment, with the ids of what is there now (a card, a queued turn, a limit
 * option) or made-up ones, or time passing, or the engines starting or stopping to confirm stops.
 * Each turn's script is drawn from replies, approvals, questions, failures, limit stops and long
 * thinking. After every step the node is quiet and its states break no rule of the contract
 * (`nodeViolations`), and no `perform` threw. A failure names the seed and the step.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InvariantWalkTest {
    @get:Rule val temp = TemporaryFolder()

    private class Step(val name: String, val make: suspend (chatId: String, chat: ChatState) -> Intent?)

    @Test
    fun `500 steps of a random walk over five chats break no invariant`() = runTest {
        val h = consentedHarness(this, temp) as LocalNodeHarness
        val random = Random(SEED)
        var counter = 0
        fun id() = "walk-${counter++}"
        try {
            h.quiet()
            val engines = listOf(Engine.CODEX, Engine.CLAUDE, Engine.CODEX, Engine.CLAUDE, Engine.CODEX)
            val chats = engines.map { engine ->
                (h.node.perform(CreateChat(id(), engine)) as IntentResult.Accepted).value!!
            }

            fun script(chatId: String) {
                val resetsAt = (h.now() + random.nextLong(10 * 60_000, 2 * 3_600_000)) / 1_000 * 1_000
                val run = when (random.nextInt(8)) {
                    0 -> ScriptedRun.build { reply("Done") }
                    1 -> ScriptedRun.build { thinking(random.nextLong(10 * 60_000, 40 * 60_000)); reply("Thought it through", chunks = 5) }
                    2 -> ScriptedRun.build { approval("Run the tests", "gradle test"); reply("All green") }
                    3 -> ScriptedRun.build { question("Which month?", listOf("May", "June")); reply("June it is") }
                    4 -> ScriptedRun.build { thinking(5_000); fail("The engine gave up.") }
                    5 -> ScriptedRun.build { thinking(1_000); limitReached(resetsAt) }
                    6 -> ScriptedRun.build { step("Reading files", 2_000); thinking(20 * 60_000); reply("Long done") }
                    else -> ScriptedRun.build { thinking(30_000); reply("Half a minute") }
                }
                h.script(chatId, run)
            }

            val steps = listOf(
                Step("send") { c, _ -> script(c); Submit(id(), c, "Go on", Delivery.SEND) },
                Step("queue") { c, _ -> script(c); Submit(id(), c, "Then this", Delivery.QUEUE) },
                Step("steer") { c, _ -> Submit(id(), c, "Also this", Delivery.STEER) },
                Step("auto") { c, _ -> script(c); Submit(id(), c, "Whatever fits", Delivery.AUTO) },
                Step("typed answer") { c, _ -> Submit(id(), c, "yes", Delivery.AUTO) },
                Step("/plan") { c, _ -> Submit(id(), c, "/plan") },
                Step("/rename") { c, _ -> Submit(id(), c, "/rename Walked chat") },
                Step("/status") { c, _ -> Submit(id(), c, "/status") },
                Step("stop") { c, _ -> StopChat(id(), c) },
                Step("check stop") { c, _ -> CheckStop(id(), c) },
                Step("force stop") { c, _ -> ForceStop(id(), c) },
                Step("stop all") { _, _ -> StopAll(id()) },
                Step("cancel queued") { c, s -> CancelQueued(id(), c, s.queued.firstOrNull()?.id ?: "no-item") },
                Step("edit queued") { c, s -> EditQueued(id(), c, s.queued.lastOrNull()?.id ?: "no-item", "Edited") },
                Step("send queued now") { c, s -> script(c); SendQueuedNow(id(), c, s.queued.firstOrNull()?.id ?: "no-item") },
                Step("resume queue") { c, _ -> script(c); ResumeQueue(id(), c) },
                Step("allow") { c, s -> AnswerApproval(id(), c, s.run.approval?.id ?: "no-card", ApprovalChoice.ALLOW) },
                Step("deny") { c, s -> AnswerApproval(id(), c, s.run.approval?.id ?: "no-card", ApprovalChoice.DENY) },
                Step("answer") { c, s -> AnswerQuestion(id(), c, s.run.question?.id ?: "no-question", "June") },
                Step("skip question") { c, s -> AnswerQuestion(id(), c, s.run.question?.id ?: "no-question", null) },
                Step("pick same engine") { c, s -> PickModel(id(), c, s.selection.engine, null) },
                Step("pick other engine") { c, s ->
                    val other = if (s.selection.engine == Engine.CODEX) Engine.CLAUDE else Engine.CODEX
                    PickModel(id(), c, other, if (other == Engine.CLAUDE) "claude-small" else "codex-small")
                },
                Step("effort") { c, _ -> PickEffort(id(), c, listOf("low", "high", null, "no-such-effort")[random.nextInt(4)]) },
                Step("plan mode") { c, _ -> SetPlanMode(id(), c, random.nextBoolean()) },
                Step("permission") { c, _ -> SetPermission(id(), c, if (random.nextBoolean()) PermissionLevel.FULL else PermissionLevel.ASK) },
                Step("rename") { c, _ -> RenameChat(id(), c, if (random.nextBoolean()) "A title" else " ") },
                Step("pin") { c, _ -> PinChat(id(), c, random.nextBoolean()) },
                Step("move pin") { c, _ -> MovePin(id(), c, chats[random.nextInt(chats.size)].takeIf { it != c }) },
                Step("seen") { c, _ -> MarkSeen(id(), c) },
                Step("unread") { c, _ -> MarkUnread(id(), c) },
                Step("draft") { c, _ -> SaveDraft(id(), c, "Draft ${random.nextInt(100)}") },
                Step("compact") { c, _ -> Compact(id(), c) },
                Step("status note") { c, _ -> PostStatusNote(id(), c) },
                Step("continue at reset") { c, _ -> ContinueAtReset(id(), c) },
                Step("cancel limit wait") { c, _ -> CancelLimitWait(id(), c) },
                Step("continue after limit") { c, _ -> script(c); ContinueAfterLimit(id(), c) },
                Step("dismiss limit") { c, _ -> DismissLimit(id(), c) },
                Step("switch after limit") { c, s ->
                    script(c)
                    SwitchAfterLimit(id(), c, s.limit?.options?.firstOrNull()?.target ?: SwitchTarget(Engine.CLAUDE, "no-account"))
                },
                Step("limit plan") { c, s -> SaveLimitPlan(id(), c, LimitPlanView(random.nextBoolean(), s.limit?.options.orEmpty().map { it.target }.take(1))) },
                Step("edit and run") { c, s ->
                    script(c)
                    EditAndRun(id(), c, s.messages.filter { it.role == MessageRole.USER }.randomOrNull(random)?.id ?: "no-message", "Another way")
                },
                Step("continue in a new chat") { c, s -> ContinueInNewChat(id(), c, s.messages.randomOrNull(random)?.id ?: "no-message") },
                Step("another chat's card") { c, _ ->
                    val other = chats.filter { it != c }.map { it to h.node.chat(it).first() }.firstOrNull { it.second.run.approval != null }
                    AnswerApproval(id(), c, other?.second?.run?.approval?.id ?: "no-card", ApprovalChoice.ALLOW)
                },
            )
            assertEquals(42, steps.size)

            for (step in 1..STEPS) {
                val chatId = chats[random.nextInt(chats.size)]
                val roll = random.nextInt(100)
                val what: String = when {
                    roll < 12 -> {
                        val millis = listOf(500L, 5_000L, 60_000L, 4 * 60_000L, 20 * 60_000L)[random.nextInt(5)]
                        h.advance(millis)
                        "time passes $millis ms"
                    }
                    roll < 15 -> {
                        h.stopConfirms = !h.stopConfirms
                        "engines confirm stops: ${h.stopConfirms}"
                    }
                    else -> {
                        // A third of the intents start or add a turn, so chats are often busy, waiting or stopped.
                        val pick = if (roll < 40) steps[random.nextInt(4).let { if (it == 2) 0 else it }] else steps[random.nextInt(steps.size)]
                        val chat = h.node.chat(chatId).first()
                        val intent = pick.make(chatId, chat) ?: continue
                        val result = try {
                            h.node.perform(intent)
                        } catch (e: Throwable) {
                            throw AssertionError("seed $SEED, step $step: ${pick.name} on $chatId threw: $intent", e)
                        }
                        "${pick.name} on $chatId: $intent -> $result"
                    }
                }
                try {
                    h.quiet()
                    val states = (h.node.state.value.chats.map { it.id } + chats).distinct().map { h.node.chat(it).first() }
                    val violations = nodeViolations(h.node.state.value, states)
                    if (violations.isNotEmpty()) throw AssertionError("seed $SEED, step $step ($what): $violations")
                } catch (e: AssertionError) {
                    throw e
                } catch (e: Throwable) {
                    throw AssertionError("seed $SEED, step $step ($what): the node did not settle", e)
                }
            }
        } finally {
            h.close()
        }
    }

    private companion object {
        const val SEED = 20261209L
        const val STEPS = 500
    }
}
