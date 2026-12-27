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

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ClaudeTranscript
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.DeviceRuntimeContext
import dev.androidagent.core.EngineKind
import dev.androidagent.core.ReasoningEffortOption
import dev.androidagent.core.TokenUsage
import dev.androidagent.core.UsageLimit
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.io.File
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/** The session a new one goes on from, up to and including the message whose uuid is [point]. */
internal data class ClaudeOrigin(val threadId: String, val point: String)

/**
 * The wire shapes of `claude -p` in stream-json mode (Claude Code 2.1.293).
 *
 * Everything here is a pure function so the codec can be tested against
 * recorded lines without a process. Shapes were recorded from a real CLI:
 * `system/init`, `stream_event`, one-block `assistant` frames, `user` replays
 * carrying the frame `uuid`, `command_lifecycle`, `rate_limit_event` with
 * `unifiedWindows`, `result`, and `control_request` / `control_response`.
 */
internal object ClaudeProtocol {
    /** The only Claude Code version the app installs. `system/init` is checked against it. */
    const val PINNED_VERSION = "2.1.293"

    const val MCP_SERVER_NAME = "mike"
    const val MCP_TOOL_PREFIX = "mcp__${MCP_SERVER_NAME}__"

    /**
     * Built-in Claude Code tools a chat may use. File tools are confined to
     * the chat workspace by [ALLOWED_TOOLS]; `Skill` loads the on-device
     * skills. `Grep` and `Bash` stay off until they are proven on a phone.
     */
    val BUILTIN_TOOLS: List<String> = listOf("Read", "Edit", "Write", "Glob", "Skill")

    /**
     * Permission rules for `--permission-mode dontAsk`: anything not listed
     * is denied without a prompt. The `./` paths are relative to the working
     * directory, which is the chat workspace; `Edit` rules also cover `Write`.
     * Verified on a desktop CLI: a read or write outside the workspace is
     * denied, inside it succeeds.
     */
    val ALLOWED_TOOLS: List<String> = listOf("$MCP_TOOL_PREFIX*", "Read(./**)", "Edit(./**)", "Skill")

    /**
     * How a steer joins a running turn. `next` delivers it at the next model
     * call inside the same turn, so one `result` still ends the turn; a
     * desktop CLI honoured it. Kept in one place so a phone finding can flip
     * it to `now`.
     */
    const val STEER_PRIORITY = "next"

    const val DEFAULT_MODEL = "sonnet"
    val EFFORTS: List<String> = listOf("low", "medium", "high", "xhigh", "max")

    /** Environment for phone chat processes, on top of what the host sets. */
    val CHAT_ENV: Map<String, String> = mapOf(
        "ENABLE_TOOL_SEARCH" to "false",
        "MCP_TOOL_TIMEOUT" to "600000",
        "MCP_TIMEOUT" to "30000",
    )

    /** Keep the computer's own tool-search setting and Claude Code's default deferral. */
    val COMPUTER_CHAT_ENV: Map<String, String> = CHAT_ENV - "ENABLE_TOOL_SEARCH"

    /** Account connectors load only for metadata probes or explicitly enabled phone chats. */
    val ACCOUNT_ENV: Map<String, String> = mapOf("ENABLE_CLAUDEAI_MCP_SERVERS" to "true")

    /** Claude Code's switch for the 1M window; while set, the CLI keeps models at their standard window. */
    const val DISABLE_LONG_CONTEXT = "CLAUDE_CODE_DISABLE_1M_CONTEXT"

    /** [env] for a chat process, with the 1M window turned off unless [longContext]. */
    fun windowEnv(env: Map<String, String>, longContext: Boolean): Map<String, String> =
        if (longContext) env else env + (DISABLE_LONG_CONTEXT to "1")

    /**
     * [model] for a chat process. With the long window off, an explicit
     * `[1m]` alias is dropped, since the CLI refuses it then.
     */
    fun windowModel(model: String, longContext: Boolean): String =
        if (longContext) model else model.removeSuffix("[1m]")

