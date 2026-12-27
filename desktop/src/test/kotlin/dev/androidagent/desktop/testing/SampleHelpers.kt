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

package dev.androidagent.desktop.testing

import dev.androidagent.node.Engine
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.HelperView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes

/** Many subagents of the chat [SampleIds.HELPERS], in every state, for pictures and tests. */
object SampleHelpers {
    private const val MINUTE = 60_000L

    private val states = listOf(
        HelperStatus.RUNNING, HelperStatus.WAITING_FOR_USER, HelperStatus.QUEUED, HelperStatus.COMPLETED, HelperStatus.FAILED,
        HelperStatus.STARTING, HelperStatus.CANCELLED, HelperStatus.STOPPING, HelperStatus.UNKNOWN, HelperStatus.RUNNING,
    )
    private val titles = listOf(
        "Read plan A", "Compare the prices of the three plans and write a table with every fee, the roaming cost and the date each offer ends",
        "Check the bill", "\u05d4\u05e9\u05d5\u05d5\u05d0\u05ea \u05de\u05d7\u05d9\u05e8\u05d9\u05dd", "Run the unit tests",
    )

    /** The first [n]; `sub-1` runs, `sub-2` needs you, `sub-3` waits, `sub-4` is done, `sub-5` failed, and so on. */
    fun of(n: Int): List<HelperView> = List(n) { i ->
        val status = states[i % states.size]
        val ended = status in setOf(HelperStatus.COMPLETED, HelperStatus.FAILED, HelperStatus.CANCELLED, HelperStatus.UNKNOWN)
        val created = SampleNodes.NOW - (n - i) * MINUTE
        HelperView(
            id = "sub-${i + 1}", chatId = "chat-sub-${i + 1}", title = titles[i % titles.size],
            task = "Do part ${i + 1} of the comparison and report what you found", status = status,
            progress = when (status) {
                HelperStatus.RUNNING -> "Reading page ${i + 1} of 40"
                HelperStatus.WAITING_FOR_USER -> "Do you make calls abroad?"
                HelperStatus.FAILED -> "The page did not load"
                HelperStatus.UNKNOWN -> "The connection was lost. It may have finished."
                else -> null
            },
            result = if (status == HelperStatus.COMPLETED) "\u05ea\u05d5\u05db\u05e0\u05d9\u05ea \u05d1 \u05d4\u05db\u05d9 \u05d6\u05d5\u05dc\u05d4\nPlan B costs 39 a month for 200 GB." else null,
            model = if (i % 2 == 0) "codex-standard" else "claude-standard", effort = "high", active = !ended,
            parentChatId = SampleIds.HELPERS, engine = if (i % 2 == 0) Engine.CODEX else Engine.CLAUDE,
            createdAt = created, startedAt = created.takeIf { status != HelperStatus.QUEUED },
            endedAt = (created + 42_000).takeIf { ended && status != HelperStatus.UNKNOWN }, repeatable = ended,
        )
    }
}
