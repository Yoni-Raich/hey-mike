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
 * The chat list suite against [LocalMikeNode]. The tests that send a message need `Submit`
 * (task 10); until it is built they are skipped by name here, so the rest of the suite runs.
 * Task 16 removes [NEEDS_SUBMIT].
 */
class LocalChatListConformanceTest : ChatListConformance() {
    override fun harness(scope: TestScope): NodeHarness = LocalNodeHarness(scope, temp.root)

    @get:Rule
    val waitsForSubmit = TestRule { base, description ->
        if (description.methodName !in NEEDS_SUBMIT) {
            base
        } else {
            object : Statement() {
                override fun evaluate() = throw AssumptionViolatedException("Needs Submit, task 10.")
            }
        }
    }

    private companion object {
        val NEEDS_SUBMIT = setOf(
            "closing a blank chat removes it, closing a started chat keeps it",
            "rename shows at once and clears titlePending",
            "a finished run makes the chat unread, MarkSeen clears it, MarkUnread sets it",
            "delete is BUSY while the chat runs and works after",
            "a draft comes back with a new version",
        )
    }
}
