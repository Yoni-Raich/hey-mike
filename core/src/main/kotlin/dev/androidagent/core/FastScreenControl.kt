/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.Base64

/** One video frame pushed to a live multimodal session (e.g. Gemini Live BidiGenerateContent). */
class RealtimeVideoFrame(
    val data: ByteArray,
    val mimeType: String = "image/jpeg",
)

/** One downscaled captured display frame plus its fast perceptual luma hash for diff-skipping. */
class FastScreenFrame(
    val data: ByteArray,
    val mimeType: String = "image/jpeg",
    val width: Int,
    val height: Int,
    val captureMs: Long,
    val lumaHash: Long,
) {
    fun dataUri(): String = "data:$mimeType;base64,${Base64.getEncoder().encodeToString(data)}"

    /** Hamming distance between two 64-bit luma hashes (0 = visually identical, 64 = inverted). */
    fun diffBits(other: FastScreenFrame?): Int =
        if (other == null) 64 else java.lang.Long.bitCount(lumaHash xor other.lumaHash)
}

/** One interactive element on screen, addressed by compact index `#1..#N` or its accessibility handle. */
data class FastScreenElement(
    val index: Int,
    val nodeId: String,
    val handleId: String,
    val label: String,
    val role: String,
    val bounds: List<Int>?,
    val editable: Boolean = false,
    val scrollable: Boolean = false,
    val checkable: Boolean = false,
    val checked: Boolean = false,
    val password: Boolean = false,
) {
    fun centerPx(): Pair<Int, Int>? {
        val b = bounds ?: return null
        if (b.size < 4) return null
        return ((b[0] + b[2]) / 2) to ((b[1] + b[3]) / 2)
    }

    /** Normalized center in 0..1000 space, or null when bounds or display size are unknown. */
    fun centerNorm(screenWidth: Int, screenHeight: Int): Pair<Int, Int>? {
        if (screenWidth <= 0 || screenHeight <= 0) return null
        val (cx, cy) = centerPx() ?: return null
        val nx = ((cx * 1000L) / screenWidth).toInt().coerceIn(0, 1000)
        val ny = ((cy * 1000L) / screenHeight).toInt().coerceIn(0, 1000)
        return nx to ny
    }

    /** One compact choice label for System One models and compact prompts. */
    fun compactTag(): String {
        val state = if (checkable) (if (checked) " [on]" else " [off]") else ""
        val clean = if (password) "password field" else label
        return "#$index [$role] $clean$state".trim()
    }
}

/** Non-clickable visible text with screen bounds (e.g. chat message bubbles for long-press/edit). */
data class FastTextAnchor(
    val text: String,
    val bounds: List<Int>,
) {
    fun centerPx(): Pair<Int, Int>? =
        if (bounds.size < 4) null else ((bounds[0] + bounds[2]) / 2) to ((bounds[1] + bounds[3]) / 2)
}

/**
 * Compact numbered index of the current screen, built from Accessibility nodes.
 *
 * Inspired by Set-of-Marks / OpenSky / typesafe-computer-use: gives both Jev (Experiment A)
 * and Gemini Live (Experiment B) deterministic `#1..#N` targets with zero pixel drift.
 */
