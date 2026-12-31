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
import java.net.HttpURLConnection
import java.net.URI

/** Fractional bounding box (0.0..1.0) returned by TypeSafe Jev `box` questions. */
data class JevBox(
    val left: Double,
    val top: Double,
    val right: Double,
    val bottom: Double,
) {
    fun valid(): Boolean =
        left.isFinite() && top.isFinite() && right.isFinite() && bottom.isFinite() &&
            left in 0.0..1.0 && right in left..1.0 && top in 0.0..1.0 && bottom in top..1.0 &&
            (right > left || bottom > top)

    /** Center of the box mapped into display pixel space. */
    fun centerPx(width: Int, height: Int): Pair<Int, Int> {
        val cx = (((left + right) * 0.5) * width).toInt().coerceIn(0, (width - 1).coerceAtLeast(0))
        val cy = (((top + bottom) * 0.5) * height).toInt().coerceIn(0, (height - 1).coerceAtLeast(0))
        return cx to cy
    }

    fun toJson(): JsonObject = buildJsonObject {
        put("left", Math.round(left * 1000) / 1000.0)
        put("top", Math.round(top * 1000) / 1000.0)
        put("right", Math.round(right * 1000) / 1000.0)
        put("bottom", Math.round(bottom * 1000) / 1000.0)
    }
}

/**
 * One typed judgment from Jev, TypeSafe's fast System One model.
 *
 * [choice] and [probabilities] for a choice, [noul] for a yes/no, [score] for
 * a graded level, [box] for a visual bounding box. [confidence] is TypeSafe's
 * own for choice and score; a noul has none, so it is `|2p - 1|` as the docs suggest.
 */