    /** Arguments for one chat process. Never `--bare`: it ignores subscriptions. */
    fun chatArgs(
        sessionId: String,
        resume: Boolean,
        model: String,
        effort: String?,
        mcpConfig: String,
        systemPromptFile: String,
        accountTools: List<String> = emptyList(),
        from: ClaudeOrigin? = null,
    ): List<String> = buildList {
        add("-p")
        add("--input-format"); add("stream-json")
        add("--output-format"); add("stream-json")
        add("--verbose")
        add("--include-partial-messages")
        add("--replay-user-messages")
        addSession(sessionId, resume, from)
        add("--model"); add(model)
        if (effort != null) { add("--effort"); add(effort) }
        add("--tools"); add(BUILTIN_TOOLS.joinToString(","))
        if (accountTools.isEmpty()) add("--strict-mcp-config")
        add("--mcp-config"); add(mcpConfig)
        add("--allowedTools"); add((ALLOWED_TOOLS + accountTools).distinct().joinToString(","))
        add("--permission-mode"); add("dontAsk")
        // Only the app-owned user settings under the private HOME: that is
        // where the on-device skills are installed. Project and local
        // settings never apply.
        add("--setting-sources"); add("user")
        add("--system-prompt-file"); add(systemPromptFile)
    }

    /**
     * Arguments for a chat on one of the user's computers. Claude Code keeps
     * its own tools, settings, skills and MCP servers there, as when the user
     * runs it themselves; Mike's text is added to its system prompt, and the
     * phone tools are the one server Mike brings, allowed without a prompt
     * because the app has its own approvals for them. With [askUser], a tool
     * that needs permission asks over the control channel (`stdio`).
     */
    fun computerChatArgs(
        sessionId: String,
        resume: Boolean,
        model: String,
        effort: String?,
        mcpConfig: String,
        appendPromptFile: String,
        permissionMode: String,
        askUser: Boolean,
        from: ClaudeOrigin? = null,
    ): List<String> = buildList {
        add("-p")
        add("--input-format"); add("stream-json")
        add("--output-format"); add("stream-json")
        add("--verbose")
        add("--include-partial-messages")
        add("--replay-user-messages")
        addSession(sessionId, resume, from)
        add("--model"); add(model)
        if (effort != null) { add("--effort"); add(effort) }
        add("--mcp-config"); add(mcpConfig)
        add("--allowedTools"); add("$MCP_TOOL_PREFIX*")
        add("--permission-mode"); add(permissionMode)
        if (askUser) { add("--permission-prompt-tool"); add("stdio") }
        add("--append-system-prompt-file"); add(appendPromptFile)
    }

    /**
     * Which session the process works in: [sessionId] again, a new one under
     * that id, or a new one that starts with what [from] held up to its point.
     * Claude Code only reads the first session then; it stays as it is.
     */
    private fun MutableList<String>.addSession(sessionId: String, resume: Boolean, from: ClaudeOrigin?) {
        when {
            resume -> { add("--resume"); add(sessionId) }
            from != null -> {
                add("--resume"); add(from.threadId)
                add("--fork-session")
                add("--resume-session-at"); add(from.point)
                add("--session-id"); add(sessionId)
            }
            else -> { add("--session-id"); add(sessionId) }
        }
    }

    /**
     * A process that only answers control requests (`initialize`,
     * `get_usage`) and never gets a message. `--no-session-persistence`
     * (the SDK's `persistSession: false`) keeps it from writing a transcript.
     */
    fun probeArgs(): List<String> = listOf(
        "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
        "--tools", "", "--strict-mcp-config", "--setting-sources", "", "--no-session-persistence",
    )

    /**
     * [probeArgs] for the slash catalog: the answer lists a user's skills, so
     * the user settings load. On the phone those are the app's own
     * [BUILTIN_TOOLS] and skills; a computer keeps all its own settings.
     */
    fun commandProbeArgs(userSettingsOnly: Boolean): List<String> = buildList {
        add("-p"); add("--input-format"); add("stream-json"); add("--output-format"); add("stream-json"); add("--verbose")
        add("--tools"); add(if (userSettingsOnly) BUILTIN_TOOLS.joinToString(",") else "")
        add("--strict-mcp-config")
        if (userSettingsOnly) { add("--setting-sources"); add("user") }
        add("--no-session-persistence")
    }

    /** The model that starts a usage window: the smallest, since the answer is never read. */
    const val WINDOW_MODEL = "haiku"

