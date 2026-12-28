package dev.androidagent.remote

import dev.androidagent.core.snapshot
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.EarlierWork
import dev.androidagent.core.EngineAccountState
import dev.androidagent.core.EngineErrorException
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineFailureKind
import dev.androidagent.core.EngineHealthSnapshot
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineLifecycleTracker
import dev.androidagent.core.EngineRouteKind
import dev.androidagent.core.EngineTraceEvent
import dev.androidagent.core.EngineTraceLog
import dev.androidagent.core.EngineTracePhase
import dev.androidagent.core.HostReachability
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.engineclaude.ClaudeComputer
import dev.androidagent.engineclaude.McpToolServerFactory
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.enginecodex.CodexThreadMessage
import dev.androidagent.enginecodex.EngineProfile
import dev.androidagent.enginecodex.ExternalChatgptTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/** An engine event and the computer it came from. [engine] is the engine that sent it there. */
data class RemoteEvent(val computerId: String, val event: EngineEvent, val engine: EngineKind = EngineKind.CODEX)

/** Raised when `agy` is not installed on the target computer. */
class AntigravityNotInstalledException(message: String) : EngineErrorException(EngineFailureKind.MISSING_CLI, message)

/** Where setting a computer up has got to, for the sheet to show. */
sealed interface RemoteSetup {
    data class Working(val step: String) : RemoteSetup
    /** Tailscale SSH answered and wants the user to approve at [url] (null: its rule has no browser check). */
    data class NeedsTailscaleApproval(val url: String?) : RemoteSetup
    /** [route] is the address that answered, for the sheet to name. */
    data class Ready(val probe: HostProbe, val account: String, val route: RemoteRoute? = null) : RemoteSetup
    data class Failed(val message: String) : RemoteSetup
}

/** Which of a computer's addresses a connection uses. */
data class RemoteRoute(val host: String, val viaVpn: Boolean)

/**
 * The computers' connections and the Codex running on each.
 *
 * One SSH link and one app-server per computer, started when a chat on it
 * first needs them. Every event carries the computer it came from, so the
 * router can keep requests from two app-servers apart.
 *
 * A computer that has its own Claude Code, signed in by its user, can run
 * chats on Claude too ([claude]). That is the computer's install and sign-in:
 * unlike Codex, which is handed the phone's ChatGPT account for each run,
 * Claude credentials stay on that computer. Its official login link and
 * the user's pasted code can be relayed through the phone.
 */
