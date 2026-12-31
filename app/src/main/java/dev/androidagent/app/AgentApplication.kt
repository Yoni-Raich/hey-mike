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

package dev.androidagent.app

import android.app.Application
import android.content.Context
import android.content.Intent
import dev.androidagent.problems.CrashRecorder
import dev.androidagent.problems.ProblemLog
import dev.androidagent.a11y.A11yDeviceTools
import dev.androidagent.a11y.A11yServiceHandle
import dev.androidagent.adb.AndroidAdbTransport
import dev.androidagent.automations.AndroidAutomationActions
import dev.androidagent.automations.AutomationHost
import dev.androidagent.automations.AutomationHostOwner
import dev.androidagent.core.AccountUsageBook
import dev.androidagent.core.AgentCoordinator
import dev.androidagent.core.AgentRuns
import dev.androidagent.core.RunProblems
import dev.androidagent.core.RunPhase
import dev.androidagent.core.AutomationJournal
import dev.androidagent.core.AutomationLibrary
import dev.androidagent.core.AutomationToolGateway
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.CompositeDeviceToolGateway
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.KnowledgeStore
import dev.androidagent.core.KnowledgeToolGateway
import dev.androidagent.core.LastUsageStore
import dev.androidagent.core.ObservationState
import dev.androidagent.core.WorkflowConfirmationOutcome
import dev.androidagent.core.WorkflowCallMetadata
import dev.androidagent.core.WorkflowCallRegistry
import dev.androidagent.core.WorkflowLibrary
import dev.androidagent.core.WorkflowStore
import dev.androidagent.core.WorkflowToolGateway
import dev.androidagent.core.SessionRunQueue
import dev.androidagent.devicetools.AndroidDeviceTools
import dev.androidagent.devicetools.AndroidCapabilityTools
import dev.androidagent.devicetools.PhoneStoragePlace
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.engineclaude.McpToolServer
import dev.androidagent.engineclaude.McpToolServerFactory
import dev.androidagent.enginecodex.CodexEngine
import dev.androidagent.mcp.LoopbackMcpServer
import dev.androidagent.runtime.AndroidClaudeHost
import dev.androidagent.overlay.FloatingControlOverlay
import dev.androidagent.runtime.AndroidRuntimeHost
import dev.androidagent.workspace.LocalSessionStore
import dev.androidagent.workspace.WorkspaceSeeder
import dev.androidagent.voice.AndroidRealtimeVoiceController
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.withLock
import java.io.File
import dev.androidagent.uilogic.ChatEngines

