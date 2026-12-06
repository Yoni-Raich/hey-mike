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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext

/**
 * Answers a live multiple-choice quiz on the open page by itself.
 *
 * A model turn per question is seconds; quiz questions change faster. Here
 * the whole loop is code: the page script spots a new question, Jev (a fast
 * choice model) picks one of its answers, and the press is a native tap. The
 * agent starts it once and reads the log at the end.
 *
 * The page never sees the key and cannot start a request: the app reads the
 * page, the app calls Jev, the app taps.
 */
internal class QuizPilot(
    private val session: BrowserSession,
    private val jev: suspend (question: String, context: String, options: List<String>) -> JevChoice,
) {
    data class JevChoice(val index: Int, val confidence: Double, val ms: Long)

    data class Answer(val question: String, val option: String, val confidence: Double, val jevMs: Long, val tapped: Boolean)

    suspend fun run(durationMs: Long, selector: String?): List<Answer> {
        val log = mutableListOf<Answer>()
        val home = hostOf(session.pilotLocation())
        val deadline = System.nanoTime() + durationMs * 1_000_000
        val sel = selector?.let { Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(it)) } ?: "undefined"
        var last: String? = null
        session.pilotCall("show(${quote("מייק מחכה לשאלה…")})", 2_000)
        while (System.nanoTime() < deadline) {
            coroutineContext.ensureActive()
            if (hostOf(session.pilotLocation()) != home) break
            val seen = session.pilotCall("next(${last?.let(::quote) ?: "null"}, $WAIT_MS, $sel)", WAIT_MS + 1_000) as? JsonObject
                ?: continue
            val sig = seen["sig"]?.jsonPrimitive?.contentOrNull ?: continue
            last = sig
            val question = seen["question"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val context = seen["context"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val options = (seen["options"] as? JsonArray)?.map { it.jsonObject }.orEmpty()
            val texts = options.map { it["text"]?.jsonPrimitive?.contentOrNull.orEmpty() }
            if (texts.size < 2) continue
            val choice = try {
                jev(question, context, texts)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                session.pilotCall("show(${quote("Jev לא ענה: ${failure.message.orEmpty().take(60)}")})", 2_000)
                continue
            }
            val label = options[choice.index]["label"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val note = "מייק: ${label.take(40)} · ${(choice.confidence * 100).toInt()}% · ${choice.ms}ms"
            val point = session.pilotCall("point(${quote(sig)}, ${choice.index}, ${quote(note)}, $sel)", 2_000) as? JsonObject
            val x = point?.get("x")?.jsonPrimitive?.doubleOrNull
            val y = point?.get("y")?.jsonPrimitive?.doubleOrNull
            if (x != null && y != null) session.pilotTap(x, y)
            log += Answer(question, label, choice.confidence, choice.ms, tapped = x != null && y != null)
        }
        runCatching { session.pilotCall("show(${quote("מייק סיים (${log.count { it.tapped }} תשובות)")})", 2_000) }
        return log
    }

    private fun quote(text: String) = Json.encodeToString(JsonPrimitive.serializer(), JsonPrimitive(text))

    private fun hostOf(url: String) = runCatching { URI(url).host }.getOrNull()

    companion object {
        /** How long one read waits in the page for a new question before checking the clock. */
        private const val WAIT_MS = 1_500L
        const val DEFAULT_DURATION_MS = 240_000L
        /** Under Claude Code's 600 s ceiling for one tool call. */
        const val MAX_DURATION_MS = 540_000L
        const val KEY_FILE = "typesafe.key"

        /** The key for TypeSafe, from [KEY_FILE] in the chat's folder, or null. Never logged or returned. */
        fun key(chatFolder: File): String? =
            File(chatFolder, KEY_FILE).takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() }

        /**
         * One Jev Choice call. Blocking: run it off the main thread. Short
         * timeouts, because a late answer is a wrong one in a timed quiz.
         */
        fun askJev(key: String, question: String, context: String, options: List<String>): JevChoice {
            // Choice criteria are keyed by name; two equal names would merge.
            val names = options.mapIndexed { i, text ->
                val base = text.ifBlank { "option ${i + 1}" }
                if (options.take(i).any { it == text }) "$base (${i + 1})" else base
            }
            val body = buildJsonObject {
                put("model", "jev-latest")
                put("state", buildJsonObject {
                    put("question", question)
                    put("context", context)
                })
                put("questions", buildJsonObject {
                    put("answer", buildJsonObject {
                        put("type", "choice")
                        put("instructions", "A live trivia quiz question, usually in Hebrew (`question`), with the page text around it (`context`). Choose the factually correct answer.")
                        put("criteria", buildJsonObject { names.forEach { put(it, JsonNull) } })
                    })
                })
            }.toString()
            val started = System.nanoTime()
            val connection = URI(ENDPOINT).toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 3_000
                connection.readTimeout = 4_000
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $key")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }
                val reply = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                val answer = Json.parseToJsonElement(reply).jsonObject["answers"]?.jsonObject?.get("answer")?.jsonObject
                    ?: throw IllegalStateException("no answer")
                val chosen = answer["choice"]?.jsonPrimitive?.contentOrNull
                val index = names.indexOf(chosen).takeIf { it >= 0 } ?: throw IllegalStateException("unknown choice")
                val confidence = answer["confidence"]?.jsonPrimitive?.doubleOrNull ?: 0.0
                return JevChoice(index, confidence, (System.nanoTime() - started) / 1_000_000)
            } finally {
                connection.disconnect()
            }
        }

        private const val ENDPOINT = "https://api.typesafe.ai/v1/systemone"

        suspend fun askJevAsync(key: String, question: String, context: String, options: List<String>): JevChoice =
            runInterruptible(Dispatchers.IO) { askJev(key, question, context, options) }
    }
}
