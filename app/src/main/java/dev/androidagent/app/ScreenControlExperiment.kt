/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import dev.androidagent.a11y.A11yDeviceTools
import dev.androidagent.a11y.A11yServiceHandle
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.FastJevPilot
import dev.androidagent.core.FastPilotAction
import dev.androidagent.core.FastPilotSpec
import dev.androidagent.core.FastScreenFrame
import dev.androidagent.core.FastScreenSnapshot
import dev.androidagent.core.JevClient
import dev.androidagent.core.JevCredential
import dev.androidagent.core.JevPerformed
import dev.androidagent.core.LiveScreenHandler
import dev.androidagent.core.LiveScreenToolCall
import dev.androidagent.core.LiveScreenToolResult
import dev.androidagent.core.OverlayPhase
import dev.androidagent.core.OverlayState
import dev.androidagent.core.RealtimeVideoFrame
import dev.androidagent.core.VoicePhase
import dev.androidagent.core.VoiceState
import dev.androidagent.voice.GeminiComputerUseClient
import dev.androidagent.voice.GeminiLiveVoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.util.UUID

/**
 * Dev-only settings for Experiment A (Fast Jev System-1 Pilot + Vision `box`) and
 * Experiment B (Skydive-style Gemini Live Screen Control).
 */
object ScreenControlExperiment {
    private const val PREFS = "screen_control_experiment"
    private const val KEY_LIVE_SCREEN = "live_screen_control"
    private const val KEY_HIGHLIGHTS = "visual_highlights"
    private const val KEY_JEV_VISION = "jev_vision_box"
    private const val KEY_GEMINI_FALLBACK = "gemini_visual_fallback"
    private const val KEY_GEMINI_MODEL = "gemini_grounder_model"

    val enabled: Boolean get() = BuildConfig.FLAVOR == "dev"

    fun liveScreenControl(context: Context): Boolean =
        enabled && prefs(context).getBoolean(KEY_LIVE_SCREEN, false)

    fun setLiveScreenControl(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_LIVE_SCREEN, on).apply()

    fun visualHighlights(context: Context): Boolean =
        enabled && prefs(context).getBoolean(KEY_HIGHLIGHTS, true)

    fun setVisualHighlights(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_HIGHLIGHTS, on).apply()

    fun jevVisionBox(context: Context): Boolean =
        enabled && prefs(context).getBoolean(KEY_JEV_VISION, true)

    fun setJevVisionBox(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_JEV_VISION, on).apply()

    fun geminiVisualFallback(context: Context): Boolean =
        enabled && prefs(context).getBoolean(KEY_GEMINI_FALLBACK, true)

    fun setGeminiVisualFallback(context: Context, on: Boolean) =
        prefs(context).edit().putBoolean(KEY_GEMINI_FALLBACK, on).apply()

    fun geminiGrounderModel(context: Context): String =
        prefs(context).getString(KEY_GEMINI_MODEL, GeminiComputerUseClient.DEFAULT_MODEL)
            ?.takeIf { it.isNotBlank() } ?: GeminiComputerUseClient.DEFAULT_MODEL