class RemoteHub(
    val store: RemoteStore,
    private val authTokens: suspend (refresh: Boolean, previousAccountId: String?) -> ExternalChatgptTokens =
        { _, _ -> error("Sign in to ChatGPT in Mike before using a computer chat.") },
    /** Where the Claude engines keep local scratch files; nothing of the computer's is stored there. */
    private val claudeScratch: File = File(System.getProperty("java.io.tmpdir") ?: ".", "hey-mike-claude"),
    private val createClaude: (ClaudeProcessHost, ClaudeComputer) -> ClaudeCodeEngine = { host, computer ->
        // The tools ride on the process's own streams there, so no server is ever made.
        ClaudeCodeEngine(host, McpToolServerFactory { _, _, _ -> error("A computer chat has no tool server") }, maxLiveChats = 4, computer = computer)
    },
    private val deltaTransfers: dev.androidagent.core.DeltaTransfers? = null,
    /** Phone-owned user memory block injected into every computer engine on session start/resume. */
    private val userMemory: () -> String? = { null },
    private val createEngine: (RuntimeHost, EngineProfile) -> CodexEngine = ::CodexEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val linkLock = Mutex()
    private val links = ConcurrentHashMap<String, Connection>()
    private val engines = ConcurrentHashMap<String, Pair<CodexEngine, Job>>()
    private val claudeEngines = ConcurrentHashMap<String, Triple<ClaudeCodeEngine, ComputerClaudeHost, Job>>()
    private val antigravityEngines = ConcurrentHashMap<String, Pair<AntigravityEngine, Job>>()
    internal var createAntigravity: ((String) -> AntigravityEngine)? = null
    internal var antigravityCliOverride: (suspend (String, List<String>, Long) -> ExecResult)? = null
    /** Privacy-safe diagnostic ring buffer for remote engine phases (no chat text, stderr, keys or paths). */
    val engineTrace = EngineTraceLog()
    private val engineTrackers = ConcurrentHashMap<Pair<String, EngineKind>, EngineLifecycleTracker>()

    private fun trackerFor(computerId: String, kind: EngineKind): EngineLifecycleTracker =
        engineTrackers.computeIfAbsent(computerId to kind) {
            EngineLifecycleTracker(
                hostId = computerId,
                engine = kind,
                initialReachability = if (mutableSetup.value[computerId] is RemoteSetup.Ready) HostReachability.ONLINE else HostReachability.OFFLINE,
                supportsSignIn = kind != EngineKind.ANTIGRAVITY,
                supportsResume = true,
                supportsUsage = true,
            )
        }

    /** Shared per-(host, engine) health snapshot with independent reachability, availability, account, catalog, and usage. */
    fun engineLifecycle(computerId: String, kind: EngineKind): StateFlow<EngineHealthSnapshot> =
        trackerFor(computerId, kind).state

    private fun recordAntigravityTrace(correlationId: String, phase: EngineTracePhase, startedAtMs: Long, category: EngineFailureKind) {
        val now = System.currentTimeMillis()
        engineTrace.record(
            EngineTraceEvent(
                correlationId = correlationId,
                engine = EngineKind.ANTIGRAVITY,
                phase = phase,
                durationMs = (now - startedAtMs).coerceAtLeast(0L),
                category = category,
                route = EngineRouteKind.SSH,
                timestampMs = now,
            ),
        )
    }

    internal suspend fun antigravity(id: String): AntigravityEngine = lock.withLock {
        antigravityEngines[id]?.first ?: (createAntigravity?.invoke(id) ?: AntigravityEngine(
            phoneBridge = { tools, call ->
                val host = connection(id)
                AntigravityPhoneBridge.open(host.os, host.link.isolated(), tools, call)
            },
            instructions = {
                val memory = userMemory()
                store.computer(id)?.let { RemoteInstructions.forComputer(it, EngineKind.ANTIGRAVITY, memory) }
                    ?: listOfNotNull(AntigravityEngine.DEFAULT_INSTRUCTIONS, memory?.trim()?.takeIf { it.isNotEmpty() }).joinToString("\n\n")
            },
            routeKind = { EngineRouteKind.SSH },
            traceLog = engineTrace,
            hostId = id,
            hostLabel = store.computer(id)?.label,
            listModels = { antigravityModels(id) },
            readUsage = { antigravityUsage(id) },
            launch = { cwd -> launchAntigravity(id, cwd) },
        )).also { engine ->
            val collector = scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                engine.events.collect { stream.emit(RemoteEvent(id, it, EngineKind.ANTIGRAVITY)) }
            }
            antigravityEngines[id] = engine to collector
        }
    }

    /** The models come from this computer's actual CLI and sign-in. Safe read retries with bounded backoff on transient failures. */
    suspend fun antigravityModels(id: String): List<dev.androidagent.core.AgentModel> = withContext(Dispatchers.IO) {
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = System.currentTimeMillis()
        val label = store.computer(id)?.label ?: "the computer"
        val tracker = trackerFor(id, EngineKind.ANTIGRAVITY)
        try {
            val models = EngineLifecycleTracker.retrySafeRead(
                maxAttempts = 2,
                baseDelayMs = 150L,
                maxDelayMs = 1_000L,
            ) {
                val listing = runAntigravityCli(id, listOf("models"))
                checkAntigravityCli(id, listing, fallback = "Could not list Antigravity models", correlationId = correlationId)
                AntigravityModels.parse(listing.stdout).ifEmpty {
                    throw EngineErrorException(EngineFailureKind.CATALOG_ERROR, "Antigravity returned no models on $label.", correlationId)
                }
            }
            tracker.setReachability(HostReachability.ONLINE)
            tracker.recordReady()
            tracker.recordAccount(EngineAccountState.SignedIn("Antigravity ($label)", "antigravity-$id"))
            tracker.recordCatalogSuccess(models, accountKey = "antigravity-$id")
            recordAntigravityTrace(correlationId, EngineTracePhase.MODELS, startedAtMs, EngineFailureKind.NONE)
            models
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(failure, label, "Could not list Antigravity models", correlationId)
            tracker.recordCatalogFailure(classified.category, classified.message ?: "Could not list Antigravity models.")
            recordAntigravityTrace(correlationId, EngineTracePhase.MODELS, startedAtMs, classified.category)
            throw if (failure is AntigravityNotInstalledException) failure else classified
        }
    }

    /** Current Antigravity quota windows and banked resets from this computer's CLI (`agy -p /usage`, zero token spend). */
    suspend fun antigravityUsage(id: String): AntigravityUsageReading = withContext(Dispatchers.IO) {
        val correlationId = EngineTraceLog.newCorrelationId()
        val startedAtMs = System.currentTimeMillis()
        val label = store.computer(id)?.label ?: "the computer"
        val tracker = trackerFor(id, EngineKind.ANTIGRAVITY)
        try {
            val reading = EngineLifecycleTracker.retrySafeRead(
                maxAttempts = 2,
                baseDelayMs = 150L,
                maxDelayMs = 1_000L,
            ) {
                val result = runAntigravityCli(id, listOf("-p", "/usage", "--output-format", "json", "--print-timeout", "15s"))
                checkAntigravityCli(id, result, fallback = "Could not read Antigravity usage", correlationId = correlationId)
                val limits = AntigravityUsage.parse(result.stdout).ifEmpty {
                    throw EngineErrorException(EngineFailureKind.CATALOG_ERROR, "Antigravity returned no usage data on $label.", correlationId)
                }
                AntigravityUsageReading(limits, AntigravityUsage.parseBankedResets(result.stdout) ?: dev.androidagent.core.ResetCredits(0))
            }
            tracker.setReachability(HostReachability.ONLINE)
            tracker.recordUsageSuccess(reading.limits, reading.resetCredits, accountKey = "antigravity-$id")
            recordAntigravityTrace(correlationId, EngineTracePhase.USAGE, startedAtMs, EngineFailureKind.NONE)
            reading
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            val classified = AntigravityErrors.classifyThrowable(failure, label, "Could not read Antigravity usage", correlationId)
            tracker.recordUsageFailure(classified.category, classified.message ?: "Could not read Antigravity usage.")
            recordAntigravityTrace(correlationId, EngineTracePhase.USAGE, startedAtMs, classified.category)
            throw if (failure is AntigravityNotInstalledException) failure else classified
        }
    }

    private suspend fun runAntigravityCli(id: String, args: List<String>, timeoutMs: Long = 20_000): ExecResult {
        antigravityCliOverride?.let { return it(id, args, timeoutMs) }
        val host = connection(id)
        val command = if (host.os == HostOs.WINDOWS) {
            val psArgs = args.joinToString(" ") { "'" + it.replace("'", "''") + "'" }
            WindowsHost.powershell(
                "[Console]::OutputEncoding = [Text.UTF8Encoding]::new(\$false)\n" +
                    "\$cmd = Get-Command agy.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1\n" +
                    "if (\$cmd) { \$exe = \$cmd.Source } else { \$exe = Join-Path \$env:LOCALAPPDATA 'agy/bin/agy.exe' }\n" +
                    "if (!(Test-Path -LiteralPath \$exe)) { exit 127 }\n" +
                    "& \$exe $psArgs; exit \$LASTEXITCODE"
            )
        } else {
            val shArgs = args.joinToString(" ") { "'" + it.replace("'", "'\"'\"'") + "'" }
            "PATH=\"\$HOME/.local/bin:\$PATH\"; export PATH; command -v agy >/dev/null 2>&1 || exit 127; exec agy $shArgs"
        }
        return runInterruptible { host.link.isolated().use { it.run(command, timeoutMs = timeoutMs) } }
    }

    private fun checkAntigravityCli(id: String, result: ExecResult, fallback: String, correlationId: String? = null) {
        if (result.exitCode == 0) return
        val label = store.computer(id)?.label ?: "the computer"
        throw AntigravityErrors.classifyCliResult(result, label, fallback, correlationId)
    }

    private suspend fun windowsAntigravity(host: Connection, id: String): String {
        val lookup = WindowsHost.powershell(
            "\$cmd = Get-Command agy.exe -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1\n" +
                "if (\$cmd) { \$exe = \$cmd.Source } else { \$exe = Join-Path \$env:LOCALAPPDATA 'agy/bin/agy.exe' }\n" +
                "if (!(Test-Path -LiteralPath \$exe)) { \$exe = \$null }; 'HEYMIKE ' + (@{exe=\$exe} | ConvertTo-Json -Compress)"
        )
        return (WindowsHost.payload(runInterruptible { host.link.run(lookup) })["exe"] as? kotlinx.serialization.json.JsonPrimitive)
            ?.takeUnless { it == kotlinx.serialization.json.JsonNull }?.content
            ?: throw AntigravityNotInstalledException("Install agy on ${store.computer(id)?.label ?: "the computer"} and sign in.")
    }

    private fun antigravityRelayNamespace(computerId: String): String =
        java.util.UUID.nameUUIDFromBytes("antigravity-relay:$computerId".toByteArray(Charsets.UTF_8)).toString()

    private fun pruneEndedAntigravityRelays(host: Connection, namespace: String, keepToken: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val root = host.probe(refresh = false).home.replace('\\', '/') + "/.hey-mike/codex-relay/$namespace"
                val quotedRoot = "'" + root.replace("'", "''") + "'"
                val quotedKeep = "'" + keepToken.replace("'", "''") + "'"
                val script = WindowsHost.powershell(
                    "\$root = $quotedRoot; if (!(Test-Path -LiteralPath \$root)) { exit 0 }\n" +
                        "Get-ChildItem -LiteralPath \$root -Directory -ErrorAction SilentlyContinue | ForEach-Object {\n" +
                        "  if (\$_.Name -eq $quotedKeep) { return }\n" +
                        "  \$meta = Join-Path \$_.FullName 'connection.json'\n" +
                        "  \$ended = \$false\n" +
                        "  if (Test-Path -LiteralPath \$meta) {\n" +
                        "    try { \$ended = [bool](Get-Content -LiteralPath \$meta -Raw | ConvertFrom-Json).ended } catch {}\n" +
                        "  } elseif (([DateTime]::UtcNow - \$_.LastWriteTimeUtc).TotalMinutes -gt 10) { \$ended = \$true }\n" +
                        "  if (\$ended) { Remove-Item -LiteralPath \$_.FullName -Recurse -Force -ErrorAction SilentlyContinue }\n" +
                        "}"
                )
                host.link.isolated().use { it.run(script, timeoutMs = 15_000) }
            }
        }
    }

    private suspend fun launchAntigravity(id: String, cwd: String): Process = withContext(Dispatchers.IO) {
        val host = connection(id)
        val computer = checkNotNull(store.computer(id))
        val args = listOf("acp") + if (computer.access == RemoteAccess.ASK) listOf("--sandbox") else emptyList()
        if (host.os == HostOs.LINUX) {
            val command = "PATH=\"\$HOME/.local/bin:\$PATH\"; export PATH; exec agy " + args.joinToString(" ")
            if (runInterruptible { host.link.run("PATH=\"\$HOME/.local/bin:\$PATH\"; command -v agy") }.exitCode != 0) {
                throw AntigravityNotInstalledException("Install agy on ${computer.label} and sign in there.")
            }
            return@withContext host.link.start(command)
        }
        val exe = windowsAntigravity(host, id)
        val namespace = antigravityRelayNamespace(id)
        val instance = CodexRelayScripts.install(host.link, host.probe(refresh = false), File(claudeScratch.parentFile, "codex-relay"), clientId = namespace)
        val config = File.createTempFile("agy-launch-", ".json", claudeScratch.apply { mkdirs() })
        try {
            config.writeText(CodexRelayScripts.launchConfig(exe, args, cwd, emptyMap()))
            host.link.upload(config, "${instance.folder}/launch.json", replace = false)
        } finally { config.delete() }
        val result = startRelay(host.link, instance)
        check(result == null || result.exitCode == 0 && WindowsHost.payload(result)["ready"]?.toString() == "true") { "Could not start Antigravity on ${computer.label}." }
        pruneEndedAntigravityRelays(host, namespace, instance.token)
        CodexRelayProcess(
            attach = { after -> runBlocking { attachRelay(id, instance, after) } },
            status = { text -> connectionStatus(id, text, EngineKind.ANTIGRAVITY) },
        )
    }

    @Volatile private var longContext = true
    /** The address that last answered per computer, tried first next time. */
    private val lastHost = ConcurrentHashMap<String, String>()
    private val stream = MutableSharedFlow<RemoteEvent>(extraBufferCapacity = 128)
    val events: SharedFlow<RemoteEvent> = stream.asSharedFlow()

    private val mutableSetup = MutableStateFlow<Map<String, RemoteSetup>>(emptyMap())
    /** The latest setup step per computer. */
    val setup: StateFlow<Map<String, RemoteSetup>> = mutableSetup.asStateFlow()

    private val mutableCodexVersions = MutableStateFlow<Map<String, CodexComputerVersion>>(emptyMap())
    val codexVersions: StateFlow<Map<String, CodexComputerVersion>> = mutableCodexVersions.asStateFlow()
    private val codexUpdateLocks = ConcurrentHashMap<String, Mutex>()

    /** Foreground maintenance of connected computers only; live engines stay attached. */
    suspend fun checkCodexUpdates() {
        for ((id, connection) in links.entries.snapshot()) {
            if (mutableSetup.value[id] is RemoteSetup.Ready) refreshCodex(id, connection)
        }
    }

    private val mutableThreads = MutableStateFlow<Map<String, List<ComputerConversation>>>(emptyMap())
    private val threadRefresh = ThreadRefreshGate()
    /** Per computer, the conversations Codex keeps there, as last listed. */
    val threads: StateFlow<Map<String, List<ComputerConversation>>> = mutableThreads.asStateFlow()
    private val mutableThreadErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    val threadErrors: StateFlow<Map<String, String>> = mutableThreadErrors.asStateFlow()
    private val mutableThreadNotices = MutableStateFlow<Map<String, String>>(emptyMap())
    /** Per computer, something about its list worth a quiet line, not a failure. */
    val threadNotices: StateFlow<Map<String, String>> = mutableThreadNotices.asStateFlow()
    private val readerLocks = ConcurrentHashMap<String, Mutex>()
    /** Computers that already have this app version's session reader. */
    private val readersUploaded: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val claudeMessages = ClaudeMessageLedger(File(claudeScratch, "native-message-ids"))

    fun ownedClaudeMessages(computerId: String, threadId: String): Set<String> = claudeMessages.ids(computerId, threadId)

    fun adoptLocalClaudeHistory(computerId: String, threadId: String, history: List<ComputerMessage>, local: List<dev.androidagent.core.ChatMessage>) =
        claudeMessages.adoptLocalHistory(computerId, threadId, history, local)

    /** Reflect a successful rename at once; another Mike reads the same name on its next refresh. */
    internal fun threadRenamed(computerId: String, threadId: String, title: String) {
        mutableThreads.update { all ->
            val list = all[computerId] ?: return@update all
            all + (computerId to list.map { if (it.engine == EngineKind.CODEX && it.id == threadId) it.copy(title = title, name = title) else it })
        }
    }

    /**
     * List the computer's conversations again. Only while it is set up: this
     * never starts a connection the user did not ask for. A failure keeps
     * the last list.
     */
    suspend fun refreshThreads(computerId: String, force: Boolean = true) {
        if (mutableSetup.value[computerId] !is RemoteSetup.Ready) return
        threadRefresh.run(computerId, force) {
            mutableRefreshing.update { it + computerId }
            try {
                val errors = mutableListOf<String>()
                var notice: String? = null
                for (kind in listOf(EngineKind.CODEX, EngineKind.CLAUDE)) {
                    try {
                        val list = if (kind == EngineKind.CODEX) engine(computerId).listThreads().map(ComputerConversation::codex)
                            else {
                                val row = claudeProjection(computerId, "list")
                                val skipped = (row["skipped"] as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull ?: 0
                                // The computer's own files are fine to list around; nothing here failed.
                                if (skipped > 0) notice = "$skipped Claude sessions are hidden: each shares its ID with another transcript on the computer."
                                ClaudeSessionFiles.threads(row)
                            }
                        mutableThreads.update { all -> all + (computerId to (all[computerId].orEmpty().filter { it.engine != kind } + list)) }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (failure: Exception) { errors += "${if (kind == EngineKind.CLAUDE) "Claude" else "Codex"}: ${failure.message}" }
                }
                mutableThreadNotices.update { all -> notice?.let { all + (computerId to it) } ?: (all - computerId) }
                mutableThreadErrors.update { if (errors.isEmpty()) it - computerId else it + (computerId to errors.joinToString("; ")) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Quiet failure keeps the previous list, including during a drawer burst.
            } finally {
                mutableRefreshing.update { it - computerId }
            }
        }
    }

    private val mutableClaude = MutableStateFlow<Map<String, ComputerClaude>>(emptyMap())
    /** Per computer, its own Claude Code as last checked. A computer not checked yet has no entry. */
    val claudeState: StateFlow<Map<String, ComputerClaude>> = mutableClaude.asStateFlow()

    val claudeSignIn = ComputerClaudeSignIn(
        scope = scope,
        begin = { claude(it).login() },
        complete = { id, code -> claude(id).completeLogin(code) },
        stop = { id -> claudeEngines[id]?.first?.cancelLogin() },
        refresh = { id ->
            val found = checkClaude(id)
            check(found.error == null) { "Could not check Claude" }
        },
    )

    /**
     * The Claude Code of [computerId]. Its first use looks for `claude` on the
     * computer and fails with words for the user when there is none.
     */
    /** [dev.androidagent.core.AgentEngine.setLongContext] for every computer's Claude, now and later. */
    fun setLongContext(enabled: Boolean) {
        longContext = enabled
        claudeEngines.values.forEach { it.first.setLongContext(enabled) }
    }

    /** This computer's Claude Code when Mike already uses it; never connects. */
    internal fun openClaude(computerId: String): ClaudeCodeEngine? = claudeEngines[computerId]?.first

    suspend fun claude(computerId: String): ClaudeCodeEngine = lock.withLock {
        claudeEngines[computerId]?.first ?: run {
            store.computer(computerId) ?: error("That computer was removed.")
            val host = ComputerClaudeHost(computerId)
            val created = createClaude(host, host)
            created.setLongContext(longContext)
            created.onNativeMessage = { thread, message -> claudeMessages.record(computerId, thread, message) }
            val job = scope.launch { created.events.collect { stream.emit(RemoteEvent(computerId, it, EngineKind.CLAUDE)) } }
            claudeEngines[computerId] = Triple(created, host, job)
            created
        }
    }

    /**
     * Look for Claude Code on the computer and read its sign-in and models,
     * for the model menu. Quiet: a computer that cannot be asked reads as
     * having none.
     */
    suspend fun checkClaude(computerId: String): ComputerClaude {
        val found = runCatching {
            val engine = claude(computerId)
            val probe = claudeEngines[computerId]?.second?.probe(refresh = true)
            if (probe?.path == null) return@runCatching ComputerClaude(installed = false)
            val account: AccountStatus = engine.account()
            ComputerClaude(
                installed = true,
                version = probe.version,
                signedIn = account.signedIn,
                account = account.label.takeIf { account.signedIn }.orEmpty(),
                models = if (account.signedIn) engine.modelCatalog() else emptyList(),
            )
        }.getOrElse {
            if (it is CancellationException) throw it
            (mutableClaude.value[computerId] ?: ComputerClaude(installed = false))
                .copy(error = "Could not check Claude. Check the computer connection and try again.")
        }
        mutableClaude.update { it + (computerId to found) }
        return found
    }

    private val mutableRefreshing = MutableStateFlow<Set<String>>(emptySet())
    /** Computers whose conversations are being listed right now, for a progress line. */
    val refreshing: StateFlow<Set<String>> = mutableRefreshing.asStateFlow()

    /**
     * Connect in the background, for the side panel, once per app run: a
     * computer the user added should show its projects without being asked.
     * Nothing is installed, and a failure only shows on the computer's card.
     */
    suspend fun connectQuietly(computerId: String) {
        if (mutableSetup.value[computerId] != null) return
        setUp(computerId, install = false)
    }

    /** Another Codex on the computer (its desktop app) holds [threadId] open for writing. */
    suspend fun isThreadBusy(computerId: String, threadId: String): Boolean {
        val held = withContext(Dispatchers.IO) {
            val connection = connection(computerId)
            WindowsHost.parseBusy(connection.link.run(connection.scripts.threadBusy(threadId), 30_000))
        }
        if (!held) return false
        // The lock may be this app's own: its Codex holds every thread it has
        // opened. Only a Codex that is already running is asked; none running
        // means the holder is someone else.
        val ours = engines[computerId]?.first ?: return true
        return threadId !in runCatching { ours.loadedThreadIds() }.getOrDefault(emptySet())
    }

    /** A copy of [threadId] with its whole history, which this app's Codex can continue. */
    suspend fun forkThread(computerId: String, cwd: String, threadId: String): String =
        engine(computerId).forkThreadAt(cwd, threadId)

    /** One conversation's messages, read from the computer. */
    suspend fun readThread(computerId: String, threadId: String): List<CodexThreadMessage> =
        engine(computerId).readThreadMessages(threadId)

    /** Only native transcript text crosses SSH; no model or credential read. One round trip for text and writer status. */
    suspend fun readClaudeSnapshot(computerId: String, threadId: String): ClaudeSnapshot {
        val row = claudeProjection(computerId, "read", threadId)
        return ClaudeSnapshot(ClaudeSessionFiles.messages(row), heldElsewhere(computerId, threadId, row))
    }

    suspend fun isClaudeThreadBusy(computerId: String, threadId: String): Boolean =
        heldElsewhere(computerId, threadId, claudeProjection(computerId, "busy", threadId))

    /**
     * This phone's own warm `claude` is not another writer, so checking never
     * has to stop it. A `claude` another phone's Mike started holds the
     * session like any other client. A stable client namespace also recognizes
     * our retained relay after this app's in-memory engine was lost.
     */
    private fun heldElsewhere(computerId: String, threadId: String, row: kotlinx.serialization.json.JsonObject): Boolean =
        ClaudeSessionFiles.heldElsewhere(row, claudeEngines[computerId]?.first?.holdsSession(threadId) == true)

    /** Releases only Mike's idle CLI; an external writer must be closed by its user. */
    suspend fun openClaudeDesktop(computerId: String, threadId: String) {
        claudeEngines[computerId]?.first?.releaseSession(threadId)
        var row = claudeProjection(computerId, "busy", threadId)
        // The CLI just released may take a moment to leave the computer's process list.
        repeat(4) {
            if (ClaudeSessionFiles.heldByOther(row) || !ClaudeSessionFiles.heldByMike(row)) return@repeat
            kotlinx.coroutines.delay(500)
            row = claudeProjection(computerId, "busy", threadId)
        }
        check(!ClaudeSessionFiles.heldByOther(row) && !ClaudeSessionFiles.heldByMike(row)) {
            "The previous Claude process must release this session before opening it in Desktop."
        }
        val metadata = ClaudeSessionFiles.thread(row["thread"] as? kotlinx.serialization.json.JsonObject
            ?: error("Claude session metadata is missing"))
        withContext(Dispatchers.IO) {
            val connection = connection(computerId)
            check(connection.os == HostOs.WINDOWS) { "Opening Claude Desktop from Mike currently works on Windows computers." }
            val probe = claudeEngines[computerId]?.second?.probe(refresh = false) ?: ComputerClaudeHost(computerId).probe(refresh = false)
            val cli = probe.path ?: error("Install Claude Code on the computer first.")
            val host = connection.probe(refresh = false)
            val folder = ClaudeLaunch.folder(host.home, connection.os)
            val scriptPath = ClaudeLaunch.file(folder, "desktop-bridge-${java.util.UUID.randomUUID()}.ps1", connection.os)
            val local = File.createTempFile("claude-desktop-bridge", ".tmp", claudeScratch.apply { mkdirs() })
            try {
                local.writeBytes(ClaudeDesktop.bytes(ClaudeDesktop.script(cli, metadata.cwd, threadId, folder)))
                connection.link.upload(local, scriptPath, replace = false)
            } finally { local.delete() }
            // From here on the computer may have opened Desktop. Only its own
            // word that nothing started counts as "not opened".
            val unknown = "Mike couldn't confirm whether Claude Desktop opened this session. Look on the computer and close it there if it opened, then check again."
            val row = try {
                ClaudeSessionFiles.payload(connection.link.run(ClaudeDesktop.command(scriptPath), 45_000))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (reported: ClaudeReaderException) {
                if (reported.code == "unknown") throw ClaudeDesktopUnknownException(unknown)
                throw reported
            } catch (_: Exception) {
                throw ClaudeDesktopUnknownException(unknown)
            }
            if ((row["requested"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull != true) throw ClaudeDesktopUnknownException(unknown)
        }
    }

    private suspend fun claudeProjection(computerId: String, mode: String, threadId: String? = null): kotlinx.serialization.json.JsonObject =
        readerLocks.getOrPut(computerId) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                val connection = connection(computerId)
                val probe = connection.probe(refresh = false)
                val folder = ClaudeLaunch.folder(probe.home, connection.os)
                val path = ClaudeLaunch.file(folder, ClaudeSessionFiles.scriptName(connection.os), connection.os)
                suspend fun upload() {
                    val local = File.createTempFile("claude-session-reader", ".tmp", claudeScratch.apply { mkdirs() })
                    try {
                        local.writeText(ClaudeSessionFiles.script(connection.os))
                        connection.link.upload(local, path, replace = true)
                    } finally { local.delete() }
                    readersUploaded += computerId
                }
                suspend fun read() = ClaudeSessionFiles.payload(connection.link.run(
                    ClaudeSessionFiles.command(connection.os, path, mode, threadId, ClaudeSessionFiles.clientId(computerId)), 45_000))
                // The reader is a few kilobytes that never change within one
                // app version: sent once, not before every question.
                val known = computerId in readersUploaded
                if (!known) upload()
                try {
                    read()
                } catch (reported: ClaudeReaderException) {
                    throw reported
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // No answer at all: the file may have been removed on the computer.
                    if (!known) throw failure
                    readersUploaded -= computerId
                    upload()
                    read()
                }
            }
        }

    /**
     * A chat whose earlier work may still run on a computer, by title. Starting that computer's Codex
     * would end it, so nothing does while there is one. Set once by the app, before any connection.
     */
    @Volatile var earlierWork: suspend (computerId: String) -> String? = { null }
    private val heldBack = ConcurrentHashMap.newKeySet<String>()

    /** How the turn that took [message] ended, from the computer's own records. Starts no engine there. */
    suspend fun lookAtEarlier(binding: RemoteBinding, kind: EngineKind, message: String): EarlierWork {
        val thread = binding.thread(kind) ?: return EarlierWork.Unclear("No conversation was recorded for this, so it may not have started. Open the chat to look.")
        if (kind == EngineKind.ANTIGRAVITY) return EarlierWork.Unclear("Antigravity keeps no record Mike can read. Open the chat to look.")
        if (store.computer(binding.computerId) == null) return EarlierWork.Unclear("That computer was removed from Mike.")
        return try {
            val connection = connection(binding.computerId)
            if (connection.os != HostOs.WINDOWS) return EarlierWork.Unclear("Work on this kind of computer ends with the connection. Open the chat to look.")
            if (kind == EngineKind.CLAUDE) EarlierWorkRecords.claude(claudeProjection(binding.computerId, "read", thread), message)
            else withContext(Dispatchers.IO) {
                val path = connection.probe(refresh = false).home.replace('\\', '/') + "/.hey-mike/" + EarlierWorkRecords.CODEX_SCRIPT
                if (!connection.outcomeReaderUploaded) {
                    val local = File.createTempFile("codex-outcome", ".tmp", claudeScratch.apply { mkdirs() })
                    try { local.writeText(EarlierWorkRecords.codexScript()); connection.link.upload(local, path, replace = true) } finally { local.delete() }
                    connection.outcomeReaderUploaded = true
                }
                val result = runInterruptible { connection.link.run(EarlierWorkRecords.codexCommand(path, thread, message), 60_000) }
                EarlierWorkRecords.codex(WindowsHost.payload(result))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (reported: ClaudeReaderException) {
            EarlierWork.Unclear(if (reported.missing) "The computer has no record of this conversation, so it may not have started." else "The computer's record could not be read. Open the chat to look.")
        } catch (_: Exception) { EarlierWork.Unreachable }
    }

    /**
     * Ends what an earlier process of this app left working for [binding]. One Codex serves all chats
     * on a computer, so this ends every earlier Codex chat there. True once nothing holds it.
     */
    suspend fun endEarlier(binding: RemoteBinding, kind: EngineKind): Boolean = try {
        val thread = checkNotNull(binding.thread(kind))
        require(thread.matches(LinuxHost.THREAD_ID)) { "Unexpected thread id" }
        val connection = connection(binding.computerId)
        withContext(Dispatchers.IO) {
            val home = connection.probe(refresh = false).home.replace('\\', '/')
            val owner = if (kind == EngineKind.CLAUDE) "$home/.hey-mike/claude/owners/$thread.lock" else "$home/.hey-mike/codex/owners/${binding.computerId}.lock"
            WindowsHost.payload(runInterruptible { connection.link.run(CodexRelayScripts.end(owner), 45_000) })["ended"]?.toString() == "true"
        }
    } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { false }

    /** Connects again to a computer that was left alone for earlier work, now that this has ended. */
    fun earlierWorkEnded(computerId: String) {
        if (!heldBack.remove(computerId)) return
        // On its own: the caller may be a connection that is being made right now.
        scope.launch {
            mutableSetup.update { it - computerId }
            connectQuietly(computerId)
        }
    }

    /** The Codex for [computerId], started on first use. */
    suspend fun engine(computerId: String): CodexEngine = lock.withLock {
        val engine = engines[computerId]?.first ?: run {
            val computer = store.computer(computerId) ?: error("That computer was removed.")
            val created = createEngine(ComputerRuntime(computerId), profileFor(computer, userMemory))
            val job = scope.launch { created.events.collect { stream.emit(RemoteEvent(computerId, it)) } }
            engines[computerId] = created to job
            created
        }
        // Every entry point checks the active phone account. A failed exchange
        // stops here; the computer's own saved sign-in is never used for a run.
        engine.ensureExternalAuth(authTokens(false, null)) { previous -> authTokens(true, previous) }
        engine
    }

    /**
     * Connect, trust the host key the first time, install Codex if it is
     * missing and connect Mike's active account. Progress goes to [setup].
     */
    suspend fun setUp(computerId: String, install: Boolean = true): RemoteSetup {
        val result = runCatching<RemoteSetup> {
            report(computerId, RemoteSetup.Working("Connecting"))
            val connection = connection(computerId) { route ->
                report(computerId, RemoteSetup.Working(if (route.viaVpn) "Trying the VPN address ${route.host}" else "Connecting to ${route.host}"))
            }
            withContext(Dispatchers.IO) { connection.probe(refresh = true) }
            refreshCodex(computerId, connection)
            var probe = connection.probe(refresh = false)
            if (!probe.installed) {
                // A background connect never downloads 120 MB on its own.
                check(install) { "Codex is not on this computer yet. Start a new project on it to set it up." }
                report(computerId, RemoteSetup.Working("Installing Codex on the computer (one time, about 120 MB)"))
                withContext(Dispatchers.IO) { connection.install() }
                probe = withContext(Dispatchers.IO) { connection.probe(refresh = true) }
                check(probe.installed) { "Codex did not install on the computer." }
            }
            refreshCodex(computerId, connection)
            probe = connection.probe(refresh = false)
            report(computerId, RemoteSetup.Working("Starting Codex on ${probe.computerName.ifBlank { "the computer" }}"))
            val account = engine(computerId).account()
            check(account.signedIn) { "Mike could not use the phone account on this computer." }
            RemoteSetup.Ready(probe, account.label, connection.route)
        }.getOrElse { if (it is TailscaleCheck) RemoteSetup.NeedsTailscaleApproval(it.url) else RemoteSetup.Failed(it.message ?: it.toString()) }
        report(computerId, result)
        if (result is RemoteSetup.Ready) {
            refreshThreads(computerId)
            // Beside the setup, never part of it: a computer without Claude is still ready.
            scope.launch { checkClaude(computerId) }
        }
        return result
    }

    /** Copy a file from the computer to this phone. */
    suspend fun download(
        computerId: String,
        remotePath: String,
        target: File,
        maxBytes: Long,
        progress: (Long, Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        connection(computerId).link.download(remotePath, target, maxBytes, progress)
    }

    /** APKs may reuse immutable bytes or a delta; installation remains a separate phone tool. */
    suspend fun downloadApk(computerId: String, remotePath: String, target: File, progress: (Long, Long) -> Unit): dev.androidagent.core.FilePlace.Fetched {
        val delta = deltaTransfers ?: run {
            download(computerId, remotePath, target, Long.MAX_VALUE, progress)
            return dev.androidagent.core.FilePlace.Fetched(target.length(), ComputerPlace.fileName(remotePath))
        }
        val connection = connection(computerId)
        val probe = runInterruptible(Dispatchers.IO) { connection.probe(false) }
        val transferLink = connection.link.isolated()
        val peer = SshDeltaPeer(transferLink, connection.os, probe.home, File(claudeScratch.parentFile, "transfer-helpers"))
        return try {
            delta.download(peer, remotePath, target, progress)
        } catch (_: DeltaHelperUnavailable) {
            currentCoroutineContext().ensureActive()
            (progress as? dev.androidagent.core.TransferProgress)?.phase(dev.androidagent.core.FileTransfer.Phase.MOVING)
            transferLink.download(remotePath, target, Long.MAX_VALUE, progress)
            dev.androidagent.core.FilePlace.Fetched(target.length(), ComputerPlace.fileName(remotePath))
        } finally {
            val stopped = !currentCoroutineContext().isActive
            withContext(kotlinx.coroutines.NonCancellable + Dispatchers.IO) {
                try { peer.close(stopped) } finally { transferLink.close() }
            }
        }
    }

    /** The size of a file on the computer, without copying it. */
    suspend fun size(computerId: String, remotePath: String): Long = withContext(Dispatchers.IO) {
        connection(computerId).link.size(remotePath)
    }

    /** Copy a file from this phone to the computer. */
    suspend fun upload(
        computerId: String,
        source: File,
        remotePath: String,
        replace: Boolean = true,
        progress: (Long, Long) -> Unit = { _, _ -> },
    ) = withContext(Dispatchers.IO) {
        connection(computerId).link.upload(source, remotePath, replace, progress)
    }

    /**
     * Put files the user attached to a message onto the computer the chat runs
     * on, and return where each one landed, in the computer's own spelling, for
     * the prompt. They go to `.hey-mike/attachments/<time>/` in the chat's
     * project folder: inside the folder Codex may work in, and a folder per
     * message so two files with one name never overwrite each other.
     *
     * [files] are the name to show and the local file. A chat with no computer
     * has nothing to upload to.
     */
    suspend fun sendAttachments(sessionId: String, files: List<Pair<String, File>>): List<String> {
        val binding = requireNotNull(store.binding(sessionId)) { "This chat does not run on a computer." }
        val computer = requireNotNull(store.computer(binding.computerId)) { "That computer is no longer saved." }
        val folder = ".hey-mike/attachments/" + java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US).format(java.util.Date())
        val batch = java.util.UUID.randomUUID().toString().take(12)
        val used = java.util.TreeSet(String.CASE_INSENSITIVE_ORDER)
        return files.map { (name, file) ->
            val base = safeRemoteName(name)
            var unique = base
            var n = 2
            while (!used.add(unique)) unique = "${n++}-$base"
            val full = ComputerPlace.fullPath("$folder-$batch/$unique", binding.cwd, computer.label)
            upload(computer.id, file, full, replace = false)
            full
        }
    }

    /** Every saved computer as a place `copy_file` can read from and write to. */
    fun filePlaces(): List<dev.androidagent.core.FilePlace> = store.state.value.computers.map { ComputerPlace(this, it) }

    /** In a chat that runs on a computer, bare paths mean that computer's project folder. */
    fun fileHome(workspace: File): dev.androidagent.core.FileHome? {
        val binding = RoutingAgentEngine.sessionIdOf(workspace)?.let(store::binding) ?: return null
        val computer = store.computer(binding.computerId) ?: return null
        return dev.androidagent.core.FileHome(computer.label, binding.cwd)
    }

    /** The folders in [path] on the computer; with [create], the folder is made first. */
    suspend fun listFolders(computerId: String, path: String, create: Boolean = false): FolderListing = withContext(Dispatchers.IO) {
        val connection = connection(computerId)
        WindowsHost.parseListing(connection.link.run(connection.scripts.list(path, create), 30_000))
    }

    /** Close the computer's Codex and its connection. Chats on it stay bound. */
    suspend fun disconnect(computerId: String) = disconnect(computerId, reportInterruptedRuns = true)

    private suspend fun disconnect(computerId: String, reportInterruptedRuns: Boolean) {
        claudeSignIn.cancel(computerId)
        val engine = lock.withLock { engines.remove(computerId) }
        engine?.let { (codex, job) ->
            if (reportInterruptedRuns) stream.emit(RemoteEvent(computerId,
                EngineEvent.Failure("Computer disconnected; remote outcome is unknown.", uncertain = true)))
            runCatching { codex.close() }; job.cancel()
        }
        lock.withLock { claudeEngines.remove(computerId) }?.let { (claude, _, job) ->
            if (reportInterruptedRuns) stream.emit(RemoteEvent(computerId,
                EngineEvent.Failure("Computer disconnected; remote outcome is unknown.", uncertain = true), EngineKind.CLAUDE))
            runCatching { claude.close() }; job.cancel()
        }
        lock.withLock { antigravityEngines.remove(computerId) }?.let { (engine, job) ->
            if (reportInterruptedRuns) stream.emit(RemoteEvent(computerId,
                EngineEvent.Failure("Computer disconnected. Check the outcome before retrying.", uncertain = true), EngineKind.ANTIGRAVITY))
            engine.close()
            job.cancel()
        }
        mutableClaude.update { it - computerId }
        links.remove(computerId)?.let { withContext(Dispatchers.IO) { runCatching { it.link.close() } } }
        mutableSetup.value = mutableSetup.value - computerId
        if (store.computer(computerId) == null) mutableThreads.value = mutableThreads.value - computerId
    }

    /** Settings changed (address, password, access): the next use reconnects with them. */
    suspend fun reload(computerId: String) = disconnect(computerId)

    suspend fun closeAll() {
        store.state.value.computers.forEach { disconnect(it.id, reportInterruptedRuns = false) }
        (engines.keys + claudeEngines.keys + antigravityEngines.keys + links.keys).toSet().forEach { disconnect(it, reportInterruptedRuns = false) }
    }

    private fun report(computerId: String, step: RemoteSetup) {
        mutableSetup.value = mutableSetup.value + (computerId to step)
    }

    internal fun connectionStatus(computerId: String, text: String, engine: EngineKind = EngineKind.CODEX, threadId: String? = null) {
        stream.tryEmit(RemoteEvent(computerId, EngineEvent.Activity(text, threadId = threadId, connectionStatus = true), engine))
    }

    /** An attachment owns its transport. Retrying it never tears down another chat or upload. */
    private suspend fun attachRelay(computerId: String, instance: CodexRelayScripts.Instance, after: Long): Process {
        val link = connection(computerId).link.isolated()
        try { return SshPreparation.own(CodexRelayScripts.attach(link, instance, after), link) }
        catch (error: Exception) { link.close(); throw error }
    }

    /** Forward only to a saved address of this computer, never an arbitrary QR destination. */
    suspend fun <T> withDesktopSync(computerId: String, host: String, expectedKey: String, usePort: (Int) -> T): T =
        withContext(Dispatchers.IO) {
            fun verify() {
                val saved = checkNotNull(store.computer(computerId))
                check(saved.hostKey == expectedKey && host in saved.hosts)
            }
            verify()
            val link = connection(computerId).link
            verify()
            link.withChatForward(host, expectedKey, usePort)
        }

    /** Opens a persistent pinned SSH forward to a saved address of this computer until closed. */
    suspend fun openDesktopForward(
        computerId: String,
        host: String,
        expectedKey: String,
        remotePort: Int = ChatLink.port,
    ): PortForwardHandle = withContext(Dispatchers.IO) {
        fun verify() {
            val saved = checkNotNull(store.computer(computerId))
            check(saved.hostKey == expectedKey && host in saved.hosts)
        }
        verify()
        val link = connection(computerId).link
        verify()
        link.openForward(host, remotePort, expectedKey)
    }

    private suspend fun connection(computerId: String, onAttempt: (RemoteRoute) -> Unit = {}): Connection = linkLock.withLock {
        links[computerId]?.let { return@withLock it }
        var missed: SshUnreachable? = null
        for (attempt in 0..3) {
            try { return@withLock openConnection(computerId, onAttempt) }
            catch (error: SshUnreachable) {
                missed = error
                // This is only connection setup, before any task or transfer
                // request. Wrong passwords and changed host keys never retry.
                if (attempt < 3) delay(1_000L shl attempt)
            }
        }
        throw checkNotNull(missed)
    }

    /**
     * Try each address of the computer, the one that answered last time
     * first. Only an address that does not answer at all moves on to the
     * next: a refused password or a changed host key stops here.
     */
    private suspend fun openConnection(computerId: String, onAttempt: (RemoteRoute) -> Unit): Connection = withContext(Dispatchers.IO) {
        val computer = store.computer(computerId) ?: error("That computer was removed.")
        val password = store.password(computerId) ?: error("No password saved for ${computer.label}.")
        val hosts = computer.hosts.sortedByDescending { it == lastHost[computerId] }
        val missed = mutableListOf<String>()
        var lastMiss: SshUnreachable? = null
        for ((index, host) in hosts.withIndex()) {
            val route = RemoteRoute(host, viaVpn = host != computer.host)
            onAttempt(route)
            // With another address still to try, give up on this one sooner.
            val timeout = if (index < hosts.lastIndex) FALLBACK_TIMEOUT_MS else SshLink.CONNECT_TIMEOUT_MS
            val link = SshLink(SshTarget(host, computer.port, computer.user, password, computer.hostKey, timeout, connectionKey = computerId))
            val seen = try {
                link.connect()
            } catch (error: SshUnreachable) {
                missed += "$host: ${error.message}"
                lastMiss = error
                continue
            }
            if (computer.hostKey == null) {
                // First contact: this key is the computer from now on.
                store.update(computerId) { it.copy(hostKey = seen.key, fingerprint = seen.fingerprint) }
            }
            // Which system it runs decides every script; asked once, then kept.
            val os = computer.os ?: try {
                HostOs.fromUname(link.run("uname -s", 15_000))
                    ?: error("This computer runs macOS, which Hey Mike does not support yet. Windows and Linux work.")
            } catch (error: Exception) {
                link.close()
                throw error
            }
            if (computer.os == null) store.update(computerId) { it.copy(os = os) }
            lastHost[computerId] = host
            return@withContext Connection(link, route, os).also { links[computerId] = it }
        }
        throw SshUnreachable(
            if (missed.size == 1) missed.single().substringAfter(": ")
            else "No address answered.\n" + missed.joinToString("\n"),
            lastMiss ?: IOException("No computer address available"),
        )
    }

    private class Connection(val link: SshLink, val route: RemoteRoute, val os: HostOs) {
        val scripts: HostScripts = if (os == HostOs.LINUX) LinuxHost else WindowsHost

        @Volatile private var cached: HostProbe? = null
        @Volatile var updaterUploaded = false
        @Volatile var outcomeReaderUploaded = false
        @Volatile var lastUpdateAt = 0L
        @Volatile private var selected: Pair<String, String>? = null

        fun selectCodex(path: String, version: String) {
            selected = path to version
            cached = cached?.copy(appServer = path, codexVersion = version, installed = true)
        }

        fun probe(refresh: Boolean): HostProbe {
            if (!refresh) cached?.let { probe ->
                return selected?.let { (path, version) -> probe.copy(appServer = path, codexVersion = version, installed = true) } ?: probe
            }
            return WindowsHost.parseProbe(link.run(scripts.probe(), 60_000)).let { probe ->
                selected?.let { (path, version) -> probe.copy(appServer = path, codexVersion = version, installed = true) } ?: probe
            }
                .also { cached = it }
        }

        fun install() {
            // Downloading about 120 MB on the computer's own connection.
            val installed = WindowsHost.parseInstall(link.run(scripts.install(), 15 * 60_000))
            check(installed) { "Codex did not install on the computer." }
            cached = null
            lastUpdateAt = 0L
        }
    }

    /** Stage a verified version for the next launch; never reconnect or replay a turn here. */
    private suspend fun refreshCodex(computerId: String, connection: Connection) =
        codexUpdateLocks.getOrPut(computerId) { Mutex() }.withLock {
            val at = System.currentTimeMillis()
            if (at - connection.lastUpdateAt in 0 until 15 * 60_000L) return@withLock
            connection.lastUpdateAt = at
            val before = withContext(Dispatchers.IO) { connection.probe(refresh = false) }
            try {
                val path = before.home.replace('\\', '/') + "/.hey-mike/" + CodexComputerUpdates.SCRIPT_NAME
                if (!connection.updaterUploaded) {
                    val local = File.createTempFile("codex-updater-", ".py", claudeScratch.apply { mkdirs() })
                    try {
                        local.writeText(CodexComputerUpdates.source())
                        connection.link.upload(local, path, replace = true)
                        connection.updaterUploaded = true
                    } finally { local.delete() }
                }
                val reply = runInterruptible(Dispatchers.IO) {
                    WindowsHost.payload(connection.link.run(CodexComputerUpdates.command(connection.os, path), 5 * 60_000L))
                }
                val version = (reply["version"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                val executable = (reply["exe"] as? kotlinx.serialization.json.JsonPrimitive)?.content
                if (reply["installed"]?.toString() == "true" && version?.matches(Regex("[0-9]{1,6}\\.[0-9]{1,6}\\.[0-9]{1,6}")) == true && !executable.isNullOrBlank()) {
                    connection.selectCodex(executable, version)
                }
                val selected = connection.probe(refresh = false).codexVersion
                val note = (reply["updateMessage"] as? kotlinx.serialization.json.JsonPrimitive)?.takeUnless { it.isString.not() }?.content
                mutableCodexVersions.update { versions -> versions + (computerId to CodexComputerVersion(selected, versions[computerId]?.running, note, reply["automatic"]?.toString() == "true")) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableCodexVersions.update { versions -> versions + (computerId to CodexComputerVersion(before.codexVersion, versions[computerId]?.running, "Update check failed; keeping the installed version")) }
            }
        }

    /** The app-server on one computer, as the engine's [RuntimeHost]. */
    private inner class ComputerRuntime(private val computerId: String) : RuntimeHost {
        private val mutableStatus = MutableStateFlow(RuntimeStatus())
        override val status: StateFlow<RuntimeStatus> = mutableStatus
        @Volatile private var process: Process? = null

        // No phone folder belongs to a computer's Codex.
        override val homeDirectory: File get() = File("/")

        override suspend fun prepare() {
            val connection = connection(computerId)
            refreshCodex(computerId, connection)
            val probe = withContext(Dispatchers.IO) { connection.probe(refresh = false) }
            check(probe.installed) { "Codex is not set up on this computer yet. Open Computers and connect it." }
            mutableStatus.value = RuntimeStatus(RuntimePhase.READY, "Codex ${probe.codexVersion} ready on ${probe.computerName}")
        }

        override suspend fun startAppServer(): Process = withContext(Dispatchers.IO) {
            earlierWork(computerId)?.let { title ->
                heldBack += computerId
                error("“$title” is still working on this computer from before. Mike connects when it ends. To connect now, stop it.")
            }
            process?.destroy()
            val connection = connection(computerId)
            val probe = connection.probe(refresh = false)
            // Never launch another process after an ambiguous startup result.
            val started = launchOnce(connection, probe)
            process = started
            val selected = probe.codexVersion
            mutableCodexVersions.update { versions ->
                versions + (computerId to (versions[computerId]?.copy(running = selected) ?: CodexComputerVersion(selected, selected)))
            }
            mutableStatus.value = RuntimeStatus(RuntimePhase.RUNNING, "Codex $selected running on the computer")
            started
        }

        private suspend fun launchOnce(connection: Connection, probe: HostProbe): Process {
            if (connection.os == HostOs.WINDOWS) {
                val instance = CodexRelayScripts.install(connection.link, probe, File(claudeScratch.parentFile, "codex-relay"))
                // One app-server per computer for this phone: a replacement ends the earlier one,
                // which would otherwise keep each thread's writer for its offline lease.
                require(computerId.matches(LinuxHost.THREAD_ID)) { "Unexpected computer id" }
                val owner = probe.home.replace('\\', '/') + "/.hey-mike/codex/owners/$computerId.lock"
                val result = startRelay(connection.link, instance, probe.appServer, owner)
                check(result == null || result.exitCode == 0 && WindowsHost.payload(result)["ready"]?.toString() == "true") {
                    "Could not start the computer's Codex relay. No task was sent."
                }
                return CodexRelayProcess(
                    attach = { after -> runBlocking {
                        attachRelay(computerId, instance, after)
                    } },
                    status = { text -> connectionStatus(computerId, text) },
                )
            }
            return connection.link.start(connection.scripts.appServer(probe))
        }

        override suspend fun stop() {
            withContext(Dispatchers.IO) { process?.destroy() }
            process = null
            mutableCodexVersions.update { versions -> versions[computerId]?.let { versions + (computerId to it.copy(running = null)) } ?: versions }
            mutableStatus.value = RuntimeStatus(RuntimePhase.READY, "Codex stopped on the computer")
        }
    }

    /** A lost startup receipt is followed by attachment to that same instance only. */
    private suspend fun startRelay(
        link: SshLink,
        instance: CodexRelayScripts.Instance,
        exe: String? = null,
        owner: String? = null,
    ): ExecResult? =
        try {
            runInterruptible(Dispatchers.IO) {
                link.run(CodexRelayScripts.start(instance, exe, owner), CodexRelayScripts.START_TIMEOUT_MS).takeIf { it.exitCode >= 0 }
            }
        } catch (error: Exception) {
            if (error is CancellationException || error is HostKeyChanged || error is TailscaleCheck) throw error
            // Attach can prove whether that very instance started. Never replace
            // an unknown result with another launch, even after a command timeout.
            null
        }

    /**
     * The computer's own Claude Code, as the Claude engine's host and place.
     *
     * Short commands (`auth status`, the model probe) and each chat's process
     * all start the same way: a script file under `~/.hey-mike/claude` on the
     * computer, then one command that runs it.
     */
    private inner class ComputerClaudeHost(private val computerId: String) : ClaudeProcessHost, ClaudeComputer {
        override val runtimeIdentity: String get() = cached?.let { "${it.path}|${it.version}" }.orEmpty()
        private val mutableStatus = MutableStateFlow(RuntimeStatus())
        override val status: StateFlow<RuntimeStatus> = mutableStatus
        // Nothing of the computer's lives here: the engine only looks for app-installed skills, and finds none.
        override val homeDirectory: File get() = File(claudeScratch, computerId).apply { mkdirs() }
        @Volatile private var cached: ClaudeProbe? = null
        private val started = java.util.concurrent.CopyOnWriteArrayList<Process>()

        private fun computer(): RemoteComputer = store.computer(computerId) ?: error("That computer was removed.")

        override val instructions: String get() = RemoteInstructions.forComputer(computer(), EngineKind.CLAUDE, userMemory())
        override val permissionMode: String get() = if (computer().access == RemoteAccess.FULL) "bypassPermissions" else "acceptEdits"
        override val askUser: Boolean get() = computer().access != RemoteAccess.FULL
        override val notReady: String
            get() = "Claude Code is not on ${computer().label}. Install it there, sign in with `claude`, and connect the computer again."

        suspend fun probe(refresh: Boolean): ClaudeProbe {
            if (!refresh) cached?.let { return it }
            val found = withContext(Dispatchers.IO) {
                val connection = connection(computerId)
                connection.link.isolated().use { probeLink ->
                    runInterruptible { ClaudeLaunch.parseProbe(probeLink.run(ClaudeLaunch.probe(connection.os), 60_000)) }
                }
            }
            cached = found
            mutableStatus.value =
                if (found.path != null) RuntimeStatus(RuntimePhase.READY, "Claude Code ${found.version}".trim())
                else RuntimeStatus(RuntimePhase.MISSING, notReady)
            return found
        }

        /** Find `claude` once per connection. Nothing is downloaded or installed. */
        override suspend fun prepare() { probe(refresh = false) }

        override suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String>): Process =
            startScript("run-" + Integer.toHexString(args.hashCode()), cwd = null, files = emptyMap(), env = extraEnv) { args }

        override suspend fun startChat(
            chatId: String,
            cwd: String,
            files: Map<String, String>,
            env: Map<String, String>,
            args: (paths: Map<String, String>) -> List<String>,
        ): Process {
            require(chatId.matches(LinuxHost.THREAD_ID)) { "Unexpected chat id" }
            return startScript("chat-$chatId", cwd, files, env, args)
        }

        private suspend fun startScript(
            name: String,
            cwd: String?,
            files: Map<String, String>,
            env: Map<String, String>,
            args: (Map<String, String>) -> List<String>,
        ): Process {
            val found = probe(refresh = false)
            val claude = found.path ?: error(notReady)
            val base = connection(computerId)
            return SshPreparation.start(
                open = { base.link.isolated() },
                prepare = { link ->
                    val connection = Connection(link, base.route, base.os)
                    val host = runInterruptible { connection.probe(refresh = false) }
                    if (name.startsWith("chat-") && connection.os == HostOs.WINDOWS && claude.endsWith(".exe", ignoreCase = true)) {
                        val instance = CodexRelayScripts.install(link, host,
                            File(claudeScratch.parentFile, "codex-relay"), ClaudeSessionFiles.clientId(computerId))
                        val paths = files.mapValues { (file, text) -> put(connection, "${instance.folder}/$file", text) }
                        val owner = found.home.replace('\\', '/') + "/.hey-mike/claude/owners/${name.removePrefix("chat-")}.lock"
                        put(connection, "${instance.folder}/launch.json", CodexRelayScripts.launchConfig(claude, args(paths), checkNotNull(cwd), env, owner))
                        instance to null
                    } else {
                        val folder = ClaudeLaunch.folder(found.home, connection.os)
                        // Per-operation names keep probes and concurrent starts from replacing a live script.
                        val suffix = java.util.UUID.randomUUID().toString()
                        val paths = files.mapValues { (file, text) -> put(connection, ClaudeLaunch.file(folder, "$suffix-$file", connection.os), text) }
                        val script = ClaudeLaunch.script(connection.os, claude, cwd, env, args(paths))
                        val path = put(connection, ClaudeLaunch.file(folder, ClaudeLaunch.scriptName("$name-$suffix", connection.os), connection.os), script)
                        null to ClaudeLaunch.command(connection.os, path, host.powerShellDefault)
                    }
                },
                launch = { link, (instance, command) ->
                    if (instance == null) link.start(checkNotNull(command))
                    else {
                        val result = startRelay(link, instance)
                        check(result == null || result.exitCode == 0 && WindowsHost.payload(result)["ready"]?.toString() == "true") {
                            "Could not start Claude's retained connection. An earlier process may still own this chat. No task was sent."
                        }
                        link.close() // The retained process has its own lifetime; attach only to this instance.
                        CodexRelayProcess(
                            attach = { after -> runBlocking { attachRelay(computerId, instance, after) } },
                            status = { text -> connectionStatus(computerId, text, EngineKind.CLAUDE, name.removePrefix("chat-")) },
                        )
                    }
                },
                // Fixed labels only: never log commands, paths, arguments, or error messages.
                diagnostic = { phase, reason -> java.util.logging.Logger.getLogger("MikeSsh").info("claude $phase $reason") },
            ).also { started += it; started.removeAll { old -> !old.isAlive } }
        }

        /** Write [text] to [remotePath] on the computer and return the path. */
        private suspend fun put(connection: Connection, remotePath: String, text: String): String {
            val local = File.createTempFile("claude-launch", ".tmp", homeDirectory)
            try {
                local.writeText(text)
                connection.link.upload(local, remotePath, replace = true)
            } finally {
                local.delete()
            }
            return remotePath
        }

        /** The computer's writer script adds the records to the computer's own transcript; see [ClaudeSessionFiles.writer]. */
        override suspend fun extendTranscript(workingDirectory: String, sessionId: String, records: List<String>): Boolean {
            ClaudeSessionFiles.requireId(sessionId)
            return readerLocks.getOrPut(computerId) { Mutex() }.withLock {
                withContext(Dispatchers.IO) {
                    val connection = connection(computerId)
                    val folder = ClaudeLaunch.folder(connection.probe(refresh = false).home, connection.os)
                    val script = put(connection, ClaudeLaunch.file(folder, ClaudeSessionFiles.writerName(connection.os), connection.os),
                        ClaudeSessionFiles.writer(connection.os))
                    val payload = put(connection, ClaudeLaunch.file(folder, "transcript-${java.util.UUID.randomUUID()}.json", connection.os),
                        ClaudeSessionFiles.writerPayload(workingDirectory, sessionId, records))
                    val row = ClaudeSessionFiles.payload(connection.link.run(ClaudeSessionFiles.writerCommand(connection.os, script, payload), 45_000))
                    (row["ok"] as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull == true
                }
            }
        }

        override suspend fun stopAll() {
            withContext(Dispatchers.IO) { started.forEach { runCatching { it.destroy() } } }
            started.clear()
        }
    }

    companion object {
        private const val FALLBACK_TIMEOUT_MS = 6_000

        /**
         * A file name both Windows and POSIX accept: no separators, no
         * characters Windows forbids, no trailing dot or space.
         */
        internal fun safeRemoteName(name: String): String =
            name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_").trim().trimEnd('.', ' ').take(120).ifBlank { "attachment" }

        fun profileFor(
            computer: RemoteComputer,
            userMemory: () -> String? = { null },
        ): EngineProfile = EngineProfile(
            developerInstructions = RemoteInstructions.forComputer(computer),
            sandbox = computer.access.sandbox,
            approvalPolicy = computer.access.approvalPolicy,
            inlineImages = true,
            dynamicInstructions = userMemory,
        )
    }
}
