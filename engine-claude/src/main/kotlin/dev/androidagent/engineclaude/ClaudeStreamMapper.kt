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

package dev.androidagent.engineclaude

import dev.androidagent.core.CompactResult
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitReached
import dev.androidagent.core.SecretRedactor
import dev.androidagent.core.TokenUsage
import dev.androidagent.engineclaude.ClaudeProtocol.string
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.UUID

/**
 * Turns the output of one `claude` chat process into [EngineEvent]s.
 *
 * Not thread-safe: the owner serialises calls. It never does IO, so it is
 * tested line by line against recorded output.
 *
 * **Which turn a line belongs to.** The CLI runs one cycle per user message
 * it dequeues. Every frame the app writes carries a `uuid`, and the CLI
 * echoes it (`command_lifecycle` "started", and the `user` replay) before the
 * cycle's output. A cycle started by a frame of the running turn belongs to
 * it. One started by a frame of a turn that already ended (a steer that lost
 * the race with the turn's `result`, such as a child chat's update) gets a
 * turn of its own, as a woken cycle does ([TurnStarted.wake]), so it is
 * shown and can use the tools; only when the app has already begun its next
 * turn does it belong to nobody, its text hidden and its tools refused.
 * Echoes of uuids the app never wrote
 * (the CLI's own messages) change nothing. When the CLI is idle a new turn
 * owns the next cycle at once, so a CLI that stops echoing still works.
 *
 * **A cycle the CLI starts by itself.** When a background task (a shell
 * command or monitor the model left running) finishes while the CLI is idle,
 * the CLI reports `task_notification` and then runs a cycle of its own, with
 * no frame from the app. That cycle becomes a turn here ([TurnStarted.wake]),
 * so the app shows it, serves its tools and can stop it, instead of it working
 * unseen on the computer. It does so at the cycle's first sign of work: for a
 * task that was still running when an earlier process of the chat ended, the
 * CLI opens a cycle and closes it at once with an empty `result`, and there is
 * nothing to show. That result can come while the app's next message already
 * waits, so a result the CLI marks as a notice's own never ends a turn whose
 * message has not started ([Turn.claimed]).
 *
 * **Final answer.** The last text of a completed turn is sent again with
 * phase `final_answer` just before `TurnFinished`: the same item id and text,
 * so the chat only marks it final. Text followed by a tool call is commentary.
 */
