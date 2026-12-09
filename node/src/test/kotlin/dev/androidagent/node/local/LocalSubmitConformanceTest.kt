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
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.conformance.NodeHarness
import dev.androidagent.node.conformance.SubmitConformance
import kotlinx.coroutines.test.TestScope
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement
import java.io.File

/**
 * The submit suite against [LocalMikeNode] (task 10).
 *
 * The suite also sends intents of the groups other tasks fill at the same time. Until they are
 * merged, those answer `Refused(UNSUPPORTED, "Not built yet.")`, and two things stand in:
 * - [StandIns] does what the suite needs of five of them to set a chat up (`CreateChat`,
 *   `SaveDraft`, `SetPlanMode`, and `PickModel`/`PickEffort` for the chat's own engine), through
 *   the store, only while the node itself answers them "Not built yet.". Once their tasks are
 *   merged the node answers them and the stand-ins do nothing.
 * - [notBuiltYet] reports a test that still fails on an intent the node answers "Not built yet."
 *   as skipped, not passed. Since task 11 (`StopChat`, `Compact`) no test of this suite does.
 *
 * The terms are accepted in the node's settings file before it starts, as `AcceptConsent`
 * (task 14) would leave them: the suite never sends it.
 */
class LocalSubmitConformanceTest : SubmitConformance() {
    @get:Rule val notBuiltYet = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (e: AssertionError) {
                    if (e.message?.contains(NOT_BUILT) == true) throw AssumptionViolatedException("Needs an intent of another task: ${e.message}")
                    throw e
                }
            }
        }
    }

    override fun harness(scope: TestScope): NodeHarness {
        val root = temp.newFolder("צומת של מייק")
        val data = File(root, "צומת data").apply { mkdirs() }
        File(data, "settings.json").writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
        return StandInHarness(LocalNodeHarness(scope, root))
    }

    private class StandInHarness(private val inner: LocalNodeHarness) : NodeHarness by inner {
        override val node: LocalNode get() = StandIns(inner)
    }

    /** The node of [h], with stand-ins for the setup intents other tasks build. */
    private class StandIns(private val h: LocalNodeHarness) : LocalNode by h.node {
        override suspend fun perform(intent: Intent): IntentResult {
            val result = h.node.perform(intent)
            if (result !is IntentResult.Refused || result.code != RefusalCode.UNSUPPORTED || result.message != NOT_BUILT) return result
            return standIn(intent) ?: result
        }

        private suspend fun standIn(intent: Intent): IntentResult? {
            val sessions = h.platform.sessions
            when (intent) {
                is CreateChat -> {
                    val chat = sessions.createSession(intent.engine?.toKind() ?: EngineKind.CODEX)
                    h.advance(0)
                    return IntentResult.Accepted(intent.id, chat.id)
                }
                is SaveDraft -> h.node.core.chatIntents.drafts.value.let { drafts ->
                    val old = drafts[intent.chatId] ?: Draft()
                    h.node.core.chatIntents.drafts.value = drafts + (intent.chatId to old.copy(text = intent.text))
                }
                is SetPlanMode -> h.platform.meta.update(intent.chatId) { it.copy(planMode = intent.on) }
                is PickModel -> {
                    val session = sessions.getSession(intent.chatId) ?: return null
                    if (intent.engine.toKind() != session.engine) return null
                    sessions.setModelChoice(intent.chatId, intent.model, session.reasoningEffort)
                }
                is PickEffort -> {
                    val session = sessions.getSession(intent.chatId) ?: return null
                    sessions.setModelChoice(intent.chatId, session.model, intent.effort)
                }
                else -> return null
            }
            // What is due now runs, so the change shows; time does not move.
            h.advance(0)
            return IntentResult.Accepted(intent.id)
        }
    }
}