    fun setGeminiGrounderModel(context: Context, model: String) =
        prefs(context).edit().putString(KEY_GEMINI_MODEL, model).apply()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * Connects Experiment B (`GeminiLiveVoice`) to Android Accessibility, visual tap highlights,
 * live differential JPEG frame streaming (~1 FPS), and Experiment A (`FastJevPilot`).
 *
 * Uses its own [A11yDeviceTools] instance armed strictly for the lifetime of an active live call
 * and revoked immediately on hang-up or Stop, keeping all `SendGuard`, `ownWindowContains`, and
 * approval boundaries identical to regular agent runs.
 */
class LiveScreenActionBridge(
    private val context: Context,
    private val scope: CoroutineScope,
    private val a11y: A11yDeviceTools,
    private val overlay: ControlOverlay,
    private val jevCredential: () -> JevCredential?,
    private val geminiKey: () -> String?,
    private val liveVoice: () -> GeminiLiveVoice,
) : LiveScreenHandler {
    private val grounder = GeminiComputerUseClient()
    private val scratchDir = File(context.cacheDir, "live-screen-session")
    private val actionMutex = Mutex()
    @Volatile private var streamJob: Job? = null
    @Volatile private var activeCallId: String? = null
    @Volatile private var lastSnapshot: FastScreenSnapshot? = null
    @Volatile private var revoked = true

    override val enabled: Boolean
        get() = ScreenControlExperiment.liveScreenControl(context) && A11yServiceHandle.connected

    override val hasJev: Boolean
        get() = jevCredential() != null

    /** Start/stop streaming automatically as the Gemini Live voice session opens and closes. */
    fun watchVoice(voiceState: StateFlow<VoiceState>) {
        scope.launch {
            voiceState.collect { state ->
                val live = liveVoice()
                if (state.active && state.phase != VoicePhase.STARTING && live.screenControlActive) {
                    val key = state.threadId ?: "active"
                    if (activeCallId != key) startSession(key)
                } else if (activeCallId != null) {
                    stopSession()
                }
            }
        }
    }

    /** Immediate revocation (called by Stop button or call hang-up). */
    fun stopSession() {
        val hadSession = activeCallId != null || !revoked
        revoked = true
        activeCallId = null
        streamJob?.cancel()
        streamJob = null
        a11y.revoke()
        lastSnapshot = null
        if (hadSession) overlay.hide()
    }

    private fun startSession(sessionKey: String) {
        stopSession()
        revoked = false
        activeCallId = sessionKey
        a11y.beginRun("live-screen-$sessionKey", scratchDir)
        streamJob = scope.launch(Dispatchers.IO) {
            runCatching { overlay.showState(OverlayState(OverlayPhase.RUNNING, "Live screen ready")) }
            streamLoop()
        }
    }

    private suspend fun streamLoop() {
        var lastFrame: FastScreenFrame? = null
        var lastSig: String? = null
        var lastFrameSentAt = 0L
        while (currentCoroutineContext().isActive && !revoked) {
            val live = liveVoice()
            if (!live.screenControlActive) break

            val snapshot = runCatching { a11y.readFastSnapshot(settleMs = 80L, maxElements = 36) }.getOrNull()
            if (snapshot != null) {
                lastSnapshot = snapshot
                if (snapshot.signature != lastSig && live.appendScreenContext(snapshot.toCompactPrompt())) {
                    lastSig = snapshot.signature
                }
            }

            val frame = runCatching { a11y.captureFastFrame(maxSide = 768, quality = 68) }.getOrNull()
            if (frame != null) {
                val now = System.currentTimeMillis()
                val changedEnough = frame.diffBits(lastFrame) >= FRAME_DIFF_BITS
                val keepaliveDue = now - lastFrameSentAt >= FRAME_KEEPALIVE_MS
                if (changedEnough || keepaliveDue) {
                    if (live.appendVideoFrame(RealtimeVideoFrame(frame.data, frame.mimeType))) {
                        lastFrame = frame
                        lastFrameSentAt = now
                    }
                }
            }

            // Wake immediately on UI change or pace cleanly around Gemini Live's 1 FPS video cap.
            a11y.awaitScreenSignal(STREAM_POLL_MS)
        }
    }

    override suspend fun execute(call: LiveScreenToolCall): LiveScreenToolResult = actionMutex.withLock {
        if (revoked) return@withLock LiveScreenToolResult(false, "Live screen control was stopped.")
        val started = System.nanoTime()
        runCatching { overlay.showState(OverlayState(OverlayPhase.CONTROLLING, "Live: ${call.name.removePrefix("screen_")}")) }
        val result = try {
            when (call.name) {
                GeminiLiveVoice.TOOL_SCREEN_TAP -> executeTap(call.args)
                GeminiLiveVoice.TOOL_SCREEN_TYPE -> executeType(call.args)
                GeminiLiveVoice.TOOL_SCREEN_SCROLL -> executeScroll(call.args)
                GeminiLiveVoice.TOOL_SCREEN_KEY -> executeKey(call.args)
                GeminiLiveVoice.TOOL_SCREEN_OPEN -> executeOpen(call.args)
                GeminiLiveVoice.TOOL_SCREEN_MARK -> executeMark(call.args)
                GeminiLiveVoice.TOOL_SCREEN_FAST_GOAL -> executeFastGoal(call.args)
                else -> LiveScreenToolResult(false, "Unknown live screen tool: ${call.name}")
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            LiveScreenToolResult(false, failure.message ?: "Screen action failed.")
        }
        val elapsedMs = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0L)
        if (!revoked) {
            runCatching { overlay.updateState(OverlayState(OverlayPhase.RUNNING, "Live (${elapsedMs}ms)")) }
        }
        result.copy(elapsedMs = elapsedMs)
    }

    private suspend fun executeTap(args: JsonObject): LiveScreenToolResult {
        val target = args.str("target")
        val nx = args.dbl("x")
        val ny = args.dbl("y")
        val longPress = args["longPress"]?.jsonPrimitive?.booleanOrNull == true
        val snapshot = a11y.readFastSnapshot(settleMs = 40L, maxElements = 36) ?: lastSnapshot

        // 1. Prefer deterministic Accessibility hit by #index or visible label.
        val resolved = if (target != null && snapshot != null) snapshot.resolveTarget(target) else null
        if (resolved != null && snapshot != null) {
            val center = resolved.centerPx()
            if (longPress && center != null) {
                return performLongPress(center.first, center.second, resolved.label.take(18))
            }
            center?.let { (cx, cy) -> flashIfEnabled(cx, cy, resolved.label.take(18)) }
            val r = a11y.invoke("tap_node", buildJsonObject {
                put("nodeId", resolved.handleId)
                put("observationId", snapshot.observationId)
            })
            return afterAction(r.success, if (r.success) "Tapped ${resolved.compactTag()}" else r.text.take(120))
        }

        // 1b. Non-clickable visible text anchor (e.g. WhatsApp message bubbles for long-press/edit).
        val textCenter = if (target != null && snapshot != null) snapshot.resolveTextCenter(target) else null
        if (target != null && textCenter != null) {
            val (px, py) = textCenter
            if (longPress) return performLongPress(px, py, target.take(18))
            flashIfEnabled(px, py, target.take(18))
            val r = a11y.invoke("tap", buildJsonObject { put("x", px); put("y", py) })
            return afterAction(r.success, if (r.success) "Tapped '$target' at ($px,$py)" else r.text.take(120))
        }

        // 2. Normalized 0..1000 coordinates supplied by Gemini Live.
        if (nx != null && ny != null) {
            val (w, h) = a11y.displayDimensions()
            val (px, py) = FastScreenSnapshot.normToPx(nx, ny, w, h)
            if (longPress) return performLongPress(px, py, target?.take(18) ?: "Hold")
            flashIfEnabled(px, py, target?.take(18) ?: "Tap")
            val r = a11y.invoke("tap", buildJsonObject { put("x", px); put("y", py) })
            return afterAction(r.success, if (r.success) "Tapped ($px,$py)" else r.text.take(120))
        }

        // 3. Visual fallback when a descriptive label wasn't in the A11y tree (games/canvas/WebView).
        if (target != null && ScreenControlExperiment.geminiVisualFallback(context)) {
            val key = geminiKey()
            val frame = a11y.captureFastFrame(maxSide = 960, quality = 72)
            if (key != null && frame != null) {
                val (w, h) = a11y.displayDimensions()
                val grounded = grounder.ground(key, frame, target, w, h, ScreenControlExperiment.geminiGrounderModel(context))
                if (grounded.found) {
                    val tag = grounded.label.ifEmpty { target }.take(18)
                    if (longPress) return performLongPress(grounded.pxX, grounded.pxY, tag)
                    flashIfEnabled(grounded.pxX, grounded.pxY, tag)
                    val r = a11y.invoke("tap", buildJsonObject { put("x", grounded.pxX); put("y", grounded.pxY) })
                    return afterAction(
                        r.success,
                        if (r.success) "Visual-tapped '${grounded.label.ifEmpty { target }}' at (${grounded.pxX},${grounded.pxY}) (${grounded.ms}ms)"
                        else r.text.take(120),
                    )
                }
            }
        }
        return LiveScreenToolResult(false, "Could not locate target '${target ?: "none"}'. Provide #index from [SCREEN] or normalized x,y (0..1000).")
    }

    private suspend fun performLongPress(px: Int, py: Int, label: String): LiveScreenToolResult {
        flashIfEnabled(px, py, "Hold: $label".take(20))
        val r = a11y.invoke("swipe", buildJsonObject {
            put("x1", px); put("y1", py); put("x2", px); put("y2", py); put("durationMs", 700)
        })
        return afterAction(r.success, if (r.success) "Long-pressed '$label' at ($px,$py)" else r.text.take(120), settleTimeoutMs = 500L)
    }

    private suspend fun executeType(args: JsonObject): LiveScreenToolResult {
        val text = args.str("text") ?: return LiveScreenToolResult(false, "text is required.")
        val target = args.str("target")
        val submit = args["submit"]?.jsonPrimitive?.booleanOrNull ?: false
        val snapshot = a11y.readFastSnapshot(settleMs = 40L, maxElements = 36) ?: lastSnapshot
        val field = if (target != null && snapshot != null) snapshot.resolveTarget(target) else null
        val r = if (field != null && snapshot != null) {
            field.centerPx()?.let { (cx, cy) -> flashIfEnabled(cx, cy, "Type") }
            a11y.invoke("set_text", buildJsonObject {
                put("nodeId", field.nodeId)
                put("observationId", snapshot.observationId)
                put("text", text)
                put("submit", submit)
            })
        } else {
            a11y.invoke("type_text", buildJsonObject {
                put("text", text)
                put("submit", submit)
            })
        }
        return afterAction(r.success, if (r.success) "Typed ${text.length} chars" else r.text.take(120))
    }

    private suspend fun executeScroll(args: JsonObject): LiveScreenToolResult {
        val dir = args.str("direction")?.lowercase() ?: "down"
        val repeat = (args["repeat"]?.jsonPrimitive?.intOrNull ?: 1).coerceIn(1, 5)
        val (w, h) = a11y.displayDimensions()
        val vertical = dir == "up" || dir == "down"
        var succeeded = 0
        var lastError = ""
        repeat(repeat) { step ->
            if (revoked) return LiveScreenToolResult(false, "Live screen control was stopped.")
            val snapshot = a11y.readFastSnapshot(settleMs = 25L, maxElements = 36) ?: lastSnapshot
            // Pick the largest scrollable container that matches the scroll axis (ignore thin horizontal filter bars on vertical scrolls).
            val scrollable = snapshot?.elements
                ?.filter { it.scrollable }
                ?.filter { el ->
                    val b = el.bounds ?: return@filter false
                    if (b.size < 4) return@filter false
                    val bw = (b[2] - b[0]).coerceAtLeast(0)
                    val bh = (b[3] - b[1]).coerceAtLeast(0)
                    if (vertical) bh >= (h * 25) / 100 else bw >= (w * 40) / 100
                }
                ?.maxByOrNull { el ->
                    val b = el.bounds!!
                    (b[2] - b[0]).toLong().coerceAtLeast(0L) * (b[3] - b[1]).toLong().coerceAtLeast(0L)
                }
            var r = if (scrollable != null && dir in setOf("up", "down", "left", "right")) {
                a11y.invoke("scroll_node", buildJsonObject {
                    put("nodeId", scrollable.nodeId)
                    put("observationId", snapshot.observationId)
                    put("direction", dir)
                })
            } else null
            // Always fall back to a real physical swipe gesture when scroll_node refuses (e.g. RecyclerView / filter strip mismatch).
            if (r == null || !r.success) {
                val (x1, y1, x2, y2) = when (dir) {
                    "up" -> listOf(w / 2, (h * 28) / 100, w / 2, (h * 78) / 100)
                    "left" -> listOf((w * 20) / 100, h / 2, (w * 80) / 100, h / 2)
                    "right" -> listOf((w * 80) / 100, h / 2, (w * 20) / 100, h / 2)
                    else -> listOf(w / 2, (h * 75) / 100, w / 2, (h * 25) / 100)
                }
                r = a11y.invoke("swipe", buildJsonObject {
                    put("x1", x1); put("y1", y1); put("x2", x2); put("y2", y2); put("durationMs", 240)
                })
            }
            if (r.success) {
                succeeded++
                if (step + 1 < repeat) a11y.awaitScreenSignal(260L)
            } else {
                lastError = r.text.take(120)
                return@repeat
            }
        }
        val ok = succeeded > 0
        val label = if (repeat > 1) "Scrolled $dir x$succeeded" else "Scrolled $dir"
        return afterAction(ok, if (ok) label else lastError.ifEmpty { "Scroll $dir failed" })
    }

    private suspend fun executeKey(args: JsonObject): LiveScreenToolResult {
        val key = args.str("key")?.lowercase() ?: return LiveScreenToolResult(false, "key is required.")
        val r = a11y.invoke("key", buildJsonObject { put("keycode", key) })
        return afterAction(r.success, if (r.success) "Pressed $key" else r.text.take(120))
    }

    private suspend fun executeOpen(args: JsonObject): LiveScreenToolResult {
        val query = args.str("app") ?: return LiveScreenToolResult(false, "app is required.")
        val pkg = resolvePackage(query) ?: return LiveScreenToolResult(false, "No installed app matches '$query'.")
        val r = a11y.invoke("open_app", buildJsonObject { put("package", pkg) })
        return afterAction(r.success, if (r.success) "Opened $pkg" else r.text.take(120), settleTimeoutMs = 900L)
    }

    private fun executeMark(args: JsonObject): LiveScreenToolResult {
        val nx = args.dbl("x") ?: return LiveScreenToolResult(false, "x (0..1000) is required.")
        val ny = args.dbl("y") ?: return LiveScreenToolResult(false, "y (0..1000) is required.")
        val label = args.str("label") ?: "Here"
        val (w, h) = a11y.displayDimensions()
        val (px, py) = FastScreenSnapshot.normToPx(nx, ny, w, h)
        overlay.flashTarget(px, py, label)
        return LiveScreenToolResult(true, "Highlighted '$label' at ($px,$py).")
    }

    private suspend fun executeFastGoal(args: JsonObject): LiveScreenToolResult {
        val cred = jevCredential() ?: return LiveScreenToolResult(false, "Jev is not enabled in Settings.")
        val goal = args.str("goal") ?: return LiveScreenToolResult(false, "goal is required.")
        val maxSteps = (args["maxSteps"]?.jsonPrimitive?.intOrNull ?: 8).coerceIn(1, 15)
        val pilot = FastJevPilot(
            jev = JevClient.http(cred.key),
            observe = { a11y.readFastSnapshot(settleMs = 90L, maxElements = 36) },
            captureFrame = if (ScreenControlExperiment.jevVisionBox(context)) ({ a11y.captureFastFrame(maxSide = 960, quality = 72) }) else null,
            awaitChange = { ms -> a11y.awaitScreenSignal(ms) },
            execute = { action, snapshot -> performPilotAction(action, snapshot) },
            onNote = { note -> runCatching { overlay.updateState(OverlayState(OverlayPhase.CONTROLLING, note)) } },
            isRevoked = { revoked || jevCredential()?.key != cred.key },
        )
        val report = pilot.run(FastPilotSpec(goal = goal, maxSteps = maxSteps, visionFallback = ScreenControlExperiment.jevVisionBox(context)))
        val fresh = a11y.readFastSnapshot(settleMs = 80L, maxElements = 36)?.also { lastSnapshot = it }
        val frame = a11y.captureFastFrame(maxSide = 768, quality = 68)
        return LiveScreenToolResult(
            ok = report.completed || report.steps.any { it.outcome == "acted" },
            summary = "Jev pilot ${report.ended} (${report.steps.size} steps, avg ${report.avgJevMs}ms/decision).",
            screenContext = fresh?.toCompactPrompt(),
            freshFrame = frame?.let { RealtimeVideoFrame(it.data, it.mimeType) },
        )
    }

    private suspend fun performPilotAction(action: FastPilotAction, snapshot: FastScreenSnapshot): JevPerformed {
        val r = when (action) {
            is FastPilotAction.TapElement -> {
                action.element.centerPx()?.let { (cx, cy) -> flashIfEnabled(cx, cy, action.element.label.take(18)) }
                a11y.invoke("tap_node", buildJsonObject {
                    put("nodeId", action.element.handleId); put("observationId", snapshot.observationId)
                })
            }
            is FastPilotAction.TapPoint -> {
                flashIfEnabled(action.x, action.y, action.label)
                a11y.invoke("tap", buildJsonObject { put("x", action.x); put("y", action.y) })
            }
            is FastPilotAction.Scroll -> {
                val scrollable = snapshot.elements.firstOrNull { it.scrollable }
                if (scrollable != null) {
                    a11y.invoke("scroll_node", buildJsonObject {
                        put("nodeId", scrollable.nodeId); put("observationId", snapshot.observationId); put("direction", action.direction)
                    })
                } else {
                    val (w, h) = a11y.displayDimensions()
                    val down = action.direction == "down"
                    a11y.invoke("swipe", buildJsonObject {
                        put("x1", w / 2); put("y1", if (down) (h * 7) / 10 else (h * 3) / 10)
                        put("x2", w / 2); put("y2", if (down) (h * 3) / 10 else (h * 7) / 10); put("durationMs", 220)
                    })
                }
            }
            is FastPilotAction.TypeText -> a11y.invoke("type_text", buildJsonObject { put("text", action.text); put("submit", action.submit) })
            is FastPilotAction.PressKey -> a11y.invoke("key", buildJsonObject { put("keycode", action.keycode) })
        }
        return JevPerformed(r.success, if (r.success) r.text.take(80) else r.text.take(100))
    }

    private suspend fun afterAction(ok: Boolean, summary: String, settleTimeoutMs: Long = 380L): LiveScreenToolResult {
        if (ok) a11y.awaitScreenSignal(settleTimeoutMs)
        val fresh = runCatching { a11y.readFastSnapshot(settleMs = 80L, maxElements = 36) }.getOrNull()?.also { lastSnapshot = it }
        val frame = runCatching { a11y.captureFastFrame(maxSide = 768, quality = 68) }.getOrNull()
        return LiveScreenToolResult(
            ok = ok,
            summary = summary,
            screenContext = fresh?.toCompactPrompt(),
            freshFrame = frame?.let { RealtimeVideoFrame(it.data, it.mimeType) },
        )
    }

    private fun flashIfEnabled(x: Int, y: Int, label: String?) {
        if (ScreenControlExperiment.visualHighlights(context)) overlay.flashTarget(x, y, label)
    }

    private fun resolvePackage(query: String): String? {
        val pm = context.packageManager
        val q = query.trim()
        if (q.contains('.') && pm.getLaunchIntentForPackage(q) != null) return q
        val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), PackageManager.MATCH_ALL)
        val exact = launchable.firstOrNull { it.loadLabel(pm).toString().equals(q, ignoreCase = true) }
        if (exact != null) return exact.activityInfo.packageName
        return launchable.firstOrNull {
            it.loadLabel(pm).toString().contains(q, ignoreCase = true) ||
                it.activityInfo.packageName.contains(q, ignoreCase = true)
        }?.activityInfo?.packageName
    }

    private fun JsonObject.str(name: String): String? =
        (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    private fun JsonObject.dbl(name: String): Double? =
        (this[name] as? JsonPrimitive)?.doubleOrNull

    companion object {
        private const val FRAME_DIFF_BITS = 3
        private const val FRAME_KEEPALIVE_MS = 5_000L
        private const val STREAM_POLL_MS = 950L
    }
}