    /**
     * A process that sends one short message to start the plan's 5-hour
     * window: no tools, no settings, no transcript, a one-line system prompt.
     */
    fun windowStartArgs(): List<String> = listOf(
        "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
        "--tools", "", "--strict-mcp-config", "--setting-sources", "", "--no-session-persistence",
        "--model", WINDOW_MODEL,
        "--system-prompt", "This is an automatic message from Hey Mike that starts the usage window. Reply with one word.",
    )

    /** Ephemeral, tool-less, no-transcript process for background text tasks such as memory consolidation. */
    fun oneShotArgs(systemPromptFile: String, model: String = WINDOW_MODEL): List<String> = listOf(
        "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
        "--tools", "", "--strict-mcp-config", "--setting-sources", "", "--no-session-persistence",
        "--model", model,
        "--system-prompt-file", systemPromptFile,
    )

    /** No user message, model request, transcript or project settings are needed to list account metadata. */
    fun accountProbeArgs(): List<String> = listOf(
        "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
        "--tools", "", "--setting-sources", "", "--no-session-persistence",
    )

    fun parseAccountServers(answer: JsonObject): List<dev.androidagent.core.connections.AccountConnector> =
        (answer["mcpServers"] as? JsonArray).orEmpty().mapNotNull { item ->
            val server = item as? JsonObject ?: return@mapNotNull null
            val scope = server.string("scope").ifEmpty { server.string("source") }
            if (scope != "claudeai") return@mapNotNull null
            val name = server.string("name").ifEmpty { return@mapNotNull null }
            val tools = (server["tools"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
            val reads = tools.filter { tool ->
                val annotation = tool["annotations"] as? JsonObject
                fun flag(key: String) = (annotation?.get(key) as? JsonPrimitive)?.booleanOrNull
                flag("readOnly") == true && flag("readOnlyHint") != false &&
                    flag("destructive") != true && flag("destructiveHint") != true
            }.map { it.string("name") }.filter { it.isNotBlank() }
            dev.androidagent.core.connections.AccountConnector(
                dev.androidagent.core.EngineKind.CLAUDE, name, server.string("status").ifEmpty { "unknown" },
                reads.map { "mcp__${toolServerName(name)}__$it" }, tools.size - reads.size,
            )
        }

    fun toolServerName(server: String): String = server.replace(Regex("[^A-Za-z0-9_-]"), "_")

    val AUTH_STATUS_ARGS = listOf("auth", "status", "--json")
    val AUTH_LOGIN_ARGS = listOf("auth", "login", "--claudeai")
    val AUTH_LOGOUT_ARGS = listOf("auth", "logout")

    private val SESSION_ID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** Claude takes only UUID session ids; anything else is not a Claude chat. */
    fun isSessionId(value: String?): Boolean = value != null && SESSION_ID.matches(value)

    private val MODEL_SHAPE = Regex("^[A-Za-z0-9][A-Za-z0-9._\\-\\[\\]]{0,79}$")
    private val MODEL_ALIASES = Regex("^(default|sonnet|opus|haiku|fable|opusplan)(\\[1m])?$")

    /**
     * The model to pass to `--model`. A value that is not a Claude model,
     * such as a Codex model id left over in the composer, falls back to the
     * default instead of failing the turn.
     */
    fun normalizeModel(model: String?, known: Collection<String> = emptyList()): String {
        val value = model?.trim().orEmpty()
        if (!MODEL_SHAPE.matches(value)) return DEFAULT_MODEL
        return if (value in known || MODEL_ALIASES.matches(value) || value.startsWith("claude-")) value else DEFAULT_MODEL
    }

    /** `--effort` value, or null to keep the model default. Codex-only levels are dropped. */
    fun normalizeEffort(effort: String?): String? = effort?.trim()?.lowercase()?.takeIf { it in EFFORTS }

    // ---- frames the app writes -------------------------------------------------

    /** One stream-json user message. [uuid] comes back in the replay and in `command_lifecycle`. */
    fun userFrame(uuid: String, content: JsonArray, priority: String? = null): JsonObject = buildJsonObject {
        put("type", "user")
        put("uuid", uuid)
        put("parent_tool_use_id", JsonNull)
        put("message", buildJsonObject {
            put("role", "user")
            put("content", content)
        })
        if (priority != null) put("priority", priority)
    }

    fun controlRequest(requestId: String, subtype: String, extra: JsonObject = JsonObject(emptyMap())): JsonObject = buildJsonObject {
        put("type", "control_request")
        put("request_id", requestId)
        put("request", JsonObject(mapOf("subtype" to JsonPrimitive(subtype)) + extra))
    }

    fun interruptRequest(requestId: String): JsonObject =
        controlRequest(requestId, "interrupt", buildJsonObject { put("cancel_queued", true) })

    /**
     * A chat's earlier turns as Claude Code transcript records, in the shape
     * `claude --resume` reads back: a user record with string content, an
     * assistant record with one text block, each naming the one before. The
     * first names [ClaudeTranscript.LEAF], the transcript's last message.
     * Checked against Claude Code 2.1: a resumed two-record file answered from it.
     */
    fun transcriptRecords(sessionId: String, cwd: String, turns: List<HandoffTurn>, now: Instant, uuid: () -> String): List<String> {
        var parent = ClaudeTranscript.LEAF
        return turns.mapIndexed { index, turn ->
            val id = uuid()
            buildJsonObject {
                put("parentUuid", parent)
                put("isSidechain", false)
                put("userType", "external")
                put("cwd", cwd)
                put("sessionId", sessionId)
                put("type", if (turn.role == HandoffTurn.USER) "user" else "assistant")
                put("uuid", id)
                put("timestamp", now.plusMillis(index.toLong()).toString())
                put("message", if (turn.role == HandoffTurn.USER) buildJsonObject {
                    put("role", "user")
                    put("content", turn.text)
                } else buildJsonObject {
                    put("id", "msg_heymike_" + id.replace("-", ""))
                    put("type", "message")
                    put("role", "assistant")
                    put("model", "heymike-handoff")
                    put("content", buildJsonArray { add(buildJsonObject { put("type", "text"); put("text", turn.text) }) })
                    put("stop_reason", "end_turn")
                    put("stop_sequence", JsonNull)
                    put("usage", buildJsonObject { put("input_tokens", 0); put("output_tokens", 0) })
                })
            }.toString().also { parent = id }
        }
    }

    /** End one background task the model left running (`stop_task` in `sdk.d.ts`). */
    fun stopTaskRequest(requestId: String, taskId: String): JsonObject =
        controlRequest(requestId, "stop_task", buildJsonObject { put("task_id", taskId) })

    /**
     * Ask for the plan limits behind `/usage`. No model call is made.
     *
     * Shape from `SDKControlGetUsageRequest` in `sdk.d.ts` of
     * `@anthropic-ai/claude-agent-sdk` 0.3.285, the SDK release of Claude
     * Code [PINNED_VERSION]. Its `usage_EXPERIMENTAL_MAY_CHANGE_DO_NOT_RELY_ON_THIS_API_YET({ skipBehaviors: true })`
     * writes `{"type":"control_request","request_id":…,"request":{"subtype":"get_usage","skip_behaviors":true}}`.
     * `skip_behaviors` skips the CLI's scan of local transcripts; only the
     * limits are wanted. The SDK calls it experimental, so a CLI that
     * refuses it is expected and the reply is read defensively.
     */
    fun usageRequest(requestId: String): JsonObject =
        controlRequest(requestId, "get_usage", buildJsonObject { put("skip_behaviors", true) })

    fun controlSuccess(requestId: String, response: JsonObject): JsonObject = buildJsonObject {
        put("type", "control_response")
        put("response", buildJsonObject {
            put("subtype", "success")
            put("request_id", requestId)
            put("response", response)
        })
    }

    fun controlError(requestId: String, error: String): JsonObject = buildJsonObject {
        put("type", "control_response")
        put("response", buildJsonObject {
            put("subtype", "error")
            put("request_id", requestId)
            put("error", error)
        })
    }

    /** Reply to a CLI-side control request. Permission prompts are denied; nothing else is served. */
    fun answerControlRequest(requestId: String, request: JsonObject): JsonObject =
        if (request.string("subtype") == "can_use_tool") {
            controlSuccess(requestId, buildJsonObject {
                put("behavior", "deny")
                put("message", "Hey Mike does not allow this tool here.")
            })
        } else {
            controlError(requestId, "Not supported by Hey Mike")
        }

    /** Largest picture sent inline. The API refuses bigger ones. */
    const val MAX_IMAGE_BYTES = 5L * 1024 * 1024

    private val SKILL_NAME = Regex("^[A-Za-z0-9][A-Za-z0-9_:.\\-]{0,63}$")

    const val PLAN_INSTRUCTION =
        "Plan mode: before you act, reply with a short numbered plan and ask the user to agree to it. " +
            "Do not call any tool that changes something on the phone or in the files until the user agrees."

    /**
     * The content blocks of one turn, in order: the trusted runtime
     * snapshot, the pictures, the plan-mode instruction, then the prompt. A
     * skill becomes a `/name` prefix, which the CLI expands; the other blocks
     * still reach the model.
     */
    fun turnContent(
        prompt: String,
        images: List<File>,
        skillName: String?,
        capabilities: DeviceCapabilities?,
        planMode: Boolean,
        now: ZonedDateTime = ZonedDateTime.now(),
    ): JsonArray = buildJsonArray {
        capabilities?.let { add(textBlock(DeviceRuntimeContext.render(it, now))) }
        images.forEach { file -> add(imageBlock(file)) }
        if (planMode) add(textBlock(PLAN_INSTRUCTION))
        val skill = skillName?.trim()?.takeIf { SKILL_NAME.matches(it) }
        add(textBlock(if (skill != null) "/$skill ${withoutSkillMention(prompt, skill)}".trimEnd() else prompt))
    }

    /** A skill the user picked is sent as `/name`; the `$name` the composer put in front of the words is dropped. */
    private fun withoutSkillMention(prompt: String, skill: String): String {
        val text = prompt.trimStart()
        val mention = "\$$skill"
        return if (text.startsWith(mention) && (text.length == mention.length || text[mention.length].isWhitespace())) {
            text.substring(mention.length).trimStart()
        } else prompt
    }

    fun textBlock(text: String): JsonObject = buildJsonObject { put("type", "text"); put("text", text) }

    internal fun imageBlock(file: File): JsonObject {
        if (!file.isFile || file.length() > MAX_IMAGE_BYTES) {
            return textBlock("[The attached picture ${file.name} could not be sent: it is missing or larger than 5 MB.]")
        }
        return buildJsonObject {
            put("type", "image")
            put("source", buildJsonObject {
                put("type", "base64")
                put("media_type", mediaType(file))
                put("data", Base64.getEncoder().encodeToString(file.readBytes()))
            })
        }
    }

    private fun mediaType(file: File): String = when (file.extension.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        else -> "image/png"
    }

    // ---- things the app reads --------------------------------------------------

    /**
     * `claude auth status` JSON. Only the documented fields are read; the
     * app never opens the files under `CLAUDE_CONFIG_DIR`.
     */
    fun parseAuthStatus(stdout: String): AccountStatus {
        val value = firstJsonObject(stdout) ?: return AccountStatus(false, SIGN_IN_LABEL)
        val signedIn = (value["loggedIn"] as? JsonPrimitive)?.booleanOrNull == true
        if (!signedIn) return AccountStatus(false, SIGN_IN_LABEL)
        val label = value.string("email").trim().ifBlank { "Signed in to Claude" }
        return AccountStatus(true, label)
    }

    const val SIGN_IN_LABEL = "Sign in to Claude"

    private val LOGIN_URL = Regex("""https://[^\s<>"']+""")

    /**
     * The sign-in link from `claude auth login` output. A link counts only
     * once the whitespace after it has arrived, so a line read in pieces is
     * never returned cut short.
     */
    fun parseLoginUrl(output: String): String? {
        for (match in LOGIN_URL.findAll(output)) {
            val end = match.range.last + 1
            if (end >= output.length) return null
            val url = match.value.trimEnd('.', ',', ')', ';')
            if (url.length > "https://".length) return url
        }
        return null
    }

    /**
     * Models from the `initialize` control response. The account-default entry is dropped; `sonnet` leads.
     * The value sent to `--model` stays the CLI's own `value`; only the shown name and note change.
     */
    fun parseModels(initialize: JsonObject): List<AgentModel> {
        val models = (initialize["models"] as? JsonArray).orEmpty().mapNotNull { element ->
            val model = element as? JsonObject ?: return@mapNotNull null
            val id = model.string("value").trim()
            if (id.isBlank() || id == "default" || !MODEL_SHAPE.matches(id)) return@mapNotNull null
            val supportsEffort = (model["supportsEffort"] as? JsonPrimitive)?.booleanOrNull == true
            val efforts = if (!supportsEffort) emptyList() else (model["supportedEffortLevels"] as? JsonArray).orEmpty()
                .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank) }
                .distinct()
                .map { ReasoningEffortOption(it) }
            AgentModel(
                id = id,
                displayName = modelName(id, model.string("displayName")),
                reasoningEfforts = efforts,
                description = modelNote(id, model.string("resolvedModel"), model.string("description")),
                engine = EngineKind.CLAUDE,
            )
        }.distinctBy { it.id }
        return models.sortedBy { if (it.id == DEFAULT_MODEL) 0 else 1 }
    }

