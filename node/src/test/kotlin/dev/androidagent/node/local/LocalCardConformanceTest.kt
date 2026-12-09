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

import dev.androidagent.node.conformance.CardConformance
import dev.androidagent.node.conformance.NodeHarness
import kotlinx.coroutines.test.TestScope
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

/**
 * The card suite against [LocalMikeNode] (task 11).
 *
 * One test waits for a decision, and is reported skipped by name ([WAITS_FOR_CORE]): core's
 * `AgentCoordinator.askUser` appends the answer to an `ask_user` question as a user message,
 * whatever gave the answer, while the contract (`Submit`: "no message is added") and this suite
 * say typed text that answers a question adds none. The node cannot tell that message from one
 * the user sent without a change to core, which task 11 may not make.
 */
class LocalCardConformanceTest : CardConformance() {
    @get:Rule val notBuiltYet = waitsForOtherTasks()

    @get:Rule val waitsForCore = TestRule { base, description ->
        if (description.methodName !in WAITS_FOR_CORE) {
            base
        } else {
            object : Statement() {
                override fun evaluate() = throw AssumptionViolatedException("Core adds the answer to a question as a user message; see the class KDoc.")
            }
        }
    }

    override fun harness(scope: TestScope): NodeHarness = consentedHarness(scope, temp)

    private companion object {
        val WAITS_FOR_CORE = setOf(
            "a question shows NEEDS_ANSWER, composer answersRequest is true, and typed text answers it",
        )
    }
}
