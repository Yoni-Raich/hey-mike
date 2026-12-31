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

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import dev.androidagent.app.ui.statusSummary

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.androidagent.app.ui.*
import dev.androidagent.app.update.*
import dev.androidagent.core.*
import dev.androidagent.remote.RemoteBinding
import dev.androidagent.remote.RemoteSetup
import dev.androidagent.runtime.ClaudeInstallPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import dev.androidagent.uilogic.ChatEngines
import dev.androidagent.uilogic.ChatWords
import dev.androidagent.uilogic.ModelChoice
import dev.androidagent.uilogic.OutgoingMessage
import dev.androidagent.uilogic.PcChats
import dev.androidagent.uilogic.SentEnd
import dev.androidagent.uilogic.awaitSent
import dev.androidagent.uilogic.folderName
import dev.androidagent.uilogic.intoDraft
import dev.androidagent.uilogic.compactedNote
import dev.androidagent.uilogic.settleOutgoing

class AgentViewModel(application: Application) : AndroidViewModel(application) {
    val graph = (application as AgentApplication).graph
    val updateManager = AppUpdateManager(application)
    private val preferences = application.getSharedPreferences("ui", 0)
    private val settings = ChatSettings(preferences)
    private val current = MutableStateFlow<String?>(null)
    private val draftWrites = Channel<Pair<String, String>>(Channel.UNLIMITED)
    /**
     * Each engine's model list, pick and quota. The open chat is offered the
     * models of every engine that can run in it, and shows the pick and the
     * quota of the one it runs on, through [project]. Changed on the main
     * thread only.
     */
    /**
     * A model of the other engine picked while the chat ran, by chat. The run
     * keeps its engine; the chat moves to this one when it is free and has
     * nothing queued (see [applyNextPick]), and the next message uses it
     * either way. Main thread only.
     */
    private val nextPicks = mutableMapOf<String, NextPick>()
    private data class NextPick(val engine: EngineKind, val model: String, val effort: String?)
    /** Chats whose model or level was changed during the run they are in. Main thread only. */
    private val pickedDuringRun = mutableSetOf<String>()
    private data class ComputerEngineCatalog(
        val models: List<AgentModel> = emptyList(),
        val notInstalled: Boolean = false,
        val refreshedAtNanos: Long? = null,
        val stale: Boolean = false,
    )
    private val computerCatalogs = mutableMapOf<Pair<String, EngineKind>, ComputerEngineCatalog>()
    private var antigravityRefresh: Job? = null
    private var antigravityRefreshComputer: String? = null
    private val antigravityUsage = mutableMapOf<String, AccountUsage>()
    private val antigravityUsageRefreshAt = mutableMapOf<String, Long>()
    private val antigravityUsageJobs = mutableMapOf<String, Job>()
    private var engines = settings.readChoices()
    private val mutable = MutableStateFlow(
        AgentUiState(
            selectedModel = engines.of(EngineKind.CODEX).model,
            selectedReasoningEffort = engines.of(EngineKind.CODEX).effort,
            longContext = graph.longContext,
            onboarding = settings.readOnboarding(),
            defaultEngine = settings.defaultEngine,
            pins = settings.pins,
        )
    )
    val ui: StateFlow<AgentUiState> = mutable.asStateFlow()
    private val usageByThread = mutableMapOf<String, TokenUsage>()
    private var setupJob: Job? = null
    private var purgedUnstarted = false
    private var previousChat: String? = null
    private val computerHistory = ComputerChatHistory(graph.sessions, graph.remote, mutable) { id ->
        graph.coordinator.phaseOf(id) != null
    }
    private val updates = UpdateController(application, updateManager, preferences, mutable)
    private val connections = ComputerConnections(graph.computers, graph.remote, mutable, viewModelScope, ::task)
    private val accounts = CodexAccounts(
        application, graph, mutable, ::task, ::loadModels,
        clearLimits = { engines = engines.withLimits(EngineKind.CODEX, emptyList()) },
        project = ::project,
    )
    private val pcImportLocks = mutableMapOf<String, Mutex>()
    internal val voiceNotes = VoiceNoteController(
        graph, mutable, viewModelScope,
        turnOf = { id ->
            if (mutable.value.editing[id] != null) { error("Send or cancel the message you are editing first."); null }
            else if (pcRunOf(id) != null) { error("This chat is running on ${pcRunOf(id)?.hostName}. Write to it, or record when it ends."); null }
            else draftTurn(id, "", emptyList())?.let {
                QueuedTurn(sessionId = id, prompt = "", model = it.model, effort = it.effort, planMode = it.planMode, engine = it.engine)
            }
        },
        checkFree = { note -> pcHeld(note.sessionId, note.turn.engine ?: ChatEngines.of(mutable.value.sessions, note.sessionId))?.let { kotlin.error(it) } },
        applyNextPick = ::applyNextPick,
    )