internal class ClaudeStreamMapper(
    private val threadId: String,
    private val workspace: File? = null,
    private val zone: ZoneId = ZoneId.systemDefault(),
    private val clock: () -> Instant = Instant::now,
) {
    class Turn(val turnId: String, val internal: Boolean) {
        val frames: MutableSet<String> = mutableSetOf()
        @Volatile var interruptRequested = false
        var rejection: String? = null
        /** Set with [rejection]: the account is out of usage, until this reset. */
        var limit: LimitReached? = null
        var syntheticError: String? = null
        var workStarted = false
        /** Whether the CLI has started on a frame of this turn; until then no `result` is about it. */
        var claimed = false
            internal set
        var authRetries = 0
        var ended = false
            internal set
        var error: String? = null
            internal set
        /** What the CLI reported when this turn compacted the chat. */
        var compact: CompactResult? = null
            internal set
        /** Completes with the final status once the turn has ended. */
        val done = CompletableDeferred<String>()
    }

    sealed interface Signal {
        data class Emit(val event: EngineEvent) : Signal
        data class ControlResponse(val requestId: String, val response: JsonObject?, val error: String?) : Signal
        data class ControlRequest(val requestId: String, val request: JsonObject) : Signal
        data class Init(val message: JsonObject) : Signal
        data class Ended(val turn: Turn, val status: String) : Signal
        data class RetryAuth(val turn: Turn) : Signal
    }

    /** The turn the app considers running. */
    var active: Turn? = null
        private set

    /** The turn the CLI's current cycle belongs to; null for an orphan cycle or none. */
    private var owner: Turn? = null
    private var busy = false
    private val retired = LinkedHashSet<String>()
    private var messageId: String? = null
    private var textIndex: Int? = null
    /** The start of the streaming text block, held back while it may still be [NO_RESPONSE]. */
    private var heldText: StringBuilder? = null
    /** Whether the streaming text block has shown anything yet; until then its leading blanks are dropped. */
    private var textShown = false
    private var generatedText = 0
    private var lastText: EngineEvent.MessageCompleted? = null
    private val builtinTools = mutableMapOf<String, Pair<String, String>>()
    /** The chat's last counts. A turn's result has its totals; each model call, the context size. */
    private var usage: TokenUsage? = null
    /** Background tasks the CLI runs now, by task id: what each one does. */
    private val backgroundTasks = linkedMapOf<String, String>()
    /** A background task finished while the CLI was idle, so its next cycle is the CLI's own: why. */
    private var wake: String? = null
    /** Why the cycle that just opened by itself did so, until it shows work or ends. */
    private var opening: String? = null

    fun begin(turnId: String, frameUuid: String, internal: Boolean = false): Turn {
        check(active == null) { "A turn is already running in this chat." }
        val turn = Turn(turnId, internal).also { it.frames += frameUuid }
        active = turn
        // A cycle that opened for a notice and has shown nothing yet becomes this turn's.
        if (!busy || opening != null) owner = turn
        opening = null
        lastText = null
        builtinTools.clear()
        return turn
    }

    /** A steer or other extra frame that belongs to [turn]. */
    fun addFrame(turn: Turn, frameUuid: String) {
        turn.frames += frameUuid
    }

    /** Only an explicitly rejected pre-work authentication cycle may be replayed. */
    fun replayAuth(turn: Turn, frameUuid: String): Boolean {
        if (active !== turn || turn.ended || turn.interruptRequested || turn.workStarted) return false
        turn.syntheticError = null
        turn.frames += frameUuid
        owner = turn
        return true
    }

    /**
     * The turn a tool call from the CLI right now belongs to, or null when
     * none may run: no turn, an orphan cycle, compaction, or a stop.
     */
    fun toolTurn(): Turn? = owner?.takeIf { it === active && !it.internal && !it.ended && !it.interruptRequested }

    /**
     * The turn whose visible messages the current cycle writes, also after a
     * stop was asked: what it shows the user before ending is the user's too.
     */
    fun shownTurn(): Turn? = cycleTurn()?.takeIf { !it.internal }

    /** The CLI's background tasks that are still running, for a stop to end them too. */
    fun backgroundTaskIds(): List<String> = backgroundTasks.keys.toList()

    /** Forget [turn] without any event, for a turn whose frame never reached the CLI. */
    fun abandon(turn: Turn) {
        if (turn.ended) return
        turn.ended = true
        retire(turn)
        turn.done.complete("failed")
    }

    /**
     * End [turn] with [status]. Idempotent: the watchdog and the reader can
     * both try, and only the first counts.
     */
    fun end(turn: Turn, status: String, error: String?): List<Signal> {
        if (turn.ended) return emptyList()
        turn.ended = true
        turn.error = error
        val signals = mutableListOf<Signal>()
        if (!turn.internal) {
            if (status == "completed") lastText?.let { signals += Signal.Emit(it.copy(phase = "final_answer")) }
            val limit = turn.limit?.takeIf { status == "failed" && error == turn.rejection }
            val left = if (status == "completed") backgroundTasks.values.toList() else emptyList()
            signals += Signal.Emit(EngineEvent.TurnFinished(status, error, threadId, turn.turnId, limitReached = limit, backgroundTasks = left))
        }
        signals += Signal.Ended(turn, status)
        retire(turn)
        turn.done.complete(status)
        return signals
    }

    /** The process is gone. A running turn fails, or reads as interrupted when a stop asked for it. */
    fun processEnded(detail: String): List<Signal> {
        busy = false
        owner = null
        wake = null
        opening = null
        backgroundTasks.clear()
        val turn = active?.takeIf { !it.ended } ?: return emptyList()
        if (turn.interruptRequested) return end(turn, "interrupted", null)
        val message = SecretRedactor.redact("Claude stopped unexpectedly${if (detail.isBlank()) "" else ": $detail"}")
        val signals = mutableListOf<Signal>()
        if (!turn.internal) signals += Signal.Emit(EngineEvent.Failure(message, threadId, turn.turnId))
        return signals + end(turn, "failed", message)
    }

    fun map(message: JsonObject): List<Signal> {
        val woken = opening?.takeIf { showsWork(message) }?.let(::wakeTurn)
        return listOfNotNull(woken) + signalsOf(message)
    }

    /** Whether the CLI's cycle calls the model, so it has something to show. */
    private fun showsWork(message: JsonObject): Boolean = when (message.string("type")) {
        "stream_event", "assistant" -> true
        "system" -> message.string("subtype") == "status" && message.string("status") == "requesting"
        else -> false
    }

    private fun signalsOf(message: JsonObject): List<Signal> = when (message.string("type")) {
        "control_response" -> controlResponse(message)
        "control_request" -> message.string("request_id").takeIf { it.isNotBlank() }?.let { id ->
            listOf(Signal.ControlRequest(id, message["request"] as? JsonObject ?: JsonObject(emptyMap())))
        }.orEmpty()
        "command_lifecycle" -> if (message.string("state") == "started") claim(message.string("command_uuid")) else emptyList()
        "system" -> system(message)
        "user" -> user(message)
        "stream_event" -> streamEvent(message)
        "assistant" -> assistant(message)
        "rate_limit_event" -> rateLimit(message)
        "result" -> result(message)
        else -> emptyList()
    }

    private fun controlResponse(message: JsonObject): List<Signal> {
        val response = message["response"] as? JsonObject ?: return emptyList()
        val id = response.string("request_id").ifBlank { return emptyList() }
        return if (response.string("subtype") == "success") {
            listOf(Signal.ControlResponse(id, response["response"] as? JsonObject ?: JsonObject(emptyMap()), null))
        } else {
            listOf(Signal.ControlResponse(id, null, response.string("error").ifBlank { "Claude refused the request" }))
        }
    }

    private fun claim(uuid: String): List<Signal> {
        if (uuid.isBlank()) return emptyList()
        val turn = active
        return when {
            turn != null && !turn.ended && uuid in turn.frames -> { owner = turn; turn.claimed = true; busy = true; emptyList() }
            // Busy means a cycle has started and its result has not come: this
            // frame was queued into that same cycle (the CLI merges messages
            // waiting together), so it stays that cycle's turn's. An idle CLI
            // is not busy even when a new turn already owns the next cycle.
            uuid in retired && busy && turn != null && owner === turn && !turn.ended -> { turn.frames += uuid; emptyList() }
            uuid in retired && turn == null -> {
                val woken = wakeTurn(LATE_MESSAGE)
                active?.run { frames += uuid; claimed = true }
                busy = true
                listOf(woken)
            }
            uuid in retired -> { owner = null; busy = true; emptyList() }
            else -> emptyList()
        }
    }

    /** The running turn, when this cycle is its own and it still takes output. */
    private fun cycleTurn(): Turn? = owner?.takeIf { it === active && !it.ended }

    private fun visibleTurn(message: JsonObject): Turn? {
        if (message["parent_tool_use_id"] is JsonPrimitive && message.string("parent_tool_use_id").isNotBlank()) return null
        return cycleTurn()?.takeIf { !it.internal }
    }

    private fun system(message: JsonObject): List<Signal> {
        val turn = visibleTurn(message)
        var shrunk: Signal? = null
        if (message.string("subtype") == "compact_boundary") {
            // A compaction the app asked for is internal and shows no events; keep its sizes for the caller.
            val compact = compactResult(message["compact_metadata"] as? JsonObject)
            (cycleTurn() ?: active)?.takeIf { it.internal && !it.ended }?.let { it.compact = compact }
            // The smaller context shows now, not at the next model call.
            shrunk = compact?.tokensAfter?.let(::contextChanged)
        }
        return listOfNotNull(shrunk) + systemEvents(message, turn)
    }

    private fun systemEvents(message: JsonObject, turn: Turn?): List<Signal> {
        return when (message.string("subtype")) {
            "init" -> {
                if (!busy && active == null) opening = wake
                wake = null
                busy = true
                listOf(Signal.Init(message))
            }
            "background_tasks_changed" -> {
                backgroundTasks.clear()
                (message["tasks"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }.forEach { task ->
                    val id = task.string("task_id").ifBlank { return@forEach }
                    backgroundTasks[id] = task.string("description").ifBlank { "Background task" }.take(MAX_COMMAND_SHOWN)
                }
                emptyList()
            }
            // While a cycle runs, the CLI folds the notification into it. Only
            // an idle CLI starts a cycle of its own for it.
            "task_notification" -> {
                if (!busy && active == null) wake = SecretRedactor.redactUiText(
                    message.string("summary").ifBlank { "A background task finished" }).take(MAX_COMMAND_SHOWN)
                emptyList()
            }
            "api_retry" -> turn?.let {
                val attempt = (message["attempt"] as? JsonPrimitive)?.longOrNull
                val max = (message["max_retries"] as? JsonPrimitive)?.longOrNull
                val text = if (attempt != null && max != null) "Retrying the request ($attempt of $max)" else "Retrying the request"
                listOf(Signal.Emit(EngineEvent.Activity(text, threadId, it.turnId)))
            }.orEmpty()
            "compact_boundary" -> turn?.let {
                listOf(Signal.Emit(EngineEvent.Activity("Making room in context", threadId, it.turnId)))
            }.orEmpty()
            else -> emptyList()
        }
    }

    /** A turn for the cycle the CLI starts by itself, owned at once so its output and tools are its own. */
    private fun wakeTurn(reason: String): Signal {
        val turn = Turn("wake-${UUID.randomUUID()}", internal = false)
        active = turn
        owner = turn
        opening = null
        lastText = null
        builtinTools.clear()
        return Signal.Emit(EngineEvent.TurnStarted(threadId, turn.turnId, wake = reason))
    }

    /** A usage event for a new context size; null when the size has not changed. */
    private fun contextChanged(context: Long): Signal? {
        if (usage?.context == context) return null
        val next = (usage ?: TokenUsage(0, 0, 0)).copy(context = context)
        usage = next
        return Signal.Emit(EngineEvent.UsageChanged(threadId, usage = next))
    }

    private fun compactResult(metadata: JsonObject?): CompactResult? {
        if (metadata == null) return null
        fun number(key: String) = (metadata[key] as? JsonPrimitive)?.longOrNull
        return CompactResult(number("pre_tokens"), number("post_tokens"), number("duration_ms"))
    }

    private fun user(message: JsonObject): List<Signal> {
        if ((message["isReplay"] as? JsonPrimitive)?.booleanOrNull == true) {
            claim(message.string("uuid"))
            return emptyList()
        }
        val turn = visibleTurn(message) ?: return emptyList()
        val content = (message["message"] as? JsonObject)?.get("content") as? JsonArray ?: return emptyList()
        return content.mapNotNull { element ->
            val block = element as? JsonObject ?: return@mapNotNull null
            if (block.string("type") != "tool_result") return@mapNotNull null
            val id = block.string("tool_use_id")
            val (title, detail) = builtinTools.remove(id) ?: return@mapNotNull null
            val failed = (block["is_error"] as? JsonPrimitive)?.booleanOrNull == true
            Signal.Emit(EngineEvent.ItemActivity(id, title, detail, if (failed) "failed" else "complete", threadId, turn.turnId))
        }
    }

    private fun streamEvent(message: JsonObject): List<Signal> {
        val turn = visibleTurn(message) ?: return emptyList()
        val event = message["event"] as? JsonObject ?: return emptyList()
        return when (event.string("type")) {
            "message_start" -> {
                messageId = (event["message"] as? JsonObject)?.string("id")?.ifBlank { null }
                textIndex = null
                emptyList()
            }
            "content_block_start" -> {
                val block = event["content_block"] as? JsonObject
                val index = (event["index"] as? JsonPrimitive)?.longOrNull?.toInt()
                when (block?.string("type")) {
                    "text" -> { textIndex = index; heldText = StringBuilder(); textShown = false; emptyList() }
                    "thinking", "redacted_thinking", "tool_use" -> {
                        turn.workStarted = true
                        listOf(Signal.Emit(EngineEvent.Activity("Working", threadId, turn.turnId)))
                    }
                    else -> emptyList()
                }
            }
            "content_block_delta" -> {
                val delta = event["delta"] as? JsonObject
                if (delta?.string("type") != "text_delta") return emptyList()
                val raw = delta.string("text").ifEmpty { return emptyList() }
                turn.workStarted = true
                val index = (event["index"] as? JsonPrimitive)?.longOrNull?.toInt() ?: textIndex
                val text = (if (index == textIndex) shownPart(raw) else raw).ifEmpty { return emptyList() }
                listOf(Signal.Emit(EngineEvent.TextDelta(text, threadId, turn.turnId, itemId(index))))
            }
            "content_block_stop" -> {
                val index = (event["index"] as? JsonPrimitive)?.longOrNull?.toInt()
                if (index != null && index == textIndex) {
                    // A block that only began like the stand-in is Mike's words after all.
                    val rest = heldText?.toString()?.trimStart().orEmpty()
                    heldText = null
                    textIndex = null
                    if (rest.isNotEmpty()) return listOf(Signal.Emit(EngineEvent.TextDelta(rest, threadId, turn.turnId, itemId(index))))
                }
                emptyList()
            }
            else -> emptyList()
        }
    }

    /**
     * What of [raw], the next piece of the streaming text block, the chat may
     * show. The block's start is held back while it still reads like
     * [NO_RESPONSE]; once it is the stand-in, the stand-in is dropped.
     */
    private fun shownPart(raw: String): String {
        val held = heldText
        if (held != null) {
            held.append(raw)
            val start = held.toString().trimStart()
            if (start.isEmpty() || start.length < NO_RESPONSE.length && NO_RESPONSE.startsWith(start)) return ""
            heldText = null
            return withoutNoResponse(start).also { if (it.isNotEmpty()) textShown = true }
        }
        if (textShown) return raw
        return raw.trimStart().also { if (it.isNotEmpty()) textShown = true }
    }

    private fun itemId(index: Int?): String? {
        val message = messageId ?: return null
        return if (index != null) "$message:$index" else null
    }

    private fun assistant(message: JsonObject): List<Signal> {
        val turn = visibleTurn(message) ?: return emptyList()
        val body = message["message"] as? JsonObject ?: return emptyList()
        val blocks = (body["content"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        // API failures come back as a made-up assistant message ("Invalid API
        // key · Please run /login"). It is the turn's error, not Mike's words.
        if (body.string("model") == "<synthetic>" || message.string("error").isNotBlank()) {
            // Its "No response requested." is neither an error nor an answer.
            blocks.filter { it.string("type") == "text" }.joinToString("\n") { it.string("text") }
                .let(::withoutNoResponse).trim()
                .takeIf { it.isNotEmpty() }?.let { turn.syntheticError = SecretRedactor.redactUiText(it) }
            return emptyList()
        }
        if (blocks.any { it.string("type") in setOf("tool_use", "thinking", "redacted_thinking") ||
                it.string("type") == "text" && it.string("text").isNotBlank() }) turn.workStarted = true
        val bodyId = body.string("id").ifBlank { null }
        if (bodyId != null && bodyId != messageId) { messageId = bodyId; textIndex = null }
        val signals = mutableListOf<Signal>()
        ClaudeProtocol.contextTokens(body)?.let(::contextChanged)?.let { signals += it }
        for (block in blocks) {
            when (block.string("type")) {
                "text" -> {
                    val text = withoutNoResponse(block.string("text"))
                    if (text.isBlank()) continue
                    val itemId = itemId(textIndex) ?: "${bodyId ?: "message"}:t${generatedText++}"
                    val completed = EngineEvent.MessageCompleted(text, threadId, turn.turnId, itemId, "commentary")
                    lastText = completed
                    signals += Signal.Emit(completed)
                }
                "tool_use" -> {
                    lastText = null
                    val name = block.string("name")
                    val id = block.string("id")
                    if (name.startsWith("mcp__") || id.isBlank()) continue
                    val input = block["input"] as? JsonObject ?: JsonObject(emptyMap())
                    val (title, activity) = builtinTitle(name)
                    val detail = builtinDetail(input)
                    builtinTools[id] = title to detail
                    signals += Signal.Emit(EngineEvent.ItemActivity(id, title, detail, "streaming", threadId, turn.turnId))
                    signals += Signal.Emit(EngineEvent.Activity(activity, threadId, turn.turnId))
                }
            }
        }
        return signals
    }

    private fun builtinTitle(name: String): Pair<String, String> = when (name) {
        "Read" -> "Read file" to "Reading session files"
        "Edit" -> "Edit file" to "Updating session files"
        "Write" -> "Write file" to "Updating session files"
        "Glob" -> "Find files" to "Looking through session files"
        "Grep" -> "Search files" to "Looking through session files"
        "Skill" -> "Load skill" to "Loading a skill"
        // Only a computer's Claude Code has a shell.
        "Bash", "PowerShell" -> "Run command" to "Running a command"
        else -> "Tool: $name" to "Working"
    }

    private fun builtinDetail(input: JsonObject): String {
        // What a search looks for says more than where it looks.
        val pattern = input.string("pattern")
        if (pattern.isNotBlank()) return pattern
        val path = input.string("file_path").ifBlank { input.string("path") }
        if (path.isNotBlank()) return relative(path)
        return input.string("skill").ifBlank { input.string("command").take(MAX_COMMAND_SHOWN) }
    }

    private fun relative(path: String): String {
        val root = workspace?.absolutePath?.trimEnd('/', '\\') ?: return path
        return if (path.startsWith("$root/") || path.startsWith("$root\\")) path.substring(root.length + 1) else path
    }

    private fun rateLimit(message: JsonObject): List<Signal> {
        val info = message["rate_limit_info"] as? JsonObject ?: return emptyList()
        cycleTurn()?.let { turn ->
            ClaudeProtocol.rejectionMessage(info, zone, clock())?.let {
                turn.rejection = it
                turn.limit = LimitReached(ClaudeProtocol.rejectionReset(info), EngineKind.CLAUDE)
            }
        }
        val limits = ClaudeProtocol.parseRateLimits(info)
        return if (limits.isEmpty()) emptyList() else listOf(Signal.Emit(EngineEvent.UsageChanged(null, limits = limits)))
    }

    private fun result(message: JsonObject): List<Signal> {
        busy = false
        opening = null
        // The CLI closed a notice's cycle; the turn's own message is still in its queue.
        val waiting = cycleTurn()?.takeIf { it.frames.isNotEmpty() && !it.claimed && !it.interruptRequested && ofNotice(message) }
        val turn = if (waiting == null) cycleTurn() else null
        owner = waiting
        val signals = mutableListOf<Signal>()
        ClaudeProtocol.parseUsage(message)?.let { totals ->
            val merged = totals.copy(context = usage?.context, contextWindow = totals.contextWindow ?: usage?.contextWindow)
            usage = merged
            signals += Signal.Emit(EngineEvent.UsageChanged(threadId, usage = merged))
        }
        if (turn == null) return signals
        val failed = (message["is_error"] as? JsonPrimitive)?.booleanOrNull == true || message.string("subtype") != "success"
        val status = when {
            turn.interruptRequested -> "interrupted"
            failed -> "failed"
            else -> "completed"
        }
        val error = if (status == "failed") errorOf(message, turn) else null
        // A command the CLI answers itself (`/context`, `/usage`) never calls
        // the model: its answer is a made-up assistant message and the result's
        // text, with no turn of Mike's own words around it.
        if (status == "completed" && !turn.internal && !turn.workStarted && lastText == null) {
            val answer = SecretRedactor.redactUiText(withoutNoResponse(message.string("result")).trim()).ifEmpty { turn.syntheticError.orEmpty() }
            if (answer.isNotEmpty()) {
                val completed = EngineEvent.MessageCompleted(answer, threadId, turn.turnId, "command:${turn.turnId}", "commentary")
                lastText = completed
                signals += Signal.Emit(completed)
            }
        }
        if (status == "failed" && !turn.internal && !turn.workStarted && turn.authRetries == 0 &&
            error?.startsWith("Failed to refresh OAuth token:", ignoreCase = true) == true &&
            error.contains("Claude Code process is refreshing it", ignoreCase = true)) {
            turn.authRetries++
            retired += turn.frames
            while (retired.size > MAX_RETIRED) retired.remove(retired.first())
            turn.frames.clear()
            return signals + Signal.RetryAuth(turn)
        }
        return signals + end(turn, status, error)
    }

    /** Whether [message], a `result`, is for the CLI's own notice of a background task. */
    private fun ofNotice(message: JsonObject): Boolean =
        (message["origin"] as? JsonObject)?.string("kind") == "task-notification"

    private fun errorOf(message: JsonObject, turn: Turn): String {
        turn.rejection?.let { return it }
        val text = message.string("result").trim().ifBlank { null }
            ?: turn.syntheticError
            ?: (message["errors"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("[ede_diagnostic]") }
                .joinToString("; ").ifBlank { null }
            ?: (message["api_error_status"] as? JsonPrimitive)?.contentOrNull?.let { "The Claude service answered with HTTP $it" }
            ?: "Claude could not finish (${message.string("subtype").ifBlank { "unknown error" }})"
        return SecretRedactor.redactUiText(text).take(2_000)
    }

    private fun retire(turn: Turn) {
        retired += turn.frames
        while (retired.size > MAX_RETIRED) retired.remove(retired.first())
        if (active === turn) active = null
        if (owner === turn) owner = null
        lastText = null
        builtinTools.clear()
    }

    internal companion object {
        const val MAX_RETIRED = 256
        const val MAX_COMMAND_SHOWN = 400
        /** Why a cycle runs after its turn ended: a message that came as the reply was finishing. */
        const val LATE_MESSAGE = "Continuing with a message that arrived as the last reply ended"

        /**
         * Claude Code's stand-in for "the model had nothing to say": its own
         * made-up reply to a cycle that needs no answer, and the words the
         * model itself writes for a message that is only a status update (a
         * child chat's update, a finished background task). Never Mike's words.
         */
        const val NO_RESPONSE = "No response requested."

        /** [text] without a leading [NO_RESPONSE] and the blank space after it. */
        fun withoutNoResponse(text: String): String {
            val start = text.trimStart()
            return if (start.startsWith(NO_RESPONSE)) start.removePrefix(NO_RESPONSE).trimStart() else text
        }
    }
}