data class FastScreenSnapshot(
    val observationId: String,
    val activePackage: String?,
    val screenWidth: Int,
    val screenHeight: Int,
    val elements: List<FastScreenElement>,
    val textSummary: String,
    val signature: String,
    val observeMs: Long = 0L,
    val textAnchors: List<FastTextAnchor> = emptyList(),
) {
    /** Compact token-efficient representation for live screen models. */
    fun toCompactPrompt(maxChars: Int = 1_800): String = buildString {
        append("[SCREEN] app=").append(activePackage ?: "unknown")
        if (screenWidth > 0 && screenHeight > 0) append(" (${screenWidth}x${screenHeight})")
        if (textSummary.isNotBlank()) {
            append("\ntext: ").append(SecretRedactor.redactUiText(textSummary).take(420))
        }
        if (elements.isEmpty()) {
            append("\nelements: none (use normalized 0..1000 x,y coordinates)")
        } else {
            append("\nelements:")
            for (el in elements) {
                val pos = el.centerNorm(screenWidth, screenHeight)?.let { " (${it.first},${it.second})" } ?: ""
                val line = "\n${el.compactTag()}$pos"
                if (length + line.length > maxChars) break
                append(line)
            }
        }
    }

    /** Resolves `#3`, `3`, `n12`, exact label, or unique case-insensitive substring to an element. */
    fun resolveTarget(query: String): FastScreenElement? {
        val q = query.trim()
        if (q.isEmpty()) return null
        val number = q.removePrefix("#").takeWhile { it.isDigit() }
        if (number.isNotEmpty() && (q == number || q == "#$number" || q.startsWith("#$number "))) {
            number.toIntOrNull()?.let { idx ->
                elements.firstOrNull { it.index == idx }?.let { return it }
            }
        }
        elements.firstOrNull { it.nodeId == q || it.handleId == q }?.let { return it }
        elements.firstOrNull { it.label.equals(q, ignoreCase = true) }?.let { return it }
        val matches = elements.filter { it.label.contains(q, ignoreCase = true) }
        return if (matches.size == 1) matches.first() else matches.firstOrNull()
    }

    /** Resolves visible text (including non-clickable chat bubbles) to its pixel center. */
    fun resolveTextCenter(query: String): Pair<Int, Int>? {
        val q = query.trim()
        if (q.isEmpty()) return null
        resolveTarget(q)?.centerPx()?.let { return it }
        textAnchors.firstOrNull { it.text.equals(q, ignoreCase = true) }?.centerPx()?.let { return it }
        // Prefer the last matching bubble (e.g. newest message near the bottom of a chat).
        return textAnchors.lastOrNull { it.text.contains(q, ignoreCase = true) }?.centerPx()
    }

    companion object {
        /** Convert normalized 0..1000 coordinates into physical display pixel coordinates. */
        fun normToPx(normX: Double, normY: Double, width: Int, height: Int): Pair<Int, Int> {
            val w = width.coerceAtLeast(1)
            val h = height.coerceAtLeast(1)
            val fx = (if (normX <= 1.0 && normY <= 1.0 && normX >= 0.0 && normY >= 0.0 && (normX != 0.0 || normY != 0.0)) normX else normX / 1000.0).coerceIn(0.0, 1.0)
            val fy = (if (normX <= 1.0 && normY <= 1.0 && normX >= 0.0 && normY >= 0.0 && (normX != 0.0 || normY != 0.0)) normY else normY / 1000.0).coerceIn(0.0, 1.0)
            return (fx * (w - 1)).toInt().coerceIn(0, w - 1) to (fy * (h - 1)).toInt().coerceIn(0, h - 1)
        }

        /** Build directly from [UiObservation] (zero JSON round-trip). */
        fun fromObservation(
            observationId: String,
            observation: UiObservation,
            screenWidth: Int = 0,
            screenHeight: Int = 0,
            maxElements: Int = 36,
            observeMs: Long = 0L,
        ): FastScreenSnapshot {
            val active = observation.activePackage
            val elements = mutableListOf<FastScreenElement>()
            val textAnchors = mutableListOf<FastTextAnchor>()
            val seenHandles = LinkedHashSet<String>()
            val textParts = LinkedHashSet<String>()

            for (node in observation.nodes) {
                val rawLabel = if (node.password) "password" else (node.text ?: node.contentDescription).orEmpty()
                val label = rawLabel.replace(Regex("\\s+"), " ").trim().take(80)
                val editable = uiClassMatches(node.className, "EditText")
                val handle = when {
                    editable || node.clickable -> node.nodeId
                    node.clickableAncestor != null -> node.clickableAncestor.nodeId
                    else -> null
                }
                val isInteractive = handle != null || node.scrollable || node.checkable || editable
                if (isInteractive && elements.size < maxElements) {
                    val key = handle ?: node.nodeId
                    val fallbackLabel = label.ifEmpty {
                        node.resourceId?.substringAfterLast('/')?.replace('_', ' ')?.trim().orEmpty()
                    }
                    if (fallbackLabel.isNotEmpty() && seenHandles.add(key)) {
                        val bounds = node.bounds ?: node.clickableAncestor?.bounds
                        elements += FastScreenElement(
                            index = elements.size + 1,
                            nodeId = node.nodeId,
                            handleId = key,
                            label = fallbackLabel,
                            role = shortRole(node.className, editable, node.checkable, node.scrollable),
                            bounds = bounds,
                            editable = editable,
                            scrollable = node.scrollable,
                            checkable = node.checkable,
                            checked = node.checked,
                            password = node.password,
                        )
                    } else if (fallbackLabel.isNotEmpty() && key in seenHandles) {
                        // Append secondary text from a child into its clickable row label (e.g. contact + subtitle).
                        val existingIdx = elements.indexOfFirst { it.handleId == key }
                        if (existingIdx >= 0) {
                            val existing = elements[existingIdx]
                            if (!existing.label.contains(fallbackLabel, ignoreCase = true) && existing.label.length < 72) {
                                elements[existingIdx] = existing.copy(label = "${existing.label} · $fallbackLabel".take(90))
                            }
                        }
                    }
                } else if (label.isNotEmpty() && !node.password) {
                    if (textParts.size < 24) textParts += label
                    val b = node.bounds
                    if (b != null && b.size >= 4 && textAnchors.size < 64) {
                        textAnchors += FastTextAnchor(label, b)
                    }
                }
            }

            val summary = textParts.joinToString(" | ").take(900)
            val sig = buildString {
                append(active.orEmpty()).append('|')
                append(summary.take(300)).append('|')
                elements.forEach { append(it.label).append(':').append(it.checked).append(';') }
            }
            return FastScreenSnapshot(
                observationId = observationId,
                activePackage = active,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                elements = elements,
                textSummary = summary,
                signature = sig,
                observeMs = observeMs,
                textAnchors = textAnchors,
            )
        }

        /** Build from a serialized `read_ui` JSON object (used by JevToolGateway and tests). */
        fun fromReadUi(
            json: JsonObject,
            maxElements: Int = 36,
            screenWidth: Int = 0,
            screenHeight: Int = 0,
            observeMs: Long = 0L,
        ): FastScreenSnapshot {
            val active = json.s("activePackage")
            val obsId = json.s("observationId") ?: "ui-0"
            val nodes = (json["nodes"] as? JsonArray).orEmpty().mapNotNull { el ->
                val n = el as? JsonObject ?: return@mapNotNull null
                val id = n.s("nodeId") ?: return@mapNotNull null
                val ancestor = (n["clickableAncestor"] as? JsonObject)?.let { anc ->
                    anc.s("nodeId")?.let { ancId ->
                        UiNode(
                            nodeId = ancId, text = null, contentDescription = null, resourceId = null,
                            className = anc.s("class"), bounds = anc.bounds(),
                            enabled = true, clickable = true, scrollable = false, focused = false, packageName = active,
                        )
                    }
                }
                UiNode(
                    nodeId = id,
                    text = n.s("text"),
                    contentDescription = n.s("contentDescription"),
                    resourceId = n.s("resourceId"),
                    className = n.s("class"),
                    bounds = n.bounds(),
                    enabled = (n["enabled"] as? JsonPrimitive)?.booleanOrNull ?: true,
                    clickable = (n["clickable"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    scrollable = (n["scrollable"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    focused = (n["focused"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    packageName = n.s("package") ?: active,
                    password = (n["password"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    checkable = (n["checkable"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    checked = (n["checked"] as? JsonPrimitive)?.booleanOrNull ?: false,
                    clickableAncestor = ancestor,
                )
            }
            return fromObservation(obsId, UiObservation(active, nodes), screenWidth, screenHeight, maxElements, observeMs)
        }

        private fun shortRole(className: String?, editable: Boolean, checkable: Boolean, scrollable: Boolean): String = when {
            editable -> "input"
            checkable -> "toggle"
            className?.endsWith("ImageButton") == true || className?.endsWith("ImageView") == true -> "icon"
            className?.endsWith("Button") == true -> "btn"
            scrollable -> "list"
            else -> "item"
        }

        private fun JsonObject.s(name: String): String? =
            (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

        private fun JsonObject.bounds(): List<Int>? =
            (this["bounds"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }?.takeIf { it.size == 4 }
    }
}

/** One direct screen tool call emitted by a live multimodal model (Experiment B). */
data class LiveScreenToolCall(
    val id: String,
    val name: String,
    val args: JsonObject,
)

/** Result returned straight into the live model's `toolResponse`, including compact screen feedback. */
data class LiveScreenToolResult(
    val ok: Boolean,
    val summary: String,
    val screenContext: String? = null,
    val elapsedMs: Long = 0L,
    val freshFrame: RealtimeVideoFrame? = null,
)

/**
 * Bridge owned by `:app` and passed into `:voice` (`GeminiLiveVoice`) so the live call can
 * execute fast direct screen actions without `:voice` depending on `:a11y` or `:device-tools`.
 */
interface LiveScreenHandler {
    val enabled: Boolean
    val hasJev: Boolean
    suspend fun execute(call: LiveScreenToolCall): LiveScreenToolResult
}

/** Configuration for Experiment A: goal-driven fast System-1 screen pilot powered by TypeSafe Jev. */
data class FastPilotSpec(
    val goal: String,
    val model: String = JevClient.DEFAULT_MODEL,
    val maxSteps: Int = 12,
    val durationMs: Long = 45_000L,
    val minConfidence: Double = 0.45,
    val doneThreshold: Double = 0.85,
    val visionFallback: Boolean = true,
    val textToType: String? = null,
    val stayInPackage: String? = null,
    val settleWaitMs: Long = 900L,
) {
    init {
        require(goal.isNotBlank()) { "goal is required" }
        require(maxSteps in 1..40) { "maxSteps must be 1..40" }
        require(durationMs in 2_000L..180_000L) { "durationMs must be 2000..180000" }
    }
}

sealed interface FastPilotAction {
    data class TapElement(val element: FastScreenElement) : FastPilotAction
    data class TapPoint(val x: Int, val y: Int, val label: String) : FastPilotAction
    data class Scroll(val direction: String) : FastPilotAction
    data class TypeText(val text: String, val submit: Boolean) : FastPilotAction
    data class PressKey(val keycode: String) : FastPilotAction
}

data class FastPilotStepLog(
    val step: Int,
    val mode: String,
    val observeMs: Long,
    val jevMs: Long,
    val actionMs: Long,
    val confidence: Double,
    val doneScore: Double,
    val outcome: String,
    val did: String,
)

data class FastPilotReport(
    val goal: String,
    val completed: Boolean,
    val ended: String,
    val steps: List<FastPilotStepLog>,
    val totalMs: Long,
) {
    val avgJevMs: Long get() = steps.map { it.jevMs }.filter { it > 0 }.let { if (it.isEmpty()) 0L else it.sum() / it.size }
    val avgStepMs: Long get() = steps.map { it.observeMs + it.jevMs + it.actionMs }.let { if (it.isEmpty()) 0L else it.sum() / it.size }

    fun render(): String = buildString {
        append("ok: ").append(completed || ended == "completed").append('\n')
        append("goal: ").append(SecretRedactor.redactUiText(goal).take(120)).append('\n')
        append("ended: ").append(ended)
            .append(" · steps=").append(steps.size)
            .append(" · total=").append(totalMs).append("ms")
            .append(" · avgJev=").append(avgJevMs).append("ms")
            .append(" · avgStep=").append(avgStepMs).append("ms")
        steps.forEach { s ->
            append("\n- #").append(s.step)
                .append(" [").append(s.mode).append("] ")
                .append(s.outcome)
            if (s.did.isNotBlank()) append(": ").append(SecretRedactor.redactUiText(s.did).take(80))
            append(" (obs ").append(s.observeMs).append("ms, jev ").append(s.jevMs)
                .append("ms, act ").append(s.actionMs).append("ms, conf ")
                .append((s.confidence * 100).toInt()).append("%, done ")
                .append((s.doneScore * 100).toInt()).append("%)")
        }
    }
}

/**
 * Experiment A: general-purpose fast System-1 screen pilot powered by TypeSafe Jev.
 *
 * Uses Accessibility elements as the primary choice list (~150-350ms per decision, zero pixel drift),
 * falls back to Jev's experimental `box` + image grounding when A11y has too few elements or Jev asks
 * for vision, and stops cleanly for a higher-level planner whenever confidence is too low.
 */
class FastJevPilot(
    private val jev: JevAsk,
    private val observe: suspend () -> FastScreenSnapshot?,
    private val captureFrame: (suspend () -> FastScreenFrame?)? = null,
    private val awaitChange: (suspend (Long) -> Boolean)? = null,
    private val execute: suspend (FastPilotAction, FastScreenSnapshot) -> JevPerformed,
    private val onNote: (String) -> Unit = {},
    private val isRevoked: () -> Boolean = { false },
    private val nanoTime: () -> Long = System::nanoTime,
) {
    suspend fun run(spec: FastPilotSpec): FastPilotReport {
        val started = nanoTime()
        val deadline = started + spec.durationMs * 1_000_000L
        val logs = mutableListOf<FastPilotStepLog>()
        val history = mutableListOf<String>()
        var typedAlready = false
        var forceVisionNext = false
        var ended = "maxSteps"
        var completed = false

        for (step in 1..spec.maxSteps) {
            currentCoroutineContext().ensureActive()
            if (isRevoked()) { ended = "stopped"; break }
            if (nanoTime() >= deadline) { ended = "time limit"; break }

            val obsStart = nanoTime()
            val screen = observe()
            val obsMs = ((nanoTime() - obsStart) / 1_000_000L).coerceAtLeast(0L)
            if (screen == null) {
                ended = "could not read screen"
                break
            }
            if (spec.stayInPackage != null && screen.activePackage != null && screen.activePackage != spec.stayInPackage) {
                ended = "left ${spec.stayInPackage} (now ${screen.activePackage})"
                break
            }

            val useVision = spec.visionFallback && captureFrame != null && (forceVisionNext || screen.elements.size < 2)
            forceVisionNext = false

            val result = if (useVision) {
                runVisionStep(step, spec, screen, obsMs, history)
            } else {
                runA11yStep(step, spec, screen, obsMs, history, canType = !typedAlready && !spec.textToType.isNullOrBlank())
            }

            if (result.forceVisionRetry && spec.visionFallback && captureFrame != null) {
                forceVisionNext = true
                logs += result.log
                continue
            }
            logs += result.log
            if (result.completed) {
                completed = true
                ended = "completed"
                break
            }
            if (result.stopReason != null) {
                ended = result.stopReason
                break
            }
            if (result.typed) typedAlready = true
            if (result.didSummary.isNotBlank()) history += result.didSummary
            if (isRevoked()) { ended = "stopped"; break }
            awaitChange?.invoke(spec.settleWaitMs)
        }

        val totalMs = ((nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        return FastPilotReport(spec.goal, completed, ended, logs, totalMs)
    }

    private data class StepOutcome(
        val log: FastPilotStepLog,
        val completed: Boolean = false,
        val stopReason: String? = null,
        val forceVisionRetry: Boolean = false,
        val typed: Boolean = false,
        val didSummary: String = "",
    )

    private suspend fun runA11yStep(
        step: Int,
        spec: FastPilotSpec,
        screen: FastScreenSnapshot,
        obsMs: Long,
        history: List<String>,
        canType: Boolean,
    ): StepOutcome {
        val optionMap = LinkedHashMap<String, FastScreenElement>()
        val criteria = buildJsonObject {
            screen.elements.forEach { el ->
                val tag = el.compactTag().take(180)
                optionMap[tag] = el
                put(tag, JsonNull)
            }
            put(OPT_SCROLL_DOWN, JsonPrimitive("Scroll down to reveal more content"))
            put(OPT_SCROLL_UP, JsonPrimitive("Scroll up to see earlier content"))
            put(OPT_BACK, JsonPrimitive("Navigate back to the previous screen"))
            if (canType) put(OPT_TYPE, JsonPrimitive("Type the target text into the focused input field"))
            if (spec.visionFallback && captureFrame != null) {
                put(OPT_NEED_VISION, JsonPrimitive("Target element is missing from the text list; locate it visually"))
            }
            put(OPT_NEED_PLANNER, JsonPrimitive("Cannot decide safely or needs a full reasoning model"))
        }

        val state = buildJsonObject {
            put("goal", spec.goal)
            put("app", screen.activePackage ?: "unknown")
            put("screen_text", screen.textSummary.take(900))
            if (history.isNotEmpty()) {
                put("recent_actions", buildJsonArray { history.takeLast(5).forEach { add(JsonPrimitive(it)) } })
            }
        }
        val questions = buildJsonObject {
            put("done", buildJsonObject {
                put("type", "noul")
                put("instructions", "Has the user's goal '${spec.goal}' already been completely achieved on this screen?")
            })
            put("next", buildJsonObject {
                put("type", "choice")
                put("instructions", "Pick the single best next UI element or action to directly achieve the goal: '${spec.goal}'. Avoid repeating failed actions.")
                put("criteria", criteria)
            })
        }

        val reply = try {
            jev.ask(spec.model, state, questions)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return StepOutcome(
                FastPilotStepLog(step, "a11y", obsMs, 0, 0, 0.0, 0.0, "jev_error", failure.message.orEmpty()),
                stopReason = "jev failed: ${failure.message.orEmpty().take(100)}",
            )
        }

        val doneScore = reply.answers["done"]?.noul ?: 0.0
        val nextAns = reply.answers["next"]
        val choice = nextAns?.choice
        val conf = nextAns?.confidence ?: 0.0

        if (doneScore >= spec.doneThreshold) {
            onNote("Jev: goal done (${(doneScore * 100).toInt()}%)")
            return StepOutcome(
                FastPilotStepLog(step, "a11y", obsMs, reply.ms, 0, conf, doneScore, "completed", "goal reached"),
                completed = true,
            )
        }
        if (choice == null || choice == OPT_NEED_PLANNER) {
            return StepOutcome(
                FastPilotStepLog(step, "a11y", obsMs, reply.ms, 0, conf, doneScore, "handed_off", "needs planner"),
                stopReason = "needs planner",
            )
        }
        if (choice == OPT_NEED_VISION) {
            return StepOutcome(
                FastPilotStepLog(step, "a11y", obsMs, reply.ms, 0, conf, doneScore, "switch_to_vision", "requested box grounding"),
                forceVisionRetry = true,
            )
        }
        if (conf < spec.minConfidence) {
            return StepOutcome(
                FastPilotStepLog(step, "a11y", obsMs, reply.ms, 0, conf, doneScore, "low_confidence", choice),
                stopReason = "low confidence (${(conf * 100).toInt()}% < ${(spec.minConfidence * 100).toInt()}%)",
            )
        }

        val action: FastPilotAction = when (choice) {
            OPT_SCROLL_DOWN -> FastPilotAction.Scroll("down")
            OPT_SCROLL_UP -> FastPilotAction.Scroll("up")
            OPT_BACK -> FastPilotAction.PressKey("back")
            OPT_TYPE -> FastPilotAction.TypeText(spec.textToType.orEmpty(), submit = true)
            else -> optionMap[choice]?.let { FastPilotAction.TapElement(it) }
                ?: return StepOutcome(
                    FastPilotStepLog(step, "a11y", obsMs, reply.ms, 0, conf, doneScore, "unknown_choice", choice),
                    stopReason = "choice not matched",
                )
        }

        onNote("Jev (${reply.ms}ms): ${choice.take(36)}")
        val actStart = nanoTime()
        val performed = execute(action, screen)
        val actMs = ((nanoTime() - actStart) / 1_000_000L).coerceAtLeast(0L)
        val outcome = if (performed.ok) "acted" else "action_failed"
        return StepOutcome(
            FastPilotStepLog(step, "a11y", obsMs, reply.ms, actMs, conf, doneScore, outcome, performed.did),
            stopReason = if (!performed.ok) performed.did else null,
            typed = action is FastPilotAction.TypeText && performed.ok,
            didSummary = performed.did,
        )
    }

    private suspend fun runVisionStep(
        step: Int,
        spec: FastPilotSpec,
        screen: FastScreenSnapshot,
        obsMs: Long,
        history: List<String>,
    ): StepOutcome {
        val frame = captureFrame?.invoke() ?: return StepOutcome(
            FastPilotStepLog(step, "box", obsMs, 0, 0, 0.0, 0.0, "no_frame", "screen capture unavailable"),
            stopReason = "vision frame unavailable",
        )
        val totalObsMs = obsMs + frame.captureMs
        val state = buildJsonObject {
            put("goal", spec.goal)
            put("screenshot", "screen")
            if (history.isNotEmpty()) {
                put("recent_actions", buildJsonArray { history.takeLast(5).forEach { add(JsonPrimitive(it)) } })
            }
        }
        val questions = buildJsonObject {
            put("done", buildJsonObject {
                put("type", "noul")
                put("instructions", "Has the goal '${spec.goal}' already been achieved in `screenshot`?")
            })
            put("target", buildJsonObject {
                put("type", "box")
                put("instructions", "The single UI button, icon, or element in `screenshot` to tap next to achieve: ${spec.goal}")
            })
        }

        val reply = try {
            jev.askWithAssets(spec.model, state, questions, mapOf("screen" to frame.dataUri()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return StepOutcome(
                FastPilotStepLog(step, "box", totalObsMs, 0, 0, 0.0, 0.0, "jev_error", failure.message.orEmpty()),
                stopReason = "jev vision failed: ${failure.message.orEmpty().take(100)}",
            )
        }

        val doneScore = reply.answers["done"]?.noul ?: 0.0
        val boxAns = reply.answers["target"]
        val box = boxAns?.box
        val conf = boxAns?.confidence ?: 0.0

        if (doneScore >= spec.doneThreshold) {
            return StepOutcome(
                FastPilotStepLog(step, "box", totalObsMs, reply.ms, 0, conf, doneScore, "completed", "goal reached"),
                completed = true,
            )
        }
        if (box == null || !box.valid() || conf < spec.minConfidence) {
            return StepOutcome(
                FastPilotStepLog(step, "box", totalObsMs, reply.ms, 0, conf, doneScore, "no_box", "box missing or low confidence"),
                stopReason = "vision box unavailable or low confidence",
            )
        }
        val displayW = screen.screenWidth.takeIf { it > 0 } ?: frame.width
        val displayH = screen.screenHeight.takeIf { it > 0 } ?: frame.height
        val (px, py) = box.centerPx(displayW, displayH)
        onNote("Jev box (${reply.ms}ms): ($px,$py)")
        val actStart = nanoTime()
        val performed = execute(FastPilotAction.TapPoint(px, py, "Jev box"), screen)
        val actMs = ((nanoTime() - actStart) / 1_000_000L).coerceAtLeast(0L)
        return StepOutcome(
            FastPilotStepLog(step, "box", totalObsMs, reply.ms, actMs, conf, doneScore, if (performed.ok) "acted" else "action_failed", performed.did),
            stopReason = if (!performed.ok) performed.did else null,
            didSummary = performed.did,
        )
    }

    companion object {
        const val OPT_SCROLL_DOWN = "ACTION:SCROLL_DOWN"
        const val OPT_SCROLL_UP = "ACTION:SCROLL_UP"
        const val OPT_BACK = "ACTION:BACK"
        const val OPT_TYPE = "ACTION:TYPE_TEXT"
        const val OPT_NEED_VISION = "ACTION:NEED_VISION"
        const val OPT_NEED_PLANNER = "ACTION:NEED_PLANNER"
    }
}