class AgentApplication : Application(), AutomationHostOwner {
    /** The newest crashes, failed runs and sync problems. On this phone only, until the user shares a report. */
    val problems by lazy {
        ProblemLog(java.io.File(noBackupFilesDir, "problems"), "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }

    lateinit var graph: AgentGraph
        private set

    /**
     * How an alarm receiver and the notification listener reach the host: the
     * system constructs those classes, so there is nowhere to inject one.
     */
    override val automationHost: AutomationHost?
        get() = if (::graph.isInitialized) graph.automationHost else null

    override fun onCreate() {
        super.onCreate()
        // First of all, so an error while the app is being built is kept too.
        CrashRecorder.install(problems)
        // Before the graph, so a channel from an earlier build goes even if building it fails.
        RetiredChannels.retire(this)
        graph = AgentGraph(this)
        // Off the main thread and after the start: reading the records also warms the redactor for a later crash.
        graph.scope.launch(Dispatchers.IO) { ExitRecords.collect(this@AgentApplication, problems) }
        graph.scope.launch(Dispatchers.IO) { graph.keepFailedRuns(RunProblems(problems)) }
    }
}

/** Keeps a failure of work behind the chats for the Problems page. [part] names it and holds no private text. */
internal fun Context.recordBackgroundError(part: String, error: Throwable) {
    (applicationContext as? AgentApplication)?.problems?.recordError(dev.androidagent.problems.ProblemKind.BACKGROUND, part, error)
}

class AgentGraph(private val app: Application) {
    private fun bringAppForward() {
        runCatching {
            app.startActivity(
                android.content.Intent(app, MainActivity::class.java).addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                        android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                ),
            )
        }
    }

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val sessions = LocalSessionStore(app)
    val runtime = AndroidRuntimeHost(app)
    /** Phone-owned personal memory profile injected across Codex, Claude, computers and Voice. */
    val userMemory = dev.androidagent.core.UserMemoryStore(
        dev.androidagent.core.UserMemoryStore.directoryIn(runtime.homeDirectory),
    )
    /** The phone's own Codex. */
    val phoneEngine = CodexEngine(
        runtime,
        profile = CodexEngine.PHONE_PROFILE.copy(dynamicInstructions = userMemory::promptBlock),
        accountReadBridge = true,
    )
    /** Computers the user added, sealed with a Keystore key the agent's shell cannot use. */
    val computers = dev.androidagent.remote.RemoteStore(
        java.io.File(app.filesDir, "remote/computers.bin"),
        KeystoreSecretBox(),
    )
    /** Dev channel only: the official release never ships delta APK transfer. */
    private val deltaEnabled = BuildConfig.DELTA_TRANSFER
    val transferCache = if (deltaEnabled) dev.androidagent.workspace.TransferBlobStore(java.io.File(app.filesDir, "transfer-cache/v1")) else null
    private val seedTransferCache = if (!deltaEnabled) null else scope.launch(Dispatchers.IO) {
        try { transferCache?.seedInstalled(java.io.File(app.applicationInfo.sourceDir)) }
        catch (stopped: kotlinx.coroutines.CancellationException) { throw stopped }
        catch (_: Exception) { /* An optimization: storage failure keeps normal full copying available. */ }
    }
    val remote = dev.androidagent.remote.RemoteHub(
        computers,
        authTokens = { refresh, previous ->
            dev.androidagent.remote.PhoneAccountTokens(
                phoneEngine,
                java.io.File(runtime.codexHomeDirectory, "auth.json"),
            ).current(refresh, previous)
        },
        claudeScratch = java.io.File(runtime.runtimeRoot, "claude-computers"),
        deltaTransfers = transferCache?.let { cache ->
            dev.androidagent.core.DeltaTransfers(cache, dev.androidagent.workspace.NativeDeltaApplier())
        },
        userMemory = userMemory::promptBlock,
    )
    val desktopChatSync = DesktopChatSync(app, sessions, remote)
    /**
     * Anthropic's Claude Code on this phone. Never bundled: it is downloaded
     * only when the user asks in Settings or onboarding, then run unmodified
     * through the packaged musl loader.
     */
    val claudeHost = AndroidClaudeHost(app)
    /**
     * Claude chats. One `claude` process per open chat, each with its own
     * loopback MCP server for the phone tools; the engine itself never
     * downloads anything.
     */
    val claudeEngine = ClaudeCodeEngine(
        claudeHost,
        toolServers = McpToolServerFactory { name, tools, call ->
            val server = LoopbackMcpServer(name, tools, call)
            object : McpToolServer {
                override fun start() = server.start().claudeMcpConfig(name)
                override fun stop() = server.stop()
            }
        },
        userMemory = userMemory::promptBlock,
    )
    private val accountConnectionPreferences = app.getSharedPreferences("account_connections", 0)
    /** User-chosen account abilities for normal chats, independent of the archived Manager. */
    val accountConnections = dev.androidagent.core.connections.AccountConnections(
        sources = listOf(phoneEngine, claudeEngine),
        initialEnabled = accountConnectionPreferences.getStringSet("enabled", emptySet()).orEmpty().toSet(),
        saveEnabled = { accountConnectionPreferences.edit().putStringSet("enabled", it).apply() },
    )
    init {
        if (accountConnections.state.value.enabled.isNotEmpty()) scope.launch(Dispatchers.IO) { accountConnections.refresh() }
    }
    /** What chats talk to: the phone's Codex, a computer's for a chat opened on one, or Claude for a Claude chat. */
    private val chatCodex: dev.androidagent.core.AgentEngine = scriptedEngine(app, scope) ?: phoneEngine
    /** Chats play test scripts instead of asking Codex. Never true in a release build. */
    internal val scripted: Boolean = chatCodex !== phoneEngine
    /** The user's own Gemini key, and whether calls use it. */
    val geminiVoice = GeminiVoiceStore(app)
    private lateinit var liveScreenHost: LiveScreenActionBridge
    val geminiLive = dev.androidagent.voice.GeminiLiveVoice(
        scope,
        { geminiVoice.active() },
        liveScreen = object : dev.androidagent.core.LiveScreenHandler {
            override val enabled: Boolean get() = ::liveScreenHost.isInitialized && liveScreenHost.enabled
            override val hasJev: Boolean get() = ::liveScreenHost.isInitialized && liveScreenHost.hasJev
            override suspend fun execute(call: dev.androidagent.core.LiveScreenToolCall) =
                liveScreenHost.execute(call)
        },
    )
    val engine = dev.androidagent.remote.RoutingAgentEngine(chatCodex, phoneEngine, remote, claudeEngine, sessions, geminiLive)
    private val windowPreferences = app.getSharedPreferences("ui", 0)
    /** Whether chats may use a model's long context window (Claude's 1M). Kept on this phone, read at start. */
    var longContext: Boolean = windowPreferences.getBoolean(KEY_LONG_CONTEXT, true)
        set(value) {
            field = value
            windowPreferences.edit().putBoolean(KEY_LONG_CONTEXT, value).apply()
            engine.setLongContext(value)
        }
    init { engine.setLongContext(longContext) }
    val chatTitles = dev.androidagent.core.ChatTitleManager(sessions, engine)
    // Beside CODEX_HOME, never inside it: Codex must only see the live sign-in.
    val accounts = CodexAccountVault(runtime.codexHomeDirectory, java.io.File(runtime.runtimeRoot, "accounts"))
    // The last quota of every saved account, for the home screen widget.
    val usageBook = AccountUsageBook(java.io.File(runtime.runtimeRoot, "accounts/usage.json"))
    // Claude's last 5-hour and weekly limits, so the usage sheet has them after a restart.
    val claudeUsage = LastUsageStore(java.io.File(runtime.runtimeRoot, "claude-usage.json"))
    // Each computer's last Antigravity quota, so the usage sheet and widget have it after a restart.
    val antigravityUsage = AccountUsageBook(java.io.File(runtime.runtimeRoot, "antigravity-usage.json"))
    /** Held by an account switch and by a usage-window start, so a sign-in is never swapped while it is lent. */
    val accountFiles = kotlinx.coroutines.sync.Mutex()
    /** Starts each account's 5-hour window when the last one ends, when the user turned that on. */
    val usageWindows = UsageWindowKeeper(
        app,
        dev.androidagent.core.UsageWindowJournal(java.io.File(runtime.runtimeRoot, "accounts/usage-windows.json")),
        accounts,
        usageBook,
        claudeUsage,
        claudeEngine,
        liveTokens = { refresh, previous ->
            dev.androidagent.remote.PhoneAccountTokens(phoneEngine, java.io.File(runtime.codexHomeDirectory, "auth.json"))
                .current(refresh, previous)
        },
        accountFiles = accountFiles,
        onReading = { engine, live ->
            dev.androidagent.app.widget.UsageWidget.refresh(app)
            // The open screen shows the live account's quota from the main
            // app-server; read it there too, but never start it for this.
            if (engine == dev.androidagent.core.EngineKind.CODEX && live &&
                runtime.status.value.phase == dev.androidagent.core.RuntimePhase.RUNNING
            ) runCatching { phoneEngine.refreshUsage() }
        },
    )
    /** Nightly (and on-demand) consolidation of durable user facts from recent chats into [userMemory]. */
    val memoryConsolidation = UserMemoryConsolidationKeeper(
        app = app,
        store = userMemory,
        sessions = sessions,
        vault = accounts,
        claudeHost = claudeHost,
        claude = claudeEngine,
        liveTokens = { refresh, previous ->
            dev.androidagent.remote.PhoneAccountTokens(phoneEngine, java.io.File(runtime.codexHomeDirectory, "auth.json"))
                .current(refresh, previous)
        },
        accountFiles = accountFiles,
        preferredEngine = {
            ChatEngines.parse(windowPreferences.getString("defaultEngine", null))
        },
    )
    val adb = AndroidAdbTransport(app)
    private lateinit var runCoordinator: AgentRuns

    /** Every run that ends in an error goes into [problems], for as long as the app lives. */
    suspend fun keepFailedRuns(problems: RunProblems) {
        runCoordinator.outcomes.collect { all ->
            all.forEach { (chat, end) ->
                if (end.phase == RunPhase.ERROR) problems.ended(end, runCatching { sessions.getSession(chat)?.engine }.getOrNull())
            }
        }
    }

    // Declared before the gateways: they take `overlay` as a constructor argument,
    // so it must already be initialised rather than captured through a lambda.
    val overlay = FloatingControlOverlay(
        app,
        onStop = {
            if (::liveScreenHost.isInitialized) liveScreenHost.stopSession()
            stops.stopAll()
            if (voice.state.value.active) scope.launch { voice.stop() }
        },
        onSend = { text -> runCoordinator.steerPhone(text) },
        onOpenApp = { app.startActivity(Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) },
        accessibilityService = { A11yServiceHandle.service.value },
    )
    // One counter for every backend, so an observation revision never moves
    // backwards when a call falls through from one gateway to another.
    private val observations = ObservationState()
    /** The copy moving between places now, for the progress banner. */
    val transfers = dev.androidagent.core.TransferMeter(scope)
    /**
     * copy_file: this chat's folder, the phone's shared storage and every
     * saved computer as places. A use case is a recipe in the
     * files-across-devices skill, never another tool.
     */
    val copyFiles = newCopyFiles()
    private fun newCopyFiles() = dev.androidagent.core.CopyFileGateway(
        phone = PhoneStoragePlace(app, adb),
        computers = { remote.filePlaces() },
        home = { workspace -> remote.fileHome(workspace) },
        meter = transfers,
        scratch = java.io.File(app.cacheDir, "copies"),
        publishFile = if (deltaEnabled) dev.androidagent.workspace.NativeAtomicPublisher()::commit else ::publishWithoutNative,
    )
    val adbTools = AndroidDeviceTools(
        adb,
        BuildConfig.APPLICATION_ID + "/dev.androidagent.app.ime.AgentInputMethodService",
        observations,
        { x, y -> overlay.avoidTouch(x, y) },
        { hidden -> overlay.setCaptureHidden(hidden) },
        // install_apk takes a file already on the phone, named as copy_file names it.
        phoneFile = { address, workspace -> copyFiles.phoneFile(address, workspace) },
    )
    val a11yTools = A11yDeviceTools(
        app,
        observations,
        avoidTouch = { x, y -> overlay.avoidTouch(x, y) },
        // Used only where Android cannot leave our window out of a screenshot.
        observationVisibility = { hidden -> overlay.setCaptureHidden(hidden) },
        authorizeIntent = { request, dispatch -> runCoordinator.authorizeLocalIntent(request, dispatch) },
        authorizeSend = { request, dispatch -> runCoordinator.authorizeSend(request, dispatch) },
        leaveApprovalScreen = { leaveApprovalScreen() },
    )

    /**
     * Asking raised this app over the one being driven. Stepping back uncovers
     * that app exactly as it was, draft or open sub-screen included;
     * relaunching it lands on its home screen instead.
     */
    private fun leaveApprovalScreen() {
        foregroundActivity?.get()?.let { activity -> activity.runOnUiThread { activity.moveTaskToBack(true) } }
    }
    /** Stop one chat's run, as its Stop button does. */
    fun stopChat(id: String) {
        stops.stop(id)
        // The call of a bridged chat is not its run: Stop ends the work and the call goes on.
        if (id == voiceConversation.sessionId.value && !voiceConversation.bridged.value) {
            runCoordinator.endVoice()
            scope.launch { runCatching { voice.stop() } }
        }
    }
    /** The resumed activity, if any, so an approval can step out of the way. */
    @Volatile var foregroundActivity: java.lang.ref.WeakReference<android.app.Activity>? = null
    /** "Always allow" answers to send approvals, signed so the agent cannot add its own. */
    val sendGrants = KeystoreSendGrantStore(app)
    /** Each chat's permission level, signed so the agent cannot give itself full access. */
    val permissions = KeystorePermissionStore(app)
    val connectionGrants = KeystoreConnectionGrantStore(app)
    val connectTransport = dev.androidagent.connect.AndroidConnectTransport(app)
    val connectedApps = ConnectedAppsController(app, connectTransport, connectionGrants, scope)
    // Under homeDirectory, which is global across chats and is the one place
    // WorkspaceSeeder does not rewrite on every access.
    val knowledge = KnowledgeStore(KnowledgeStore.directoryIn(runtime.homeDirectory))
    val knowledgeTools = KnowledgeToolGateway(knowledge)
    val runtimePermissions = RuntimePermissionBroker(app)
    /** Live notifications and media sessions, read through the automations listener. */
    private val notificationAccess = dev.androidagent.automations.AndroidNotificationAccess(app)
    val capabilityTools = newCapabilityTools()
    private fun newCapabilityTools() = AndroidCapabilityTools(
        app,
        requestRuntimePermissions = { requested -> runtimePermissions.request(requested) },
        notifications = notificationAccess,
        media = notificationAccess,
        // SMS, calls and notification replies leave the phone: same approval as a chat-app send.
        authorizeSend = { request, dispatch -> runCoordinator.authorizeSend(request, dispatch) },
        // Settings writes, event deletes and notification action buttons.
        authorizeChange = { request, dispatch -> runCoordinator.authorizeLocalIntent(request, dispatch) },
    )
    /**
     * The one gateway saved panels reach: its own instance, armed once and
     * never part of a run, so Stop and a run's revoke neither break a widget
     * nor let a panel borrow a run's grants. It asks for nothing: sends,
     * settings writes and runtime permissions are all denied here.
     */
    private val panelTools = AndroidCapabilityTools(app, media = notificationAccess).also {
        it.beginRun("saved-panels", File(app.filesDir, "saved-panels"))
    }
    /** Panels that outlive their turn: floating cards, widgets and notifications. */
    val panels = dev.androidagent.core.PanelHost(
        CoroutineScope(scope.coroutineContext + Dispatchers.Default),
        dev.androidagent.app.panels.KeystoreSavedPanelVault(app),
        sessions,
        invoke = { name, arguments -> withContext(Dispatchers.IO) { panelTools.invoke(name, arguments) } },
        checkCall = { tool, arguments ->
            when {
                // Checked against the live connection and the user's grant at every read and tap instead.
                tool == dev.androidagent.core.PanelAllowlist.APPS -> null
                panelTools.definitions.none { it.name == tool } -> "$tool is not a tool a saved panel can reach."
                // The same guard a run uses: anything that may take the screen needs Mike and the overlay.
                panelTools.needsControl(tool, arguments) -> "$tool can take the screen, so it cannot run without Mike."
                else -> null
            }
        },
        runActive = { ::runCoordinator.isInitialized && runCoordinator.anyActive || voice.state.value.active },
        screenOn = { app.getSystemService(android.os.PowerManager::class.java)?.isInteractive != false },
        stateVault = dev.androidagent.app.panels.KeystoreSavedPanelVault.forState(app),
        zone = { java.time.ZoneId.systemDefault() },
        startTurn = { origin, prompt, displayPrompt ->
            // One active run per phone: an ask_mike tap never steers or queues behind a running chat.
            if (::runCoordinator.isInitialized && runCoordinator.anyActive || voice.state.value.active) {
                "Mike is busy. Try again when he has finished."
            } else {
                runCatching {
                    val id = origin?.takeIf { sessions.getSession(it) != null }
                        ?: sessions.createSession().id.also(permissions::startChat)
                    stops.send(dev.androidagent.core.QueuedTurn(sessionId = id, prompt = prompt, displayPrompt = displayPrompt))
                }.fold(onSuccess = { null }, onFailure = { it.message ?: "Could not ask Mike." })
            }
        },
        apps = dev.androidagent.core.PanelAppCalls(connectTransport, connectionGrants),
    )
    private val workflowCalls = WorkflowCallRegistry(
        listOf(
            WorkflowCallMetadata(
                name = "contacts",
                readOnlyOperations = setOf("permission_status", "search", "list", "get"),
            ),
            WorkflowCallMetadata(
                name = "calendar",
                readOnlyOperations = setOf("permission_status", "list", "get", "calendars"),
            ),
            WorkflowCallMetadata(
                name = dev.androidagent.devicetools.SystemPolicy.TOOL,
                readOnlyOperations = dev.androidagent.devicetools.SystemPolicy.READ_ONLY,
            ),
            WorkflowCallMetadata(
                name = "files_media",
                readOnlyOperations = setOf(
                    "permission_status", "list", "search", "info", "ws_list", "ws_read_text",
                    "folders", "folder_list",
                ),
            ),
            WorkflowCallMetadata(
                name = "communications",
                readOnlyOperations = setOf(
                    "notification_access_status", "list_notifications", "read_sms", "read_call_log",
                ),
            ),
            WorkflowCallMetadata(
                name = "apps_settings",
                readOnlyOperations = setOf("list_apps", "app_info", "permission_status"),
            ),
        ).associateBy { it.name },
    )
    // Accessibility first: it needs no ADB, keeps the phone's own settings
    // untouched, and falls through to ADB for anything it cannot do. The
    // knowledge gateway shares no tool name with either device backend, so its
    // position in the chain only decides where its names appear in the list.
    val workflows = WorkflowStore(WorkflowStore.directoryIn(runtime.homeDirectory))
    /** Declarative definitions `workflow_runner` executes, beside the literal step lists. */
    val workflowLibrary = WorkflowLibrary(WorkflowLibrary.directoryIn(runtime.homeDirectory))
    // The engine dispatches steps back at the composite, which also contains
    // this gateway, so the router is resolved per call rather than captured.
    val workflowTools = WorkflowToolGateway(
        workflows,
        { tools },
        library = workflowLibrary,
        // A sensitive step asks with the same card, and the same spoken "yes",
        // as a send. Without this the runner refuses such a step outright.
        // Stepping back after a yes is what keeps the sub-screen the workflow
        // reached: relaunching Settings reset it to its home page on a phone.
        confirm = { request ->
            runCoordinator.authorizeWorkflowStep(request).also { outcome ->
                if (outcome == WorkflowConfirmationOutcome.ALLOWED) leaveApprovalScreen()
            }
        },
        callRegistry = workflowCalls,
    )
    /** Standing rules, beside the workflows they name. */
    val automations = AutomationLibrary(AutomationLibrary.directoryIn(runtime.homeDirectory))
    /** Read by the panel to say when each rule last ran; written only by the host. */
    val automationJournal = AutomationJournal(AutomationJournal.fileIn(runtime.homeDirectory))
    /** Named places for place triggers. */
    val automationPlaces = dev.androidagent.core.AutomationPlaces(dev.androidagent.core.AutomationPlaces.fileIn(runtime.homeDirectory))
    private val automationActions = AndroidAutomationActions(
        context = app,
        coordinator = { runCoordinator },
        tools = { tools },
        queue = { queue },
        sessions = sessions,
        openAppIntent = {
            Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        },
        voiceIntent = { request -> dev.androidagent.app.assist.AssistLaunch.voiceIntent(app, request) },
    )
    lateinit var automationHost: AutomationHost
        private set
    // Saved and reported dormant when this phone cannot serve a rule's trigger,
    // so the point of failure is when it is written rather than the first night
    // it quietly does not fire.
    val automationTools = newAutomationTools()
    private fun newAutomationTools() = AutomationToolGateway(
        library = automations,
        history = automationJournal,
        supportedTriggers = { if (::automationHost.isInitialized) automationHost.supportedTriggers() else emptySet() },
        // Naming a rule supplies its trigger, so a scheduled rule can be proved
        // without waiting for its hour. Everything else about it still applies.
        fireNow = { id -> if (::automationHost.isInitialized) automationHost.runNow(id) },
        // A rule the agent writes, edits or deletes changes when the alarm is
        // next due; without this it waited for an unrelated firing to be armed.
        onChanged = { if (::automationHost.isInitialized) automationHost.rearm() },
        troubles = { if (::automationHost.isInitialized) automationHost.troubles() else emptyList() },
        deviceState = { if (::automationHost.isInitialized) automationHost.readDeviceState() else emptyMap() },
        supportedDeviceStates = { if (::automationHost.isInitialized) automationHost.supportedDeviceStates() else emptySet() },
        liveDeviceSnapshot = { if (::automationHost.isInitialized) automationHost.deviceSnapshot() else dev.androidagent.core.AutomationDeviceSnapshot() },
        places = automationPlaces,
        currentLocation = { if (::automationHost.isInitialized) automationHost.currentLocation() else null },
        insidePlaces = { if (::automationHost.isInitialized) automationHost.insidePlaces() else emptySet() },
        lastOutcome = { id -> if (::automationHost.isInitialized) automationHost.lastOutcome(id) else null },
    )
    /** What the computers tool asks the screen to show; the view model clears it. */
    val computerRequests = kotlinx.coroutines.flow.MutableStateFlow<dev.androidagent.remote.ComputerUiRequest?>(null)
    val agentOpenRequests = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    lateinit var sessionAgents: dev.androidagent.core.SessionAgents
        private set
    private val earlierComputerWork = dev.androidagent.remote.ComputerEarlierWork(sessions, remote)
    val computerTasks = dev.androidagent.remote.ComputerTasks(
        computers, sessions, scope,
        runner = { dev.androidagent.remote.RunsComputerTaskRunner(runCoordinator) },
        earlier = earlierComputerWork,
        prepare = { id, path ->
            val ready = remote.setup.value[id].takeIf { it is dev.androidagent.remote.RemoteSetup.Ready }
                ?: remote.setUp(id, install = false)
            check(ready is dev.androidagent.remote.RemoteSetup.Ready) { "The computer is not ready: $ready" }
            remote.listFolders(id, path) // Validate the directory through the existing connection.
        },
    )
    /** The user's computers, from any chat. Passwords and bindings stay with the app. */
    val computerTools = newComputerTools { true }
    private fun newComputerTools(takeScreen: suspend (String?) -> Boolean) = dev.androidagent.remote.ComputerToolGateway(
        remote, sessions, computerRequests,
        tasks = computerTasks,
        takeScreen = takeScreen,
        bringToForeground = ::bringAppForward,
    )
    /** The coordinator running [key]'s chat (a chat's page is keyed by its workspace), if it is running. */
    private fun browserOwner(key: String) = coordinator.slots.firstOrNull { slot ->
        slot.state.value.active && slot.state.value.sessionId?.let { sessions.workspace(it).absolutePath == key } == true
    }
    val browserHost = dev.androidagent.web.AndroidBrowserHost(app, takeScreen = { key ->
        browserOwner(key)?.claimBrowserScreen() == true
    }, confirm = { key, summary ->
        val owner = browserOwner(key)
        owner?.claimBrowserScreen() == true && owner.authorizeWorkflowStep(dev.androidagent.core.WorkflowConfirmation(
            workflowId = "browser", stepId = "action", action = "browser",
            summary = summary, packageName = app.packageName, appLabel = "Mike browser",
        )) == dev.androidagent.core.WorkflowConfirmationOutcome.ALLOWED
    }, present = { key ->
        // The page opens on Hey Mike's own screen, in the chat it belongs to.
        browserOwner(key)?.state?.value?.sessionId?.let { chat ->
            runCatching {
                app.startActivity(
                    android.content.Intent(app, MainActivity::class.java)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                        .putExtra(QuestionNotifier.EXTRA_OPEN_CHAT, chat)
                        .putExtra(EXTRA_OPEN_BROWSER, true),
                )
            }
        }
    }, shareFile = { file ->
        // Upload: the page reads a chat file through the app's own provider, never a raw path.
        androidx.core.content.FileProvider.getUriForFile(app, "${app.packageName}.files", file)
    })
    private fun connectedTools(): dev.androidagent.core.ConnectedAppsGateway {
        lateinit var gateway: dev.androidagent.core.ConnectedAppsGateway
        gateway = dev.androidagent.core.ConnectedAppsGateway(
            connectTransport, connectionGrants,
            confirm = { provider, capability, arguments ->
                val owner = browserOwner(gateway.workspaceKey)
                owner?.claimBrowserScreen() == true &&
                    owner.authorizeWorkflowStep(dev.androidagent.core.WorkflowConfirmation(
                        workflowId = "connected_apps", stepId = capability.name, action = capability.access.name.lowercase(),
                        summary = capability.title + "\n" + arguments.toString().take(2_000),
                        packageName = provider.packageName, appLabel = provider.label,
                    )) == dev.androidagent.core.WorkflowConfirmationOutcome.ALLOWED
            },
            ask = { question, choices -> browserOwner(gateway.workspaceKey)?.askConnectedApp(question, choices) },
            takeScreen = { browserOwner(gateway.workspaceKey)?.claimBrowserScreen() == true },
            record = connectedApps::record,
        )
        return gateway
    }
    val jev = JevSettingsStore(app) { enabled ->
        WorkspaceSeeder.updateJev(runtime.homeDirectory, app, claudeHost.homeDirectory, enabled)
    }

    /**
     * A chat's own copies of the tools that leave the screen alone, so they work while another chat
     * drives the phone. Not in the shared [tools], whose copies a run arms for its workflow steps.
     */
    private fun leaseFreeTools(): List<DeviceToolGateway> = listOf(
        KnowledgeToolGateway(knowledge), newAutomationTools(), newCopyFiles(),
        newComputerTools { chat ->
            coordinator.slots.firstOrNull { it.state.value.active && it.state.value.sessionId == chat }?.claimBrowserScreen() == true
        },
    ).map { dev.androidagent.core.LeaseFreeToolGateway(it) } + newCapabilityTools().let { own ->
        // Where am I, whose number is this: answered while another chat has the screen.
        dev.androidagent.core.PartlyLeaseFreeToolGateway(own, own::readsInBackground)
    }

    private fun runTools(own: List<DeviceToolGateway> = emptyList()): CompositeDeviceToolGateway {
        // Jev's loop acts through this chat's own tools (its browser page, its
        // screen), so it routes through the composite it belongs to.
        lateinit var composite: CompositeDeviceToolGateway
        val jevTools = dev.androidagent.core.JevToolGateway(
            router = { composite },
            confirm = { request ->
                runCoordinator.authorizeWorkflowStep(request).also { outcome ->
                    if (outcome == WorkflowConfirmationOutcome.ALLOWED) leaveApprovalScreen()
                }
            },
            credential = jev::active,
            fastCapture = { if (ScreenControlExperiment.jevVisionBox(app)) a11yTools.captureFastFrame(maxSide = 960, quality = 72) else null },
            awaitScreenChange = { ms -> a11yTools.awaitScreenSignal(ms) },
            onTargetFlash = { x, y, label -> if (ScreenControlExperiment.visualHighlights(app)) overlay.flashTarget(x, y, label) },
            fastSnapshot = { a11yTools.readFastSnapshot(settleMs = 90L, maxElements = 36) },
        )
        composite = runToolsWith(jevTools, own)
        return composite
    }
    private fun runToolsWith(jevTools: DeviceToolGateway, own: List<DeviceToolGateway>): CompositeDeviceToolGateway = CompositeDeviceToolGateway(
        own + listOf(dev.androidagent.web.WebToolGateway(browserHost, jev::active) { android.util.Log.i("MikeBrowserTiming", it) }, jevTools, workflowTools, knowledgeTools,
            dev.androidagent.core.UserMemoryToolGateway(userMemory), automationTools,
            computerTools, copyFiles, dev.androidagent.core.ChatToolGateway(), connectedTools(),
            dev.androidagent.core.connections.AccountReadGateway(phoneEngine) {
                val active = accountConnections.state.value.active
                "Account connections (read only): ${active.count { it.engine == dev.androidagent.core.EngineKind.CODEX }} ChatGPT, " +
                    "${active.count { it.engine == dev.androidagent.core.EngineKind.CLAUDE }} Claude (Claude chats on this phone)"
            }, capabilityTools, a11yTools, adbTools),
        runtimeVersions = {
            val claude = claudeHost.updates.activePin.version.takeIf {
                claudeHost.installState.value.phase == dev.androidagent.runtime.ClaudeInstallPhase.INSTALLED
            } ?: "not installed"
            "Versions on phone: Mike ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                "Codex ${runtime.bundledVersion ?: "unknown"} (bundled in APK), Claude Code $claude. " +
                "${runtime.updates.state.value.message}. Computer versions are in computers(mode=status)."
        },
    )
    /**
     * The shared surface: the workflow router, automations and voice use it.
     * Each chat's coordinator gets its own [runTools], so its browser gateway
     * is armed and revoked with that chat alone.
     */
    // Explicit type: the workflow gateway's router lambda refers back to this
    // property, and an inferred type would make that a recursive definition.
    val tools: CompositeDeviceToolGateway = runTools()
    val voice = AndroidRealtimeVoiceController(app, engine, scope, automationSnapshot = {
        if (::automationHost.isInitialized) automationHost.deviceSnapshot() else dev.androidagent.core.AutomationDeviceSnapshot()
    })
    /**
     * Pictures and videos Mike showed from a computer: loaded when looked at,
     * kept in a cache the system may clear, saved to the phone on request.
     */
    val remoteMedia = RemoteMediaLoader(
        scope = scope,
        cacheDir = java.io.File(app.cacheDir, "remote-media"),
        fetch = { ref, target, progress -> copyFiles.fetchRemote(ref, target, progress) },
        save = { ref, file -> copyFiles.saveToPhone(file, ref.savePath) },
    )
    /** The app's own window is on screen. */
    val appInFront = kotlinx.coroutines.flow.MutableStateFlow(false)
    val frontWindows = FrontWindows()
    /**
     * Live control with the paired computer, kept apart from chat sync. Nothing is shared and no peer call is
     * made until a person sets it up on both devices; the key never leaves this phone's Keystore.
     */
    internal val nodeGrants = dev.androidagent.remote.PeerGrantStore(
        dev.androidagent.remote.SealedLinkFile(File(app.noBackupFilesDir, "node-grants.bin"), KeystoreSecretBox("mike_node_grants")),
        // One phone may pair with several computers; each computer limits itself to one phone.
        DeviceIdentity.of(app),
    )
    internal val phoneAccess = PhoneCodexAccess(
        onProblem = { app.recordBackgroundError("Codex sharing", it) },
        name = { checkNotNull(nodeGrants.peer(it.peerIdentity.deviceId)).displayName },
        allowed = { live ->
            val id = live.peerIdentity.deviceId
            appInFront.value && app.getSystemService(android.app.KeyguardManager::class.java)?.isDeviceLocked == false &&
                live.peerAuthorizedLocally && !live.isClosed &&
                live.peerIdentity.kind == dev.androidagent.core.PeerDeviceKind.DESKTOP &&
                nodeGrants.liveChannelEnabled() && nodeGrants.peer(id)?.let {
                    it.confirmed && it.liveEnabled
                } == true && currentLink(id) === live
        },
        read = {
            accountFiles.withLock {
                val active = checkNotNull(accounts.state().active)
                val tokens = dev.androidagent.remote.PhoneAccountTokens(
                    phoneEngine, java.io.File(runtime.codexHomeDirectory, "auth.json")
                ).current()
                active to tokens
            }
        },
    )
    private fun currentLink(id: String): dev.androidagent.remote.NodeMuxSession? = nodeLink.session(id)
    internal val nodeLink = PhoneNodeLink(
        grants = nodeGrants,
        identity = ::nodeIdentity,
        targets = desktopChatSync::linkTargets,
        remote = remote,
        status = {
            val battery = app.getSystemService(android.os.BatteryManager::class.java)
            dev.androidagent.remote.LocalNodeStatusSnapshot(
                identity = nodeIdentity(),
                appForeground = appInFront.value,
                batteryPercent = battery?.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)?.takeIf { it in 0..100 },
                charging = battery?.isCharging,
                activeRuns = if (::runCoordinator.isInitialized) runCoordinator.sessionStates.value.values.count { it.active } else 0,
            )
        },
        forgetSync = desktopChatSync::forget,
        onMessage = { link, envelope -> phoneAccess.handle(link, envelope); pcRuns.onMessage(link, envelope) },
        onSessionClosed = phoneAccess::disconnected,
    )

