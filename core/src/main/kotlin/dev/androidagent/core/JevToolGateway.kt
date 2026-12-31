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
 * Only Settings can supply an active credential.
 * It is never an argument and never appears in a result.
 */
class JevToolGateway(
    /** The composite. Resolved per call, never captured. */
    private val router: () -> DeviceToolGateway,
    /** Asks the user before a screen loop starts. The default refuses. */
    private val confirm: suspend (WorkflowConfirmation) -> WorkflowConfirmationOutcome = { WorkflowConfirmationOutcome.UNAVAILABLE },
    private val credential: () -> JevCredential? = { null },
    /** Tests replace the network. */
    private val client: (String) -> JevAsk = { JevClient.http(it) },
    /** Optional fast JPEG frame capture for Experiment A vision `box` fallback. */
    private val fastCapture: (suspend () -> FastScreenFrame?)? = null,
    /** Optional event-driven wake-up on Android AccessibilityEvent. */
    private val awaitScreenChange: (suspend (Long) -> Boolean)? = null,
    /** Optional visual target highlight on the floating overlay. */
    private val onTargetFlash: ((Int, Int, String) -> Unit)? = null,
    /** Optional fast direct snapshot reader bypassing JSON round-trips. */
    private val fastSnapshot: (suspend () -> FastScreenSnapshot?)? = null,
) : DeviceToolGateway {

    @Volatile private var revoked = true

    override val definitions: List<ToolDefinition> get() = if (credential() != null) listOf(DEFINITION) else emptyList()

    override fun beginRun(runId: String, workspace: File) {
        revoked = false
    }

    override fun revoke() { revoked = true }

    override fun needsControl(name: String): Boolean = false

    override fun needsControl(name: String, arguments: JsonObject): Boolean =
        (arguments.s("mode") == "run" || arguments.s("mode") == "pilot") && arguments.s("source") != "browser"

    override fun deviceBackendLive(): Boolean = false

    override fun statusLine(): String? = null

    override suspend fun cancel() {}

    override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
        if (revoked) throw IllegalStateException("Run stopped. Jev did nothing.")
        if (name != TOOL) throw ToolNotServiceable("jev_unsupported", "The Jev gateway does not implement \"$name\".")
        val access = credential() ?: return noKey()
        return try {
            when (arguments.s("mode")) {
                "ask" -> ask(arguments, access)
                "run" -> run(arguments, access)
                "pilot" -> pilot(arguments, access)
                else -> fail("bad_mode", "mode must be ask, run, or pilot.")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (bad: JevSpecException) {
            fail("bad_spec", bad.message.orEmpty() + " Nothing ran.")
        } catch (failure: JevFailure) {
            fail("jev_failed", failure.message.orEmpty())
        }
    }

    private fun noKey() = fail("no_jev_key", "Jev is off. Only the user can enable it in Settings.")

    private suspend fun ask(arguments: JsonObject, access: JevCredential): ToolResult {
        val state = arguments["state"] ?: return fail("bad_ask", "ask needs state: the text or JSON the questions are about.")
        val questions = arguments["questions"] as? JsonObject ?: return fail("bad_ask", "ask needs questions: name to {type, instructions, criteria}.")
        if (questions.isEmpty() || questions.size > 32) return fail("bad_ask", "ask takes 1-32 questions.")
        val model = arguments.s("model") ?: JevClient.DEFAULT_MODEL
        val assetsObj = arguments["assets"] as? JsonObject
        val assets = assetsObj?.mapNotNull { (k, v) ->
            (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
        }?.toMap().orEmpty()
        val jev = client(access.key)
        val reply = if (assets.isEmpty()) jev.ask(model, state, questions) else jev.askWithAssets(model, state, questions, assets)
        val body = buildJsonObject {
            put("ok", true)
            put("ms", reply.ms)
            reply.model?.let { put("model", it) }
            put("answers", buildJsonObject { reply.answers.forEach { (k, a) -> put(k, a.toJson()) } })
        }
        return ToolResult(body.toString())
    }

    private suspend fun pilot(arguments: JsonObject, access: JevCredential): ToolResult {
        val goal = arguments.s("goal") ?: return fail("bad_spec", "pilot needs goal: what to achieve on screen.")
        val maxSteps = ((arguments["maxSteps"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull() ?: 12).coerceIn(1, 40)
        val minConfidence = ((arguments["minConfidence"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull() ?: 0.45).coerceIn(0.0, 1.0)
        val visionFallback = (arguments["visionFallback"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() ?: true
        val textToType = arguments.s("textToType")
        val stayInPackage = arguments.s("stayInPackage")
        val model = arguments.s("model") ?: JevClient.DEFAULT_MODEL

        val first = readPilotScreen() ?: return fail("no_screen", "The screen could not be read. Is the accessibility service on?")
        val app = stayInPackage ?: first.activePackage ?: "this screen"
        val outcome = confirm(
            WorkflowConfirmation(
                workflowId = "jev",
                stepId = "pilot",
                action = "pilot",
                summary = "Let Mike's fast Jev pilot drive $app for up to $maxSteps steps to \"$goal\"? " +
                    "Screen text" + (if (visionFallback && fastCapture != null) " (and a scaled screenshot if needed)" else "") +
                    " goes to TypeSafe.",
                packageName = first.activePackage ?: "",
            ),
        )
        if (outcome != WorkflowConfirmationOutcome.ALLOWED) {
            return fail("approval_denied", "The user did not approve the Jev pilot ($outcome). Nothing was done.")
        }
        val spec = FastPilotSpec(
            goal = goal,
            model = model,
            maxSteps = maxSteps,
            minConfidence = minConfidence,
            visionFallback = visionFallback,
            textToType = textToType,
            stayInPackage = stayInPackage,
        )
        val report = FastJevPilot(
            jev = client(access.key),
            observe = { readPilotScreen() },
            captureFrame = fastCapture,
            awaitChange = awaitScreenChange,
            execute = { action, snapshot -> performPilotAction(action, snapshot) },
            isRevoked = { revoked || credential()?.key != access.key },
        ).run(spec)
        return ToolResult(report.render(), success = report.completed || report.steps.any { it.outcome == "acted" })
    }

    private suspend fun readPilotScreen(): FastScreenSnapshot? {
        fastSnapshot?.invoke()?.let { return it }
        val res = router().invoke("read_ui", buildJsonObject { put("force", true) })
        if (!res.success) return null
        val parsed = runCatching { kotlinx.serialization.json.Json.parseToJsonElement(res.text) as? JsonObject }.getOrNull() ?: return null
        return FastScreenSnapshot.fromReadUi(parsed)
    }

    private suspend fun performPilotAction(action: FastPilotAction, snapshot: FastScreenSnapshot): JevPerformed {
        val result = when (action) {
            is FastPilotAction.TapElement -> {
                action.element.centerPx()?.let { (cx, cy) -> onTargetFlash?.invoke(cx, cy, action.element.label.take(20)) }
                val r = router().invoke("tap_node", buildJsonObject {
                    put("nodeId", action.element.handleId)
                    put("observationId", snapshot.observationId)
                })
                return JevPerformed(r.success, if (r.success) "tapped ${action.element.compactTag()}" else r.text.take(100))
            }
            is FastPilotAction.TapPoint -> {
                onTargetFlash?.invoke(action.x, action.y, action.label)
                val r = router().invoke("tap", buildJsonObject { put("x", action.x); put("y", action.y) })
                return JevPerformed(r.success, if (r.success) "tapped (${action.x},${action.y})" else r.text.take(100))
            }
            is FastPilotAction.Scroll -> {
                val scrollable = snapshot.elements.firstOrNull { it.scrollable }
                if (scrollable != null) {
                    router().invoke("scroll_node", buildJsonObject {
                        put("nodeId", scrollable.nodeId)
                        put("observationId", snapshot.observationId)
                        put("direction", action.direction)
                    })
                } else {
                    val w = snapshot.screenWidth.takeIf { it > 0 } ?: 1080
                    val h = snapshot.screenHeight.takeIf { it > 0 } ?: 2400
                    val down = action.direction == "down"
                    router().invoke("swipe", buildJsonObject {
                        put("x1", w / 2); put("y1", if (down) (h * 7) / 10 else (h * 3) / 10)
                        put("x2", w / 2); put("y2", if (down) (h * 3) / 10 else (h * 7) / 10)
                        put("durationMs", 220)
                    })
                }
            }
            is FastPilotAction.TypeText -> router().invoke("type_text", buildJsonObject {
                put("text", action.text)
                put("submit", action.submit)
            })
            is FastPilotAction.PressKey -> router().invoke("key", buildJsonObject { put("keycode", action.keycode) })
        }
        return JevPerformed(result.success, if (result.success) result.text.take(80) else result.text.take(100))
    }

    private suspend fun run(arguments: JsonObject, access: JevCredential): ToolResult {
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
        val spec = JevLoopSpec.parse(specJson)
        val surface = JevScreenSurface(
            invoke = { tool, args -> router().invoke(tool, args) },
            watch = spec.watch,
            awaitChange = awaitScreenChange,
        )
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
        val report = JevLoop(surface, client(access.key), isRevoked = { revoked || credential() !== access }).run(spec)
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
                "in a fraction of a second. mode=ask: one request - state (text or JSON), optional assets {id: dataUri|url} " +
                "for images, and questions {name: {type: choice|noul|score|box, instructions, criteria}}; choice criteria is " +
                "{option: description|null}, score criteria is an array of 2-10 levels, noul (yes/no) and box (visual " +
                "bounding box 0..1) need none. mode=run: a rule-based loop that watches the phone's screen (source=screen) " +
                "or browser page (source=browser) and acts by your rules. mode=pilot: a goal-driven fast screen controller " +
                "(pass goal, optional maxSteps, minConfidence, visionFallback, textToType, stayInPackage) that navigates " +
                "Android screens in ~200-400ms per step using Accessibility choices and optional Jev box visual grounding, " +
                "handing back if confidence drops. Read the jev skill before first use. Requires user opt-in and one " +
                "approval for run/pilot. Screen text (and scaled screenshots when visionFallback is enabled) goes to TypeSafe."

        val DEFINITION = ToolDefinition(
            TOOL,
            DESCRIPTION,
            buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("mode", buildJsonObject {
                        put("type", "string")
                        put("enum", buildJsonArray { add(JsonPrimitive("ask")); add(JsonPrimitive("run")); add(JsonPrimitive("pilot")) })
                    })
                    put("model", buildJsonObject { put("type", "string"); put("description", "Default jev-latest.") })
                    put("state", buildJsonObject { put("description", "ask: what the questions are about, a string or JSON.") })
                    put("assets", buildJsonObject { put("type", "object"); put("description", "ask: optional image assets {id: dataUri|url} for visual/box questions.") })
                    put("questions", buildJsonObject { put("type", "object"); put("description", "ask: name to {type, instructions, criteria}.") })
                    put("source", buildJsonObject { put("type", "string"); put("enum", buildJsonArray { add(JsonPrimitive("screen")); add(JsonPrimitive("browser")) }) })
                    put("spec", buildJsonObject { put("type", "object"); put("description", "run: {watch, ask, rules, minConfidence, delay, durationMs, maxActions, ...}. See the jev skill.") })
                    put("show", buildJsonObject { put("type", "boolean"); put("description", "browser run: show the page to the user (default true).") })
                    put("goal", buildJsonObject { put("type", "string"); put("description", "pilot: plain-language screen navigation goal.") })
                    put("maxSteps", buildJsonObject { put("type", "integer"); put("description", "pilot: step cap (1-40, default 12).") })
                    put("minConfidence", buildJsonObject { put("type", "number"); put("description", "pilot: confidence threshold 0..1 (default 0.45).") })
                    put("visionFallback", buildJsonObject { put("type", "boolean"); put("description", "pilot: use Jev image+box grounding when A11y nodes are missing (default true).") })
                    put("textToType", buildJsonObject { put("type", "string"); put("description", "pilot: optional text to type when an input field is focused.") })
                    put("stayInPackage", buildJsonObject { put("type", "string"); put("description", "pilot: optional package name to stay inside.") })
                })
                put("required", buildJsonArray { add(JsonPrimitive("mode")) })
            },
        )
    }
}