    init {
        viewModelScope.launch {
            for ((id, text) in draftWrites) {
                // Keep typing off disk and coalesce changes without reordering sessions.
                val latest = mutableMapOf(id to text)
                delay(150)
                while (true) {
                    val next = draftWrites.tryReceive().getOrNull() ?: break
                    latest[next.first] = next.second
                }
                for ((sessionId, draft) in latest) {
                    try { graph.sessions.saveComposerDraft(sessionId, draft) }
                    catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) { mutable.update { it.copy(errorMessage = error.message ?: "Draft could not be saved") } }
                }
            }
        }
        viewModelScope.launch {
            try { checkForUpdates(manual = false) } catch (_: Exception) {}
        }
        viewModelScope.launch { accounts.refreshSavedAccounts() }
        viewModelScope.launch { graph.usageWindows.state.collect(::showUsageWindows) }
        viewModelScope.launch {
            graph.sessions.sessions.collect { list ->
                mutable.update { it.copy(sessions = list) }
                project()
                if (current.value == null || list.none { it.id == current.value }) {
                    val saved = settings.session
                    current.value = list.firstOrNull { it.id == saved }?.id ?: list.firstOrNull()?.id
                }
                if (list.isEmpty()) current.value = graph.sessions.createSession(mutable.value.defaultEngine).id.also(graph.permissions::startChat)
                // Chats nobody wrote in last run are not history: drop them once, at start.
                if (!purgedUnstarted) {
                    purgedUnstarted = true
                    list.filter { it.id != current.value }.forEach { discardIfUnstarted(it.id) }
                }
                updateTitle()
                project()
            }
        }
        viewModelScope.launch { current.filterNotNull().collectLatest { id ->
            // Leaving a chat nobody wrote in: it was a place to start, not history.
            previousChat?.takeIf { it != id }?.let { old -> viewModelScope.launch { discardIfUnstarted(old) } }
            previousChat = id
            // A computer conversation may be held open by Codex on the computer.
            checkPcChatBusy(id)
            settings.session = id
            try {
                coroutineScope {
                    // Reading a saved history can touch disk: never on the main thread, and
                    // never behind skill discovery.
                    val history = MutableStateFlow<List<ChatMessage>?>(null)
                    launch(Dispatchers.IO) {
                        var first = true
                        graph.sessions.messages(id).collect { items ->
                            if (first) runCatching { ParsedReplies.warm(items) }
                            first = false
                            history.value = items
                        }
                    }
                    val savedDraft = async { graph.sessions.composerDraft(id) }
                    // Most chats are read within a few frames. Then the page changes once, to the
                    // finished chat, and not first to an empty one with a loading card.
                    val ready = withTimeoutOrNull(OPEN_AT_ONCE_MS) { history.filterNotNull().first() }
                    // The skills and commands of the chat just left belong to its engine, not to this one.
                    val draft = savedDraft.await().orEmpty()
                    mutable.update { it.copy(composerSeeds = if (id in it.composerSeeds) it.composerSeeds else it.composerSeeds + (id to draft), activeSessionId = id, messages = ready.orEmpty(), outgoing = settleOutgoing(it.outgoing.filter { sent -> sent.pending }, id, ready.orEmpty()), attachments = if (id == it.activeSessionId) it.attachments else it.editing[id]?.files ?: it.parkedFiles[id].orEmpty(),
                        parkedFiles = it.keepFilesFor(id), editing = it.keptEdit(), isDrawerOpen = false, isLoadingMessages = ready == null, availableSkills = emptyList(), availableCommands = emptyList()) }
                    updateTitle()
                    project()
                    refreshModels()
                    launch {
                        // Codex lists its skills through its own runtime; Claude's list comes from its CLI.
                        if (ChatEngines.of(mutable.value.sessions, id) == EngineKind.CLAUDE ||
                            graph.runtime.status.value.phase in setOf(RuntimePhase.READY, RuntimePhase.RUNNING)) {
                            runCatching { loadSlashCatalog(id) }
                        }
                    }
                    history.filterNotNull().collect { items ->
                        // In one step, so a sent bubble is never drawn twice or not at all.
                        mutable.update { it.copy(messages = items, outgoing = settleOutgoing(it.outgoing, id, items), isLoadingMessages = false) }
                    }
                }
            } finally {
                mutable.update { if (it.activeSessionId == id) it.copy(isLoadingMessages = false) else it }
            }
        } }
        viewModelScope.launch {
            graph.computers.state.collect { remote ->
                mutable.update {
                    it.copy(
                        computers = remote.computers,
                        computersUnreadable = remote.unreadable,
                        defaultComputerId = remote.defaultComputerId,
                        remoteBindings = remote.bindings,
                        computerProjects = remote.projects,
                    )
                }
                // A chat on a computer is offered other models than one on the phone.
                project()
            }
        }
        viewModelScope.launch { graph.geminiVoice.status.collect { status -> mutable.update { it.copy(geminiVoice = status == GeminiVoiceStatus.ON) } } }
        viewModelScope.launch { graph.remote.setup.collect { steps -> mutable.update { it.copy(computerSetup = steps) } } }
        viewModelScope.launch { graph.remote.codexVersions.collect { versions -> mutable.update { it.copy(computerCodexVersions = versions) } } }
        viewModelScope.launch { graph.runtime.updates.state.collect { info -> mutable.update { it.copy(codexUpdate = info) } } }
        // A computer's own Claude Code decides whether its chats are offered Claude models.
        viewModelScope.launch { graph.remote.claudeState.collect { found -> mutable.update { it.copy(computerClaude = found) }; project() } }
        viewModelScope.launch { graph.remote.claudeSignIn.state.collect { found -> mutable.update { it.copy(computerClaudeSignIn = found) } } }
        viewModelScope.launch { graph.remote.claudeSignIn.loginLinks.collect(::openInBrowser) }
        viewModelScope.launch { graph.remote.threads.collect { threads -> mutable.update { it.copy(pcThreads = threads) }; updateTitle() } }
        viewModelScope.launch { graph.remote.threadErrors.collect { errors -> mutable.update { it.copy(pcThreadErrors = errors) } } }
        viewModelScope.launch { graph.remote.threadNotices.collect { notices -> mutable.update { it.copy(pcThreadNotices = notices) } } }
        viewModelScope.launch { graph.remote.refreshing.collect { ids -> mutable.update { it.copy(pcRefreshing = ids) } } }
        viewModelScope.launch { graph.transfers.current.collect { move -> mutable.update { it.copy(fileTransfer = move) } } }
        // The open chat's page: a card above the composer, and the page itself when opened.
        viewModelScope.launch {
            val keys = mutableMapOf<String, String>()
            combine(current, graph.browserHost.pageStates) { id, pages -> id to pages }.collectLatest { (id, pages) ->
                val key = id?.let { chat ->
                    keys[chat] ?: runCatching { withContext(Dispatchers.IO) { graph.sessions.workspace(chat).absolutePath } }
                        .getOrNull()?.also { keys[chat] = it }
                }
                val page = key?.let(pages::get)
                mutable.update { state ->
                    state.withBrowserPage(id, page)
                }
            }
        }
        viewModelScope.launch {
            graph.computerRequests.collect { request ->
                when (request) {
                    null -> return@collect
                    is dev.androidagent.remote.ComputerUiRequest.AddComputer -> mutable.update {
                        it.copy(
                            isComputersOpen = true,
                            folderBrowser = null,
                            computerProposal = ComputerDraft(
                                label = request.label, host = request.host, vpnHost = request.vpnHost, user = request.user,
                                isDefault = it.computers.isEmpty(), proposedByMike = true,
                            ),
                        )
                    }
                    is dev.androidagent.remote.ComputerUiRequest.OpenChat -> {
                        current.value = request.sessionId
                        mutable.update {
                            it.copy(
                                composerSeeds = it.composerSeeds + (request.sessionId to request.draft),
                                composerDraftVersions = it.composerDraftVersions +
                                    (request.sessionId to ((it.composerDraftVersions[request.sessionId] ?: 0L) + 1L)),
                                isComputersOpen = false,
                                folderBrowser = null,
                                isDrawerOpen = false,
                            )
                        }
                    }
                }
                graph.computerRequests.value = null
            }
        }
        // The open chat shows its own run; another chat running beside it is
        // not this chat's "Working", and the drawer marks it instead.
        viewModelScope.launch {
            val agents = combine(graph.sessionAgents.tasks, graph.limitRecovery.stops, ::Pair)
            val local = combine(graph.coordinator.sessionStates, current, graph.computerTasks.state, agents, graph.sessions.sessions) { states, id, computers, (agents, limits), chats ->
                val cards = agents.map { ChildAgentItem.from(it, computers, chats, it.sessionId?.let(limits::get)) } +
                    computers.tasks.values.map { ChildAgentItem.from(it, computers) }
                Triple(states, id, cards)
            }
            // A run of Mike Desktop in the same chat, seen over the live link, is this chat's run too.
            combine(local, graph.pcRuns.runs, ::Pair).collect { (here, onPc) ->
                val (states, id, cards) = here
                val own = id?.let(graph.coordinator::sourceState) ?: RunState()
                val shown = if (!own.active && id != null) onPc[id]?.state ?: graph.computerTasks.sourceState(id, states) else own
                val running = onPc.mapValues { it.value.state } + states.filterValues { run -> run.active }
                mutable.update { it.copy(runState = shown, runs = running, childAgents = cards) }
            }
        }
        viewModelScope.launch { graph.agentOpenRequests.filterNotNull().collect { id ->
            select(id)
            graph.agentOpenRequests.value = null
        } }
        viewModelScope.launch { current.collect { graph.openChat.value = it } }
        viewModelScope.launch { graph.pcRuns.view.collect { view -> mutable.update { it.copy(pcLive = view) } } }
        viewModelScope.launch { graph.queue.turns.collect { turns -> mutable.update { it.copy(queuedTurns = turns) } } }
        viewModelScope.launch { graph.queue.holds.collect { holds -> mutable.update { it.copy(queueHolds = holds) } } }
        viewModelScope.launch {
            merge(graph.coordinator.freed.map { }, graph.queue.turns.map { }).collect { settleNextPicks() }
        }
        viewModelScope.launch { graph.adb.status.collect { state -> mutable.update { it.copy(adbStatus = state) } } }
        // Connection is a flow; whether the user switched it on is a settings
        // read, so re-check it whenever the service attaches or drops.
        viewModelScope.launch {
            dev.androidagent.a11y.A11yServiceHandle.service.collect {
                mutable.update { it.copy(a11yStatus = dev.androidagent.a11y.A11yAvailability.status(application)) }
            }
        }
        // Update on either lifecycle changes or a new proxy event. Proxy
        // failures do not always move the runtime phase, so sampling only the
        // status flow can leave a fresh 502 explanation invisible.
        viewModelScope.launch {
            combine(graph.runtime.status, graph.runtime.proxyEventState) { state, events ->
                state to dev.androidagent.core.ProxyDiagnostics.explain(events)
            }.collect { (state, diagnostic) ->
                mutable.update { it.copy(runtimeStatus = state, networkDiagnostic = diagnostic) }
            }
        }
        viewModelScope.launch { graph.voice.state.collect { state -> mutable.update { it.copy(voiceState = state) } } }
        viewModelScope.launch { graph.voice.muted.collect { muted -> mutable.update { it.copy(voiceMuted = muted) } } }
        viewModelScope.launch { graph.voiceConversation.childUpdates.collect { updates -> mutable.update { it.copy(voiceChildUpdates = updates) } } }
        viewModelScope.launch { graph.sendGrants.grants.collect { grants -> mutable.update { it.copy(sendGrants = grants) } } }
        viewModelScope.launch {
            graph.voiceConversation.transcript.collect { line ->
                mutable.update { it.copy(voiceTranscript = line.text, voiceTranscriptRole = line.role) }
            }
        }
        viewModelScope.launch { graph.voiceConversation.bridged.collect { bridged -> mutable.update { it.copy(voiceBridged = bridged) } } }
        viewModelScope.launch { graph.voiceConversation.failures.collect { error(it) } }
        // Voice started from the assistant panel records into a chat this
        // screen did not pick; show that chat while the conversation is live.
        viewModelScope.launch { graph.voiceConversation.sessionId.collect { id ->
            mutable.update { it.copy(voiceSessionId = id, voiceBrowsing = false) }
            if (id != null) current.value = id
        } }
        // Codex only: its sign-in, quota and the widget's numbers are Codex's.
        viewModelScope.launch { graph.engine.codexEvents.collect { event ->
            when (event) {
                is EngineEvent.AccountChanged -> {
                    // Keep consuming events while a switch holds the credential lock.
                    task {
                        if (accounts.readAndRemember(announce = true).signedIn) {
                            loadModels()
                            runCatching { graph.engine.refreshUsage() }
                        }
                    }
                }
                is EngineEvent.UsageChanged -> {
                    usageChanged(EngineKind.CODEX, event)
                    if (event.limits != null || event.resetCredits != null) recordUsage(event.limits.orEmpty(), event.resetCredits)
                }
                EngineEvent.SkillsChanged -> runCatching { loadSlashCatalog(forceReload = false) }
                // A connection lost with nothing running asks nothing of the user: the next message opens it again.
                is EngineEvent.Failure -> if (!graph.coordinator.anyActive && !event.uncertain) error(event.message)
                else -> Unit
            }
        } }
        // What the open chat does at a usage limit, and where it stands.
        viewModelScope.launch {
            combine(
                current,
                graph.limitRecovery.plans,
                graph.limitRecovery.stops,
                graph.sessions.sessions.map { all -> all.associate { it.id to it.engine } }.distinctUntilChanged(),
                mutable.map { Triple(it.savedAccounts, it.claude.ready to it.claude.account?.label, it.computerClaude) }.distinctUntilChanged(),
            ) { _, _, _, _, _ -> }.collect { projectLimits() }
        }
        // A chat that ran out moved to another Codex account: the screen reads the live account again.
        viewModelScope.launch {
            graph.accountSwitched.collect {
                engines = engines.withLimits(EngineKind.CODEX, emptyList())
                graph.accountFiles.withLock {
                    runCatching { graph.engine.account() }.getOrNull()?.let { status -> mutable.update { it.copy(accountStatus = status) } }
                    accounts.refreshSavedAccounts()
                }
                runCatching { loadModels() }
                project()
            }
        }
        // Claude's own sign-in and its 5-hour and weekly limits. The home
        // screen widget shows them too, under the account's name.
        viewModelScope.launch { graph.claudeEngine.events.collect { event ->
            when (event) {
                is EngineEvent.AccountChanged -> {
                    mutable.update { it.copy(claude = it.claude.copy(account = event.status)) }
                    project()
                    if (event.status.signedIn) runCatching { loadClaudeModels() }
                }
                is EngineEvent.UsageChanged -> {
                    usageChanged(EngineKind.CLAUDE, event)
                    event.limits?.let(::recordClaudeUsage)
                }
                is EngineEvent.Failure -> if (!graph.coordinator.anyActive) error(event.message)
                else -> Unit
            }
        } }
        // Token counts by chat. Only the routed stream carries a computer's
        // Claude chats; the two streams above are the phone's and Codex's.
        viewModelScope.launch { graph.engine.events.collect { event ->
            if (event is EngineEvent.UsageChanged) {
                val thread = event.threadId
                val usage = event.usage
                if (thread != null && usage != null) threadUsageChanged(thread, usage)
            }
        } }
        // Claude's last limits from disk, until Claude reports new ones.
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { graph.claudeUsage.read() }.getOrNull() } ?: return@launch
            if (mutable.value.claude.usageReadAtMillis != null) return@launch
            engines = engines.withLimits(EngineKind.CLAUDE, saved.limits)
            mutable.update { it.copy(claude = it.claude.copy(usageReadAtMillis = saved.readAtMillis)) }
            project()
        }
        // Each computer's last Antigravity quota from disk, until SSH reads a fresh one.
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { runCatching { graph.antigravityUsage.all() }.getOrDefault(emptyMap()) }
            if (saved.isEmpty()) return@launch
            saved.forEach { (computerId, usage) ->
                val existing = antigravityUsage[computerId]
                if (existing == null || usage.readAtMillis > existing.readAtMillis) antigravityUsage[computerId] = usage
            }
            project()
        }
        // Refresh Antigravity quota after a turn finishes on that computer.
        viewModelScope.launch {
            graph.remote.events.collect { remote ->
                if (remote.engine == EngineKind.ANTIGRAVITY && remote.event is EngineEvent.TurnFinished) {
                    refreshAntigravityUsage(remote.computerId, force = true)
                }
            }
        }
        viewModelScope.launch {
            graph.claudeHost.installState.collect { install -> mutable.update { it.copy(claude = it.claude.copy(install = install,
                version = graph.claudeHost.updates.activePin.version.takeIf { install.phase == ClaudeInstallPhase.INSTALLED })) } }
        }
        viewModelScope.launch {
            mutable.map { it.claude.account }.distinctUntilChanged().collect(::rememberClaudeAccount)
        }
        // A binary already on the phone, or one just downloaded: read the sign-in.
        viewModelScope.launch {
            graph.claudeHost.installState
                .map { if (it.phase == ClaudeInstallPhase.INSTALLED) graph.claudeHost.runtimeIdentity else null }
                .distinctUntilChanged()
                .collect { version -> if (version != null) {
                    runCatching { refreshClaude() }
                    graph.scope.launch { graph.claudeHost.checkForUpdates() }
                } }
        }
        viewModelScope.launch {
            graph.appInFront.collectLatest { foreground ->
                if (foreground) while (true) {
                    refreshModels()
                    delay(60_000)
                }
            }
        }
    }

    private fun usageChanged(kind: EngineKind, event: EngineEvent.UsageChanged) {
        val limits = event.limits ?: return
        engines = engines.withLimits(kind, limits)
        project()
    }

    /** One chat's token counts, from any engine on the phone or a computer. */
    private fun threadUsageChanged(threadId: String, usage: TokenUsage) {
        usageByThread[threadId] = usage
        val open = mutable.value.sessions.firstOrNull { it.id == current.value }?.engineThreadId
        if (open == threadId) mutable.update { it.copy(tokenUsage = usage) }
    }

    /**
     * Show the open chat: the models of every engine it can run on, side by
     * side, and the pick and quota of the engine it runs on now.
     */
    private fun project() {
        mutable.update { state ->
            val kind = ChatEngines.of(state.sessions, current.value)
            val session = state.sessions.firstOrNull { it.id == current.value }
            val choice = engines.of(kind).let { defaults ->
                if (session?.model != null) defaults.copy(model = session.model, effort = session.reasoningEffort) else defaults
            }
            val pick = current.value?.let(nextPicks::get)
            val computer = current.value?.let(graph.computers::binding)?.computerId
            val computerModels = if (computer == null) emptyMap() else buildMap {
                // A computer's Claude Code lists its own models; the aliases until it has answered.
                put(EngineKind.CLAUDE, state.computerClaude[computer]?.models?.takeIf { it.isNotEmpty() } ?: engines.of(EngineKind.CLAUDE).catalog)
                put(EngineKind.ANTIGRAVITY, computerCatalogs[computer to EngineKind.ANTIGRAVITY]?.models.orEmpty())
            }
            val offered = engines.offered(enginesFor(current.value, kind, state), computerModels = computerModels)
            state.copy(
                activeEngine = kind,
                nextEngine = pick?.engine,
                nextModelPicked = current.value?.let { it in pickedDuringRun || it in nextPicks } == true,
                modelCatalog = offered,
                availableModels = offered.map { it.id },
                selectedModel = pick?.model ?: choice.model,
                selectedReasoningEffort = if (pick != null) pick.effort else choice.effort,
                fullAccess = current.value?.let(graph.permissions::isFull) == true,
                usageLimits = when (kind) {
                    // Claude and Antigravity limits can be a saved reading: a window past its reset is not shown as current.
                    EngineKind.CLAUDE -> LastUsageStore.current(engines.limits(kind), System.currentTimeMillis() / 1000L)
                    EngineKind.ANTIGRAVITY -> computer?.let(antigravityUsage::get)?.limits?.let {
                        LastUsageStore.current(it, System.currentTimeMillis() / 1000L)
                    }.orEmpty()
                    EngineKind.CODEX -> engines.limits(kind)
                },
                antigravityResetCredits = if (kind == EngineKind.ANTIGRAVITY) {
                    computer?.let(antigravityUsage::get)?.resetCredits?.current(System.currentTimeMillis() / 1000L)
                } else {
                    null
                },
                usageReadAtMillis = when (kind) {
                    EngineKind.CLAUDE -> state.claude.usageReadAtMillis
                    EngineKind.ANTIGRAVITY -> computer?.let(antigravityUsage::get)?.readAtMillis
                    EngineKind.CODEX -> null
                },
            )
        }
    }

    /** Note when Claude reported [limits] and keep them for the next start. */
    private fun recordClaudeUsage(limits: List<UsageLimit>) {
        if (limits.isEmpty()) return
        mutable.update { it.copy(claude = it.claude.copy(usageReadAtMillis = System.currentTimeMillis())) }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { graph.claudeUsage.save(limits) }
            refreshWidget()
            // A new reset time moves the next window start.
            runCatching { graph.usageWindows.rearm() }
        }
    }

    /**
     * Keep the signed-in Claude account's name for the widget, which cannot
     * ask Claude for it. A status that says signed out removes the name, so the
     * widget stops showing an account that is gone.
     */
    private fun rememberClaudeAccount(status: AccountStatus?) {
        status ?: return
        viewModelScope.launch(Dispatchers.IO) {
            val before = graph.claudeUsage.account()
            if (status.signedIn) graph.claudeUsage.saveAccount(status.label) else graph.claudeUsage.clearAccount()
            if (graph.claudeUsage.account() != before) refreshWidget()
        }
    }

    private var overviewRead: Job? = null

    fun readOverview() {
        overviewRead?.cancel()
        overviewRead = task {
            val rows = withContext(Dispatchers.IO) { dev.androidagent.app.widget.UsageWidget.rows(graph) }
            mutable.update { it.copy(usageOverview = rows) }
        }
    }

    private fun refreshWidget() = dev.androidagent.app.widget.UsageWidget.refresh(getApplication())
    private fun updateTitle() {
        mutable.update { state ->
            val session = state.sessions.firstOrNull { it.id == current.value }
            val binding = session?.let { graph.computers.binding(it.id) }
            state.copy(
                activeSessionTitle = session?.let { PcChats.title(it, binding, state.pcThreads[binding?.computerId].orEmpty()) },
                tokenUsage = usageByThread[session?.engineThreadId],
            )
        }
    }
    fun editUi(change: (AgentUiState) -> AgentUiState) = mutable.update(change)
    // The chat on screen, if nobody has written in it yet, is already a new chat.
    fun newChat() = task {
        val id = current.value
        val blank = id != null && mutable.value.messages.isEmpty() && graph.sessions.getSession(id)?.let(ChatEngines::isBlank) == true
        if (!blank) current.value = graph.sessions.createSession(mutable.value.defaultEngine).id.also(graph.permissions::startChat)
    }

    /**
     * The engine new chats start on, from onboarding or Settings. A chat that
     * has begun keeps its own until a model of the other engine is picked in it.
     */
    fun setDefaultEngine(kind: EngineKind) {
        rememberDefaultEngine(kind)
        // The empty chat open now (on first launch, the one made at start) follows the choice.
        val id = current.value ?: return
        val session = mutable.value.sessions.firstOrNull { it.id == id } ?: return
        if (ChatEngines.isBlank(session) && session.engine != kind && graph.computers.binding(id) == null) useEngine(kind)
    }

    private fun rememberDefaultEngine(kind: EngineKind) {
        if (!kind.capabilities.supportsDefaultEngine) return
        settings.defaultEngine = kind
        mutable.update { it.copy(defaultEngine = kind) }
    }

    private fun enginesFor(id: String?, running: EngineKind, state: AgentUiState): Set<EngineKind> {
        val computer = id?.let(graph.computers::binding)?.computerId
        return ChatEngines.available(
            running, computer != null,
            claudeReady = if (computer == null) state.claude.ready else state.computerClaude[computer]?.ready == true,
            agyMissing = computer != null && computerCatalogs[computer to EngineKind.ANTIGRAVITY]?.notInstalled == true,
        )
    }

    /**
     * Run the open chat on [kind] from its next message. This works at any
     * point in a chat: each engine keeps its own thread, and the one the chat
     * moves to is told what was said meanwhile (see [EngineSwitch]).
     */
    fun useEngine(kind: EngineKind) = task {
        val id = current.value ?: return@task
        changeEngine(id, kind)
        // A pick waiting for the chat to be free must not undo this choice later.
        if (nextPicks.remove(id) != null) project()
    }
    private suspend fun changeEngine(id: String, kind: EngineKind) {
        val session = graph.sessions.getSession(id) ?: return
        if (session.engine == kind) return
        check(graph.coordinator.phaseOf(id) == null) { "Wait for Mike to finish, or stop him, before changing the model." }
        checkEngineAllowed(id, session, kind)
        graph.sessions.setEngine(id, kind)
        if (!kind.capabilities.supportsPlanMode && mutable.value.planMode) {
            mutable.update { it.copy(planMode = false) }
        }
        // Who holds the computer conversation is a question for the engine the chat now runs on.
        val boundComputer = graph.computers.binding(id)?.computerId
        if (boundComputer != null) {
            checkPcChatBusy(id)
            if (kind == EngineKind.ANTIGRAVITY) refreshAntigravityUsage(boundComputer, force = false)
        }
        // The old engine's skills and commands must not stay on offer; the new engine's arrive on their own.
        // A held pick may land on a chat in the background: only the open chat's list is on screen.
        if (current.value == id) {
            mutable.update { it.copy(availableSkills = emptyList(), availableCommands = emptyList()) }
            viewModelScope.launch { runCatching { loadSlashCatalog(id) } }
        }
        // Like any model pick, it also holds for the next new chat.
        rememberDefaultEngine(kind)
        if (session.hasMessages) {
            val choice = engines.of(kind)
            val computer = graph.computers.binding(id)?.computerId
            val catalog = computer?.let { computerCatalogs[it to kind]?.models }.orEmpty().ifEmpty { choice.catalog }
            val cap = kind.capabilities
            val model = when (val selected = choice.model) {
                null, cap.defaultModelId -> cap.defaultModelLabel ?: selected
                else -> catalog.firstOrNull { it.id == selected }?.displayName ?: selected.removePrefix("agy/")
            }
            note(id, "Switched to ${providerName(kind)}${model?.let { " · $it" }.orEmpty()}. It is told what was said in this chat with your next message.")
        }
    }

    private fun checkEngineAllowed(id: String, session: ChatSession, kind: EngineKind) {
        val computer = graph.computers.binding(id)?.let { graph.computers.computer(it.computerId) }
        ChatEngines.checkSwitch(session, kind, enginesFor(id, session.engine, mutable.value), computer?.label,
            voiceActive = graph.voice.state.value.active && graph.voiceConversation.sessionId.value == id)
    }

    /**
     * Move [id] to the model of the other engine picked for its next message,
     * once nothing runs or waits in it. Queued turns keep the model they were
     * queued with, so the move waits for them too.
     */
    private suspend fun applyNextPick(id: String) {
        val pick = nextPicks[id] ?: return
        val moved = try {
            graph.queue.ifIdle(id) {
                changeEngine(id, pick.engine)
                graph.sessions.setModelChoice(id, pick.model, pick.effort)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            // The engine can no longer run here; the pick is dropped, not retried at every run's end.
            if (nextPicks[id] == pick) nextPicks.remove(id)
            project()
            throw failure
        }
        if (moved && nextPicks[id] == pick) { nextPicks.remove(id); project() }
    }

    /** A run ended or the queue moved: picks made during a run now hold, and a waiting engine move may go ahead. */
    private suspend fun settleNextPicks() {
        val ended = pickedDuringRun.filter { graph.coordinator.phaseOf(it) == null }
        pickedDuringRun.removeAll(ended.toSet())
        for (id in nextPicks.keys.toList()) {
            try { applyNextPick(id) } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { error(failure.message ?: "Could not change the model.") }
        }
        if (ended.isNotEmpty()) project()
    }

    /** Delete a chat that has no message and no thread, unless something is still using it. */
    private suspend fun discardIfUnstarted(id: String) = runCatching {
        val session = graph.sessions.getSession(id) ?: return@runCatching
        if (mutable.value.composerSeeds[id]?.isNotEmpty() == true || !graph.sessions.composerDraft(id).isNullOrEmpty()) return@runCatching
        if (!ChatEngines.isBlank(session) || id in mutable.value.pcChatLoading) return@runCatching
        if (graph.coordinator.phaseOf(id) != null) return@runCatching
        if (graph.voiceConversation.sessionId.value == id && graph.voice.state.value.active) return@runCatching
        if (voiceNotes.uses(id)) return@runCatching
        graph.queue.cancelSession(id)
        withContext(Dispatchers.IO) { graph.computers.unbind(id) }
        graph.sessions.deleteSession(id)
    }

    fun saveComputer(draft: ComputerDraft) = connections.saveComputer(draft)
    fun connectComputer(id: String) = connections.connectComputer(id)
    fun openComputers() = connections.openComputers()
    fun computerClaudeLogin(id: String) = connections.computerClaudeLogin(id)
    fun computerClaudeCode(id: String, code: String) = connections.computerClaudeCode(id, code)
    fun cancelComputerClaudeLogin(id: String) = connections.cancelComputerClaudeLogin(id)
    fun checkComputerClaude(id: String) = connections.checkComputerClaude(id)
    fun newProject(id: String) = connections.newProject(id)
    fun refreshPcThreads() = connections.refreshPcThreads()
    fun reconnectComputer(id: String) = connections.reconnectComputer(id)

    /**
     * A native computer conversation may be held by another client. A Claude
     * one is answered by its history refresh, which reads the writer status
     * in the same round trip. Codex is quiet on failure: the send itself
     * then says what went wrong.
     */
    fun checkPcChatBusy(sessionId: String) {
        if (graph.coordinator.phaseOf(sessionId) != null) return
        if (computerHistory.isComputerClaude(sessionId)) { syncPcChat(sessionId); return }
        val binding = graph.computers.binding(sessionId)
        // The chat's Codex thread, also while it is parked during a turn on Claude.
        val thread = binding?.thread(EngineKind.CODEX)?.takeIf { sessionOf(sessionId)?.engine == EngineKind.CODEX }
        if (binding == null || thread == null || binding.imported(EngineKind.CODEX, thread) == false) {
            computerHistory.syncState(sessionId, busy = false, problem = null)
            return
        }
        viewModelScope.launch {
            val busy = runCatching { graph.remote.isThreadBusy(binding.computerId, thread) }.getOrDefault(false)
            if (graph.computers.binding(sessionId) != binding) return@launch
            mutable.update { it.copy(pcBusyChats = if (busy) it.pcBusyChats + sessionId else it.pcBusyChats - sessionId) }
        }
    }

    /**
     * Continue in a copy: fork the conversation on the computer and move this
     * chat onto the copy. The history comes along; the original stays with
     * whoever holds it.
     */
    fun forkPcChat(sessionId: String) = task {
        val binding = graph.computers.binding(sessionId) ?: kotlin.error("This chat does not run on a computer.")
        check(sessionOf(sessionId)?.engine != EngineKind.CLAUDE) { "Close this session in Claude on the computer, then refresh it in Mike." }
        val thread = binding.thread(EngineKind.CODEX) ?: kotlin.error("This chat has no conversation on the computer yet.")
        check(binding.imported(EngineKind.CODEX, thread) != false) { "This conversation belongs to Mike; it does not need a copy." }
        mutable.update { it.copy(pcForking = it.pcForking + sessionId) }
        try {
            // The copy is a Codex thread, so it goes where the chat keeps its Codex thread.
            graph.sessions.setEngine(sessionId, EngineKind.CODEX)
            val copy = graph.remote.forkThread(binding.computerId, binding.cwd, thread)
            withContext(Dispatchers.IO) { graph.computers.bind(sessionId, binding.opened(EngineKind.CODEX, copy)) }
            graph.sessions.setThread(sessionId, copy)
            mutable.update { it.copy(pcBusyChats = it.pcBusyChats - sessionId) }
            note(sessionId, "Mike continues here in a copy of the conversation, with its whole history. The original stays in Codex on the computer.")
        } finally {
            mutable.update { it.copy(pcForking = it.pcForking - sessionId) }
        }
    }

    /** Computers whose Tailscale approval page the user opened and has not come back from. */
    private val awaitingApproval = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    fun openedTailscaleApproval(id: String) { awaitingApproval += id }

    /** Back in the app after the approval page: connect again without being asked. */
    fun appResumed() {
        refreshModels()
        val ids = synchronized(awaitingApproval) { awaitingApproval.toList().also { awaitingApproval.clear() } }
        ids.forEach { id ->
            if (graph.remote.setup.value[id] is RemoteSetup.NeedsTailscaleApproval) reconnectComputer(id)
        }
        current.value?.takeIf(computerHistory::isComputerClaude)?.let(::syncPcChat)
    }

    private fun sessionOf(id: String) = graph.sessions.sessions.value.firstOrNull { it.id == id }

    fun syncPcChat(sessionId: String) = task { computerHistory.refreshClaudeHistory(sessionId) }
    fun openClaudeDesktop(sessionId: String) = task { computerHistory.openClaudeDesktop(sessionId) }

    /** Open a native conversation with its original computer, engine and ID. */
    fun openPcThread(id: String, threadId: String, engine: EngineKind = EngineKind.CODEX) = task {
        pcImportLocks.getOrPut("$id:${engine.name}:$threadId") { Mutex() }.withLock {
            importPcThread(id, threadId, engine)
        }
    }

    private suspend fun importPcThread(id: String, threadId: String, engine: EngineKind) {
        // A chat here may already follow it, also one that runs on the other engine for now.
        val wanted = PcChats.threadKey(engine, threadId)
        graph.computers.state.value.bindings.entries.firstOrNull { (session, binding) ->
            binding.computerId == id && wanted in PcChats.followed(binding, sessionOf(session))
        }?.let {
            current.value = it.key
            if (engine == EngineKind.CLAUDE) computerHistory.refreshClaudeHistory(it.key)
            return
        }
        val thread = graph.remote.threads.value[id]?.firstOrNull { it.engine == engine && it.id == threadId }
            ?: kotlin.error("That conversation is no longer on the computer.")
        val session = graph.sessions.createSession(engine)
        val label = graph.computers.computer(id)?.label ?: "the computer"
        mutable.update { it.copy(pcChatLoading = it.pcChatLoading + (session.id to label)) }
        try {
            withContext(Dispatchers.IO) { graph.computers.bind(session.id, RemoteBinding(id, thread.cwd, threadId, importedFromPc = true, engine = engine)) }
            graph.sessions.setThread(session.id, threadId)
            // The native row disappears once Mike follows the conversation. Keep its pin on the chat.
            val oldPin = "$id:thread-${thread.key}"
            if (oldPin in settings.pins) {
                val pins = settings.pins - oldPin + "$id:chat-${session.id}"
                settings.pins = pins
                mutable.update { it.copy(pins = pins) }
            }
            graph.sessions.rename(session.id, thread.title.ifBlank { folderName(thread.cwd) })
            current.value = session.id
            try {
                if (engine == EngineKind.CLAUDE) {
                    computerHistory.refreshClaudeHistory(session.id)
                } else {
                    val messages = graph.remote.readThread(id, threadId)
                    // Oldest first, a millisecond apart, so the order survives sorting.
                    val start = System.currentTimeMillis() - messages.size
                    messages.forEachIndexed { index, message ->
                        graph.sessions.append(ChatMessage(UUID.randomUUID().toString(), session.id, message.role, message.text, start + index))
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                note(session.id, "The earlier messages could not be read from the computer: ${failure.message}. Mike still continues this conversation there.")
            }
        } finally {
            mutable.update { it.copy(pcChatLoading = it.pcChatLoading - session.id) }
        }
        // A Claude session's refresh above already read who holds it.
        if (engine == EngineKind.CODEX) checkPcChatBusy(session.id)
    }

    /**
     * Before its first message, a chat can move between the phone and a
     * computer folder. After that its conversation lives where it started.
     */
    fun moveNewChat(computerId: String?, path: String?) = task {
        val id = current.value ?: kotlin.error("Choose a chat first.")
        check(mutable.value.messages.isEmpty() && graph.sessions.getSession(id)?.engineThreadId == null) {
            "This chat has started. Start a new chat to work somewhere else."
        }
        val currentEngine = graph.sessions.getSession(id)?.engine
        // Antigravity exists only on computers; Claude stays only on a computer that has its own Claude Code.
        val resetEngine = (computerId == null && currentEngine?.capabilities?.requiresComputer == true) ||
            (computerId != null && currentEngine == EngineKind.CLAUDE && mutable.value.computerClaude[computerId]?.ready != true)
        if (resetEngine) graph.sessions.setEngine(id, EngineKind.CODEX)
        withContext(Dispatchers.IO) {
            if (computerId == null || path == null) {
                graph.computers.unbind(id)
            } else {
                graph.computers.bind(id, RemoteBinding(computerId, path))
                graph.computers.addProject(computerId, path)
            }
        }
    }

    fun setDefaultComputer(id: String) = connections.setDefaultComputer(id)

    /** Remove a computer and the chats that run on it. Nothing on the computer changes. */
    fun removeComputer(id: String) = task {
        val chats = graph.computers.state.value.bindings.filterValues { it.computerId == id }.keys
        check(chats.none { graph.coordinator.phaseOf(it) != null }) { "Stop the chat running on this computer first." }
        graph.nodeLink.unpairComputer(id)
        graph.desktopChatSync.forgetComputer(id)
        graph.remote.disconnect(id)
        chats.forEach { chat -> voiceNotes.forget(chat); graph.queue.cancelSession(chat); graph.limitRecovery.forget(chat); graph.sessions.deleteSession(chat) }
        antigravityUsageJobs.remove(id)?.cancel()
        antigravityUsage.remove(id)
        antigravityUsageRefreshAt.remove(id)
        withContext(Dispatchers.IO) {
            graph.computers.remove(id)
            runCatching { graph.antigravityUsage.remove(id) }
        }
        refreshWidget()
        mutable.update { state -> state.copy(folderBrowser = state.folderBrowser?.takeIf { it.computerId != id }) }
    }

    fun browseFolder(id: String, path: String) = connections.browseFolder(id, path)

    /** A new chat whose Codex runs on the computer, in [path]. */
    fun openFolderChat(id: String, path: String) = task {
        val computer = graph.computers.computer(id) ?: kotlin.error("That computer was removed.")
        val session = graph.sessions.createSession()
        val folder = folderName(path)
        withContext(Dispatchers.IO) {
            graph.computers.bind(session.id, RemoteBinding(id, path))
            graph.computers.addProject(id, path)
            graph.computers.update(id) { it.copy(lastFolder = path) }
        }
        // A location label until the first request supplies the chat's topic.
        graph.sessions.setAutomaticTitle(session.id, folder, complete = false)
        current.value = session.id
        mutable.update { it.copy(folderBrowser = null, isComputersOpen = false) }
        note(session.id, "This chat runs on ${computer.label}, in $path. Mike works there with Codex (shell, files, git, skills) and can still use this phone.")
    }

    private fun saveOnboarding(change: (OnboardingProgress) -> OnboardingProgress) {
        val next = change(mutable.value.onboarding)
        settings.saveOnboarding(next)
        mutable.update { it.copy(onboarding = next) }
    }

    fun markWelcomed() = saveOnboarding { it.copy(welcomed = true) }

    fun acceptConsent() = saveOnboarding {
        it.copy(welcomed = true, consentVersion = Onboarding.CONSENT_VERSION, consentAt = System.currentTimeMillis())
    }

    fun finishOnboarding() = saveOnboarding { it.copy(finished = true) }

    /**
     * Forget the consent and stop acting. Signing out needs the run and voice
     * to be over, so stop first. Screen access is a system switch the app
     * cannot turn off; the caller opens its screen.
     */
    fun withdrawConsent() {
        stop()
        saveOnboarding { it.copy(consentVersion = null, consentAt = null, finished = false) }
        task {
            withTimeoutOrNull(10_000L) {
                graph.coordinator.state.first { !it.active }
                graph.voice.state.first { !it.active }
            }
            if (mutable.value.accountStatus?.signedIn == true) logout()
            if (mutable.value.claude.account?.signedIn == true) claudeLogout()
        }
    }

    /**
     * Hand wireless debugging to Mike. The pairing reader is armed first, while
     * no run is active, so it can read the code once Mike opens the dialog;
     * the code itself never reaches the model.
     */
    fun letMikeSetUpWireless() = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run first." }
        check(dev.androidagent.a11y.PairingWatcher.available) { "Turn on screen access first." }
        finishOnboarding()
        current.value = graph.sessions.createSession(mutable.value.defaultEngine).id
        // Its own job: it waits for the dialog while Mike's run is active.
        task { pairFromDialog(timeoutMs = WIRELESS_SETUP_TIMEOUT_MS) }
        send(WIRELESS_SETUP_PROMPT, emptyList())
    }
    fun select(id: String) {
        if (graph.voice.state.value.active) mutable.update { it.copy(voiceBrowsing = true) }
        current.value = id
    }
    fun browseVoiceChats() { mutable.update { it.copy(voiceBrowsing = true) } }
    /** Put the open chat's page in front, if it has one. */
    fun openBrowser() {
        mutable.update { it.copy(browserOpenFor = it.activeSessionId.takeIf { _ -> it.activeBrowserPage() != null }) }
    }
    fun returnToVoice() {
        graph.voiceConversation.sessionId.value?.let { current.value = it }
        mutable.update { it.copy(voiceBrowsing = false) }
    }
    fun stopSession(id: String) {
        pcRunOf(id)?.let { stopOnPc(it); return }
        graph.stops.stop(id)
        if (id == graph.voiceConversation.sessionId.value) stopVoice()
    }
    /** End a subagent whose run an earlier start of Mike lost, on the computer it may still work on. */
    fun endSubagent(id: String) = task {
        graph.sessionAgents.tasks.value.firstOrNull { it.id == id }?.let { lost ->
            val answer = graph.sessionAgents.invoke(lost.parentSessionId, buildJsonObject { put("mode", "cancel"); put("taskId", id) }) { true }
            if (!answer.success) error(refusalText(answer))
            return@task
        }
        graph.computers.state.value.tasks[id]?.let { graph.computerTasks.cancel(it.originSessionId, id, null) }
    }
    fun repeatSubagent(id: String) = task {
        val answer = graph.sessionAgents.startAgain(id)
        if (!answer.success) error(refusalText(answer))
    }
    /** The sentence of a refused tool call, which is written for a model as JSON. */
    private fun refusalText(answer: dev.androidagent.core.ToolResult): String = runCatching {
        Json.parseToJsonElement(answer.text).jsonObject.getValue("message").jsonPrimitive.content
    }.getOrDefault("Mike could not do that. Try again.")
    fun receiveShare(text: String?, uris: List<Uri>) {
        if (!text.isNullOrBlank() || uris.isNotEmpty()) mutable.update {
            it.copy(incomingShares = it.incomingShares + IncomingShare(text, uris))
        }
    }

    fun dismissShare() { mutable.update { it.copy(incomingShares = it.incomingShares.drop(1)) } }

    fun chooseShareTarget(target: String?) {
        val share = mutable.value.incomingShares.firstOrNull() ?: return
        dismissShare()
        task {
            val id = target ?: graph.sessions.createSession(mutable.value.defaultEngine).id.also(graph.permissions::startChat)
            check(graph.sessions.getSession(id) != null) { "This chat no longer exists." }
            check(id !in mutable.value.editing) { "Finish editing before sharing to this chat." }
            mutable.update { it.copy(isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false,
                isComputersOpen = false, isAutomationsOpen = false, subagents = null, browserOpenFor = null) }
            if (!share.text.isNullOrBlank()) {
                val saved = graph.sessions.composerDraft(id).orEmpty()
                var draft = ""
                mutable.update {
                    draft = intoDraft(it.composerSeeds[id] ?: saved, share.text)
                    it.withDraft(id, draft)
                }
                draftWrites.trySend(id to draft)
            }
            select(id)
            importFiles(id, share.uris)
        }
    }

    fun composerDraftChanged(id: String, text: String) {
        mutable.update { it.copy(composerSeeds = it.composerSeeds + (id to text)) }
        // The saved draft stays the one that comes back after the edit.
        if (id !in mutable.value.editing) draftWrites.trySend(id to text)
    }

    /** The open chat's edit with the files that are in the composer now, before another chat takes the composer. */
    private fun AgentUiState.keptEdit(): Map<String, EditedMessage> {
        val open = activeSessionId ?: return editing
        val edit = editing[open] ?: return editing
        return editing + (open to edit.copy(files = attachments))
    }

    /** [text] in [id]'s composer, over whatever is there. */
    private fun AgentUiState.withDraft(id: String, text: String) = copy(
        composerSeeds = composerSeeds + (id to text),
        composerDraftVersions = composerDraftVersions + (id to ((composerDraftVersions[id] ?: 0L) + 1L)),
    )

    /** Put an earlier message of [id] in its composer, to be sent in place of [messageId]. What stands there now returns after. */
    private fun openEdit(id: String, messageId: String, words: String, files: List<PendingAttachment>) = mutable.update {
        val open = it.activeSessionId == id
        val before = it.editing[id] ?: EditedMessage(messageId, it.composerSeeds[id].orEmpty(), if (open) it.attachments else emptyList())
        it.withDraft(id, words).copy(
            editing = it.editing + (id to before.copy(messageId = messageId, files = files)),
            attachments = if (open) files else it.attachments,
        )
    }

    private fun closeEdit(id: String) = mutable.update {
        val edit = it.editing[id] ?: return@update it
        it.withDraft(id, edit.draft).copy(editing = it.editing - id, attachments = if (it.activeSessionId == id) edit.attachments else it.attachments)
    }

    fun cancelEdit(id: String) { closeEdit(id) }

    /** Why nothing in [id] can be taken back now, in words for the user; null when it can. */
    private fun whyNoEdit(id: String): String? {
        val state = mutable.value
        return when {
            id in state.compacting -> ChatWords.EDIT_WHILE_COMPACTING
            id in state.pcSyncing || id in state.pcDesktopOpening -> "Wait for the computer history to finish loading first."
            graph.voice.state.value.active && id == graph.voiceConversation.sessionId.value -> "End voice first."
            graph.coordinator.phaseOf(id) != null || pcRunOf(id) != null -> ChatWords.EDIT_WHILE_WORKING
            graph.queue.turns.value.any { it.sessionId == id } -> ChatWords.EDIT_WHILE_QUEUED
            graph.limitRecovery.stops.value[id]?.let { it.phase != dev.androidagent.core.LimitPhase.STOPPED } == true ->
                ChatWords.EDIT_WHILE_LIMITED
            state.childAgents.any { it.parentSessionId == id && !it.terminal } ||
                graph.computers.state.value.tasks.values.any { it.originSessionId == id && !it.terminal } -> ChatWords.EDIT_WHILE_SUBAGENTS
            else -> null
        }
    }

    /** "Edit and run again" on one of the user's messages: it goes back into the composer. Nothing changes in the chat until it is sent. */
    fun editMessage(id: String, messageId: String) {
        whyNoEdit(id)?.let { error(it); return }
        val message = mutable.value.messages.firstOrNull { it.id == messageId && it.sessionId == id } ?: return
        val prompt = PromptFiles.read(message.text)
        // What was said is edited as text; the recording belongs to the message as it was.
        openEdit(id, messageId, prompt.words, sentPictures(message.attachmentPaths) + sentFiles(prompt.files))
        mutable.update { it.copy(errorMessage = null) }
    }

    /** Files of a message that was sent, as they stand in the composer again. One that is gone cannot go once more. */
    private fun sentPictures(paths: List<String>) = paths.filterNot(VoiceNotes::isRecording).map(::File).filter { it.isFile }.map {
        PendingAttachment(UUID.randomUUID().toString(), it.name.replace(STORED_NAME, ""), it.path,
            java.net.URLConnection.guessContentTypeFromName(it.name) ?: "image/*", it.length())
    }

    private fun sentFiles(paths: List<String>) = paths.map {
        PendingAttachment(UUID.randomUUID().toString(), folderName(it).replace(STORED_NAME, ""), sentPath = it)
    }

    /** Send what was changed in place of the earlier message. The chat is cut only once its engine can go on from there. */
    private fun sendEdited(id: String, edit: EditedMessage, text: String, attachments: List<PendingAttachment>) {
        fun back() = openEdit(id, edit.messageId, text, attachments)
        whyNoEdit(id)?.let { back(); error(it); return }
        val draft = draftTurn(id, text, attachments) ?: run { back(); return }
        closeEdit(id)
        val sent = showSent(id, text, (draft.images + draft.otherFiles).map { it.absolutePath }, replaces = edit.messageId)
        task {
            var started = false
            try {
                if (computerChatFree(draft, putBack = false)) {
                    applyNextPick(id)
                    prepareTurn(draft)?.copy(replaces = edit.messageId)?.let { turn ->
                        graph.queue.ifIdle(id) { started = graph.coordinator.start(turn) }
                        if (!started) error("Something else started in this chat. Your message is back in the composer.")
                    }
                }
            } finally {
                if (!started) takeBack(sent, attachments)
            }
            if (!started) return@task
            mutable.update { if (it.activeSessionId == id) it.copy(errorMessage = null) else it }
            awaitStored(sent, attachments = attachments)
        }
    }

    /**
     * Go on in a new chat that holds [id] up to [messageId]: with a reply, or up to one of the user's
     * own messages, whose words wait in the new composer. The first chat is not touched, also while it runs.
     */
    fun continueFrom(id: String, messageId: String) = task {
        val source = graph.sessions.getSession(id) ?: return@task
        if (graph.coordinator.phaseOf(id) != null) {
            val stored = graph.sessions.messages(id).first()
            check(stored.indexOfFirst { it.id == messageId } <= stored.indexOfLast { it.role == "user" }) {
                "This answer is not finished. Wait for it, or stop it first."
            }
        }
        mutable.update { it.copy(infoMessage = "Opening a new chat from here…", errorMessage = null) }
        try {
            val next = EarlierMessages(graph.sessions, graph.engine).continueFrom(id, messageId)
            val chat = next.copy.session.id
            try {
                graph.computers.binding(id)?.let { from ->
                    withContext(Dispatchers.IO) { graph.computers.bind(chat, RemoteBinding(from.computerId, from.cwd, engine = source.engine)) }
                }
                graph.permissions.continueChat(id, chat)
                val left = next.copy.leftOut
                note(chat, ChatWords.continuedFrom(source.title) + if (left.isEmpty()) "" else "\n" + ChatWords.leftOut(left))
            } catch (failure: Throwable) {
                // Half a copy is of no use, and would run in the wrong place.
                withContext(NonCancellable) { graph.permissions.forget(chat); graph.sessions.deleteSession(chat) }
                throw failure
            }
            if (next.draft.isNotEmpty()) {
                mutable.update { it.withDraft(chat, next.draft) }
                draftWrites.trySend(chat to next.draft)
            }
            select(chat)
            val files = sentPictures(next.pictures) + sentFiles(next.files)
            if (files.isNotEmpty()) {
                // Opening a chat empties the composer's files.
                withTimeoutOrNull(OPEN_WAIT_MS) { mutable.first { it.activeSessionId == chat } }
                mutable.update { if (it.activeSessionId == chat) it.copy(attachments = files + it.attachments) else it }
            }
        } finally {
            mutable.update { it.copy(infoMessage = null) }
        }
    }

    /** "Edit and send again" on a failed run: the request goes back into the composer, after what is typed there. Nothing is sent. */
    fun useAgain(id: String, text: String) {
        var draft = text
        mutable.update {
            draft = intoDraft(it.composerSeeds[id].orEmpty(), text)
            it.copy(
                composerSeeds = it.composerSeeds + (id to draft),
                composerDraftVersions = it.composerDraftVersions + (id to ((it.composerDraftVersions[id] ?: 0L) + 1L)),
            )
        }
        draftWrites.trySend(id to draft)
    }

    /** Put [text] back into [id]'s composer after a send that never left, unless something new was typed since. */
    private fun restoreDraft(id: String, text: String) {
        var restored = false
        mutable.update {
            restored = it.composerSeeds[id].isNullOrBlank()
            if (!restored) return@update it
            it.copy(
                composerSeeds = it.composerSeeds + (id to text),
                composerDraftVersions = it.composerDraftVersions + (id to ((it.composerDraftVersions[id] ?: 0L) + 1L)),
            )
        }
        if (restored) draftWrites.trySend(id to text)
    }
    fun togglePin(key: String) {
        val pins = mutable.value.pins.let { if (key in it) it - key else it + key }
        settings.pins = pins
        mutable.update { it.copy(pins = pins) }
    }

    fun rename(id: String, title: String) = task { graph.chatTitles.rename(id, title) }
    fun delete(id: String) {
        if (graph.coordinator.family(id).any { graph.coordinator.phaseOf(it) != null } ||
            mutable.value.childAgents.any { it.parentSessionId == id && !it.terminal }) {
            error("Stop this chat's subagents before deleting it."); return
        }
        if (graph.computers.state.value.tasks.values.any { it.originSessionId == id && !it.terminal }) {
            error("Stop this chat's computer subagents before deleting it."); return
        }
        if (graph.coordinator.phaseOf(id) != null) { error("Stop this chat before deleting it."); return }
        if (graph.voiceConversation.sessionId.value == id && graph.voice.state.value.active) { error("End the voice conversation before deleting it."); return }
        voiceNotes.forget(id)
        task { graph.queue.cancelSession(id); graph.limitRecovery.forget(id); graph.sessions.deleteSession(id) }
    }
    fun send(text: String, attachments: List<PendingAttachment>) {
        val id = current.value ?: return
        mutable.value.editing[id]?.let { sendEdited(id, it, text, attachments); return }
        // The composer is empty by now: whatever does not go out is put back in it.
        if (id in mutable.value.compacting) { restoreDraft(id, text); error("Wait for compaction to finish before sending a message."); return }
        if (sentToPc(id, text, attachments)) return
        // A subagent's existing gate is also answerable in its source chat.
        if (attachments.isEmpty()) {
            if (answerRunGate(id, text)) return
        }
        if (id in mutable.value.pcSyncing || id in mutable.value.pcDesktopOpening) {
            restoreDraft(id, text)
            error("Wait for the computer history or Desktop handoff to finish before sending.")
            return
        }
        if (graph.voice.state.value.active && id == graph.voiceConversation.sessionId.value) {
            if (attachments.isNotEmpty()) { restoreDraft(id, text); error("End voice before sending attachments."); return }
            task { graph.voiceConversation.type(text) }
            return
        }
        val draft = draftTurn(id, text, attachments) ?: run { restoreDraft(id, text); return }
        val sent = showSent(id, text, (draft.images + draft.otherFiles).map { it.absolutePath })
        // The files are in the bubble now, not in the composer.
        mutable.update { it.copy(attachments = it.attachments - attachments.toSet()) }
        task {
            var submitted: QueuedTurn? = null
            try {
                if (computerChatFree(draft)) {
                    // A model of the other engine picked during the last run moves the chat now.
                    applyNextPick(id)
                    submitted = prepareTurn(draft)?.also { graph.stops.send(it) }
                }
            } finally {
                if (submitted == null) takeBack(sent, attachments)
            }
            val turn = submitted ?: return@task
            mutable.update { if (it.activeSessionId == id) it.copy(errorMessage = null) else it }
            awaitStored(sent, turn.id)
        }
    }

    /** Show [text] in [id] at the tap. The chat stores it later: see [awaitStored]. */
    private fun showSent(id: String, text: String, files: List<String> = emptyList(), replaces: String? = null): OutgoingMessage {
        val sent = OutgoingMessage(UUID.randomUUID().toString(), id, text, files, System.currentTimeMillis(), replaces = replaces)
        mutable.update { it.copy(outgoing = it.outgoing + sent) }
        return sent
    }

    private fun dropSent(sent: OutgoingMessage) =
        mutable.update { it.copy(outgoing = it.outgoing.filterNot { item -> item.id == sent.id }) }

    /** [sent] did not go: its bubble leaves, and its words and files return to the composer. */
    private fun takeBack(sent: OutgoingMessage, attachments: List<PendingAttachment> = emptyList()) {
        dropSent(sent)
        sent.replaces?.let { openEdit(sent.sessionId, it, sent.text, attachments); return }
        restoreDraft(sent.sessionId, sent.text)
        mutable.update { if (it.activeSessionId == sent.sessionId) it.copy(attachments = attachments + it.attachments) else it }
    }

    /**
     * The run has [sent] now. The open chat swaps the bubble for the stored
     * message by itself; this ends a bubble whose message never comes: the
     * engine refused it, or the run ended first. [turnId] still in the queue
     * means the queue card shows it instead.
     */
    private suspend fun awaitStored(sent: OutgoingMessage, turnId: String? = null, attachments: List<PendingAttachment> = emptyList()) {
        mutable.update { it.copy(outgoing = it.outgoing.map { item -> if (item.id == sent.id) item.copy(handedOver = true) else item }) }
        val end = awaitSent(
            pending = { mutable.value.outgoing.any { it.id == sent.id && it.pending } },
            queued = { turnId != null && graph.queue.turns.value.any { it.id == turnId } },
            running = { graph.coordinator.phaseOf(sent.sessionId) != null },
            idleChecks = SENT_IDLE_CHECKS,
        ) { delay(SENT_CHECK_MS) }
        if (end == SentEnd.QUEUED) { dropSent(sent); return }
        // Stored and tied to its bubble already, unless the bubble left with a chat that was closed.
        if (mutable.value.outgoing.any { it.id == sent.id && !it.pending }) return
        val stored = withContext(Dispatchers.IO) { graph.sessions.messages(sent.sessionId).first() }
        if (settleOutgoing(listOf(sent), sent.sessionId, stored).any { it.pending }) takeBack(sent, attachments)
        else if (current.value != sent.sessionId) dropSent(sent)
    }

    /**
     * Queue [text] in the open chat as a turn of its own, after the one that
     * runs now: it never joins that run. It keeps the model, level and engine
     * picked now, and its attachments. A Stop pressed while it is prepared
     * holds it, as Stop holds the rest of the queue.
     */
    fun enqueue(text: String, attachments: List<PendingAttachment>) {
        val id = current.value ?: return
        if (sentToPc(id, text, attachments, queue = true)) return
        val seenStops = graph.stops.stopsOf(id)
        val afterLimit = graph.waitsForLimit(id)
        val blocked = when {
            id in mutable.value.compacting -> "Wait for compaction to finish before queuing a message."
            (!afterLimit && id in mutable.value.pcSyncing) || id in mutable.value.pcDesktopOpening ->
                "Wait for the computer history or Desktop handoff to finish before queuing."
            graph.voice.state.value.active && id == graph.voiceConversation.sessionId.value -> "End voice before queuing a message."
            else -> null
        }
        if (blocked != null) { restoreDraft(id, text); error(blocked); return }
        val draft = draftTurn(id, text, attachments) ?: run { restoreDraft(id, text); return }
        task {
            if (!afterLimit && !computerChatFree(draft)) return@task
            val turn = prepareTurn(draft) ?: run { restoreDraft(id, text); return@task }
            try {
                graph.stops.enqueue(turn.copy(afterLimit = afterLimit), seenStops)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                restoreDraft(id, text)
                throw failure
            }
            mutable.update { if (it.activeSessionId == id) it.copy(attachments = emptyList(), errorMessage = null) else it }
        }
    }

    /** A message as typed, read at the tap: before any file is copied or the turn is queued. */
    private class TurnDraft(
        val sessionId: String,
        val text: String,
        val onComputer: Boolean,
        val images: List<File>,
        val otherFiles: List<File>,
        val otherNames: List<String>,
        /** Files the agent already has, from the message this one replaces or repeats. */
        val sentPaths: List<String>,
        val skill: AgentSkill?,
        val engine: EngineKind,
        val model: String?,
        val effort: String?,
        val planMode: Boolean,
    )

    /** The open chat's next turn from [text], with the model picked for the next message; null, with the reason shown, when it cannot go. */
    private fun draftTurn(id: String, text: String, attachments: List<PendingAttachment>): TurnDraft? {
        val snapshot = mutable.value
        val invokedSkillName = text.trimStart()
            .takeIf { it.startsWith("\$") }
            ?.drop(1)
            ?.takeWhile { !it.isWhitespace() }
            ?.takeIf { it.isNotBlank() }
        val invokedSkill = invokedSkillName?.let { name ->
            snapshot.availableSkills.firstOrNull { it.enabled && it.name.equals(name, ignoreCase = true) }
        }
        // The pick for the next message: the chat's own engine's, or one of the
        // other engine made while it ran. Plan mode is carried by a model name,
        // so it falls back to the first offered model when none is picked.
        val kind = nextPicks[id]?.engine ?: ChatEngines.of(snapshot.sessions, id)
        val inline = InlineImages(kind)
        val (pictures, others) = attachments.filter { it.path != null }.partition {
            it.mimeType?.startsWith("image/") == true &&
                inline.accept(it.sizeBytes ?: File(requireNotNull(it.path)).length(), it.name.substringAfterLast('.', ""))
        }
        val choice = ModelChoice(catalog = snapshot.modelCatalog.filter { it.engine == kind },
            model = snapshot.selectedModel, effort = snapshot.selectedReasoningEffort)
        val model = choice.modelFor(snapshot.planMode)
        if (snapshot.planMode && model == null) { error("Choose a model before using plan mode."); return null }
        return TurnDraft(
            sessionId = id, text = text, onComputer = graph.computers.binding(id) != null,
            images = pictures.map { File(requireNotNull(it.path)) },
            otherFiles = others.map { File(requireNotNull(it.path)) },
            otherNames = others.map { it.name },
            sentPaths = attachments.mapNotNull { it.sentPath },
            skill = invokedSkill, engine = kind, model = model,
            effort = snapshot.selectedReasoningEffort ?: choice.turnEffort, planMode = snapshot.planMode,
        )
    }

    /** False, with the words back in the composer, while the computer's Claude conversation is held elsewhere. */
    private suspend fun computerChatFree(draft: TurnDraft, putBack: Boolean = true): Boolean {
        val held = pcHeld(draft.sessionId, draft.engine) ?: return true
        // Nothing was sent; the words go back where they were typed.
        if (putBack) restoreDraft(draft.sessionId, draft.text)
        kotlin.error(held)
    }

    /** Why [id] cannot take a turn on [engine] now: its conversation is open in Claude on the computer. */
    private suspend fun pcHeld(id: String, engine: EngineKind): String? {
        if (engine != EngineKind.CLAUDE || !computerHistory.isComputerClaude(id) || graph.coordinator.phaseOf(id) != null) return null
        computerHistory.refreshClaudeHistory(id)
        return if (id in mutable.value.pcBusyChats) computerHistory.pcBlockedReason(id) else null
    }

    /**
     * The turn for [draft]. Pictures travel inside the turn. Any other file has
     * to be on the machine the agent runs on, so a computer chat copies it there
     * first and names where it landed. A failed copy gives null and keeps the
     * attachments, so the user can try again.
     */
    private suspend fun prepareTurn(draft: TurnDraft): QueuedTurn? {
        val id = draft.sessionId
        val where = draft.sentPaths + if (draft.onComputer && draft.otherFiles.isNotEmpty()) {
            val count = draft.otherFiles.size
            mutable.update { it.copy(infoMessage = "Sending $count file${if (count == 1) "" else "s"} to the computer…", errorMessage = null) }
            try {
                graph.remote.sendAttachments(id, draft.otherNames.zip(draft.otherFiles))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(infoMessage = null, errorMessage = "Could not send the file to the computer: ${e.message ?: e.javaClass.simpleName}") }
                return null
            }
        } else {
            draft.otherFiles.map { it.absolutePath }
        }
        val prompt = PromptFiles.write(draft.text, where, draft.onComputer)
        mutable.update { it.copy(infoMessage = null) }
        return QueuedTurn(sessionId = id, prompt = prompt, imagePaths = draft.images.map { it.absolutePath },
            model = draft.model, effort = draft.effort, skill = draft.skill, planMode = draft.planMode, engine = draft.engine)
    }
    fun cancelQueued(id: String) = task { graph.queue.cancel(id) }
    fun resumeQueue() = graph.stops.resume(current.value)

    fun togglePlanMode() {
        val state = mutable.value
        if (!state.planMode && !state.selectedEngine.capabilities.supportsPlanMode) {
            error("Plan mode is not available for ${state.selectedEngine.label}.")
            return
        }
        mutable.update { it.copy(planMode = !it.planMode) }
    }

    fun compact() {
        val id = current.value ?: return
        if (id in mutable.value.compacting) return
        if (graph.coordinator.phaseOf(id) != null) { error("Wait for the agent to finish before compacting."); return }
        if (graph.voiceConversation.sessionId.value == id && graph.voice.state.value.active) { error("End voice before compacting this chat."); return }
        val activeEngine = mutable.value.sessions.firstOrNull { it.id == id }?.engine
        if (activeEngine != null && !activeEngine.capabilities.supportsCompact) {
            error("Compaction is not available for ${activeEngine.label}.")
            return
        }
        val started = System.currentTimeMillis()
        mutable.update { it.copy(compacting = it.compacting + (id to started), errorMessage = null) }
        task {
            try {
                val session = graph.sessions.getSession(id)
                val thread = checkNotNull(session?.engineThreadId) { "There is nothing to compact yet. Send a message first." }
                // Rebind the saved chat after an APK update or process restart,
                // for either engine and for computers. Do not compact a fresh
                // replacement if the saved thread could not be resumed.
                val resumed = graph.engine.openSession(graph.sessions.workspace(id), thread, session.model ?: engines.of(session.engine).model, graph.tools.definitions)
                check(resumed == thread) { "The saved chat could not be reopened for compaction. Send a message to resume it first." }
                val result = graph.engine.compact(thread)
                note(id, compactedNote(result, System.currentTimeMillis() - started))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                note(id, "Compaction failed: ${failure.message ?: "Completion was not confirmed."}")
                throw failure
            } finally {
                mutable.update { it.copy(compacting = it.compacting - id) }
            }
        }
    }

    fun showStatus() {
        val id = current.value ?: return
        val text = statusSummary(mutable.value)
        task { note(id, text) }
    }

    /**
     * The open chat's limit plan, its stop, and every account or provider it
     * could run as, with when each has usage again.
     */
    private suspend fun projectLimits() {
        val id = current.value
        if (id == null) { mutable.update { it.copy(limits = ChatLimits(), isLimitPlanOpen = false) }; return }
        val state = mutable.value
        val engine = graph.sessions.getSession(id)?.engine ?: EngineKind.CODEX
        val recovery = graph.limitRecovery
        val vault = state.savedAccounts
        val computer = graph.computers.binding(id)?.let { graph.computers.computer(it.computerId) }
        val options = withContext(Dispatchers.IO) {
            buildList {
                vault.accounts.forEach { account ->
                    val target = LimitTarget(EngineKind.CODEX, account.id)
                    add(LimitOption(target, "Codex", account.label, recovery.freeAt(target), engine == EngineKind.CODEX && account.id == vault.activeId))
                }
                val codex = state.accountStatus
                if (vault.accounts.isEmpty() && codex?.signedIn == true) {
                    val target = LimitTarget(EngineKind.CODEX)
                    add(LimitOption(target, "Codex", codex.label, recovery.freeAt(target), engine == EngineKind.CODEX))
                }
                if (EngineKind.CLAUDE in enginesFor(id, engine, state)) {
                    val target = LimitTarget(EngineKind.CLAUDE)
                    val who = computer?.let { "On ${it.label}" } ?: state.claude.account?.takeIf { it.signedIn }?.label
                    add(LimitOption(target, "Claude", who, recovery.freeAt(target), engine == EngineKind.CLAUDE))
                }
            }
        }
        if (current.value != id) return
        mutable.update { it.copy(limits = ChatLimits(recovery.planOf(id), recovery.stops.value[id], options)) }
    }

    fun saveLimitPlan(plan: LimitPlan) = limitAction { graph.limitRecovery.setPlan(it, plan) }
    fun continueAtReset() = limitAction { graph.limitRecovery.continueAtReset(it) }
    fun cancelLimitWait() = limitAction { graph.limitRecovery.cancelWait(it) }
    fun continueAfterLimit() = limitAction { graph.limitRecovery.continueNow(it) }
    fun switchAfterLimit(target: LimitTarget) = limitAction { graph.limitRecovery.switchNow(it, target) }
    fun dismissLimit() = limitAction { graph.limitRecovery.dismiss(it) }

    // A switch of account can wait for other chats to finish, so these run beside the screen, not in it.
    private fun limitAction(block: suspend (String) -> Unit) {
        val id = current.value ?: return
        graph.scope.launch {
            try { block(id) } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                error(failure.message ?: "Couldn't change what this chat does at its limit (${failure::class.simpleName}).")
            }
        }
    }

    // A line in the chat that records what a command did; the model never sees it.
    private suspend fun note(sessionId: String, text: String) =
        graph.sessions.append(ChatMessage(UUID.randomUUID().toString(), sessionId, "note", text, System.currentTimeMillis()))

    /** The waiting call of [id] gets the screen as soon as the chat that has it finishes its current step. */
    fun useScreen(id: String) { graph.coordinator.takeScreen(id) }

    /** Stop the open chat. Its queue is held; the other chats go on. */
    fun stop() {
        // End voice while an assistant press is still setting up cancels it.
        if (!graph.voice.state.value.active && assistantVoiceJob?.isActive == true) {
            assistantVoiceJob?.cancel()
        }
        if (graph.voice.state.value.active && (!mutable.value.voiceBrowsing || current.value == graph.voiceConversation.sessionId.value)) {
            // User Stop covers the voice source's children too. Ending only
            // the microphone through toggleVoice keeps its separate meaning.
            (graph.voiceConversation.sessionId.value ?: current.value)?.let(graph.stops::stop)
            stopVoice()
        } else current.value?.let { id -> pcRunOf(id)?.let(::stopOnPc) ?: graph.stops.stop(id) }
    }

    /** The run of a paired computer in [id], unless this phone runs the chat itself. */
    private fun pcRunOf(id: String): PcRun? = if (graph.coordinator.phaseOf(id) != null) null else graph.pcRuns.of(id)

    private fun stopOnPc(run: PcRun) = task {
        val answer = graph.pcRuns.stop(run)
        if (!answer.confirmed) error("${run.hostName} did not confirm the stop. ${answer.detail}".trim())
    }

    /**
     * Hand [text] to the computer that runs [id] now. A second run of the same chat on this phone would answer
     * beside it. False when no computer runs the chat, and it is sent from here as always.
     */
    private fun sentToPc(id: String, text: String, attachments: List<PendingAttachment>, queue: Boolean = false): Boolean {
        val run = pcRunOf(id) ?: return false
        if (attachments.isNotEmpty()) {
            restoreDraft(id, text)
            error("This chat is running on ${run.hostName}, and files cannot join it from the phone. Send only text, or wait until it ends.")
            return true
        }
        // An answer to a card is not a message of the chat, there or here.
        val sent = if (run.state.waitingForUser) null else showSent(id, text)
        fun back() { if (sent != null) takeBack(sent) else restoreDraft(id, text) }
        task {
            val seen = graph.pcRuns.view.value?.messages.orEmpty().mapTo(HashSet()) { it.id }
            val answer = try {
                graph.pcRuns.send(run, text, queue)
            } catch (failure: Exception) {
                back()
                throw failure
            }
            when (answer) {
                is dev.androidagent.remote.RemoteSubmitResult.Accepted -> {
                    mutable.update { if (it.activeSessionId == id) it.copy(errorMessage = null) else it }
                    if (sent == null) return@task
                    if (queue || answer.queueId != null) {
                        // It enters the chat only when its turn comes.
                        dropSent(sent)
                        mutable.update { it.copy(infoMessage = "Queued on ${run.hostName}. It runs after this turn.") }
                        return@task
                    }
                    // The bubble stays until the chat shows the message itself.
                    withTimeoutOrNull(PC_MESSAGE_MS) {
                        graph.pcRuns.view.first { view -> view?.messages.orEmpty().any { it.id !in seen && it.role == "user" && it.text.trim() == text.trim() } }
                    }
                    if (mutable.value.outgoing.any { it.id == sent.id && it.pending }) dropSent(sent)
                }
                is dev.androidagent.remote.RemoteSubmitResult.Denied -> { back(); error("${run.hostName}: ${answer.message}") }
                is dev.androidagent.remote.RemoteSubmitResult.Unconfirmed -> {
                    back()
                    error("${run.hostName} did not confirm your message. Check the chat before you send it again.")
                }
            }
        }
        return true
    }

    /** The approval card's buttons, of this phone's run or of a paired computer's. */
    fun approve(requestId: String, allow: Boolean) {
        if (requestId.startsWith(APPROVAL_PREFIX)) task { graph.pcRuns.approve(requestId, allow) }
        else graph.coordinator.approve(requestId, allow)
    }

    fun answerQuestion(questionId: String, answer: String?) {
        if (questionId.startsWith(APPROVAL_PREFIX)) {
            val id = questionId.removePrefix(APPROVAL_PREFIX)
            // The run may have ended, or the link dropped, while the card was on screen.
            val words = answer ?: "Skip this question."
            if (!sentToPc(id, words, emptyList())) { if (answer != null) restoreDraft(id, answer); error("This question is no longer waiting on the computer.") }
        } else graph.coordinator.answerQuestion(questionId, answer)
    }

    /** Words for the open chat's run, which may not be the only one running. */
    private fun answerRunGate(id: String, text: String): Boolean {
        val own = graph.coordinator.stateOf(id)
        val delegatedGate = own?.waitingForUser != true
        val handled = graph.coordinator.answerApprovalByReply(text, sessionId = id) ||
            graph.coordinator.answerQuestionByReply(text, sessionId = id)
        if (handled && delegatedGate) task {
            graph.sessions.append(ChatMessage(UUID.randomUUID().toString(), id, "user", text, System.currentTimeMillis()))
        }
        return handled
    }

    fun steer(text: String) {
        val id = current.value ?: return
        if (sentToPc(id, text, emptyList())) return
        if (answerRunGate(id, text)) return
        // The source can be idle while its subagent works. A new instruction
        // needs a source turn (to inspect/cancel it), not a missing coordinator.
        if (graph.coordinator.phaseOf(id) == null) send(text, emptyList())
        else if (graph.coordinator.phaseOf(id).let { it == RunPhase.STARTING || it == RunPhase.STOPPING }) {
            // The run cannot take words yet, or any more: they would be dropped.
            restoreDraft(id, text)
            error("Wait for the current turn to start or stop.")
        } else {
            val sent = showSent(id, text)
            graph.coordinator.steer(id, text)
            task { awaitStored(sent) }
        }
    }
    fun toggleVoice() {
        if (graph.voice.state.value.active) stopVoice() else startVoice()
    }
    /** Only the work: the call it was asked for in goes on. */
    fun stopVoiceWork() { graph.voiceConversation.sessionId.value?.let(graph.stops::stop) }
    fun toggleVoiceMute() = graph.voice.setMuted(!graph.voice.muted.value)
    private var assistantVoiceJob: Job? = null

    /**
     * Holding the power button with Mike as the digital assistant. Unlike the
     * mic button this never ends a conversation, and it waits for what a cold
     * start has not loaded yet: the runtime and the saved chat. A chat that
     * already has messages is left alone and voice opens in a new one, the way
     * a fresh assistant press starts over.
     */
    fun startAssistantVoice(automation: dev.androidagent.core.AutomationVoiceRequest? = null) {
        if (automation != null && (graph.voice.state.value.active || assistantVoiceJob?.isActive == true)) {
            // A later notification belongs in the live conversation; do not
            // restart the call or silently discard its context.
            val starting = assistantVoiceJob
            task {
                starting?.join()
                graph.voiceConversation.announce(automation)
            }
            return
        }
        if (graph.voice.state.value.active || assistantVoiceJob?.isActive == true) return
        // The voice screen comes up now, not when the call starts: on a cold
        // start the runtime and the chat take seconds, and a press that shows
        // nothing for that long reads as a press that did nothing.
        mutable.update { it.copy(voiceSummon = "Waking Mike", errorMessage = null) }
        assistantVoiceJob = task {
            try {
                setupJob?.join()
                val id = current.filterNotNull().first()
                if (graph.voice.state.value.active) return@task
                if (!graph.coordinator.state.value.active && graph.sessions.messages(id).first().isNotEmpty()) {
                    current.value = graph.sessions.createSession(mutable.value.defaultEngine).id
                }
                mutable.update { it.copy(voiceSummon = "Opening your conversation") }
                beginVoice(automation)
            } finally {
                // Voice is already active by here when it started, so the
                // screen stays up; on a failure or a cancel it goes away.
                mutable.update { it.copy(voiceSummon = null) }
            }
        }
    }
    fun refreshAssistantRole() {
        val isDefault = dev.androidagent.app.assist.AssistLaunch.isDefaultAssistant(getApplication())
        mutable.update { it.copy(isDefaultAssistant = isDefault) }
    }
    private fun startVoice() = task { beginVoice() }
    private suspend fun beginVoice(automation: dev.androidagent.core.AutomationVoiceRequest? = null) {
        automation?.requireCurrent()
        val sessionId = current.value ?: kotlin.error("Choose a chat first.")
        mutable.update { it.copy(errorMessage = null) }
        val chat = graph.sessions.getSession(sessionId)
        // What is asked for in the call runs on the model the picker shows, also before the chat's first turn.
        if (chat != null && graph.voiceConversation.bridges(chat.engine) && chat.model == null) engines.of(chat.engine).let {
            graph.sessions.setModelChoice(sessionId, it.model, it.effort)
        }
        graph.voiceConversation.begin(sessionId, mutable.value.selectedModel.takeIf { mutable.value.activeEngine == EngineKind.CODEX }
            ?: engines.of(EngineKind.CODEX).model, automation)
    }
    fun toggleVoiceChildUpdates() = graph.voiceConversation.setChildUpdatesPaused(!graph.voiceConversation.childUpdates.value.paused)

    private fun stopVoice() = task { graph.voiceConversation.stop() }
    fun prepare() {
        if (setupJob?.isActive == true) return
        setupJob = task {
            mutable.update { it.copy(isPreparingRuntime = true, errorMessage = null) }
            try {
                graph.runtime.prepare()
                accounts.readAndRemember()
                loadModels()
                loadSlashCatalog()
                runCatching { graph.engine.refreshUsage() }
            } finally { mutable.update { it.copy(isPreparingRuntime = false) } }
        }
    }
    fun login() = task {
        graph.accountFiles.withLock {
            val status = graph.engine.login()
            mutable.update { it.copy(accountStatus = status, isSettingsOpen = true, errorMessage = null) }
        }
    }
    fun logout() = task {
        check(!graph.accountChange.isLocked) { "Wait for the account change to finish before signing out." }
        val requested = mutable.value.savedAccounts.activeId
        graph.accountFiles.withLock {
            check(!graph.coordinator.anyActive && !graph.voice.state.value.active) { "Stop the current run or voice conversation before signing out." }
            check(withContext(Dispatchers.IO) { graph.accounts.state().activeId } == requested) { "Account changed. Check the current account before signing out." }
            graph.engine.logout()
            withContext(Dispatchers.IO) { requested?.let(graph.accounts::remove) }
            accounts.refreshSavedAccounts()
            engines = engines.withLimits(EngineKind.CODEX, emptyList())
            mutable.update { it.copy(accountStatus = AccountStatus(false, "Sign in to Codex"), infoMessage = null) }
            project()
        }
    }

    // ---- Claude subscription ----------------------------------------------------

    /**
     * Download Claude Code after the user saw its size. Runs in the app's
     * scope so leaving the screen does not stop it; the card shows progress,
     * a cancel, and why it failed.
     */
    fun downloadClaude() {
        val phase = graph.claudeHost.installState.value.phase
        if (phase == ClaudeInstallPhase.DOWNLOADING || phase == ClaudeInstallPhase.VERIFYING) return
        graph.scope.launch {
            try {
                graph.claudeHost.prepare()
            } catch (failure: Exception) {
                // A cancel is its own state; a failure the installer did not
                // record still has to reach the user.
                val recorded = graph.claudeHost.installState.value.phase in setOf(ClaudeInstallPhase.FAILED, ClaudeInstallPhase.CANCELLED)
                if (failure !is CancellationException && !recorded) error(failure.message ?: "Claude Code could not be downloaded.")
            }
        }
    }

    fun cancelClaudeDownload() = graph.claudeHost.updates.cancel()

    private fun refreshAntigravityModels(computer: String?) {
        val at = System.nanoTime()
        val key = computer?.let { it to EngineKind.ANTIGRAVITY }
        val existing = key?.let(computerCatalogs::get)
        if (computer == antigravityRefreshComputer &&
            (antigravityRefresh?.isActive == true || existing?.refreshedAtNanos?.let { at - it < 30_000_000_000L } == true)) return
        antigravityRefresh?.cancel()
        antigravityRefreshComputer = computer
        mutable.update { it.copy(antigravityCatalogStatus = computer?.let { "Checking the computer for models…" }) }
        if (computer == null || key == null) return
        antigravityRefresh = viewModelScope.launch {
            val status = try {
                val listed = graph.remote.antigravityModels(computer)
                computerCatalogs[key] = ComputerEngineCatalog(models = listed, notInstalled = false, refreshedAtNanos = System.nanoTime(), stale = false)
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: dev.androidagent.remote.AntigravityNotInstalledException) {
                computerCatalogs[key] = ComputerEngineCatalog(models = emptyList(), notInstalled = true, refreshedAtNanos = System.nanoTime(), stale = false)
                missing.message
            } catch (failure: Exception) {
                val category = (failure as? dev.androidagent.core.EngineErrorException)?.category
                val prior = computerCatalogs[key]
                if (category == dev.androidagent.core.EngineFailureKind.SIGN_IN_REQUIRED) {
                    computerCatalogs.remove(key)
                } else if (prior != null && prior.models.isNotEmpty()) {
                    // Keep the last successful model list marked stale for the same host on transient read failures.
                    computerCatalogs[key] = prior.copy(refreshedAtNanos = null, stale = true)
                } else {
                    computerCatalogs.remove(key)
                }
                val base = failure.message ?: "Could not list Antigravity models."
                if (prior != null && prior.models.isNotEmpty() && category != dev.androidagent.core.EngineFailureKind.SIGN_IN_REQUIRED) {
                    "$base Showing last known models."
                } else {
                    base
                }
            }
            mutable.update { it.copy(antigravityCatalogStatus = status) }
            project()
        }
    }

    private fun refreshAntigravityUsage(computer: String?, force: Boolean = false) {
        if (computer == null) return
        val key = computer to EngineKind.ANTIGRAVITY
        if (!force && computerCatalogs[key]?.notInstalled == true) return
        val at = System.nanoTime()
        if (!force && antigravityUsageJobs[computer]?.isActive == true) return
        if (!force && antigravityUsageRefreshAt[computer]?.let { at - it < 60_000_000_000L } == true) return
        if (force) antigravityUsageJobs[computer]?.cancel()
        antigravityUsageJobs[computer] = viewModelScope.launch {
            try {
                fetchAntigravityUsage(computer)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: dev.androidagent.remote.AntigravityNotInstalledException) {
                computerCatalogs[key] = ComputerEngineCatalog(models = emptyList(), notInstalled = true, refreshedAtNanos = System.nanoTime())
                project()
            } catch (_: Exception) {
                // Keep the last known Antigravity quota while the computer is offline.
            }
        }
    }

    private suspend fun fetchAntigravityUsage(computer: String) {
        val reading = graph.remote.antigravityUsage(computer)
        val limits = reading.limits
        val now = System.currentTimeMillis()
        antigravityUsage[computer] = AccountUsage(computer, limits, now, reading.resetCredits)
        antigravityUsageRefreshAt[computer] = System.nanoTime()
        project()
        withContext(Dispatchers.IO) {
            runCatching {
                val savedIds = graph.computers.state.value.computers.map { it.id }
                graph.antigravityUsage.record(computer, limits, savedIds, reading.resetCredits)
            }
            refreshWidget()
        }
    }

    private var modelRefreshJob: Job? = null
    private var modelRefreshAt: Long? = null
    private var modelRefreshComputer: String? = null

    /** Fresh catalog on chat/menu open and resume; per-runtime engine caches bound repeated work. */
    fun refreshModels() {
        val computer = current.value?.let(graph.computers::binding)?.computerId
        refreshAntigravityModels(computer)
        val activeKind = ChatEngines.of(mutable.value.sessions, current.value)
        if (computer != null && (activeKind == EngineKind.ANTIGRAVITY || current.value?.let(nextPicks::get)?.engine == EngineKind.ANTIGRAVITY)) {
            refreshAntigravityUsage(computer, force = false)
        }
        val at = System.nanoTime()
        if (modelRefreshJob?.isActive == true) return
        if (computer == modelRefreshComputer && modelRefreshAt?.let { at - it < 30_000_000_000L } == true) return
        modelRefreshComputer = computer
        modelRefreshAt = at
        modelRefreshJob = viewModelScope.launch {
            try {
                if (computer != null) {
                    graph.remote.checkClaude(computer)
                } else if (mutable.value.claude.account?.signedIn == true) {
                    loadClaudeModels()
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep the last known catalog while offline. */ }
            finally {
                modelRefreshJob = null
                if (current.value?.let(graph.computers::binding)?.computerId != computer) refreshModels()
            }
        }
    }

    /** Start `claude auth login` and open its page in the browser. */
    fun claudeLogin() = claudeTask {
        val status = graph.claudeEngine.login()
        mutable.update { it.copy(claude = it.claude.copy(account = status), errorMessage = null) }
        status.loginUrl?.let(::openInBrowser)
    }

    /** Pass the pasted code to the waiting sign-in. It is not stored, shown or logged here. */
    fun claudeCompleteLogin(code: String) = claudeTask {
        val status = try {
            graph.claudeEngine.completeLogin(code)
        } catch (expired: IllegalStateException) {
            // The waiting sign-in is gone; the next tap starts a new one.
            mutable.update { it.copy(claude = it.claude.copy(account = AccountStatus(false, CLAUDE_SIGN_IN))) }
            throw expired
        }
        mutable.update {
            it.copy(
                claude = it.claude.copy(account = status),
                infoMessage = if (status.signedIn) "Signed in to Claude. You can start a Claude chat." else null,
            )
        }
        if (status.signedIn) runCatching { loadClaudeModels() } else error(status.label)
    }

    fun claudeLogout() = claudeTask {
        check(mutable.value.sessions.none { it.engine == EngineKind.CLAUDE && graph.coordinator.phaseOf(it.id) != null }) {
            "Stop the Claude chat that is running before signing out."
        }
        graph.claudeEngine.logout()
        engines = engines.withLimits(EngineKind.CLAUDE, emptyList())
        // The saved limits belong to the account that signed out.
        withContext(Dispatchers.IO) { runCatching { graph.claudeUsage.clear() } }
        mutable.update { it.copy(claude = it.claude.copy(account = AccountStatus(false, CLAUDE_SIGN_IN), usageReadAtMillis = null)) }
        refreshWidget()
        project()
    }

    /** Read the open chat's engine quota again. */
    fun refreshUsage() {
        when (mutable.value.activeEngine) {
            EngineKind.CLAUDE -> task {
                mutable.update { it.copy(isRefreshingAccount = true) }
                try { refreshClaude() } finally { mutable.update { it.copy(isRefreshingAccount = false) } }
            }
            EngineKind.ANTIGRAVITY -> {
                val computer = current.value?.let(graph.computers::binding)?.computerId ?: return
                task {
                    mutable.update { it.copy(isRefreshingAccount = true) }
                    try { fetchAntigravityUsage(computer) } finally { mutable.update { it.copy(isRefreshingAccount = false) } }
                }
            }
            EngineKind.CODEX -> refreshAccount()
        }
    }

    /** Claude's sign-in from `claude auth status`, then its quota and models. Needs the binary. */
    private suspend fun refreshClaude() {
        if (graph.claudeHost.installState.value.phase != ClaudeInstallPhase.INSTALLED) return
        val account = graph.claudeEngine.account()
        mutable.update { it.copy(claude = it.claude.copy(account = account)) }
        project()
        if (account.signedIn) {
            // Usage first: with no chat running, the process that reads it
            // also reads the model list, so the models below need no second one.
            runCatching { graph.claudeEngine.refreshUsage() }
            runCatching { loadClaudeModels() }
        }
    }

    private suspend fun loadClaudeModels() {
        val catalog = graph.claudeEngine.modelCatalog()
        engines = engines.update(EngineKind.CLAUDE) { it.withCatalog(catalog) }
        persistChoice(EngineKind.CLAUDE)
        project()
    }

    private fun claudeTask(block: suspend () -> Unit) = task {
        mutable.update { it.copy(claude = it.claude.copy(busy = true)) }
        try { block() } finally { mutable.update { it.copy(claude = it.claude.copy(busy = false)) } }
    }

    private fun openInBrowser(url: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { getApplication<Application>().startActivity(intent) }
            .onFailure { error("No app on this phone can open the sign-in page.") }
    }

    fun addAccount() = accounts.addAccount()
    fun switchAccount(id: String) = accounts.switchAccount(id)
    fun removeAccount(id: String) = accounts.removeAccount(id)

    private fun showUsageWindows(windows: UsageWindowsState) {
        val now = System.currentTimeMillis()
        val zone = java.time.ZoneId.systemDefault()
        val ui = dev.androidagent.app.ui.UsageWindowsUi(
            enabled = windows.enabled,
            busy = windows.busy,
            exactAlarms = UsageWindowAlarm.canScheduleExact(getApplication()),
            rows = windows.accounts.map { status ->
                dev.androidagent.app.ui.UsageWindowRow(
                    name = status.target.label,
                    engine = status.target.engine,
                    line = status.line(now, zone, windows.busy),
                    failing = status.failing,
                )
            },
        )
        mutable.update { it.copy(usageWindows = ui) }
        // A window start may have read another account's banked resets.
        viewModelScope.launch(Dispatchers.IO) { accounts.showResetCredits() }
    }

    /** On: the next start is planned at once, and windows that are not running start now. */
    fun setUsageWindows(enabled: Boolean) = task {
        withContext(Dispatchers.IO) { graph.usageWindows.setEnabled(enabled) }
        if (enabled) mutable.update { it.copy(infoMessage = "Mike will start each account's 5-hour window when the last one ends.") }
    }

    /**
     * Start every window that is not running, now, rather than at the next
     * alarm. Through the service, as an alarm would: the start outlives this
     * screen.
     */
    fun startUsageWindows() = task {
        val app = getApplication<Application>()
        androidx.core.content.ContextCompat.startForegroundService(app, android.content.Intent(app, UsageWindowService::class.java))
    }

    /**
     * Keep a quota reading under the account it belongs to, for the widget.
     * The vault on disk names the live account, not the UI state: during a
     * switch the new account's quota arrives before the UI has caught up.
     */
    private fun recordUsage(limits: List<UsageLimit>, resetCredits: dev.androidagent.core.ResetCredits? = null) {
        if (limits.isEmpty() && resetCredits == null) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val vault = graph.accounts.state()
                val live = vault.activeId ?: return@runCatching
                graph.usageBook.record(live, limits, vault.accounts.map { it.id }, resetCredits)
                accounts.showResetCredits()
                if (mutable.value.usageOverview.isNotEmpty()) {
                    withContext(Dispatchers.Main) { readOverview() }
                }
                dev.androidagent.app.widget.UsageWidget.refresh(getApplication())
                if (limits.isNotEmpty()) graph.usageWindows.rearm()
            }
        }
    }

    /** Each saved account's banked resets, from the book, for the usage panel and the account list. */
    fun refreshAccount() = accounts.refreshAccount()

    /**
     * Re-read the grants that are changed in system Settings rather than in a
     * permission dialog, plus the accessibility switch. Nothing here is
     * observable, so the app has to look again every time it comes back.
     */
    fun refreshPermissions() {
        val app = getApplication<Application>()
        val notifications = android.os.Build.VERSION.SDK_INT < 33 ||
            androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val microphone = androidx.core.content.ContextCompat.checkSelfPermission(app, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        val permissions = DevicePermissions(
            overlay = runCatching { android.provider.Settings.canDrawOverlays(app) }.getOrDefault(false),
            notifications = notifications,
            installUnknownApps = runCatching { updateManager.canRequestPackageInstalls() }.getOrDefault(false),
            microphone = microphone,
        )
        // The accessibility switch is only observed when the service binds, so a
        // switch that was turned on but never started would otherwise stay stale
        // exactly in the restricted-settings case the UI warns about.
        val a11y = runCatching { dev.androidagent.a11y.A11yAvailability.status(app) }.getOrNull()
        mutable.update { state ->
            state.copy(permissions = permissions, a11yStatus = a11y ?: state.a11yStatus)
        }
    }
    /**
     * Re-read the rules and the two permissions they depend on.
     *
     * Both permissions are changed in system Settings and neither is
     * observable, so this runs on every resume beside [refreshPermissions] —
     * a rule that quietly stopped working because notification access was
     * revoked is exactly the state this screen exists to show.
     */
    fun refreshAutomations() {
        val host = graph.automationHost
        val rules = runCatching { graph.automations.all() }.getOrDefault(emptyList())
        val supported = runCatching { host.supportedTriggers() }.getOrDefault(emptySet())
        val overview = runCatching {
            dev.androidagent.core.AutomationOverview.of(
                rules = rules,
                history = graph.automationJournal,
                supported = supported,
                now = java.time.ZonedDateTime.now(),
                appLabel = ::appLabel,
                supportedDeviceStates = host.supportedDeviceStates(),
                lastOutcome = host::lastOutcome,
            )
        }.getOrDefault(dev.androidagent.core.AutomationOverview.EMPTY)
        mutable.update { state ->
            state.copy(
                automations = dev.androidagent.app.ui.AutomationsStatus(
                    overview = overview,
                    notificationAccess = runCatching {
                        dev.androidagent.automations.AutomationNotificationListener.isEnabled(getApplication())
                    }.getOrDefault(false),
                    exactAlarms = runCatching { host.canFireOnTime() }.getOrDefault(true),
                    troubles = host.troubles(),
                ),
            )
        }
    }

    /**
     * "com.whatsapp" as the user knows it. Null when the app is not installed,
     * which is worth showing as the bare package rather than hiding: a rule
     * watching an app that is gone is a rule that will never fire.
     */
    private fun appLabel(packageName: String): String? = runCatching {
        val packages = getApplication<Application>().packageManager
        packages.getApplicationLabel(packages.getApplicationInfo(packageName, 0)).toString()
    }.getOrNull()

    /** Turn a rule on or off, then re-arm: the alarm set may have changed. */
    fun setRuleEnabled(id: String, enabled: Boolean) {
        val name = AutomationSummaries.chipName(id)
        val word = if (enabled) "on" else "off"
        val failure = try {
            if (graph.automations.setEnabled(id, enabled) == null) "it no longer exists." else null
        } catch (error: Exception) { error.message?.takeIf { it.isNotBlank() } ?: "it could not be saved." }
        val trouble = rearmRules()
        // The switch shows a change that worked; only what did not work needs words.
        val said = if (failure != null) "Could not turn $word \"$name\": $failure" else trouble.takeIf { enabled }
        if (said != null) mutable.update { it.copy(infoMessage = said) }
        refreshAutomations()
    }

    /** Re-arms the rules' alarm. Returns what keeps rules from running now, or null. */
    private fun rearmRules(): String? = graph.automationHost.run { rearm(); troubles().firstOrNull() }

    /** Delete a rule for good, then re-arm: it may have been the next one due. */
    fun deleteRule(id: String) {
        val removed = runCatching { graph.automations.delete(id) }.getOrDefault(false)
        rearmRules()
        val name = dev.androidagent.core.AutomationSummaries.chipName(id)
        mutable.update {
            it.copy(infoMessage = if (removed) "Deleted \"" + name + "\"" else "Could not delete \"" + name + "\"")
        }
        refreshAutomations()
    }

    /** The rule's editable values, for the edit form. Empty when it is gone or unreadable. */
    fun ruleEditFields(id: String): List<AutomationEditField> =
        runCatching { graph.automations.get(id)?.let(AutomationEditor::fields) }.getOrNull().orEmpty()

    /**
     * Save the edit form.
     *
     * The form's values become the same `changes` the agent's `mode:"update"`
     * takes, and go through the same merge and validation, so the screen cannot
     * save what the tool would refuse. Returns null on success, or the reason
     * in words for the form to show; nothing is written when it fails.
     */
    fun saveRuleEdits(id: String, values: Map<String, String>): String? {
        val rule = graph.automations.get(id) ?: return "This rule no longer exists."
        val changes = AutomationEditor.changes(rule, values)
        if (changes.isEmpty()) return null
        return try {
            graph.automations.update(id, changes)
            val trouble = rearmRules()
            mutable.update { it.copy(infoMessage = "Saved \"" + AutomationSummaries.chipName(id) + "\"" + trouble?.let { line -> ". $line" }.orEmpty()) }
            refreshAutomations()
            null
        } catch (invalid: AutomationFormatException) {
            invalid.message
        } catch (failure: Exception) {
            failure.message ?: "The rule could not be saved."
        }
    }

    /**
     * Fire a rule now. Naming it supplies its trigger; its conditions, cooldown
     * and daily limit still apply, so this may decide not to run — which is why
     * the list is re-read rather than assumed.
     */
    fun runRule(id: String) {
        val name = AutomationSummaries.chipName(id)
        mutable.update { it.copy(infoMessage = "Running \"" + name + "\"") }
        graph.automationHost.runNow(id) { result ->
            viewModelScope.launch {
                mutable.update { it.copy(infoMessage = result) }
                refreshAutomations()
            }
        }
    }

    /** Codex's model list. Claude's comes from [loadClaudeModels]. */
    private suspend fun loadModels() {
        mutable.update { it.copy(isLoadingModels = true) }
        try {
            val catalog = graph.engine.modelCatalog()
            engines = engines.update(EngineKind.CODEX) { it.withCatalog(catalog) }
            if (catalog.isNotEmpty()) persistChoice(EngineKind.CODEX)
            project()
        }
        finally { mutable.update { it.copy(isLoadingModels = false) } }
    }
    /**
     * The skills and commands of the open chat's own engine. They are kept
     * only if that chat is still open on that engine when they arrive, so a
     * quick switch between Codex and Claude never shows the other one's list.
     */
    fun reloadSkills() { viewModelScope.launch { runCatching { loadSlashCatalog() } } }

    private suspend fun loadSlashCatalog(sessionId: String? = current.value, forceReload: Boolean = true) {
        val id = sessionId ?: return
        mutable.update { it.copy(isLoadingSkills = true, skillsFailed = false) }
        var failed = true
        try {
            val workspace = graph.sessions.workspace(id)
            val kind = graph.sessions.getSession(id)?.engine
            val skills = graph.engine.skillCatalog(workspace, forceReload = forceReload)
            val commands = try {
                graph.engine.commandCatalog(workspace, forceReload = forceReload).also { failed = false }
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
            if (current.value == id && graph.sessions.getSession(id)?.engine == kind) {
                mutable.update { it.copy(availableSkills = skills, availableCommands = commands) }
            }
        } catch (cancelled: CancellationException) {
            failed = false
            throw cancelled
        } finally {
            // Another chat may be open by now: its own load says how that went.
            mutable.update { it.copy(isLoadingSkills = false, skillsFailed = failed && current.value == id) }
        }
    }
    /**
     * Pick a model for the open chat's next message. The list holds both
     * engines' models, so picking one of the other engine also moves the chat
     * to that engine. While the chat runs, the running turn keeps its model:
     * a pick of the same engine is saved for the next message at once, and
     * one of the other engine moves the chat when it is free.
     */
    fun model(value: String) = task {
        val state = mutable.value
        val id = current.value ?: return@task
        val kind = ChatEngines.engineOfModel(state.modelCatalog, value, state.selectedEngine)
        check(id !in state.compacting) { "Wait for compaction to finish before changing its model." }
        val session = graph.sessions.getSession(id) ?: return@task
        if (kind != session.engine) checkEngineAllowed(id, session, kind)
        engines = engines.update(kind) { it.select(value) }
        persistChoice(kind)
        if (graph.coordinator.phaseOf(id) != null) pickedDuringRun += id
        // A turn of the other engine, queued or about to move the chat, would leave it
        // there: picking back the chat's own engine must then wait and move it back.
        val movedAway = id in nextPicks ||
            graph.queue.turns.value.any { it.sessionId == id && it.engine != null && it.engine != kind }
        if (kind == session.engine && !movedAway) {
            nextPicks.remove(id)
            graph.sessions.setModelChoice(id, value, engines.of(kind).effort)
        } else {
            nextPicks[id] = NextPick(kind, value, engines.of(kind).effort)
            project()
            applyNextPick(id)
        }
        project()
    }
    fun reasoningEffort(value: String?) = task {
        val state = mutable.value
        val id = current.value ?: return@task
        val kind = state.selectedEngine
        val choice = ModelChoice(state.modelCatalog.filter { it.engine == kind }, state.selectedModel,
            state.selectedReasoningEffort).selectEffort(value)
        engines = engines.update(kind) { it.copy(model = choice.model, effort = choice.effort) }
        persistChoice(kind)
        if (graph.coordinator.phaseOf(id) != null) pickedDuringRun += id
        val pick = nextPicks[id]
        if (pick != null && pick.engine == kind) nextPicks[id] = pick.copy(model = choice.model ?: pick.model, effort = choice.effort)
        else graph.sessions.setModelChoice(id, choice.model, choice.effort)
        project()
    }
    /** The long context window on or off for every chat, from its next turn. */
    /** The open chat's permission level; the next chat the user starts begins with it too. */
    fun fullAccess(enabled: Boolean) {
        val chat = current.value ?: return
        graph.permissions.choose(chat, if (enabled) PermissionLevel.FULL else PermissionLevel.ASK)
        project()
    }
    fun longContext(enabled: Boolean) {
        graph.longContext = enabled
        mutable.update { it.copy(longContext = enabled) }
    }
    private fun persistChoice(kind: EngineKind) = settings.persistChoice(kind, engines)
    fun discover() = task {
        mutable.update { it.copy(isDiscoveringAdb = true) }
        try {
            val values = graph.adb.discover()
            mutable.update {
                it.copy(
                    discoveredEndpoints = values,
                    infoMessage = if (values.isEmpty()) graph.adb.status.value.message else null,
                )
            }
        }
        finally { mutable.update { it.copy(isDiscoveringAdb = false) } }
    }
    /**
     * Pair and then connect without asking for a second port. The transport
     * finds the connect port from the services this phone advertises; the
     * manual [connect] path stays for networks where discovery is blocked.
     */
    fun pair(code: String, port: String) = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run before changing the connection." }
        pairAndConnect(code.trim(), parsePort(port))
    }

    /**
     * Read the pairing code off the system dialog instead of asking the user to
     * carry it back: the dialog wipes the code the moment it closes, which is
     * why typing it meant splitting the screen.
     */
    fun capturePairing() = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run before changing the connection." }
        pairFromDialog(timeoutMs = 120_000L)
    }

    private suspend fun pairFromDialog(timeoutMs: Long) {
        if (!dev.androidagent.a11y.PairingWatcher.available) {
            mutable.update {
                it.copy(infoMessage = "Turn on Screen control to read the code automatically, or type it below.")
            }
            return
        }
        mutable.update {
            it.copy(infoMessage = "Tap \"Pair device with pairing code\" — the code is read from the dialog.", errorMessage = null)
        }
        val details = dev.androidagent.a11y.PairingWatcher.await(timeoutMs = timeoutMs)
        if (details == null) {
            mutable.update { it.copy(infoMessage = "No pairing dialog was found. Type the code below instead.") }
            return
        }
        pairAndConnect(details.code, details.port)
    }

    private suspend fun pairAndConnect(code: String, port: Int) {
        mutable.update { it.copy(isPairing = true, pairingError = null, pairedNotConnected = false, errorMessage = null) }
        try {
            val connected = graph.adb.pairAndConnect(port, code) { progress ->
                mutable.update { it.copy(infoMessage = progress) }
            }
            mutable.update { it.copy(infoMessage = "Connected on port $connected.") }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutable.update { it.copy(pairingError = failure.message ?: "Pairing failed", pairedNotConnected = failure is dev.androidagent.adb.PairedNotConnectedException) }
            throw failure
        } finally {
            mutable.update { it.copy(isPairing = false) }
            discover()
        }
    }
    /**
     * Switch Wireless debugging on without leaving Mike. Returns false when
     * Mike cannot (it has never connected over ADB, which is when it gets the
     * permission), and the caller opens the Settings screen instead. The
     * service loop connects as soon as the switch is on.
     */
    fun turnOnWireless(): Boolean {
        if (!graph.adb.switchWirelessDebuggingOn()) return false
        mutable.update { it.copy(infoMessage = "Turning on Wireless debugging…", errorMessage = null) }
        task {
            delay(WIRELESS_SWITCH_CHECK_MS)
            // Android turns it straight back off without Wi-Fi, and on a
            // network it has not seen asks first with a dialog of its own.
            if (graph.adb.status.value.wirelessDebugging == false) {
                mutable.update {
                    it.copy(infoMessage = "Wireless debugging is still off. It needs Wi-Fi, and on a new network Android asks you to allow it first.")
                }
            }
        }
        return true
    }
    fun connect(port: String) = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run before changing the connection." }
        mutable.update { it.copy(isConnecting = true) }
        try { graph.adb.connect(parsePort(port)); mutable.update { it.copy(infoMessage = "Connected to this phone.") } }
        finally { mutable.update { it.copy(isConnecting = false) } }
    }
    fun disconnect() = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run before disconnecting." }
        graph.adb.disconnect()
    }
    fun forgetPairing() = task {
        check(!graph.coordinator.state.value.active) { "Stop the current run before removing this pairing." }
        graph.adb.forgetPairing()
        mutable.update { it.copy(infoMessage = "Pairing removed. Pair again to connect.") }
    }
    /**
     * [deleteAfter] is a temporary file the copy came from, such as a camera
     * shot, and [name] replaces the name the source gives (a shot's is a UUID).
     */
    fun addAttachment(uri: Uri, deleteAfter: File? = null, name: String? = null) = task {
        try {
            val id = mutable.value.activeSessionId ?: return@task
            importFiles(id, listOf(uri), name)
        } finally {
            deleteAfter?.delete()
        }
    }

    fun addAttachments(id: String, uris: List<Uri>) {
        task { importFiles(id, uris) }
    }

    private val imports = Mutex()

    private suspend fun importFiles(id: String, uris: List<Uri>, givenName: String? = null) {
        if (uris.isEmpty()) return
        fun pending(delta: Int) = mutable.update {
            val left = (it.importing[id] ?: 0) + delta
            it.copy(importing = if (left > 0) it.importing + (id to left) else it.importing - id)
        }
        var remaining = uris.size
        pending(remaining)
        try {
            imports.withLock {
                val failed = importEach(uris, copy = { copyAttachment(id, it, givenName) },
                    receive = { item -> mutable.update { it.receiveFiles(id, listOf(item)) } },
                    finished = {
                        remaining--
                        pending(-1)
                    })
                if (failed.isNotEmpty()) {
                    error("Could not attach item(s) ${failed.joinToString()} of ${uris.size}. Please select them again.")
                }
            }
        } finally {
            if (remaining > 0) pending(-remaining)
        }
    }

    private suspend fun copyAttachment(id: String, uri: Uri, givenName: String?) = withContext(Dispatchers.IO) {
        val resolver = getApplication<Application>().contentResolver
        val type = optionalMetadata { resolver.getType(uri) } ?: "application/octet-stream"
        val name = givenName ?: optionalMetadata {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        } ?: android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(type)?.let { "attachment.$it" } ?: "attachment"
        val safeName = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(100).ifBlank { "attachment" }
        val target = File(File(graph.sessions.workspace(id), "attachments").apply { mkdirs() }, "${UUID.randomUUID()}-$safeName")
        try {
            resolver.openInputStream(uri)?.use { input ->
                target.outputStream().use { output -> streamAttachment(input, output) }
            } ?: kotlin.error("Could not open this file.")
            PendingAttachment(UUID.randomUUID().toString(), name, target.absolutePath, type, target.length())
        } catch (error: Exception) {
            target.delete()
            throw error
        }
    }
    fun removeAttachment(id: String) { mutable.update { it.copy(attachments = it.attachments.filterNot { item -> item.id == id }) } }
    fun listFiles() = task {
        mutable.update { it.copy(isLoadingWorkspace = true, workspaceError = null) }
        try {
            val root = current.value?.let { graph.sessions.workspace(it) } ?: return@task
            // Files only, and not inside hidden folders such as .agents or
            // .codex: those are Codex's own state, not something to open.
            val files = withContext(Dispatchers.IO) {
                root.walkTopDown()
                    .onEnter { it == root || !it.name.startsWith(".") }
                    .filter { it.isFile }
                    .take(500)
                    .map { WorkspaceFileItem(it.relativeTo(root).invariantSeparatorsPath, it.length(), it.lastModified()) }
                    .toList()
            }
            mutable.update { it.copy(workspaceFiles = files) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutable.update { it.copy(workspaceError = failure.message ?: "Could not read this chat's files.") }
        } finally { mutable.update { it.copy(isLoadingWorkspace = false) } }
    }
    fun resolveWorkspaceFile(item: WorkspaceFileItem): File {
        val root = graph.sessions.workspace(current.value ?: kotlin.error("No chat selected")).canonicalFile
        val file = File(root, item.path).canonicalFile
        require(file.toPath().startsWith(root.toPath())) { "File is outside this session." }
        return file
    }
    fun error(message: String) { mutable.update { it.copy(errorMessage = message) } }
    fun checkForUpdates(manual: Boolean = true) = task { updates.checkForUpdates(manual) }
    fun downloadUpdate() = task { updates.downloadUpdate() }
    fun installUpdate() = updates.installUpdate()
    fun openInstallPermission() = updates.openInstallPermission()
    fun dismissUpdateBanner() = updates.dismissUpdateBanner()

    override fun onCleared() = voiceNotes.close()

    private fun parsePort(value: String): Int = value.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: kotlin.error("Enter a port from 1 to 65535.")
    private fun task(block: suspend () -> Unit): Job = viewModelScope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        // A failure with no message still names its kind, so "Copy" gives
        // something a bug report can use.
        catch (failure: Exception) { error(failure.message ?: "That didn't work (${failure::class.simpleName}).") }
    }
}

