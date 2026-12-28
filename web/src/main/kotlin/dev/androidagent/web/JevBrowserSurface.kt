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

package dev.androidagent.web

import dev.androidagent.core.JevAction
import dev.androidagent.core.JevCandidate
import dev.androidagent.core.JevObservation
import dev.androidagent.core.JevPerformed
import dev.androidagent.core.JevSurface
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.net.URI

/**
 * A [dev.androidagent.core.JevSurface] over the internal browser's page.
 *
 * The page script (`quiz_pilot.js`) finds the state and the candidates; the
 * app asks Jev; a candidate is pressed with a native tap on the WebView, as a
 * finger would. Named targets, typing and keys go through the browser's own
 * click, fill and press. The page never sees the key and cannot start a
 * request.
 *
 * `watch`: `selector`, `min`, `max`, `stateSelector`, `stateScript` (a
 * JavaScript function body returning the state), `ignore` (regex), `sig`.
 * No `selector` is the quiz preset: buttons whose label starts with a letter.
 */
internal class JevBrowserSurface(private val session: BrowserSession, watch: JsonObject) : JevSurface {

    private val cfg: String = run {
        val plain = buildJsonObject {
            for (key in listOf("selector", "stateSelector", "ignore", "sig")) {
                (watch[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { put(key, it) }
            }
            for (key in listOf("min", "max")) (watch[key] as? JsonPrimitive)?.doubleOrNull?.let { put(key, it.toInt()) }
        }.toString()
        val script = (watch["stateScript"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        if (script == null) plain else "Object.assign($plain, {stateFn: (function(){\n$script\n})})"
    }

    /** True when the run reads the page with a script Mike wrote; the approval has to say so. */
    val runsScript: Boolean = (watch["stateScript"] as? JsonPrimitive)?.contentOrNull?.isNotBlank() == true

    private var home: String? = null

    suspend fun start() {
        home = hostOf(session.pilotLocation())
    }

    override suspend fun next(last: String?, waitMs: Long): JevObservation? {
        val seen = session.pilotCall("next(${last?.let(::quote) ?: "null"}, $waitMs, $cfg)", waitMs + 1_000) as? JsonObject ?: return null
        val sig = seen["sig"]?.jsonPrimitive?.contentOrNull ?: return null
        val options = (seen["options"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
        return JevObservation(
            sig = sig,
            state = seen["state"] as? JsonObject ?: JsonObject(emptyMap()),
            candidates = options.mapIndexed { i, o ->
                JevCandidate(i, o["label"]?.jsonPrimitive?.contentOrNull.orEmpty(), o["text"]?.jsonPrimitive?.contentOrNull.orEmpty())
            },
        )
    }

    override suspend fun hold(sig: String, ms: Long): Boolean =
        (session.pilotCall("hold(${quote(sig)}, $ms, $cfg)", ms + 1_000) as? JsonPrimitive)?.booleanOrNull ?: false

    override suspend fun perform(action: JevAction, observation: JevObservation, expectSig: String?): JevPerformed {
        if (action is JevAction.TapCandidate) {
            val point = session.pilotCall("point(${expectSig?.let(::quote) ?: "null"}, ${action.index}, null, $cfg)", 2_000) as? JsonObject
            val x = point?.get("x")?.jsonPrimitive?.doubleOrNull
            val y = point?.get("y")?.jsonPrimitive?.doubleOrNull
            if (x == null || y == null) return JevPerformed(false, "the page moved on before the tap")
            session.pilotTap(x, y)
            return JevPerformed(true, "tapped \"${observation.candidates.getOrNull(action.index)?.label?.take(40)}\"")
        }
        if (expectSig != null) {
            val now = (session.pilotCall("sigNow($cfg)", 2_000) as? JsonPrimitive)?.contentOrNull
            if (now != expectSig) return JevPerformed(false, "the page changed before acting")
        }
        return try {
            when (action) {
                is JevAction.Tap -> JevPerformed(true, session.click(target(action.target)).did)
                is JevAction.Type -> {
                    val t = action.target ?: return JevPerformed(false, "in the browser, type needs a target field")
                    JevPerformed(true, session.fill(target(t), action.text, action.submit).did)
                }
                is JevAction.Key -> JevPerformed(true, session.press(action.key).did)
                is JevAction.TapCandidate -> error("handled above")
            }
        } catch (failure: WebFailure) {
            JevPerformed(false, "${failure.errorType}: ${failure.message.orEmpty().take(100)}")
        }
    }

    override suspend fun note(text: String) {
        runCatching { session.pilotCall("show(${quote(text)})", 2_000) }
    }

    override suspend fun stillThere(): Boolean = hostOf(session.pilotLocation()) == home

    private fun target(t: dev.androidagent.core.JevTarget) = WebTarget(selector = t.selector ?: t.id?.let { "#$it" }, text = t.text ?: t.description)

    private fun quote(text: String) = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(text))

    private fun hostOf(url: String) = runCatching { URI(url).host }.getOrNull()

    companion object {
        /** The quiz pilot as a spec: one choice over the answer buttons, tap what Jev picks. */
        val QUIZ_PRESET: JsonObject = buildJsonObject {
            put("ask", buildJsonObject {
                put("answer", buildJsonObject {
                    put("type", "choice")
                    put(
                        "instructions",
                        "A live trivia quiz question, usually in Hebrew (`question`), with the page text around it (`context`). " +
                            "Choose the factually correct answer.",
                    )
                    put("criteria", "candidates")
                })
            })
            put("pollMs", 1_500)
        }

        /** [spec] over [QUIZ_PRESET]: top-level keys replace, `watch` merges. */
        fun withPreset(spec: JsonObject?): JsonObject {
            if (spec == null) return QUIZ_PRESET
            return buildJsonObject {
                QUIZ_PRESET.forEach { (k, v) -> if (k !in spec) put(k, v) }
                spec.forEach { (k, v) -> if (k != "preset") put(k, v) }
            }
        }
    }
}
