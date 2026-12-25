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

import dev.androidagent.core.ToolResult
import dev.androidagent.node.conformance.FakeAgentEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** The result the fake was given for its last tool call, as JSON. */
internal fun FakeAgentEngine.lastToolResult(): Pair<ToolResult, JsonObject?> {
    val result = toolAnswers.last().second
    return result to runCatching { Json.parseToJsonElement(result.text).jsonObject }.getOrNull()
}

/** Run what is due now, then wait for the node to settle, without moving the clock: a question or panel keeps waiting. */
@OptIn(ExperimentalCoroutinesApi::class)
internal suspend fun TestScope.settle(h: LocalNodeHarness) {
    testScheduler.runCurrent()
    h.node.settled()
    testScheduler.runCurrent()
    h.node.settled()
}