// A provider may allow reading the stream without supporting metadata queries.
internal fun optionalMetadata(read: () -> String?): String? = try {
    read()?.takeIf { it.isNotBlank() }
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (_: RuntimeException) {
    null
}

internal suspend fun <T, R> importEach(
    sources: List<T>, copy: suspend (T) -> R, receive: (R) -> Unit, finished: () -> Unit
): List<Int> {
    val failed = mutableListOf<Int>()
    for ((index, source) in sources.withIndex()) {
        currentCoroutineContext().ensureActive()
        val item = try {
            copy(source)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed.add(index + 1)
            finished()
            continue
        }
        receive(item)
        finished()
    }
    return failed
}

internal suspend fun streamAttachment(input: java.io.InputStream, output: java.io.OutputStream) {
    val buffer = ByteArray(64 * 1024)
    while (true) {
        currentCoroutineContext().ensureActive()
        val count = input.read(buffer)
        if (count < 0) break
        output.write(buffer, 0, count)
    }
}

/** How long opening a chat waits for its messages before it shows a loading card instead. */
private const val OPEN_AT_ONCE_MS = 150L
/** How long the files of a new chat wait for it to be on screen. */
private const val OPEN_WAIT_MS = 5_000L
/** What copyAttachment puts before the name of a stored file. */
private val STORED_NAME = Regex("^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}-")
/** A sent bubble waits for its stored message while its chat runs, and 2 s after. */
private const val SENT_CHECK_MS = 250L

/** How long a message given to a paired computer keeps its bubble while the computer's own copy is on the way. */
private const val PC_MESSAGE_MS = 10_000L
private const val SENT_IDLE_CHECKS = 8
private const val CLAUDE_SIGN_IN = "Sign in to Claude"

/** Long enough for Mike to reach Developer options, including turning them on. */
private const val WIRELESS_SETUP_TIMEOUT_MS = 300_000L
private const val WIRELESS_SWITCH_CHECK_MS = 5_000L

// The user approved this in the app before the run starts, so the prompt says
// so rather than asking Mike to ask again, which would end the turn and let
// the pairing reader time out.
private const val WIRELESS_SETUP_PROMPT =
    "Set up wireless debugging on this phone so you can run commands, move files and install apps. " +
        "I already approved turning on Developer options and Wireless debugging for this.\n" +
        "1. Open Settings > Developer options. If Developer options is hidden, open About phone and tap " +
        "Build number seven times. If the phone asks for a PIN, stop and tell me.\n" +
        "2. Turn on Wireless debugging and accept Android's confirmation.\n" +
        "3. Open Wireless debugging and tap \"Pair device with pairing code\". Leave that dialog open: " +
        "Hey Mike reads the code from it and pairs by itself. Never read the code aloud or type it anywhere.\n" +
        "4. Wait until the dialog closes, then go back to Hey Mike and tell me in one sentence whether it worked. " +
        "Change no other setting."