    /** How this phone names itself to its paired computer. */
    internal fun nodeIdentity(): dev.androidagent.core.PeerIdentity = dev.androidagent.core.PeerIdentity(
        deviceId = nodeGrants.localDeviceId,
        displayName = runCatching {
            android.provider.Settings.Global.getString(app.contentResolver, android.provider.Settings.Global.DEVICE_NAME)
        }.getOrNull()?.takeIf { it.isNotBlank() }?.take(60) ?: "Mobile",
        kind = dev.androidagent.core.PeerDeviceKind.PHONE,
        capabilities = setOf("codex-consent-1"),
        appVersion = BuildConfig.VERSION_NAME,
    )
    /** The chat the app shows, so a question for it is not also sent as a notification. */
    val openChat = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)
    /** What runs on the paired computers, live while Mike is in front. */
    internal val pcRuns: PcLiveRuns = PcLiveRuns(
        client = dev.androidagent.remote.RemoteNodeClient(
            nodeGrants.localDeviceId,
            dev.androidagent.core.RequestLedger(File(app.noBackupFilesDir, "node-requests.json")),
            dev.androidagent.core.ChatHostBindingStore(File(app.noBackupFilesDir, "node-chats.json"), nodeGrants.localDeviceId),
        ),
        session = nodeLink::session,
        links = nodeLink.states,
        status = nodeLink::peerStatus,
        openChat = openChat,
        scope = scope,
    )
    /** A question a chat asked while its card is not on screen goes to the notification shade. */
    val questions: QuestionNotifier
    /** Running chats, approvals and finished chats in the notification shade. */
    val sessionNotices: SessionNotifier
    /** Every chat's run: several at once, with the phone to one of them at a time. */
    val coordinator: AgentRuns
        get() = runCoordinator
    val queue: SessionRunQueue
    /** Stop, send and resume by chat. Go through this, not [queue], for a message. */
    val stops: dev.androidagent.core.ChatStops
    /** Voice messages on their way into their chats. They are written down and delivered also with no screen open. */
    val voiceMessages: dev.androidagent.core.VoiceMessages
    /** Waits until a chat can take a turn; the screen knows what it is busy with. */
    @Volatile var voiceNoteReady: suspend (dev.androidagent.core.VoiceNote) -> Unit = {}
    /** The voice message being recorded. Here and not on the page, so a paused one outlives it. */
    val recorder: dev.androidagent.uilogic.VoiceRecorder by lazy {
        dev.androidagent.uilogic.VoiceRecorder(
            scope, Dispatchers.IO.limitedParallelism(1), File(app.cacheDir, "recordings"),
            AndroidRecordingDevice(app) { scope.launch { recorder.interrupt() } },
            now = android.os.SystemClock::elapsedRealtime,
        )
    }
    private val voiceTranscriber by lazy {
        VoiceNoteTranscriber(
            app,
            signedIn = { File(runtime.codexHomeDirectory, "auth.json").isFile },
            liveTokens = { refresh, previous ->
                dev.androidagent.remote.PhoneAccountTokens(phoneEngine, File(runtime.codexHomeDirectory, "auth.json"))
                    .current(refresh, previous)
            },
            accountFiles = accountFiles,
        )
    }
    /** For a chat that goes on with a model that cannot hear what an earlier one listened to. */
    private val voiceWords = dev.androidagent.core.VoiceWords { recording, millis -> voiceTranscriber.transcribe(recording, millis) }
    val voicePlayerProblems = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 2)
    val voicePlayer: dev.androidagent.app.ui.VoicePlayer by lazy {
        AndroidVoicePlayer(app, scope) { voicePlayerProblems.tryEmit(it) }
    }
    /** Where saved panels are drawn: the floating card, notifications and the widget. */
    lateinit var panelSurfaces: dev.androidagent.app.panels.SavedPanelSurfaces
        private set
    /** Chats that stopped at a usage limit, and what each does about it. */
    lateinit var limitRecovery: dev.androidagent.core.UsageLimitRecovery
        private set
    /** [chat] stopped at a usage limit and goes on by itself: a new message waits behind that task. */
    fun waitsForLimit(chat: String): Boolean =
        limitRecovery.stops.value[chat]?.let { it.phase != dev.androidagent.core.LimitPhase.STOPPED } == true
    /** One Codex account switch at a time, from Settings or from a chat that ran out. */
    val accountChange = kotlinx.coroutines.sync.Mutex()
    /** A switch made outside Settings finished, with the new live account's id; the screen reads it again. */
    val accountSwitched = kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** The live voice conversation, shared by the chat screen and the assistant panel. */
    val voiceConversation = VoiceConversation(scope, sessions, engine, voice, tools, { runCoordinator }, userMemory = userMemory::voiceMemoryText,
        experiment = { VoiceExperiment.model(app) to VoiceExperiment.camera(app) },
        provider = { if (geminiVoice.on) dev.androidagent.core.VoiceProvider.GEMINI else dev.androidagent.core.VoiceProvider.CODEX })
    /** Live phone A/B benchmark runner comparing Jev A11y, Jev Vision box, and Gemini Flash grounding. */
    val screenBenchmark by lazy {
        ScreenControlBenchmark(
            context = app,
            a11y = a11yTools,
            overlay = overlay,
            jevCredential = jev::active,
            geminiKey = geminiVoice::savedKeyOrNull,
        )
    }

    init {
        liveScreenHost = LiveScreenActionBridge(
            context = app,
            scope = scope,
            a11y = A11yDeviceTools(
                app,
                observations,
                avoidTouch = { x, y -> overlay.avoidTouch(x, y) },
                observationVisibility = { hidden -> overlay.setCaptureHidden(hidden) },
                authorizeIntent = { request, dispatch -> runCoordinator.authorizeLocalIntent(request, dispatch) },
                authorizeSend = { request, dispatch -> runCoordinator.authorizeSend(request, dispatch) },
                leaveApprovalScreen = { leaveApprovalScreen() },
            ),
            overlay = overlay,
            jevCredential = jev::active,
            geminiKey = geminiVoice::savedKeyOrNull,
            liveVoice = { geminiLive },
        ).also { it.watchVoice(voice.state) }
        scope.launch {
            A11yServiceHandle.service.collect { overlay.refreshWindowHost() }
        }
        // Any process start (boot, update, an alarm) re-arms scheduled background work.
        scope.launch(Dispatchers.IO) { runCatching { usageWindows.rearm() } }
        scope.launch(Dispatchers.IO) { runCatching { memoryConsolidation.rearm() } }
        runCoordinator = AgentRuns(scope, engine, onStopSession = { id ->
            if (::limitRecovery.isInitialized) {
                if (id == null) limitRecovery.stop()
                else runCoordinator.family(id).forEach(limitRecovery::stop)
            }
            if (::sessionAgents.isInitialized) sessionAgents.stop(id)
            voiceConversation.workStopped(id)
            if (id != null) runCoordinator.family(id).forEach(computerTasks::stopOrigin)
            else computerTasks.stopAll()
        }, create = { share ->
            AgentCoordinator(
                scope, engine, sessions, runTools(leaseFreeTools()), overlay,
                sendGrants = sendGrants,
                adbStatus = { adb.status.value },
                // An approval card lives only in the app, and device control means
                // the app is not in front. Raising it is what makes the approval
                // answerable at all.
                bringToForeground = ::bringAppForward,
                share = share,
                // show_media reads addresses as copy_file does: this chat, the phone, a computer.
                chatMedia = { address, workspace -> copyFiles.chatMedia(address, workspace) },
                chatTitles = chatTitles,
                sessionAgents = { sessionAgents },
                // A delegated chat works for the chat that started it, with that chat's level.
                fullAccess = { chat -> permissions.isFull(chat) || runCoordinator.ancestorsOf(chat).any(permissions::isFull) },
                panelHost = panels,
                statusReads = kotlinx.coroutines.Dispatchers.IO,
                voiceWords = voiceWords,
            )
        })
        panelSurfaces = dev.androidagent.app.panels.SavedPanelSurfaces(
            app, scope, panels, runStates = runCoordinator.sessionStates, appInFront = appInFront,
        )
        panels.start()
        panelSurfaces.start()
        val childSetup = SessionAgentSetup(sessions, remote, chatCodex, claudeEngine)
        sessionAgents = dev.androidagent.core.SessionAgents(sessions, scope,
            runner = { dev.androidagent.core.RunsSessionAgentRunner(runCoordinator) },
            prepareChild = childSetup::prepare, options = childSetup::options,
            openChat = { child -> agentOpenRequests.value = child; bringAppForward() },
            onError = { app.recordBackgroundError("child chats", it) },
            earlier = earlierComputerWork,
        )
        remote.earlierWork = { computer ->
            val held = { chat: String -> earlierComputerWork.sharesCodex(chat, computer) }
            sessionAgents.earlierWork(held)?.title
                ?: computerTasks.earlierWork(held)?.let { it.project.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\') }
        }
        dev.androidagent.core.SessionAgentDelivery(scope, sessionAgents.events,
            changes = kotlinx.coroutines.flow.combine(runCoordinator.sessionStates, voice.state, voiceConversation.sessionId) { a, b, c -> Triple(a, b, c) },
            active = { runCoordinator.stateOf(it) != null },
            deliver = { source, updates, allowed ->
                val chat = sessions.getSession(source)
                val state = runCoordinator.stateOf(source)
                when {
                    chat == null || !allowed() -> true
                    state?.waitingForUser == true || state?.phase == dev.androidagent.core.RunPhase.STOPPING -> false
                    // Its own agent reads them in a bridged call, and the voice tells what comes of it.
                    voiceConversation.sessionId.value == source && !voiceConversation.bridged.value -> voiceConversation.deliverChildUpdates(source, updates, allowed)
                    else -> runCoordinator.deliverAgentContext(chat, dev.androidagent.core.SessionAgentUpdate.prompt(updates), allowed)
                }
            },
            failed = { source, error -> sessions.append(dev.androidagent.core.ChatMessage(
                java.util.UUID.randomUUID().toString(), source, "system",
                "A child update could not be delivered automatically. Inspect its chat before continuing. ${error.message.orEmpty()}",
                System.currentTimeMillis())) },
            delivered = sessionAgents::delivered,
            // A voice call decides for itself what to say; a typed chat reads finished messages.
            finishedOnly = { voiceConversation.sessionId.value != it || voiceConversation.bridged.value },
        )
        questions = QuestionNotifier(app, scope, runCoordinator, sessions, appInFront, openChat,
            conversationOwner = { child -> runCoordinator.ancestorsOf(child).lastOrNull() ?: child },
            conversationOrder = { child ->
                val source = runCoordinator.ancestorsOf(child).lastOrNull()
                if (source == null) -1 else runCoordinator.family(source).indexOf(child).takeIf { it >= 0 } ?: Int.MAX_VALUE
            },
        )
        sessionNotices = SessionNotifier(app, scope, runCoordinator, sessions, appInFront, openChat,
            owner = { child -> runCoordinator.ancestorsOf(child).lastOrNull() ?: child },
        )
        queue = SessionRunQueue(
            scope,
            coordinator,
            sessions,
            holdPerChat = true,
            lastRun = runCoordinator::outcomeOf,
            // A turn a rule queued has a moment; a turn a person sent does not
            // expire. Dropping a stale one is reported, never silent.
            onExpired = { turn ->
                scope.launch {
                    runCatching {
                        sessions.append(
                            dev.androidagent.core.ChatMessage(
                                id = java.util.UUID.randomUUID().toString(),
                                sessionId = turn.sessionId,
                                role = "assistant",
                                text = "This did not run: the phone was busy until after the moment it was for.",
                                createdAt = System.currentTimeMillis(),
                            ),
                        )
                    }
                }
            },
        )
        stops = dev.androidagent.core.ChatStops(scope, queue, runCoordinator)
        voiceMessages = dev.androidagent.core.VoiceMessages(
            scope,
            File(app.filesDir, "voice-notes/pending.json"),
            voiceTranscriber::transcribe,
            dev.androidagent.core.ChatVoiceNotes(
                sessions, queue, stops, ready = { voiceNoteReady(it) }, afterLimit = ::waitsForLimit, engine = engine,
            ),
        )
        limitRecovery = dev.androidagent.core.UsageLimitRecovery(
            CoroutineScope(scope.coroutineContext + Dispatchers.Default),
            dev.androidagent.core.LimitBook(File(runtime.runtimeRoot, "limit-recovery.json")),
            AppLimitRecoveryHost(app, this),
        ).also { it.watch(runCoordinator.outcomes) }
        automationHost = AutomationHost(
            context = app,
            library = automations,
            history = automationJournal,
            actions = automationActions,
            scope = scope,
            agentAvailable = { runCoordinator.available.value },
            places = automationPlaces,
            onProblem = app::recordBackgroundError,
        )
        // Alarms do not survive a restart, and the rules were only read just
        // now, so the first arming happens here rather than at the first event.
        runCatching { automationHost.start() }.onFailure { app.recordBackgroundError("rules", it) }
        // Off the main thread, where it held up the first page; an engine waits for it before it starts.
        val seeding = scope.launch(Dispatchers.IO) {
            runCatching {
                // Claude reads the same skills from its own home.
                WorkspaceSeeder.installDefaultSkills(runtime.homeDirectory, app, claudeHost.homeDirectory, jev.active() != null)
            }.onFailure { app.recordBackgroundError("skills", it) }
            // Separate from the skills so a failed skill install cannot leave the
            // user without their preferences, or the reverse.
            runCatching {
                WorkspaceSeeder.ensureGlobalPreferences(runtime.homeDirectory, File(app.filesDir, "sessions"), app)
            }.onFailure { app.recordBackgroundError("preferences", it) }
        }
        runtime.beforeStart = { seeding.join() }
        claudeHost.beforeStart = { seeding.join() }
        // Report a binary downloaded in an earlier run as ready. This checks
        // its hash and never downloads.
        scope.launch(Dispatchers.IO) {
            runCatching { claudeHost.refresh() }
            appInFront.collect { foreground ->
                if (foreground) {
                    scope.launch { claudeHost.checkForUpdates() }
                    scope.launch { runtime.updates.check() }
                    scope.launch { remote.checkCodexUpdates() }
                }
            }
        }
        scope.launch {
            while (true) {
                // The persisted 15-minute throttle owns network checks; a one-minute
                // wake-up avoids missing its deadline after a foreground transition.
                kotlinx.coroutines.delay(60_000)
                if (appInFront.value) {
                    scope.launch { claudeHost.checkForUpdates() }
                    scope.launch { runtime.updates.check() }
                    scope.launch { remote.checkCodexUpdates() }
                }
            }
        }
    }
}

