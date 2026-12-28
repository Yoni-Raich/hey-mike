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

import dev.androidagent.core.EngineKind
import dev.androidagent.node.EffortOption
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.ModelView
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.ScriptedNode
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.TestScope

/**
 * The suites' [NodeHarness] for [ScriptedNode], the fake the UI is built on, so that the fake
 * keeps to the spec. [script] feeds the fake's `autoReply`, [stopConfirms] is its own switch,
 * and [quiet] runs the test's scheduler until it is idle. It cannot restart.
 *
 * The node starts READY with Codex and Claude ready and signed in, each with the two models a
 * [FakeAgentEngine] of that kind lists ([FakeAgentEngine.defaultModels]), so the suites see the
 * same choices on every node. [close] only cancels the fake's work scope; it needs no scheduler.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScriptedNodeHarness(private val test: TestScope) : NodeHarness {
    private val work = test.workScope()
    private val scripts = HashMap<String, ArrayDeque<ScriptedRun>>()

    override val node: ScriptedNode = ScriptedNode(
        initial = NodeState(phase = NodePhase.READY, engines = listOf(engine(Engine.CODEX), engine(Engine.CLAUDE))),
        clock = { test.testScheduler.currentTime },
        scope = work,
    ).also { node ->
        node.autoReply = { chatId, _ -> synchronized(scripts) { scripts[chatId]?.removeFirstOrNull() } ?: ScriptedRun.build { reply("ok") } }
    }

    override fun now(): Long = test.testScheduler.currentTime

    override fun advance(millis: Long) {
        test.testScheduler.advanceTimeBy(millis)
        test.testScheduler.runCurrent()
    }

    override fun script(chatId: String, run: ScriptedRun) {
        synchronized(scripts) { scripts.getOrPut(chatId) { ArrayDeque() }.addLast(run) }
    }

    override var stopConfirms: Boolean
        get() = node.stopConfirms
        set(value) {
            node.stopConfirms = value
        }

    override suspend fun quiet() {
        test.testScheduler.advanceUntilIdle()
    }

    override suspend fun restart(): Boolean = false

    override fun close() {
        work.cancel()
    }

    private companion object {
        fun engine(kind: Engine): EngineState {
            val models = FakeAgentEngine.defaultModels(EngineKind.valueOf(kind.name)).map { model ->
                ModelView(
                    id = model.id,
                    engine = kind,
                    displayName = model.displayName,
                    efforts = model.reasoningEfforts.map { EffortOption(it.value, it.description) },
                    defaultEffort = model.defaultReasoningEffort,
                    description = model.description,
                )
            }
            return EngineState(
                kind = kind,
                runtime = RuntimeView(stage = RuntimeStage.READY),
                signIn = SignIn.SignedIn("${kind.name.lowercase()}-test-account"),
                models = models,
            )
        }
    }
}
