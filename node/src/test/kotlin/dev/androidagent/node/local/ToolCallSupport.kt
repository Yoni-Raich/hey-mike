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

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.ToolResult
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** What a scripted question starts with when it stands for a call of another tool. */
private const val TOOL_CALL = "tool-call:"

/**
 * The turn calls the tool [name] with [arguments] and waits for its result, as it waits for an
 * answer to a question. Needs a [ToolCallingEngine] between the fake and the node.
 */
internal fun ScriptedRun.Builder.tool(name: String, arguments: JsonObject) = question("$TOOL_CALL$name\n$arguments")

/**
 * The fake engine, with each `ask_user` call that [tool] wrote turned into a call of the tool it
 * names, under the same request id. The fake waits for the tool's result as for an answer, so a
 * turn stays open while the node works on the call, and goes on when it is answered.
 */
internal class ToolCallingEngine(private val inner: FakeAgentEngine) : AgentEngine by inner {
    override val events: Flow<EngineEvent> = inner.events.map { event ->
        val question = (event as? EngineEvent.ToolCall)?.takeIf { it.name == "ask_user" }?.arguments?.get("question")?.jsonPrimitive?.contentOrNull
        if (question == null || !question.startsWith(TOOL_CALL)) return@map event
        val body = question.removePrefix(TOOL_CALL)
        (event as EngineEvent.ToolCall).copy(name = body.substringBefore('\n'), arguments = Json.parseToJsonElement(body.substringAfter('\n')).jsonObject)
    }
}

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
