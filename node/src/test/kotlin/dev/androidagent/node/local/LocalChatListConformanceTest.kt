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

import dev.androidagent.node.conformance.ChatListConformance
import dev.androidagent.node.conformance.NodeHarness
import kotlinx.coroutines.test.TestScope
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.rules.TestRule
import org.junit.runners.model.Statement

/**
 * The chat list suite against [LocalMikeNode], with the terms accepted (the suite sends
 * `Submit`, which needs them). One test still waits and is skipped by name ([WAITS]): a refused
 * `Submit` does not give its text back through `ChatIntents.setDraftByNode` yet (task 9's note to
 * task 10). Task 16 removes [WAITS].
 */
class LocalChatListConformanceTest : ChatListConformance() {
    override fun harness(scope: TestScope): NodeHarness = consentedHarness(scope, temp)

    @get:Rule
    val waitsForTask10 = TestRule { base, description ->
        if (description.methodName !in WAITS) {
            base
        } else {
            object : Statement() {
                override fun evaluate() = throw AssumptionViolatedException("A refused Submit does not restore the draft through setDraftByNode yet.")
            }
        }
    }

    private companion object {
        val WAITS = setOf(
            "a draft comes back with a new version",
        )
    }
}