    /**
     * Names for the aliases as Claude Code [PINNED_VERSION] resolves them,
     * for when the CLI gives no name of its own.
     */
    private val PINNED_NAMES: Map<String, String> = mapOf(
        "sonnet" to "Sonnet 5.5",
        "opus" to "Opus 5.5",
        "haiku" to "Haiku 5.5",
        "fable" to "Fable 5.1",
        "claude-fable-5-1" to "Fable 5.1",
    )

    /**
     * Fable is never the default, and Anthropic may bill it against extra
     * usage credits instead of the plan's limits.
     */
    const val FABLE_NOTE = "May use extra usage"

    /** The CLI's name for a model, else the pinned one, else the id itself. */
    fun modelName(id: String, cliName: String = ""): String =
        cliName.trim().takeIf { it.isNotEmpty() && it != id } ?: PINNED_NAMES[id] ?: id

    /** The line under a model in the picker: the CLI's description, led by the Fable hint. */
    fun modelNote(id: String, resolvedModel: String = "", cliDescription: String = ""): String {
        val description = cliDescription.trim()
        val fable = id.contains("fable", ignoreCase = true) || resolvedModel.contains("fable", ignoreCase = true)
        if (!fable) return description
        return if (description.isEmpty()) FABLE_NOTE else "$FABLE_NOTE · $description"
    }

