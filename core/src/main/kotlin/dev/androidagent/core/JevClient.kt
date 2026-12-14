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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.net.HttpURLConnection
import java.net.URI

/**
 * One typed judgment from Jev, TypeSafe's fast System One model.
 *
 * [choice] and [probabilities] for a choice, [noul] for a yes/no, [score] for
 * a graded level. [confidence] is TypeSafe's own for choice and score; a noul
 * has none, so it is `|2p - 1|` as the docs suggest.
 */
data class JevAnswer(
    val type: String,
    val choice: String? = null,
    val noul: Double? = null,
    val score: Double? = null,
    val confidence: Double = 0.0,
    val probabilities: Map<String, Double> = emptyMap(),
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("type", type)
        choice?.let { put("choice", it) }
        noul?.let { put("noul", round(it)) }
        score?.let { put("score", round(it)) }
        put("confidence", round(confidence))
        if (probabilities.isNotEmpty()) put("probabilities", buildJsonObject {
            probabilities.entries.sortedByDescending { it.value }.take(8).forEach { (k, v) -> put(k, round(v)) }
        })
    }

    private fun round(value: Double) = Math.round(value * 1000) / 1000.0
}

/** One request's answers, keyed by question name, and how long Jev took. */
data class JevReply(val answers: Map<String, JevAnswer>, val ms: Long, val model: String?)

/** Asks Jev. The key never leaves this class: not in arguments, results or logs. */
fun interface JevAsk {
    suspend fun ask(model: String, state: JsonElement, questions: JsonObject): JevReply
}

class JevFailure(message: String) : IllegalStateException(message)

object JevClient {
    const val KEY_FILE = "typesafe.key"
    const val DEFAULT_MODEL = "jev-latest"
    private const val ENDPOINT = "https://api.typesafe.ai/v1/systemone"

    /** The TypeSafe key from the first of [places] that has a non-empty [KEY_FILE], or null. */
    fun key(vararg places: File?): String? = places.asSequence()
        .filterNotNull()
        .map { File(it, KEY_FILE) }
        .firstNotNullOfOrNull { file -> file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { it.isNotEmpty() } }

    /**
     * A live client. Short timeouts by default: in a loop a late answer is a
     * wrong one, and a one-shot judgment that takes longer than seconds has
     * failed anyway.
     */
    fun http(key: String, connectTimeoutMs: Int = 3_000, readTimeoutMs: Int = 6_000): JevAsk = JevAsk { model, state, questions ->
        runInterruptible(Dispatchers.IO) { post(key, model, state, questions, connectTimeoutMs, readTimeoutMs) }
    }

    private fun post(key: String, model: String, state: JsonElement, questions: JsonObject, connectMs: Int, readMs: Int): JevReply {
        val body = buildJsonObject {
            put("model", model)
            put("state", state)
            put("questions", questions)
        }.toString()
        val started = System.nanoTime()
        val connection = URI(ENDPOINT).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = connectMs
            connection.readTimeout = readMs
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                // 400/422 explain a bad question; show that, never the key.
                val detail = runCatching { connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
                throw JevFailure("HTTP $code" + (detail?.let { ": " + it.take(300) } ?: ""))
            }
            val reply = connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
            val ms = (System.nanoTime() - started) / 1_000_000
            return parse(reply, ms)
        } finally {
            connection.disconnect()
        }
    }

    /** Reads a `/v1/systemone` reply. Public for tests. */
    fun parse(reply: String, ms: Long): JevReply {
        val root = runCatching { Json.parseToJsonElement(reply).jsonObject }.getOrNull() ?: throw JevFailure("reply is not JSON")
        val answers = root["answers"] as? JsonObject ?: throw JevFailure("reply has no answers")
        return JevReply(
            answers = answers.mapValues { (_, value) -> answer(value as? JsonObject ?: JsonObject(emptyMap())) },
            ms = ms,
            model = root["model"]?.jsonPrimitive?.contentOrNull,
        )
    }

    private fun answer(json: JsonObject): JevAnswer {
        fun num(name: String) = json[name]?.jsonPrimitive?.doubleOrNull
        val probabilities = (json["probabilities"] as? JsonObject)?.mapNotNull { (k, v) ->
            v.jsonPrimitive.doubleOrNull?.let { k to it }
        }?.toMap().orEmpty()
        val type = json["type"]?.jsonPrimitive?.contentOrNull ?: "unknown"
        val noul = num("noul")
        return JevAnswer(
            type = type,
            choice = json["choice"]?.jsonPrimitive?.contentOrNull,
            noul = noul,
            score = num("score"),
            confidence = num("confidence") ?: noul?.let { kotlin.math.abs(2 * it - 1) } ?: 0.0,
            probabilities = probabilities,
        )
    }
}