/** Result of one contender in the live phone A/B Screen Control Benchmark. */
data class ScreenBenchmarkRow(
    val engine: String,
    val ok: Boolean,
    val observeMs: Long,
    val modelMs: Long,
    val targetText: String,
    val point: Pair<Int, Int>? = null,
    val confidence: Double? = null,
    val error: String? = null,
) {
    val totalMs: Long get() = observeMs + modelMs
}

data class ScreenBenchmarkReport(
    val query: String,
    val appPackage: String?,
    val a11yCount: Int,
    val frameKb: Int,
    val rows: List<ScreenBenchmarkRow>,
)

/**
 * Side-by-side live phone A/B benchmark: compares Jev A11y (`choice`), Jev Vision (`box`),
 * and Gemini Flash (`0..1000` grounding) on the exact same live Android screen and flashes
 * each predicted target on the overlay without clicking anything destructive.
 */
class ScreenControlBenchmark(
    private val context: Context,
    private val a11y: A11yDeviceTools,
    private val overlay: ControlOverlay,
    private val jevCredential: () -> JevCredential?,
    private val geminiKey: () -> String?,
) {
    private val gemini = GeminiComputerUseClient()

    suspend fun run(query: String, countdownSec: Int = 3): ScreenBenchmarkReport = withContext(Dispatchers.IO) {
        for (sec in countdownSec downTo 1) {
            runCatching { overlay.showState(OverlayState(OverlayPhase.RUNNING, "A/B in ${sec}s — open target app")) }
            delay(1_000L)
        }
        runCatching { overlay.updateState(OverlayState(OverlayPhase.THINKING, "A/B capturing screen…")) }
        val snapshot = a11y.readFastSnapshot(settleMs = 80L, maxElements = 36)
        val frame = a11y.captureFastFrame(maxSide = 960, quality = 72)
        val (w, h) = a11y.displayDimensions()
        val rows = mutableListOf<ScreenBenchmarkRow>()

        val jevCred = jevCredential()
        if (jevCred != null && snapshot != null && snapshot.elements.isNotEmpty()) {
            rows += benchJevA11y(jevCred.key, query, snapshot)
        } else if (jevCred == null) {
            rows += ScreenBenchmarkRow("Jev A11y (choice)", false, 0, 0, "-", error = "Enable Jev key in Settings > Jev")
        } else {
            rows += ScreenBenchmarkRow("Jev A11y (choice)", false, snapshot?.observeMs ?: 0, 0, "-", error = "No A11y elements on screen")
        }

        if (jevCred != null && frame != null) {
            rows += benchJevBox(jevCred.key, query, frame, w, h)
        } else if (jevCred != null) {
            rows += ScreenBenchmarkRow("Jev Vision (box)", false, 0, 0, "-", error = "Screenshot capture unavailable")
        }

        val gKey = geminiKey()
        val gModel = ScreenControlExperiment.geminiGrounderModel(context)
        if (gKey != null && frame != null) {
            val res = gemini.ground(gKey, frame, query, w, h, gModel)
            val pt = if (res.found) res.pxX to res.pxY else null
            if (pt != null && ScreenControlExperiment.visualHighlights(context)) {
                overlay.flashTarget(pt.first, pt.second, "Gemini ${res.ms}ms")
                delay(650L)
            }
            rows += ScreenBenchmarkRow(
                engine = "Gemini ($gModel)",
                ok = res.found && res.error == null,
                observeMs = frame.captureMs,
                modelMs = res.ms,
                targetText = if (res.found) "${res.label.ifEmpty { "hit" }} (${res.pxX},${res.pxY})" else "not found",
                point = pt,
                confidence = res.confidence,
                error = res.error,
            )
        } else if (gKey == null) {
            rows += ScreenBenchmarkRow("Gemini ($gModel)", false, 0, 0, "-", error = "Add Gemini key in Settings > Microphone")
        }

        runCatching { overlay.finish(OverlayState(OverlayPhase.DONE, "A/B complete")) }
        ScreenBenchmarkReport(
            query = query,
            appPackage = snapshot?.activePackage,
            a11yCount = snapshot?.elements?.size ?: 0,
            frameKb = (frame?.data?.size ?: 0) / 1024,
            rows = rows,
        )
    }

    private suspend fun benchJevA11y(key: String, query: String, snapshot: FastScreenSnapshot): ScreenBenchmarkRow {
        val optionMap = LinkedHashMap<String, Pair<Int, Int>?>()
        val criteria = buildJsonObject {
            snapshot.elements.forEach { el ->
                val tag = el.compactTag().take(180)
                optionMap[tag] = el.centerPx()
                put(tag, JsonNull)
            }
        }
        val state = buildJsonObject {
            put("app", snapshot.activePackage ?: "unknown")
            put("screen_text", snapshot.textSummary.take(800))
        }
        val questions = buildJsonObject {
            put("pick", buildJsonObject {
                put("type", "choice")
                put("instructions", "Choose the single UI element matching: $query")
                put("criteria", criteria)
            })
        }
        return try {
            val reply = JevClient.http(key).ask(JevClient.DEFAULT_MODEL, state, questions)
            val ans = reply.answers["pick"]
            val pt = ans?.choice?.let { optionMap[it] }
            if (pt != null && ScreenControlExperiment.visualHighlights(context)) {
                overlay.flashTarget(pt.first, pt.second, "Jev A11y ${reply.ms}ms")
                delay(650L)
            }
            ScreenBenchmarkRow(
                engine = "Jev A11y (choice)",
                ok = ans?.choice != null,
                observeMs = snapshot.observeMs,
                modelMs = reply.ms,
                targetText = ans?.choice?.take(56) ?: "no choice",
                point = pt,
                confidence = ans?.confidence,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            ScreenBenchmarkRow("Jev A11y (choice)", false, snapshot.observeMs, 0, "-", error = e.message?.take(100))
        }
    }

    private suspend fun benchJevBox(key: String, query: String, frame: FastScreenFrame, w: Int, h: Int): ScreenBenchmarkRow {
        val state = buildJsonObject { put("screenshot", "screen-img-1") }
        val questions = buildJsonObject {
            put("target", buildJsonObject {
                put("type", "box")
                put("instructions", "The UI element matching '$query' in `screenshot`")
            })
        }
        return try {
            val reply = JevClient.http(key).askWithAssets(
                JevClient.DEFAULT_MODEL,
                state,
                questions,
                mapOf("screen-img-1" to frame.dataUri()),
            )
            val ans = reply.answers["target"]
            val box = ans?.box
            val pt = box?.takeIf { it.valid() }?.centerPx(w, h)
            if (pt != null && ScreenControlExperiment.visualHighlights(context)) {
                overlay.flashTarget(pt.first, pt.second, "Jev box ${reply.ms}ms")
                delay(650L)
            }
            ScreenBenchmarkRow(
                engine = "Jev Vision (box)",
                ok = pt != null,
                observeMs = frame.captureMs,
                modelMs = reply.ms,
                targetText = pt?.let { "(${it.first},${it.second})" } ?: "no valid box",
                point = pt,
                confidence = ans?.confidence,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            ScreenBenchmarkRow("Jev Vision (box)", false, frame.captureMs, 0, "-", error = e.message?.take(100))
        }
    }
}