    /**
     * What `/` offers for a Claude chat: the CLI's own answer, not a list kept
     * here. [skills] are the ones the CLI loaded from settings; [commands] are
     * its built-in ones, bundled skills such as `/verify` among them.
     */
    class SlashCatalog(val skills: List<AgentSkill>, val commands: List<AgentCommand>)

    /**
     * Commands the CLI lists (`commands` of the `initialize` response, the
     * Agent SDK's `supportedCommands()`) that do nothing useful in a chat on a
     * phone. The CLI's own `terminal_slash_commands` are the ones that need
     * its terminal screen; the rest change settings or the tool server the
     * app owns, open a browser or a file on the machine, or are gone.
     */
    val UNAVAILABLE_COMMANDS: Set<String> = setOf(
        "doctor", "color", "focus", "reload-plugins",
        "config", "mcp", "import", "heapdump", "usage-credits", "extra-usage", "agents", "fast",
        "workflow-launch-exec",
    )

    private val SOURCE_SUFFIX = Regex("\\s+\\((user|project|local|policy|claude\\.ai sync|[\\w.-]+ plugin)\\)$")

    /** The slash catalog from an `initialize` response. A name the CLI lists that is not a plain word is skipped. */
    fun parseSlashCatalog(initialize: JsonObject): SlashCatalog {
        val skills = mutableListOf<AgentSkill>()
        val commands = mutableListOf<AgentCommand>()
        for (element in (initialize["commands"] as? JsonArray).orEmpty()) {
            val entry = element as? JsonObject ?: continue
            val name = entry.string("name").trim()
            if (!SKILL_NAME.matches(name) || name in UNAVAILABLE_COMMANDS) continue
            val description = entry.string("description").trim()
            if ((entry["builtin"] as? JsonPrimitive)?.booleanOrNull == true) {
                val aliases = (entry["aliases"] as? JsonArray).orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(SKILL_NAME::matches) }
                commands += AgentCommand(name, description, entry.string("argumentHint").trim(), aliases)
            } else {
                skills += AgentSkill(name, description.replace(SOURCE_SUFFIX, ""), "claude:$name", "user")
            }
        }
        return SlashCatalog(
            skills.distinctBy { it.name }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
            commands.distinctBy { it.name }.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }),
        )
    }

    /** Used until a process has answered `initialize`. */
    val FALLBACK_MODELS: List<AgentModel> = listOf(
        AgentModel("sonnet", modelName("sonnet"), EFFORTS.map { ReasoningEffortOption(it) }, engine = EngineKind.CLAUDE),
        AgentModel("opus", modelName("opus"), EFFORTS.map { ReasoningEffortOption(it) }, engine = EngineKind.CLAUDE),
        AgentModel("haiku", modelName("haiku"), EFFORTS.map { ReasoningEffortOption(it) }, engine = EngineKind.CLAUDE),
    )

    private val WINDOW_NAMES = mapOf(
        "five_hour" to ("5-hour" to 300L),
        "seven_day" to ("weekly" to 10_080L),
        "seven_day_opus" to ("weekly · Opus" to 10_080L),
        "seven_day_sonnet" to ("weekly · Sonnet" to 10_080L),
    )

    private fun windowName(key: String): Pair<String, Long?> =
        WINDOW_NAMES[key] ?: (key.replace('_', ' ') to null)

    /** `rate_limit_event.rate_limit_info` as usage limits named `5-hour` and `weekly`. */
    fun parseRateLimits(info: JsonObject): List<UsageLimit> {
        val windows = info["unifiedWindows"] as? JsonObject
        if (!windows.isNullOrEmpty()) {
            return windows.entries.mapNotNull { (key, value) ->
                val window = value as? JsonObject ?: return@mapNotNull null
                val (name, minutes) = windowName(key)
                UsageLimit(name, percent(window["utilization"]), (window["resetsAt"] as? JsonPrimitive)?.longOrNull, minutes)
            }
        }
        val type = info.string("rateLimitType").ifBlank { return emptyList() }
        if (type == "overage") return emptyList()
        val (name, minutes) = windowName(type)
        val used = percent(info["utilization"]) ?: if (info.string("status") == "rejected") 100.0 else null
        return listOf(UsageLimit(name, used, (info["resetsAt"] as? JsonPrimitive)?.longOrNull, minutes))
    }

    /**
     * The `get_usage` reply (`SDKControlGetUsageResponse` in the same
     * `sdk.d.ts`) as usage limits. `rate_limits.five_hour`, `seven_day`, …
     * each hold `{"utilization": 0-100 | null, "resets_at": ISO 8601 | null}`.
     * Empty when `rate_limits_available` is false or `rate_limits` is null.
     *
     * Only the windows `rate_limit_event` names too are kept, so the rows do
     * not change with where the reading came from. Unlike that event,
     * utilization here is already a percent.
     */
    fun parseUsageReply(reply: JsonObject): List<UsageLimit> {
        if ((reply["rate_limits_available"] as? JsonPrimitive)?.booleanOrNull == false) return emptyList()
        val windows = reply["rate_limits"] as? JsonObject ?: return emptyList()
        return windows.entries.mapNotNull { (key, value) ->
            val (name, minutes) = WINDOW_NAMES[key] ?: return@mapNotNull null
            val window = value as? JsonObject ?: return@mapNotNull null
            val used = (window["utilization"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() }?.coerceIn(0.0, 100.0)
            val resetsAt = epochSeconds(window["resets_at"])
            if (used == null && resetsAt == null) null else UsageLimit(name, used, resetsAt, minutes)
        }
    }

    /** An ISO 8601 time as epoch seconds. A bare number is taken as seconds already. */
    private fun epochSeconds(value: JsonElement?): Long? {
        val primitive = value as? JsonPrimitive ?: return null
        primitive.longOrNull?.let { return it.takeIf { it > 0 } }
        val text = primitive.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && primitive.isString } ?: return null
        return runCatching { OffsetDateTime.parse(text).toEpochSecond() }.getOrNull()
    }

    /** Utilization arrives as a fraction; a value above 1 is read as a percent already. */
    private fun percent(value: JsonElement?): Double? {
        val raw = (value as? JsonPrimitive)?.doubleOrNull?.takeIf { it.isFinite() } ?: return null
        return (if (raw <= 1.0) raw * 100 else raw).coerceIn(0.0, 100.0)
    }

    /** The turn error for a `rejected` limit, with its reset time. Null when the limit is not reached. */
    fun rejectionMessage(info: JsonObject, zone: ZoneId = ZoneId.systemDefault(), now: Instant = Instant.now()): String? {
        if (info.string("status") != "rejected") return null
        val type = info.string("rateLimitType")
        if (type == "overage") return null
        val name = windowName(type.ifBlank { "five_hour" }).first
        val resetsAt = rejectionReset(info)
        val base = "You have reached your Claude $name usage limit."
        if (resetsAt == null || resetsAt <= 0) return base
        val reset = Instant.ofEpochSecond(resetsAt).atZone(zone)
        val pattern = if (resetsAt - now.epochSecond < 24 * 3600) "HH:mm" else "EEE d MMM, HH:mm"
        return "$base It resets at ${reset.format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))}."
    }

    /** Epoch seconds at which a `rejected` limit resets, when the CLI said. */
    fun rejectionReset(info: JsonObject): Long? {
        val type = info.string("rateLimitType")
        return ((info["resetsAt"] as? JsonPrimitive)?.longOrNull
            ?: ((info["unifiedWindows"] as? JsonObject)?.get(type) as? JsonObject)?.let { (it["resetsAt"] as? JsonPrimitive)?.longOrNull })
            ?.takeIf { it > 0 }
    }

    /** Token usage from a `result` frame. Input counts cache reads and writes, as the context does. */
    fun parseUsage(result: JsonObject): TokenUsage? {
        val usage = result["usage"] as? JsonObject ?: return null
        fun count(key: String) = (usage[key] as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0) ?: 0L
        val cached = count("cache_read_input_tokens")
        val input = count("input_tokens") + count("cache_creation_input_tokens") + cached
        val output = count("output_tokens")
        val window = (result["modelUsage"] as? JsonObject)?.values
            ?.mapNotNull { ((it as? JsonObject)?.get("contextWindow") as? JsonPrimitive)?.longOrNull }
            ?.maxOrNull()
        return TokenUsage(input + output, input, output, cached, window)
    }

    /**
     * What one model call read: fresh input plus cache writes and reads, the
     * whole context as it stood. Null without usage, or for an empty count.
     */
    fun contextTokens(message: JsonObject): Long? {
        val usage = message["usage"] as? JsonObject ?: return null
        fun count(key: String) = (usage[key] as? JsonPrimitive)?.longOrNull?.coerceAtLeast(0) ?: 0L
        return (count("input_tokens") + count("cache_creation_input_tokens") + count("cache_read_input_tokens"))
            .takeIf { it > 0 }
    }

    /**
     * One skill from its `SKILL.md` front matter. Only `name` and
     * `description` are read, including YAML folded (`>`) and literal (`|`)
     * descriptions.
     */
    fun parseSkill(file: File, text: String): AgentSkill? {
        val lines = text.replace("\r\n", "\n").lines()
        if (lines.firstOrNull()?.trim() != "---") return null
        val end = lines.drop(1).indexOfFirst { it.trim() == "---" }.takeIf { it >= 0 }?.plus(1) ?: return null
        val front = lines.subList(1, end)
        val fields = mutableMapOf<String, String>()
        var index = 0
        while (index < front.size) {
            val line = front[index]
            val match = Regex("^([A-Za-z_-]+):\\s*(.*)$").find(line)
            if (match == null || line.startsWith(" ")) { index++; continue }
            val key = match.groupValues[1]
            var value = match.groupValues[2].trim()
            if (value == ">" || value == "|" || value == ">-" || value == "|-" || value.isEmpty()) {
                val block = mutableListOf<String>()
                while (index + 1 < front.size && (front[index + 1].startsWith(" ") || front[index + 1].isBlank())) {
                    block += front[++index].trim()
                }
                value = if (value.startsWith("|")) block.joinToString("\n").trim() else block.filter { it.isNotEmpty() }.joinToString(" ")
            }
            fields[key] = unquote(value)
            index++
        }
        val name = fields["name"]?.trim()?.takeIf { SKILL_NAME.matches(it) } ?: file.parentFile?.name?.takeIf { SKILL_NAME.matches(it) } ?: return null
        return AgentSkill(
            name = name,
            description = fields["description"].orEmpty().trim(),
            path = file.absolutePath,
            scope = "user",
        )
    }

    private fun unquote(value: String): String =
        if (value.length >= 2 && ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith('\'') && value.endsWith('\'')))) {
            value.substring(1, value.length - 1)
        } else value

    private fun firstJsonObject(text: String): JsonObject? {
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return runCatching { kotlinx.serialization.json.Json.parseToJsonElement(text.substring(start, end + 1)) as? JsonObject }.getOrNull()
    }

    internal fun JsonObject.string(name: String): String = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
}
