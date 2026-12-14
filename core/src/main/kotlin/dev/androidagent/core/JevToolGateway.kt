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

package dev.androidagent.core

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.File

/**
 * `jev`: Jev, TypeSafe's fast judgment model, as one of Mike's tools.
 *
 *  - `ask`: one request of typed judgments (choice, noul, score) over any
 *    state. Mike uses it inside a normal turn.
 *  - `run`: a [JevLoop] Mike configures for the task — what to watch, what to
 *    ask, rules, delay, limits — on the phone's screen (`source: screen`) or
 *    the internal browser's page (`source: browser`, forwarded to the browser
 *    tool, which owns that page). One approval covers the run.
 *
 * The key is read from `typesafe.key` in the chat's folder, or in [keyHome].
 * It is never an argument and never appears in a result.
 */
class JevToolGateway(
    /** The composite. Resolved per call, never captured. */
    private val router: () -> DeviceToolGateway,
    /** Asks the user before a screen loop starts. The default refuses. */
    private val confirm: suspend (WorkflowConfirmation) -> WorkflowConfirmationOutcome = { WorkflowConfirmationOutcome.UNAVAILABLE },
    /** A second place for the key, shared by every chat. */
    private val keyHome: File? = null,
    /** Tests replace the network. */
    private val client: (String) -> JevAsk = { JevClient.http(it) },
) : DeviceToolGateway {

    @Volatile private var revoked = true
    @Volatile private var workspace: File? = null

    override val definitions: List<ToolDefinition> = listOf(DEFINITION)

    override fun beginRun(runId: String, workspace: File) {
        this.workspace = workspace
        revoked = false
    }

    override fun revoke() { revoked = true }

    override fun needsControl(name: String): Boolean = false

    override fun needsControl(name: String, arguments: JsonObject): Boolean =
        arguments.s("mode") == "run" && arguments.s("source") != "browser"

    override fun deviceBackendLive(): Boolean = false

    override fun statusLine(): String? = null

    override suspend fun cancel() {}

    override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
        if (revoked) throw IllegalStateException("Run stopped. Jev did nothing.")
        if (name != TOOL) throw ToolNotServiceable("jev_unsupported", "The Jev gateway does not implement \"$name\".")
        return try {
            when (arguments.s("mode")) {
                "ask" -> ask(arguments)
                "run" -> run(arguments)
                else -> fail("bad_mode", "mode must be ask or run.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (bad: JevSpecException) {
            fail("bad_spec", bad.message.orEmpty() + " Nothing ran.")
        } catch (failure: JevFailure) {
            fail("jev_failed", failure.message.orEmpty())
        }
    }

    private fun key(): String? = JevClient.key(workspace, keyHome)

    private fun noKey() = fail(
        "no_jev_key",
        "Jev needs a TypeSafe API key in ${JevClient.KEY_FILE} in this chat's folder" +
            (keyHome?.let { " or in ${it.absolutePath}" } ?: "") + ". Ask the user to put it there; never pass a key in an argument.",
    )

    private suspend fun ask(arguments: JsonObject): ToolResult {
        val key = key() ?: return noKey()
        val state = arguments["state"] ?: return fail("bad_ask", "ask needs state: the text or JSON the questions are about.")
        val questions = arguments["questions"] as? JsonObject ?: return fail("bad_ask", "ask needs questions: name to {type, instructions, criteria}.")
        if (questions.isEmpty() || questions.size > 32) return fail("bad_ask", "ask takes 1-32 questions.")
        val model = arguments.s("model") ?: JevClient.DEFAULT_MODEL
        val reply = client(key).ask(model, state, questions)
        val body = buildJsonObject {
            put("ok", true)
            put("ms", reply.ms)
            reply.model?.let { put("model", it) }
            put("answers", buildJsonObject { reply.answers.forEach { (k, a) -> put(k, a.toJson()) } })
        }
        return ToolResult(body.toString())
    }

    private suspend fun run(arguments: JsonObject): ToolResult {
        val specJson = arguments["spec"] as? JsonObject ?: return fail("bad_spec", "run needs spec. Read the jev skill for its shape.")
        if (arguments.s("source") == "browser") {
            // The browser tool owns its page, its approval and its taps.
            return router().invoke("browser", buildJsonObject {
                put("operation", "jev")
                put("spec", specJson)
                arguments["show"]?.let { put("show", it) }
            })
        }
        if (arguments.s("source") != null && arguments.s("source") != "screen") return fail("bad_source", "source must be screen or browser.")
        val key = key() ?: return noKey()
        val spec = JevLoopSpec.parse(specJson)
        val surface = JevScreenSurface({ tool, args -> router().invoke(tool, args) }, spec.watch)
        // Learn which app the loop is about before asking, so the approval names it.
        surface.next(null, 1_500)
        val app = surface.packageName ?: return fail("no_screen", "The screen could not be read. Is the accessibility service on?")
        val minutes = "%.1f".format(spec.durationMs / 60_000.0)
        val delay = spec.delay.let { d -> if (d.none) "no delay" else "a ${d.minMs}-${d.maxMs + d.uncertainExtraMs} ms delay" }
        val outcome = confirm(
            WorkflowConfirmation(
                workflowId = "jev",
                stepId = "loop",
                action = "run",
                summary = "Let Mike work in $app by itself for up to $minutes minutes, up to ${spec.maxActions} actions? " +
                    "Each time the screen changes, its text goes to TypeSafe (Jev), and Mike ${spec.describeActions()}, with $delay.",
                packageName = app,
            ),
        )
        if (outcome != WorkflowConfirmationOutcome.ALLOWED) {
            return fail("approval_denied", "The user did not approve the Jev loop ($outcome). Nothing was done.")
        }
        val report = JevLoop(surface, client(key), isRevoked = { revoked }).run(spec)
        return ToolResult(JevLoop.render(report))
    }

    private fun fail(type: String, message: String) = ToolResult(
        buildJsonObject {
            put("ok", false)
            put("errorType", type)
            put("message", message)
        }.toString(),
        success = false,
    )

    private fun JsonObject.s(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        const val TOOL = "jev"

        private const val DESCRIPTION =
            "Jev: a fast judgment model (TypeSafe System One). It returns typed answers with probabilities, not text, " +
                "in a fraction of a second. mode=ask: one request - state (text or JSON) and questions {name: {type: " +
                "choice|noul|score, instructions, criteria}}; choice criteria is {option: description|null}, score criteria " +
                "is an array of 2-10 levels, noul (yes/no) needs none. Use it for classify, route, rank, verify or pick " +
                "inside your turn. mode=run: a loop that runs by itself without a model turn per step - it watches the " +
                "phone's screen (source=screen, any app, through accessibility) or the internal browser page (source=browser), " +
                "asks Jev each time something new appears, and acts by your rules: tap the chosen candidate, tap, type, key, " +
                "note or stop, with minConfidence, a random human-like delay (cancelled if the screen changes), and limits. " +
                "Use run when the screen changes faster than your turns or the task repeats many times. The spec's full shape " +
                "and examples are in the jev skill; read it before the first run. Needs typesafe.key in the chat folder and, " +
                "for run, one user approval. Screen text goes to TypeSafe."

        val DEFINITION = ToolDefinition(
            TOOL,
            DESCRIPTION,
            buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("mode", buildJsonObject { put("type", "string"); put("enum", buildJsonArray { add(JsonPrimitive("ask")); add(JsonPrimitive("run")) }) })
                    put("model", buildJsonObject { put("type", "string"); put("description", "Default jev-latest.") })
                    put("state", buildJsonObject { put("description", "ask: what the questions are about, a string or JSON.") })
                    put("questions", buildJsonObject { put("type", "object"); put("description", "ask: name to {type, instructions, criteria}.") })
                    put("source", buildJsonObject { put("type", "string"); put("enum", buildJsonArray { add(JsonPrimitive("screen")); add(JsonPrimitive("browser")) }) })
                    put("spec", buildJsonObject { put("type", "object"); put("description", "run: {watch, ask, rules, minConfidence, delay, durationMs, maxActions, ...}. See the jev skill.") })
                    put("show", buildJsonObject { put("type", "boolean"); put("description", "browser run: show the page to the user (default true).") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("mode")) })
            },
        )
    }
}