/**
 * Make saved Codex account [id] the live one, for a chat that ran out of
 * usage. Codex writes auth.json while it runs, so like the switch in
 * Settings this waits until no chat and no voice conversation is running,
 * holds the queue, and swaps with the app-server stopped.
 */
suspend fun AgentGraph.switchCodexAccount(id: String, waitMillis: Long = 15 * 60_000L, allowed: () -> Boolean = { true }) {
    val deadline = System.currentTimeMillis() + waitMillis
    while (true) {
        check(allowed()) { "Automatic account switch was stopped." }
        while (coordinator.anyActive || voice.state.value.active) {
            check(allowed()) { "Automatic account switch was stopped." }
            check(System.currentTimeMillis() < deadline) { "Other chats were still running." }
            delay(1_000)
        }
        accountChange.lock()
        val wasPaused = queue.paused.value
        queue.pause()
        if (coordinator.anyActive || voice.state.value.active) {
            // Something started in between: let it run, and try again when it ends.
            accountChange.unlock()
            if (!wasPaused) queue.resume()
            continue
        }
        try {
            accountFiles.withLock {
                check(allowed()) { "Automatic account switch was stopped." }
                check(!coordinator.anyActive && !voice.state.value.active) { "Another chat or voice call started." }
                engine.close()
                switchAndVerify(accounts, id, { engine.account() }, engine::close)
                accountSwitched.tryEmit(id)
                runCatching { engine.refreshUsage() }
            }
        } finally {
            accountChange.unlock()
            if (!wasPaused) withContext(kotlinx.coroutines.NonCancellable) { queue.resume() }
        }
        return
    }
}

/** The official release's copy publication: unchanged behaviour, no native library. */
private fun publishWithoutNative(part: File, target: File, @Suppress("UNUSED_PARAMETER") replace: Boolean) {
    if (target.exists()) target.delete()
    check(part.renameTo(target)) { "Could not finish the copy at ${target.name}." }
}

private const val KEY_LONG_CONTEXT = "longContext"
