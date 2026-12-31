/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.voice

import dev.androidagent.core.FastScreenFrame
import dev.androidagent.core.FastScreenSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Result of one visual coordinate grounding call against Gemini Flash (0..1000 normalized grid). */
data class GeminiGroundResult(
    val found: Boolean,
    val normX: Double = 0.0,
    val normY: Double = 0.0,
    val pxX: Int = 0,
    val pxY: Int = 0,
    val label: String = "",
    val confidence: Double = 0.0,
    val ms: Long = 0L,
    val model: String = "",
    val error: String? = null,
)

/**
 * Fast single-shot visual UI grounder backed by Google's Gemini generateContent API.
 *
 * Used both as a high-precision visual fallback when Accessibility has no nodes (games, canvases,
 * custom WebViews) and as the Gemini contender in the phone A/B screen-control benchmark.
 * The API key is sent strictly in the `x-goog-api-key` header, never in the URL or logs.
 */
class GeminiComputerUseClient(
    private val baseUrl: String = DEFAULT_BASE_URL,
    connectTimeoutMs: Long = 4_000,
    readTimeoutMs: Long = 10_000,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(connectTimeoutMs, TimeUnit.MILLISECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .build()

    suspend fun ground(
        apiKey: String,
        frame: FastScreenFrame,
        target: String,
        displayWidth: Int = frame.width,
        displayHeight: Int = frame.height,
        model: String = DEFAULT_MODEL,
    ): GeminiGroundResult = runInterruptible(Dispatchers.IO) {
        val secret = apiKey.trim()
        require(GeminiLiveVoice.usable(secret)) { GeminiLiveVoice.BAD_KEY }
        val payload = buildRequest(frame, target)
        val url = "${baseUrl.trimEnd('/')}/v1beta/models/$model:generateContent"
        val request = Request.Builder()
            .url(url)
            .header("x-goog-api-key", secret)
            .post(payload.toRequestBody(JSON_MEDIA))
            .build()
        val started = System.nanoTime()
        client.newCall(request).execute().use { response ->
            val ms = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                return@runInterruptible GeminiGroundResult(
                    found = false,
                    ms = ms,
                    model = model,
                    error = "HTTP ${response.code}: ${raw.replace(secret, "…").take(140)}",
                )
            }
            parseResponse(raw, displayWidth, displayHeight, ms, model)
        }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://generativelanguage.googleapis.com"
        const val DEFAULT_MODEL = "gemini-2.5-flash"
        val MODELS: List<Pair<String, String>> = listOf(
            "gemini-2.5-flash" to "Gemini 2.5 Flash (fast 0..1000 grounder)",
            "gemini-3-flash-preview" to "Gemini 3 Flash Preview",
        )
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val json = Json { ignoreUnknownKeys = true }

        internal fun buildRequest(frame: FastScreenFrame, target: String): String = buildJsonObject {
            put("contents", buildJsonArray {
                add(buildJsonObject {
                    put("role", "user")
                    put("parts", buildJsonArray {
                        add(buildJsonObject {
                            put("text", "Locate the exact UI element on this Android screen to tap for: \"$target\". " +
                                "Return JSON only: {\"found\": boolean, \"x\": integer 0..1000, \"y\": integer 0..1000, " +
                                "\"label\": short string, \"confidence\": number 0..1}. " +
                                "x=0 is left edge, x=1000 is right edge, y=0 is top edge, y=1000 is bottom edge. " +
                                "If the target is not visible, set found=false.")
                        })
                        add(buildJsonObject {
                            putJsonObject("inlineData") {
                                put("mimeType", frame.mimeType)
                                put("data", Base64.getEncoder().encodeToString(frame.data))
                            }
                        })
                    })
                })
            })
            putJsonObject("generationConfig") {
                put("responseMimeType", "application/json")
                put("temperature", 0.0)
                put("maxOutputTokens", 96)
            }
        }.toString()

        internal fun parseResponse(
            raw: String,
            displayWidth: Int,
            displayHeight: Int,
            ms: Long,
            model: String,
        ): GeminiGroundResult {
            val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull()
                ?: return GeminiGroundResult(false, ms = ms, model = model, error = "Response is not JSON")
            val candidates = root["candidates"] as? JsonArray
            val first = candidates?.firstOrNull() as? JsonObject
            val parts = (first?.get("content") as? JsonObject)?.get("parts") as? JsonArray
            val text = parts?.firstNotNullOfOrNull { (it as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull }
                ?.trim()
                ?: return GeminiGroundResult(false, ms = ms, model = model, error = "No text candidate")
            val cleaned = text.removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val obj = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull()
                ?: return GeminiGroundResult(false, ms = ms, model = model, error = "Malformed ground JSON")
            val found = (obj["found"] as? JsonPrimitive)?.booleanOrNull == true
            val nx = (obj["x"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val ny = (obj["y"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            val conf = ((obj["confidence"] as? JsonPrimitive)?.doubleOrNull ?: if (found) 0.8 else 0.0).coerceIn(0.0, 1.0)
            val label = (obj["label"] as? JsonPrimitive)?.contentOrNull.orEmpty().take(60)
            if (!found || !nx.isFinite() || !ny.isFinite()) {
                return GeminiGroundResult(false, label = label, confidence = conf, ms = ms, model = model)
            }
            val (px, py) = FastScreenSnapshot.normToPx(nx, ny, displayWidth, displayHeight)
            return GeminiGroundResult(
                found = true,
                normX = nx,
                normY = ny,
                pxX = px,
                pxY = py,
                label = label,
                confidence = conf,
                ms = ms,
                model = model,
            )
        }
    }
}
