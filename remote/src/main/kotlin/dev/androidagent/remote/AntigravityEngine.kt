package dev.androidagent.remote

import dev.androidagent.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.serialization.json.*
import java.io.File
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** One ACP process per open conversation, reused while idle across consecutive turns. The host owns the files and the native session. */
class AntigravityEngine(
    private val phoneBridge: (suspend (List<ToolDefinition>, PhoneCall) -> AcpPhoneBridge)? = null,
    private val instructions: () -> String = { DEFAULT_INSTRUCTIONS },
    private val idleTimeoutMs: Long = DEFAULT_IDLE_TIMEOUT_MS,
    private val openTimeoutMs: Long = DEFAULT_OPEN_TIMEOUT_MS,
    private val routeKind: () -> EngineRouteKind = { EngineRouteKind.SSH },
    private val traceLog: EngineTraceLog = EngineTraceLog(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val hostId: String = "remote",
    private val hostLabel: String? = null,
    private val probeInstall: (suspend () -> RuntimeStatus)? = null,
    private val probeAccount: (suspend () -> EngineAccountState)? = null,
    private val listModels: (suspend () -> List<AgentModel>)? = null,
    private val readUsage: (suspend () -> AntigravityUsageReading)? = null,
    private val launchWithSandbox: (suspend (cwd: String, sandbox: Boolean) -> Process)? = null,
    private val launch: suspend (String) -> Process = { cwd ->
        checkNotNull(launchWithSandbox) { "Antigravity launcher is not configured." }(cwd, true)
    },
) : AgentEngine {
    val trace: EngineTraceLog get() = traceLog
    private val tracker = EngineLifecycleTracker(
        hostId = hostId,
        engine = EngineKind.ANTIGRAVITY,
        initialReachability = if (routeKind() == EngineRouteKind.LOCAL) HostReachability.LOCAL else HostReachability.ONLINE,
        supportsSignIn = false,
        supportsResume = true,
        supportsUsage = readUsage != null,
        clock = clock,
    )
    val lifecycle: kotlinx.coroutines.flow.StateFlow<EngineHealthSnapshot> get() = tracker.state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stream = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 64)
    override val events = stream.asSharedFlow()
    private val chats = ConcurrentHashMap<String, Peer>()
    private val approvals = ConcurrentHashMap<String, Permission>()
    private val peers = ConcurrentHashMap.newKeySet<Peer>()
    private val toolReplies = ConcurrentHashMap<String, CompletableDeferred<ToolResult>>()

    private fun recordTrace(correlationId: String, phase: EngineTracePhase, startedAtMs: Long, category: EngineFailureKind) {
        val now = clock()
        traceLog.record(
            EngineTraceEvent(
                correlationId = correlationId,
                engine = EngineKind.ANTIGRAVITY,
                phase = phase,
                durationMs = (now - startedAtMs).coerceAtLeast(0L),
                category = category,
                route = routeKind(),
                timestampMs = now,
            ),
        )
    }

    private inner class Permission(val peer: Peer, val id: JsonElement, val once: String?, val chat: String, val turn: String)

    private inner class Peer(
        val process: Process,
        val cwd: String,
        val modelSlug: String?,
        val toolsSignature: List<ToolDefinition>,
    ) {
        val waiting = ConcurrentHashMap<Long, CompletableDeferred<JsonObject>>()
        val serial = AtomicLong()
        @Volatile var promptDone: CompletableDeferred<Unit> = CompletableDeferred<Unit>().apply { complete(Unit) }
        private val writeLock = Any()
        private val writer = process.outputStream.bufferedWriter(Charsets.UTF_8)
        private val stderrLines = ArrayDeque<String>()
        private val toolTitles = ConcurrentHashMap<String, String>()
        private val segment = AtomicLong()
        @Volatile var thread: String? = null
        @Volatile var turn: String? = null
        @Volatile var cancelled = false
        @Volatile var correlationId: String = EngineTraceLog.newCorrelationId()
        @Volatile var idleSinceMs: Long = 0L
        @Volatile var disposedForIdle: Boolean = false
        private var closed = false
        private var bridge: AcpPhoneBridge? = null
        private var idleTimer: Job? = null

        fun attach(candidate: AcpPhoneBridge) {
            synchronized(this) {
                if (!closed) {
                    bridge = candidate
                    return
                }
            }
            candidate.close()
            error("Antigravity disconnected before opening its phone tools.")
        }

        fun toolPromptHint(): String = synchronized(this) { bridge?.promptHint.orEmpty() }

        fun armIdleTimer(job: Job) {
            val previous: Job?
            val cancelNow = synchronized(this) {
                if (closed || turn != null) {
                    previous = null
                    true
                } else {
                    previous = idleTimer
                    idleTimer = job
                    false
                }
            }
            previous?.cancel()
            if (cancelNow) job.cancel()
        }

        fun tryReuse(cwd: String, modelSlug: String?, tools: List<ToolDefinition>): Boolean {
            val timer = synchronized(this) {
                if (closed || cancelled || turn != null || !process.isAlive) return false
                if (this.cwd != cwd || this.modelSlug != modelSlug || this.toolsSignature != tools) return false
                idleTimer.also { idleTimer = null }
            }
            timer?.cancel()
            return true
        }

        fun claimTurn(nextTurn: String): CompletableDeferred<Unit> {
            val done = CompletableDeferred<Unit>()
            val timer = synchronized(this) {
                check(!closed) { "Reopen this Antigravity session." }
                check(turn == null) { "A turn is already running." }
                turn = nextTurn
                promptDone = done
                idleTimer.also { idleTimer = null }
            }
            timer?.cancel()
            return done
        }

        fun finishTurn(expectedTurn: String): Boolean {
            val (done, keepWarm) = synchronized(this) {
                if (turn == expectedTurn) turn = null
                promptDone to (!closed && !cancelled && process.isAlive)
            }
            toolTitles.clear()
            done.complete(Unit)
            return keepWarm
        }

        fun disposeIfIdle() {
            val shouldDispose = synchronized(this) { !closed && turn == null }
            if (shouldDispose) {
                disposedForIdle = true
                val idleStarted = idleSinceMs.takeIf { it > 0L } ?: clock()
                recordTrace(correlationId, EngineTracePhase.IDLE_CLEANUP, idleStarted, EngineFailureKind.IDLE_EXIT)
                tracker.recordIdleExit()
                dispose(forIdle = true)
            }
        }

        suspend fun callPhone(name: String, arguments: JsonObject): ToolResult {
            val chat = thread ?: return ToolResult("No active chat.", success = false)
            val active = turn ?: return ToolResult("No active turn.", success = false)
            val request = UUID.randomUUID().toString()
            val reply = CompletableDeferred<ToolResult>()
            synchronized(this) {
                if (closed || turn != active) return ToolResult("Turn stopped.", success = false)
                toolReplies[request] = reply
            }
            try {
                currentCoroutineContext().ensureActive()
                segment.incrementAndGet()
                stream.emit(EngineEvent.ToolCall(request, name, arguments, chat, active))
                return reply.await()
            } finally {
                toolReplies.remove(request, reply)
                if (!reply.isCompleted) withContext(NonCancellable) {
                    stream.emit(EngineEvent.ApprovalResolved(request, chat, active))
                }
            }
        }

        fun send(message: JsonObject) {
            synchronized(this) { check(!closed) { "Antigravity disconnected." } }
            synchronized(writeLock) {
                writer.write(message.toString())
                writer.newLine()
                writer.flush()
            }
        }

        suspend fun request(method: String, params: JsonObject): JsonObject {
            val id = serial.incrementAndGet()
            val result = CompletableDeferred<JsonObject>()
            waiting[id] = result
            try {
                send(buildJsonObject { put("jsonrpc", "2.0"); put("id", id); put("method", method); put("params", params) })
                return result.await()
            } finally { waiting.remove(id) }
        }

        fun read() {
            scope.launch {
                runCatching {
                    process.errorStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            val clean = SecretRedactor.redact(line.replace(ANSI, "")).trim()
                            if (clean.isEmpty()) continue
                            synchronized(stderrLines) {
                                if (stderrLines.size >= MAX_STDERR_LINES) stderrLines.removeFirst()
                                stderrLines.addLast(clean.take(240))
                            }
                        }
                    }
                }
            }
            scope.launch {
                try {
                    process.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) continue
                            val msg = runCatching { Json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: continue
                            val id = msg["id"]
                            val method = msg.str("method")
                            val params = msg["params"] as? JsonObject ?: JsonObject(emptyMap())
                            when {
                                method == null -> {
                                    val reply = (id as? JsonPrimitive)?.longOrNull?.let(waiting::get) ?: continue
                                    val error = msg["error"] as? JsonObject
                                    if (error == null) reply.complete(msg["result"] as? JsonObject ?: JsonObject(emptyMap()))
                                    else {
                                        reply.completeExceptionally(AntigravityErrors.classifyRpcError(error, hostLabel, correlationId))
                                    }
                                }
                                method == "session/update" -> update(params)
                                method == "session/request_permission" && id != null -> permission(id, params)
                                id != null -> send(buildJsonObject {
                                    put("jsonrpc", "2.0"); put("id", id)
                                    put("error", buildJsonObject { put("code", -32601); put("message", "Unsupported client method") })
                                })
                            }
                        }
                    }
                } catch (_: Exception) {
                    // EOF or transport loss fails outstanding calls below.
                } finally { dispose() }
            }
        }

        private suspend fun update(params: JsonObject) {
            val t = turn ?: return // Ignore replayed messages during session/load.
            val chat = thread ?: return
            if (params.str("sessionId") != chat.removePrefix(PREFIX)) return
            val update = params["update"] as? JsonObject ?: return
            when (update.str("sessionUpdate")) {
                "agent_message_chunk" -> (update["content"] as? JsonObject)?.str("text")?.let {
                    stream.emit(EngineEvent.TextDelta(it, chat, t, itemId = "agy-${segment.get()}"))
                }
                "tool_call", "tool_call_update" -> {
                    val callId = update.str("toolCallId")?.takeIf { it.isNotBlank() }
                    val title = update.str("title")?.takeIf { it.isNotBlank() }?.also {
                        if (callId != null) toolTitles[callId] = it
                    } ?: callId?.let(toolTitles::get)
                    if (callId != null && title != null) {
                        if (update.str("sessionUpdate") == "tool_call") segment.incrementAndGet()
                        val state = when (update.str("status")?.lowercase()) {
                            "completed" -> "complete"
                            "failed", "error", "cancelled" -> "error"
                            else -> "streaming"
                        }
                        val detail = toolDetail(update)
                        stream.emit(EngineEvent.ItemActivity(callId, title, detail, state, chat, t))
                    } else if (title != null) {
                        segment.incrementAndGet()
                        stream.emit(EngineEvent.Activity(title, chat, t))
                    }
                }
            }
        }

        private suspend fun permission(id: JsonElement, params: JsonObject) {
            val chat = thread
            val t = turn
            val once = (params["options"] as? JsonArray)?.filterIsInstance<JsonObject>()
                ?.firstOrNull { it.str("kind") == "allow_once" }?.str("optionId")
            if (t == null || chat == null || params.str("sessionId") != chat.removePrefix(PREFIX) || once == null) {
                respond(id, null)
                return
            }
            val key = UUID.randomUUID().toString()
            approvals[key] = Permission(this, id, once, chat, t)
            val tool = params["toolCall"] as? JsonObject
            val rawInput = tool?.get("rawInput")
            val inputObj = rawInput as? JsonObject
            val command = inputObj?.let { firstString(it, "CommandLine", "command", "cmd") }
            val path = inputObj?.let { firstString(it, "Path", "TargetFile", "path", "filePath") }
            val details = buildJsonObject {
                put("title", SecretRedactor.redact(tool?.str("title") ?: "Computer tool").take(200))
                command?.let { put("command", SecretRedactor.redact(it).take(400)) }
                path?.let { put("path", SecretRedactor.redact(it).take(300)) }
                if (command == null && path == null && rawInput != null) {
                    put("input", SecretRedactor.redact(rawInput.toString()).take(MAX_APPROVAL_INPUT_CHARS))
                }
            }
            stream.emit(EngineEvent.Approval(key, "antigravity/request_permission", details, chat, t))
        }

        fun respond(id: JsonElement, option: String?) = send(buildJsonObject {
            put("jsonrpc", "2.0"); put("id", id)
            put("result", buildJsonObject { put("outcome", buildJsonObject {
                put("outcome", if (option == null) "cancelled" else "selected")
                option?.let { put("optionId", it) }
            }) })
        })

        fun stderrTail(): String = synchronized(stderrLines) {
            stderrLines.joinToString(" | ").take(MAX_STDERR_SUMMARY_CHARS)
        }

        fun dispose(forIdle: Boolean = false) {
            val timer: Job?
            val ownedBridge: AcpPhoneBridge?
            synchronized(this) {
                if (closed) return
                closed = true
                if (forIdle) disposedForIdle = true
                timer = idleTimer.also { idleTimer = null }
                ownedBridge = bridge.also { bridge = null }
            }
            timer?.cancel()
            try { ownedBridge?.close() } finally { process.destroy() }
            thread?.let { chats.remove(it, this) }
            peers.remove(this)
            val droppedApprovals = mutableListOf<Pair<String, Permission>>()
            val iterator = approvals.entries.iterator()
            while (iterator.hasNext()) {
                val entry = iterator.next()
                if (entry.value.peer === this) {
                    droppedApprovals += entry.key to entry.value
                    iterator.remove()
                }
            }
            droppedApprovals.forEach { (key, permission) ->
                stream.tryEmit(EngineEvent.ApprovalResolved(key, permission.chat, permission.turn))
            }
            val detail = stderrTail().takeIf { !cancelled && !disposedForIdle && it.isNotEmpty() }
            val exception = if (disposedForIdle) {
                EngineErrorException(
                    EngineFailureKind.IDLE_EXIT,
                    "Antigravity worker closed while idle. Reopening session on next turn.",
                    correlationId,
                )
            } else {
                val message = if (detail != null) "Antigravity disconnected: $detail"
                else "Antigravity disconnected. Check the computer before retrying."
                EngineErrorException(EngineFailureKind.TRANSPORT_LOST, message, correlationId)
            }
            waiting.values.forEach { it.completeExceptionally(exception) }
            promptDone.complete(Unit)
        }
    }

    suspend fun openAt(
        cwd: String,
        previous: String?,
        tools: List<ToolDefinition> = emptyList(),
        model: String? = null,
        sandbox: Boolean = true,
    ): String = withContext(Dispatchers.IO) {
        require(previous == null || previous.startsWith(PREFIX)) { "Invalid Antigravity session." }
        val slug = AntigravityModels.slug(model)
        val correlationId = EngineTraceLog.newCorrelationId()
        val phase = if (previous == null) EngineTracePhase.SESSION_OPEN else EngineTracePhase.SESSION_LOAD
        val startedAtMs = clock()
        if (previous != null) {
            chats[previous]?.let { existing ->
                if (existing.tryReuse(cwd, slug, tools)) {
                    existing.correlationId = correlationId
                    existing.idleSinceMs = clock()
                    existing.armIdleTimer(scope.launch { delay(idleTimeoutMs); existing.disposeIfIdle() })
                    tracker.recordReady()
                    recordTrace(correlationId, phase, startedAtMs, EngineFailureKind.NONE)
                    return@withContext previous
                }
                check(existing.turn == null) { "Antigravity already has this conversation open." }
                existing.dispose()
            }
        }
        val peer = try {
            val proc = launchWithSandbox?.invoke(cwd, sandbox) ?: launch(cwd)
            Peer(proc, cwd, slug, tools).also { it.correlationId = correlationId }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(e, hostLabel ?: "the computer", "Could not start Antigravity", correlationId)
            tracker.recordFailure(classified.category, classified.message ?: "Could not start Antigravity.")
            recordTrace(correlationId, phase, startedAtMs, classified.category)
            throw classified
        }
        peers.add(peer)
        try {
            peer.read()
            val opened = withTimeoutOrNull(openTimeoutMs) {
                val init = peer.request("initialize", buildJsonObject {
                    put("protocolVersion", 1); put("clientCapabilities", JsonObject(emptyMap()))
                })
                if (init["protocolVersion"]?.jsonPrimitive?.intOrNull != 1) {
                    throw EngineErrorException(
                        EngineFailureKind.INCOMPATIBLE_VERSION,
                        "Unsupported Antigravity ACP version.",
                        correlationId,
                    )
                }
                val mcp = if (tools.isEmpty() || phoneBridge == null) null else {
                    phoneBridge.invoke(tools, peer::callPhone).also(peer::attach)
                }
                val reply = peer.request(if (previous == null) "session/new" else "session/load", buildJsonObject {
                    put("cwd", cwd)
                    put("mcpServers", buildJsonArray { mcp?.let { add(it.serverConfig) } })
                    previous?.let { put("sessionId", it.removePrefix(PREFIX)) }
                })
                val thread = previous ?: PREFIX + checkNotNull(reply.str("sessionId")?.takeIf { it.isNotBlank() }) { "Missing Antigravity session ID." }
                slug?.let { selectModel(peer, thread.removePrefix(PREFIX), reply, it) }
                peer.thread = thread
                check(chats.putIfAbsent(thread, peer) == null) { "Antigravity already has this conversation open." }
                peer.idleSinceMs = clock()
                peer.armIdleTimer(scope.launch { delay(idleTimeoutMs); peer.disposeIfIdle() })
                thread
            } ?: throw EngineErrorException(
                EngineFailureKind.TIMEOUT,
                "Antigravity did not open this session within a minute. Check agy on the computer.",
                correlationId,
            )
            tracker.recordReady()
            if (tracker.state.value.account is EngineAccountState.Unknown) {
                tracker.recordAccount(EngineAccountState.SignedIn(hostLabel ?: "Antigravity", "antigravity-$hostId"))
            }
            recordTrace(correlationId, phase, startedAtMs, EngineFailureKind.NONE)
            opened
        } catch (e: CancellationException) {
            peer.dispose()
            throw e
        } catch (e: Throwable) {
            peer.dispose()
            val category = (e as? EngineErrorException)?.category ?: EngineFailureKind.PROCESS_ERROR
            tracker.recordFailure(category, e.message ?: "Antigravity session failed.")
            recordTrace(correlationId, phase, startedAtMs, category)
            throw e
        }
    }

    private suspend fun selectModel(peer: Peer, sessionId: String, session: JsonObject, model: String) {
        val option = (session["configOptions"] as? JsonArray)?.filterIsInstance<JsonObject>()
            ?.firstOrNull { it.str("category") == "model" }
        if (option != null) {
            if (option.str("currentValue") == model) return
            val configId = checkNotNull(option.str("id")) { "Antigravity returned an invalid model option." }
            peer.request("session/set_config_option", buildJsonObject {
                put("sessionId", sessionId)
                put("configId", configId)
                put("value", model)
            })
            return
        }
        val legacy = session["models"] as? JsonObject
        if (legacy?.str("currentModelId") == model) return
        peer.request("session/set_model", buildJsonObject {
            put("sessionId", sessionId)
            put("modelId", model)
        })
    }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?,
    ): String {
        check(planModel == null) { "Turn off Plan mode to send this Antigravity message." }
        return start(threadId, prompt, images, capabilities)
    }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String =
        start(threadId, prompt, images, null)

    private suspend fun start(threadId: String, prompt: String, images: List<File>, capabilities: DeviceCapabilities?): String {
        val peer = checkNotNull(chats[threadId]) { "Reopen this Antigravity session." }
        val turn = UUID.randomUUID().toString()
        val correlationId = EngineTraceLog.newCorrelationId()
        peer.correlationId = correlationId
        val startedAtMs = clock()
        peer.claimTurn(turn)
        scope.launch {
            try {
                val content = buildJsonArray {
                    add(buildJsonObject {
                        put("type", "text")
                        put("text", instructions().trimEnd() + "\n")
                    })
                    val hint = peer.toolPromptHint()
                    if (capabilities != null) {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", buildString {
                                append(DeviceRuntimeContext.render(capabilities))
                                append("\nUse the mike MCP server to call these phone tools.")
                                if (hint.isNotBlank()) {
                                    append('\n')
                                    append(hint)
                                }
                                append('\n')
                            })
                        })
                    } else if (hint.isNotBlank()) {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", hint.trimEnd() + "\n")
                        })
                    }
                    add(buildJsonObject { put("type", "text"); put("text", prompt) })
                    for (image in images) {
                        val mime = when (image.extension.lowercase()) {
                            "jpg", "jpeg" -> "image/jpeg"
                            "png" -> "image/png"
                            "webp" -> "image/webp"
                            else -> error("Unsupported Antigravity image type.")
                        }
                        check(image.length() <= MAX_IMAGE_BYTES) { "Image exceeds the 20 MB limit for Antigravity." }
                        add(buildJsonObject { put("type", "image"); put("mimeType", mime); put("data", Base64.getEncoder().encodeToString(image.readBytes())) })
                    }
                }
                stream.emit(EngineEvent.TurnStarted(threadId, turn))
                val result = peer.request("session/prompt", buildJsonObject { put("sessionId", threadId.removePrefix(PREFIX)); put("prompt", content) })
                val reason = result.str("stopReason")
                val status = when {
                    peer.cancelled || reason == "cancelled" -> "interrupted"
                    reason == "end_turn" -> "completed"
                    else -> "failed"
                }
                val keepWarm = peer.finishTurn(turn)
                if (status == "completed" && keepWarm) {
                    peer.idleSinceMs = clock()
                    peer.armIdleTimer(scope.launch { delay(idleTimeoutMs); peer.disposeIfIdle() })
                    recordTrace(correlationId, EngineTracePhase.TURN, startedAtMs, EngineFailureKind.NONE)
                } else {
                    peer.dispose()
                    val category = if (status == "interrupted") EngineFailureKind.NONE else EngineFailureKind.PROCESS_ERROR
                    recordTrace(correlationId, EngineTracePhase.TURN, startedAtMs, category)
                }
                stream.emit(EngineEvent.TurnFinished(status, if (status == "failed") "Antigravity stopped: $reason" else null, threadId, turn))
            } catch (e: Exception) {
                peer.finishTurn(turn)
                peer.dispose()
                if (peer.cancelled) {
                    recordTrace(correlationId, EngineTracePhase.CANCEL, startedAtMs, EngineFailureKind.NONE)
                    stream.emit(EngineEvent.TurnFinished("interrupted", null, threadId, turn))
                } else {
                    val category = (e as? EngineErrorException)?.category ?: EngineFailureKind.TRANSPORT_LOST
                    recordTrace(correlationId, EngineTracePhase.TURN, startedAtMs, category)
                    stream.emit(EngineEvent.Failure(e.message ?: "Antigravity turn failed.", threadId, turn, uncertain = true))
                }
            }
        }
        return turn
    }

    override suspend fun interrupt(threadId: String, turnId: String) = withContext(Dispatchers.IO) {
        val peer = chats[threadId]?.takeIf { it.turn == turnId } ?: return@withContext
        peer.cancelled = true
        try {
            withTimeoutOrNull(CANCEL_SEND_TIMEOUT_MS) {
                runCatching {
                    runInterruptible {
                        peer.send(buildJsonObject {
                            put("jsonrpc", "2.0"); put("method", "session/cancel")
                            put("params", buildJsonObject { put("sessionId", threadId.removePrefix(PREFIX)) })
                        })
                    }
                }
            }
            // Give agy a short window to acknowledge cancellation and flush native state before closing its process.
            withTimeoutOrNull(CANCEL_DRAIN_TIMEOUT_MS) { peer.promptDone.await() }
        } finally { peer.dispose() }
    }

    override suspend fun answerApproval(requestId: String, allow: Boolean) = withContext(Dispatchers.IO) {
        approvals.remove(requestId)?.let { permission ->
            runCatching { permission.peer.respond(permission.id, if (allow) permission.once else null) }
        }
        Unit
    }

    override suspend fun connect() {
        val probe = probeInstall ?: return
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = clock()
        try {
            val status = probe()
            when (status.phase) {
                RuntimePhase.READY, RuntimePhase.RUNNING -> {
                    tracker.recordReady(status.message)
                    recordTrace(correlationId, EngineTracePhase.CONNECT, startedAtMs, EngineFailureKind.NONE)
                }
                RuntimePhase.MISSING -> {
                    tracker.recordFailure(EngineFailureKind.MISSING_CLI, status.message)
                    recordTrace(correlationId, EngineTracePhase.CONNECT, startedAtMs, EngineFailureKind.MISSING_CLI)
                    throw AntigravityNotInstalledException(status.message)
                }
                RuntimePhase.ERROR -> {
                    tracker.recordFailure(EngineFailureKind.INCOMPATIBLE_VERSION, status.message)
                    recordTrace(correlationId, EngineTracePhase.CONNECT, startedAtMs, EngineFailureKind.INCOMPATIBLE_VERSION)
                    throw EngineErrorException(EngineFailureKind.INCOMPATIBLE_VERSION, status.message, correlationId)
                }
                else -> {
                    recordTrace(correlationId, EngineTracePhase.CONNECT, startedAtMs, EngineFailureKind.NONE)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: EngineErrorException) {
            throw error
        } catch (error: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(error, hostLabel ?: "the computer", "Could not connect to Antigravity", correlationId)
            tracker.recordFailure(classified.category, classified.message ?: "Could not connect to Antigravity.")
            recordTrace(correlationId, EngineTracePhase.CONNECT, startedAtMs, classified.category)
            throw classified
        }
    }

    override suspend fun account(): AccountStatus {
        val probe = probeAccount
            ?: return when (val known = tracker.state.value.account) {
                is EngineAccountState.SignedIn -> AccountStatus(true, known.label)
                is EngineAccountState.SignInRequired -> AccountStatus(false, known.actionHint)
                EngineAccountState.SignedOut -> AccountStatus(false, "Sign in with agy acp --login.")
                else -> AccountStatus(true, hostLabel?.let { "Antigravity ($it)" } ?: "Computer Antigravity")
            }
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = clock()
        return try {
            val state = EngineLifecycleTracker.retrySafeRead(maxAttempts = 2) { probe() }
            tracker.recordAccount(state)
            when (state) {
                is EngineAccountState.SignedIn -> {
                    recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, EngineFailureKind.NONE)
                    AccountStatus(true, state.label)
                }
                is EngineAccountState.SignInRequired -> {
                    recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, EngineFailureKind.SIGN_IN_REQUIRED)
                    AccountStatus(false, state.actionHint)
                }
                EngineAccountState.SignedOut -> {
                    recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, EngineFailureKind.SIGN_IN_REQUIRED)
                    AccountStatus(false, "Sign in with agy acp --login.")
                }
                is EngineAccountState.Error -> {
                    recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, state.category)
                    AccountStatus(false, state.message)
                }
                EngineAccountState.Unknown, EngineAccountState.InProgress -> {
                    recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, EngineFailureKind.NONE)
                    AccountStatus(false, "Account status unknown")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(error, hostLabel ?: "the computer", "Could not check Antigravity account", correlationId)
            tracker.recordFailure(classified.category, classified.message ?: "Could not check Antigravity account.")
            recordTrace(correlationId, EngineTracePhase.ACCOUNT, startedAtMs, classified.category)
            if (classified.category == EngineFailureKind.SIGN_IN_REQUIRED) {
                AccountStatus(false, classified.message ?: "Sign in with agy acp --login.")
            } else {
                AccountStatus(false, "Account status unknown")
            }
        }
    }

    override suspend fun login(): AccountStatus = error("Sign in on the host with agy acp --login.")
    override suspend fun logout(): Unit = error("Manage Antigravity sign-in on the host.")

    override suspend fun models(): List<String> =
        modelCatalog().map { it.id }.ifEmpty { listOf("antigravity") }

    override suspend fun modelCatalog(): List<AgentModel> {
        val fetcher = listModels ?: return listOf(AgentModel("antigravity", "Computer default", engine = EngineKind.ANTIGRAVITY))
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = clock()
        return try {
            val models = EngineLifecycleTracker.retrySafeRead(maxAttempts = 2) { fetcher() }
            tracker.recordCatalogSuccess(models)
            recordTrace(correlationId, EngineTracePhase.MODELS, startedAtMs, EngineFailureKind.NONE)
            models
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(error, hostLabel ?: "the computer", "Could not list Antigravity models", correlationId)
            tracker.recordCatalogFailure(classified.category, classified.message ?: "Could not list Antigravity models.")
            recordTrace(correlationId, EngineTracePhase.MODELS, startedAtMs, classified.category)
            val stale = tracker.state.value.catalog.models
            if (stale.isNotEmpty() && classified.category != EngineFailureKind.SIGN_IN_REQUIRED && classified.category != EngineFailureKind.MISSING_CLI) {
                stale
            } else {
                throw classified
            }
        }
    }

    override suspend fun refreshUsage() {
        val fetcher = readUsage ?: return
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = clock()
        try {
            val reading = EngineLifecycleTracker.retrySafeRead(maxAttempts = 2) { fetcher() }
            tracker.recordUsageSuccess(reading.limits, reading.resetCredits)
            recordTrace(correlationId, EngineTracePhase.USAGE, startedAtMs, EngineFailureKind.NONE)
            stream.emit(EngineEvent.UsageChanged(null, limits = reading.limits, resetCredits = reading.resetCredits))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(error, hostLabel ?: "the computer", "Could not read Antigravity usage", correlationId)
            tracker.recordUsageFailure(classified.category, classified.message ?: "Could not read Antigravity usage.")
            recordTrace(correlationId, EngineTracePhase.USAGE, startedAtMs, classified.category)
            throw classified
        }
    }

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>) =
        openAt(workspace.path, threadId, tools, model)

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        openAt(workspace.path, threadId, tools, model, sandbox = !chat.fullAccess)
    override suspend fun steer(threadId: String, turnId: String, prompt: String): Unit = error("Queue a message for the next Antigravity turn.")
    override suspend fun compact(threadId: String): CompactResult = error("Compaction is not available for Antigravity.")
    override suspend fun answerTool(requestId: String, result: ToolResult) {
        toolReplies[requestId]?.complete(result)
    }
    override suspend fun close() { peers.snapshot().forEach { it.dispose() }; scope.cancel() }

    companion object {
        const val PREFIX = "agy:"
        const val DEFAULT_INSTRUCTIONS =
            "You are Mike in an Android chat. Antigravity runs on the user's computer in the selected project. " +
                "Use the computer's tools and follow its project instructions. Answer in the user's language. " +
                "Ask before deleting user data, sending externally, or spending money."
        private const val DEFAULT_IDLE_TIMEOUT_MS = 90_000L
        private const val DEFAULT_OPEN_TIMEOUT_MS = 60_000L
        private const val MAX_IMAGE_BYTES = 20L * 1024 * 1024
        private const val MAX_STDERR_LINES = 16
        private const val MAX_STDERR_SUMMARY_CHARS = 500
        private const val MAX_APPROVAL_INPUT_CHARS = 500
        private const val MAX_TOOL_DETAIL_CHARS = 1_500
        private const val CANCEL_SEND_TIMEOUT_MS = 400L
        private const val CANCEL_DRAIN_TIMEOUT_MS = 900L
        private val ANSI = Regex("\u001b\\[[0-9;]*[A-Za-z]")

        private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull

        private fun firstString(obj: JsonObject, vararg keys: String): String? =
            keys.firstNotNullOfOrNull { key -> (obj[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } }

        private fun toolDetail(update: JsonObject): String {
            val rawInput = update["rawInput"] as? JsonObject
            val parts = buildList {
                rawInput?.let { input ->
                    firstString(input, "CommandLine", "command", "cmd")?.let { add(it) }
                    firstString(input, "Path", "TargetFile", "path", "filePath")?.let { add(it) }
                }
                if (isEmpty() && update["rawInput"] != null) add(update["rawInput"].toString())
                (update["rawOutput"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let { add(it) }
            }
            return SecretRedactor.redact(parts.joinToString("\n")).take(MAX_TOOL_DETAIL_CHARS)
        }
    }
}