data class JevAnswer(
    val type: String,
    val choice: String? = null,
    val noul: Double? = null,
    val score: Double? = null,
    val confidence: Double = 0.0,
    val probabilities: Map<String, Double> = emptyMap(),
    val box: JevBox? = null,
) {
    fun toJson(): JsonObject = buildJsonObject {
        put("type", type)
        choice?.let { put("choice", it) }
        noul?.let { put("noul", round(it)) }
        score?.let { put("score", round(it)) }
        box?.let { put("box", it.toJson()) }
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

    /** Ask with optional named image assets (data URIs or URLs), enabling TypeSafe's image header. */
    suspend fun askWithAssets(
        model: String,
        state: JsonElement,
        questions: JsonObject,
        assets: Map<String, String>,
    ): JevReply = ask(model, state, questions)
}

class JevFailure(message: String) : IllegalStateException(message)

/** A new instance per opt-in, so an old approval cannot survive a key change. */
class JevCredential(val key: String) {
    init { require(key.isNotEmpty() && key.length <= 4096 && key.all { it.code in 33..126 }) }
}

object JevClient {
    const val DEFAULT_MODEL = "jev-latest"
    const val HEADER_DANGER_ZONE_IMAGES = "TypeSafe-Danger-Zone-Images"
    private const val ENDPOINT = "https://api.typesafe.ai/v1/systemone"

    /**
     * A live client. Short timeouts by default: in a loop a late answer is a
     * wrong one, and a one-shot judgment that takes longer than seconds has
     * failed anyway.
     */
    fun http(
        key: String,
        connectTimeoutMs: Int = 3_000,
        readTimeoutMs: Int = 6_000,
        endpoint: String = ENDPOINT,
    ): JevAsk = object : JevAsk {
        override suspend fun ask(model: String, state: JsonElement, questions: JsonObject): JevReply =
            askWithAssets(model, state, questions, emptyMap())

        override suspend fun askWithAssets(
            model: String,
            state: JsonElement,
            questions: JsonObject,
            assets: Map<String, String>,
        ): JevReply = runInterruptible(Dispatchers.IO) {
            post(key, model, state, questions, assets, connectTimeoutMs, readTimeoutMs, endpoint)
        }
    }

    internal fun usesImages(questions: JsonObject, assets: Map<String, String>): Boolean {
        if (assets.isNotEmpty()) return true
        return questions.values.any { q ->
            (q as? JsonObject)?.get("type")?.jsonPrimitive?.contentOrNull == "box"
        }
    }

    internal fun encodeAsset(value: String): JsonObject {
        val trimmed = value.trim()
        val dataPrefix = "data:image/"
        val marker = ";base64,"
        val (format, b64) = if (trimmed.startsWith(dataPrefix, ignoreCase = true) && trimmed.contains(marker, ignoreCase = true)) {
            val idx = trimmed.indexOf(marker, ignoreCase = true)
            val rawFmt = trimmed.substring(dataPrefix.length, idx).lowercase()
            val fmt = when (rawFmt) {
                "jpg" -> "jpg"
                "png" -> "png"
                "webp" -> "webp"
                else -> "jpeg"
            }
            fmt to trimmed.substring(idx + marker.length)
        } else {
            "jpeg" to trimmed
        }
        return buildJsonObject {
            put("type", "image")
            put("format", format)
            put("data_base64", b64.replace("\n", "").replace("\r", ""))
        }
    }

    internal fun requestBody(
        model: String,
        state: JsonElement,
        questions: JsonObject,
        assets: Map<String, String>,
    ): String = buildJsonObject {
        put("model", model)
        put("state", state)
        if (assets.isNotEmpty()) {
            put("assets", buildJsonObject { assets.forEach { (id, raw) -> put(id, encodeAsset(raw)) } })
        }
        put("questions", questions)
    }.toString()

    private fun post(
        key: String,
        model: String,
        state: JsonElement,
        questions: JsonObject,
        assets: Map<String, String>,
        connectMs: Int,
        readMs: Int,
        endpoint: String,
    ): JevReply {
        val body = requestBody(model, state, questions, assets)
        val started = System.nanoTime()
        val connection = URI(endpoint).toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"
            connection.connectTimeout = connectMs
            connection.readTimeout = readMs
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $key")
            connection.setRequestProperty("Content-Type", "application/json")
            if (usesImages(questions, assets)) {
                connection.setRequestProperty(HEADER_DANGER_ZONE_IMAGES, "true")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val detail = runCatching {
                    connection.errorStream?.use { it.readBytes().toString(Charsets.UTF_8) }
                }.getOrNull()
                    ?.replace(key, "[redacted]")
                    ?.replace(Regex("\\s+"), " ")
                    ?.trim()
                    ?.take(180)
                    ?.takeIf { it.isNotEmpty() }
                throw JevFailure(if (detail != null) "HTTP $code: $detail" else "HTTP $code")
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
        fun JsonObject.num(name: String) = this[name]?.jsonPrimitive?.doubleOrNull
        val probabilities = (json["probabilities"] as? JsonObject)?.mapNotNull { (k, v) ->
            v.jsonPrimitive.doubleOrNull?.let { k to it }
        }?.toMap().orEmpty()
        val boxObj = (json["box"] as? JsonObject) ?: json
        val box = run {
            val l = boxObj.num("left")
            val t = boxObj.num("top")
            val r = boxObj.num("right")
            val b = boxObj.num("bottom")
            if (l != null && t != null && r != null && b != null) JevBox(l, t, r, b).takeIf { it.valid() } else null
        }
        val type = json["type"]?.jsonPrimitive?.contentOrNull ?: if (box != null) "box" else "unknown"
        val noul = json.num("noul")
        return JevAnswer(
            type = type,
            choice = json["choice"]?.jsonPrimitive?.contentOrNull,
            noul = noul,
            score = json.num("score"),
            confidence = json.num("confidence") ?: noul?.let { kotlin.math.abs(2 * it - 1) } ?: if (box != null) 1.0 else 0.0,
            probabilities = probabilities,
            box = box,
        )
    }
}
