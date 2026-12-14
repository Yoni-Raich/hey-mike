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
import dev.androidagent.remote.RemoteComputer
import dev.androidagent.remote.RemoteSetup
import dev.androidagent.remote.RemoteStore
import dev.androidagent.remote.ClaudeHistorySync
import dev.androidagent.remote.ClaudeReaderException
import dev.androidagent.remote.ClaudeDesktopUnknownException
import dev.androidagent.runtime.ClaudeInstallPhase
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID
import dev.androidagent.uilogic.ChatEngines
import dev.androidagent.uilogic.EngineChoices
import dev.androidagent.uilogic.ModelChoice
import dev.androidagent.uilogic.PcChats
import dev.androidagent.uilogic.folderName
import dev.androidagent.uilogic.compactedNote

class AgentViewModel(application: Application) : AndroidViewModel(application) {
    val graph = (application as AgentApplication).graph
    val updateManager = AppUpdateManager(application)
    private val preferences = application.getSharedPreferences("ui", 0)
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
    )
    private val computerCatalogs = mutableMapOf<Pair<String, EngineKind>, ComputerEngineCatalog>()
    private var antigravityRefresh: Job? = null
    private var antigravityRefreshComputer: String? = null
    private val antigravityUsage = mutableMapOf<String, AccountUsage>()
    private val antigravityUsageRefreshAt = mutableMapOf<String, Long>()
    private val antigravityUsageJobs = mutableMapOf<String, Job>()
    private var engines = EngineChoices()
        .update(EngineKind.CODEX) { ModelChoice(model = preferences.getString(KEY_MODEL, null), effort = preferences.getString(KEY_EFFORT, null)) }
        .update(EngineKind.CLAUDE) { ModelChoice(model = preferences.getString(KEY_CLAUDE_MODEL, null), effort = preferences.getString(KEY_CLAUDE_EFFORT, null)) }
    private val mutable = MutableStateFlow(
        AgentUiState(
            selectedModel = engines.of(EngineKind.CODEX).model,
            selectedReasoningEffort = engines.of(EngineKind.CODEX).effort,
            longContext = graph.longContext,
            onboarding = readOnboarding(),
            defaultEngine = ChatEngines.parse(preferences.getString(KEY_DEFAULT_ENGINE, null)),
            pins = preferences.getStringSet(KEY_PINS, null).orEmpty().toSet(),
        )
    )
    val ui: StateFlow<AgentUiState> = mutable.asStateFlow()
    private val usageByThread = mutableMapOf<String, TokenUsage>()
    private var setupJob: Job? = null
    private var pcThreadsRefreshJob: Job? = null
    private var purgedUnstarted = false
    private var previousChat: String? = null
    private val pcSyncLocks = mutableMapOf<String, Mutex>()
    private val pcImportLocks = mutableMapOf<String, Mutex>()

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
        viewModelScope.launch { refreshSavedAccounts() }
        viewModelScope.launch { graph.usageWindows.state.collect(::showUsageWindows) }
        viewModelScope.launch {
            graph.sessions.sessions.collect { list ->
                mutable.update { it.copy(sessions = list) }
                project()
                if (current.value == null || list.none { it.id == current.value }) {
                    val saved = preferences.getString("session", null)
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
            preferences.edit().putString("session", id).apply()
            // The skills and commands of the chat just left belong to its engine, not to this one.
            mutable.update { it.copy(activeSessionId = id, messages = emptyList(), attachments = emptyList(), isDrawerOpen = false, isLoadingMessages = true, availableSkills = emptyList(), availableCommands = emptyList()) }
            updateTitle()
            project()
            refreshModels()
            try {
                val savedDraft = graph.sessions.composerDraft(id)
                mutable.update {
                    if (id in it.composerSeeds) it else it.copy(composerSeeds = it.composerSeeds + (id to savedDraft.orEmpty()))
                }
                // Reading a saved history can touch disk. Keep the loading card
                // responsive, and do not hold the history behind skill discovery.
                val messages = withContext(Dispatchers.IO) { graph.sessions.messages(id) }
                coroutineScope {
                    launch {
                        // Codex lists its skills through its own runtime; Claude's list comes from its CLI.
                        if (ChatEngines.of(mutable.value.sessions, id) == EngineKind.CLAUDE ||
                            graph.runtime.status.value.phase in setOf(RuntimePhase.READY, RuntimePhase.RUNNING)) {
                            runCatching { loadSlashCatalog(id) }
                        }
                    }
                    messages.collect { items -> mutable.update { it.copy(messages = items, isLoadingMessages = false) } }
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
            combine(graph.coordinator.sessionStates, current, graph.computerTasks.state, graph.sessionAgents.tasks, graph.sessions.sessions) { states, id, computers, agents, chats ->
                val cards = agents.map { ChildAgentItem.from(it, computers, chats) } +
                    computers.tasks.values.map { ChildAgentItem.from(it, computers) }
                Triple(states, id, cards)
            }.collect { (states, id, cards) ->
                val own = id?.let(graph.coordinator::sourceState) ?: RunState()
                val shown = if (!own.active && id != null) graph.computerTasks.sourceState(id, states) else own
                mutable.update { it.copy(runState = shown, runs = states.filterValues { run -> run.active }, childAgents = cards) }
            }
        }
        viewModelScope.launch { graph.agentOpenRequests.filterNotNull().collect { id ->
            select(id)
            graph.agentOpenRequests.value = null
        } }
        viewModelScope.launch { current.collect { graph.openChat.value = it } }
        viewModelScope.launch { graph.queue.turns.collect { turns -> mutable.update { it.copy(queuedTurns = turns) } } }
        viewModelScope.launch { graph.queue.paused.collect { paused -> mutable.update { it.copy(queuePaused = paused) } } }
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
                    mutable.update { it.copy(accountStatus = event.status, infoMessage = if (event.status.signedIn) "Signed in. You can start chatting." else null) }
                    if (event.status.signedIn) { rememberAccount(event.status); loadModels(); runCatching { graph.engine.refreshUsage() } }
                }
                is EngineEvent.UsageChanged -> {
                    usageChanged(EngineKind.CODEX, event)
                    if (event.limits != null || event.resetCredits != null) recordUsage(event.limits.orEmpty(), event.resetCredits)
                }
                EngineEvent.SkillsChanged -> runCatching { loadSlashCatalog(forceReload = false) }
                is EngineEvent.Failure -> if (!graph.coordinator.anyActive) error(event.message)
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
                runCatching { graph.engine.account() }.getOrNull()?.let { status -> mutable.update { it.copy(accountStatus = status) } }
                refreshSavedAccounts()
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
        val blank = id != null && mutable.value.messages.isEmpty() && graph.sessions.getSession(id)?.let(::isBlank) == true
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
        if (isBlank(session) && session.engine != kind && graph.computers.binding(id) == null) useEngine(kind)
    }

    /** Nobody wrote in it and no engine holds a thread for it, in use or parked. */
    private fun isBlank(session: ChatSession): Boolean =
        !session.hasMessages && session.engineThreadId == null && session.parked.isEmpty() && session.parentSessionId == null

    private fun rememberDefaultEngine(kind: EngineKind) {
        if (!kind.capabilities.supportsDefaultEngine) return
        preferences.edit().putString(KEY_DEFAULT_ENGINE, kind.name).apply()
        mutable.update { it.copy(defaultEngine = kind) }
    }

    /**
     * The engines the chat [id] can run on, where it runs: the one it is on,
     * Codex, and Claude where it is set up. For a chat on this phone that is
     * the downloaded Claude Code and its sign-in; for a chat on a computer it
     * is that computer's own Claude Code, signed in there.
     */
    private fun enginesFor(id: String?, running: EngineKind, state: AgentUiState): Set<EngineKind> = buildSet {
        add(running)
        add(EngineKind.CODEX)
        val computer = id?.let(graph.computers::binding)?.computerId
        val claude = if (computer == null) state.claude.ready else state.computerClaude[computer]?.ready == true
        if (computer != null && computerCatalogs[computer to EngineKind.ANTIGRAVITY]?.notInstalled != true) add(EngineKind.ANTIGRAVITY)
        if (claude) add(EngineKind.CLAUDE)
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
        check(!(graph.voice.state.value.active && graph.voiceConversation.sessionId.value == id)) { "End voice before changing the model." }
        // A chat nobody wrote in yet may be pointed at an engine that is still
        // being set up, as onboarding does; its first message then says what is missing.
        val computer = graph.computers.binding(id)?.let { graph.computers.computer(it.computerId) }
        if (kind.capabilities.requiresComputer) {
            check(computer != null) { "${kind.label} runs only in a computer project chat." }
            check(kind in enginesFor(id, session.engine, mutable.value)) { "Install agy on ${computer.label} and sign in." }
            return
        }
        check(kind in enginesFor(id, session.engine, mutable.value) || (isBlank(session) && computer == null)) {
            if (computer != null) "Set up Claude on ${computer.label} from Computers."
            else "Set up ${kind.label} in Settings first."
        }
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
        if (!isBlank(session) || id in mutable.value.pcChatLoading) return@runCatching
        if (graph.coordinator.phaseOf(id) != null) return@runCatching
        if (graph.voiceConversation.sessionId.value == id && graph.voice.state.value.active) return@runCatching
        graph.queue.cancelSession(id)
        withContext(Dispatchers.IO) { graph.computers.unbind(id) }
        graph.sessions.deleteSession(id)
    }

    /** Save a new or edited computer, then connect to it straight away. */
    fun saveComputer(draft: ComputerDraft) = task {
        val host = draft.host.trim()
        val vpnHost = draft.vpnHost.trim().takeIf { it.isNotEmpty() && it != host }
        val user = draft.user.trim()
        check(host.isNotEmpty() || vpnHost != null) { "Enter the computer's home network or VPN address." }
        check(user.isNotEmpty()) { "Enter the Windows user name." }
        val port = draft.port.trim().ifEmpty { "22" }.toIntOrNull()?.takeIf { it in 1..65535 }
            ?: kotlin.error("The port is a number from 1 to 65535.")
        val existing = draft.id?.let(graph.computers::computer)
        check(existing != null || draft.password.isNotEmpty()) { "Enter the password." }
        val base = existing ?: RemoteComputer(id = RemoteStore.newId(), label = host, host = host, user = user)
        val computer = base.copy(
            label = draft.label.trim().ifEmpty { host.ifEmpty { vpnHost.orEmpty() } }, host = host, vpnHost = vpnHost, port = port, user = user, access = draft.access,
        )
        val saved = withContext(Dispatchers.IO) {
            graph.computers.save(computer, draft.password.takeIf { it.isNotEmpty() }, makeDefault = draft.isDefault)
        }
        // The old connection used the old address, password or access.
        graph.remote.reload(saved.id)
        setUpComputer(saved.id)
    }

    fun connectComputer(id: String) = task { setUpComputer(id) }

    fun openComputers() = mutable.update { it.copy(isComputersOpen = true) }

    fun computerClaudeLogin(id: String) = graph.remote.claudeSignIn.start(id)
    fun computerClaudeCode(id: String, code: String) = graph.remote.claudeSignIn.submit(id, code)
    fun cancelComputerClaudeLogin(id: String) = task { graph.remote.claudeSignIn.cancel(id) }
    fun checkComputerClaude(id: String) = graph.remote.claudeSignIn.check(id)

    /** Connect to the computer, then pick the folder of a new project. */
    fun newProject(id: String) {
        mutable.update { it.copy(isComputersOpen = true) }
        if (graph.remote.setup.value[id] is RemoteSetup.Working) return
        connectComputer(id)
    }

    /**
     * List every computer's conversations again, connecting in the
     * background to one not tried yet in this app run. Quiet: a failure only
     * shows on the computer's own row.
     */
    fun refreshPcThreads() {
        if (pcThreadsRefreshJob?.isActive == true) return
        pcThreadsRefreshJob = viewModelScope.launch {
            coroutineScope {
                graph.computers.state.value.computers.forEach { computer ->
                    launch {
                        if (graph.remote.setup.value[computer.id] == null) graph.remote.connectQuietly(computer.id)
                        else graph.remote.refreshThreads(computer.id, force = false)
                    }
                }
            }
        }
    }

    /** Connect to a computer from the side panel, without opening the computers screen. */
    fun reconnectComputer(id: String) = task { graph.remote.reload(id); graph.remote.setUp(id, install = false) }

    /**
     * A native computer conversation may be held by another client. A Claude
     * one is answered by its history refresh, which reads the writer status
     * in the same round trip. Codex is quiet on failure: the send itself
     * then says what went wrong.
     */
    fun checkPcChatBusy(sessionId: String) {
        if (graph.coordinator.phaseOf(sessionId) != null) return
        if (isComputerClaude(sessionId)) { syncPcChat(sessionId); return }
        val binding = graph.computers.binding(sessionId)
        // The chat's Codex thread, also while it is parked during a turn on Claude.
        val thread = binding?.thread(EngineKind.CODEX)?.takeIf { sessionOf(sessionId)?.engine == EngineKind.CODEX }
        if (binding == null || thread == null || binding.imported(EngineKind.CODEX, thread) == false) {
            syncState(sessionId, busy = false, problem = null)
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
        current.value?.takeIf(::isComputerClaude)?.let(::syncPcChat)
    }

    private fun sessionOf(id: String) = graph.sessions.sessions.value.firstOrNull { it.id == id }

    /**
     * The Claude session a computer chat runs on, once it has one. Every
     * Claude thread of a chat bound to a computer lives on that computer:
     * imported ones, ones Mike started there, and ones from builds that did
     * not record the engine in the binding yet.
     */
    private fun computerClaudeThread(id: String): String? {
        if (graph.computers.binding(id) == null) return null
        return sessionOf(id)?.takeIf { it.engine == EngineKind.CLAUDE }?.engineThreadId
    }

    private fun isComputerClaude(id: String): Boolean = computerClaudeThread(id) != null

    fun syncPcChat(sessionId: String) = task { refreshClaudeHistory(sessionId) }

    /** What the last look at a computer chat found: held elsewhere or not, and what went wrong if anything. */
    private fun syncState(sessionId: String, busy: Boolean, problem: String?) = mutable.update {
        it.copy(
            pcBusyChats = if (busy) it.pcBusyChats + sessionId else it.pcBusyChats - sessionId,
            pcSyncProblems = if (problem == null) it.pcSyncProblems - sessionId else it.pcSyncProblems + (sessionId to problem),
        )
    }

    /** Why sending is held back in [sessionId], in words that name the real cause. */
    private fun pcBlockedReason(sessionId: String): String =
        mutable.value.pcSyncProblems[sessionId] ?: "Close this session in Claude on the computer before sending in Mike."

    private suspend fun refreshClaudeHistory(sessionId: String) {
        if (!isComputerClaude(sessionId) || graph.coordinator.phaseOf(sessionId) != null) return
        pcSyncLocks.getOrPut(sessionId) { Mutex() }.withLock {
            if (graph.coordinator.phaseOf(sessionId) != null) return@withLock
            var binding = graph.computers.binding(sessionId) ?: return@withLock
            val thread = computerClaudeThread(sessionId) ?: return@withLock
            // Park, never drop, the Codex thread this chat may have on the computer.
            binding.opened(EngineKind.CLAUDE, thread).takeIf { it != binding }?.let { bound ->
                binding = bound
                withContext(Dispatchers.IO) { graph.computers.bind(sessionId, bound) }
            }
            // A session brought in from the computer may have another writer, so
            // not knowing fails closed. A chat Mike started keeps working as it
            // did before it could be synced.
            val imported = binding.importedFromPc == true
            mutable.update { it.copy(pcSyncing = it.pcSyncing + sessionId) }
            try {
                val snapshot = try {
                    graph.remote.readClaudeSnapshot(binding.computerId, thread)
                } catch (failure: ClaudeReaderException) {
                    if (failure.missing && !imported) {
                        // Its first turn never reached Claude Code: nothing to read, nobody else to wait for.
                        syncState(sessionId, busy = false, problem = null)
                        return@withLock
                    }
                    if (!failure.history) throw failure
                    // The text cannot be shown, but Claude itself still has the whole session.
                    val busy = graph.remote.isClaudeThreadBusy(binding.computerId, thread)
                    syncState(sessionId, busy, "Earlier messages from the computer can't be shown here: ${failure.message}. Claude still has them.")
                    return@withLock
                }
                val busy = snapshot.busy
                val history = snapshot.messages
                if (graph.computers.binding(sessionId) != binding || graph.coordinator.phaseOf(sessionId) != null) return@withLock
                val local = withContext(Dispatchers.IO) { graph.sessions.messages(sessionId).first() }
                if (binding.importedFromPc != true) withContext(Dispatchers.IO) {
                    graph.remote.adoptLocalClaudeHistory(binding.computerId, thread, history, local)
                }
                val owned = withContext(Dispatchers.IO) { graph.remote.ownedClaudeMessages(binding.computerId, thread) }
                ClaudeHistorySync.additions(sessionId, binding.computerId, thread, history, local, owned).forEach {
                    if (graph.coordinator.phaseOf(sessionId) != null) return@withLock
                    graph.sessions.append(it)
                }
                syncState(sessionId, busy, problem = null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // Shown above the composer, where it stays until it is solved.
                syncState(sessionId, busy = imported, problem = "Mike couldn't check this session on the computer: ${failure.message}")
            } finally { mutable.update { it.copy(pcSyncing = it.pcSyncing - sessionId) } }
        }
    }

    fun openClaudeDesktop(sessionId: String) = task {
        check(graph.coordinator.phaseOf(sessionId) == null) { "Wait for this chat to finish before opening Desktop." }
        check(isComputerClaude(sessionId)) { "This chat is not a Claude session on a computer." }
        mutable.update { it.copy(pcDesktopOpening = it.pcDesktopOpening + sessionId) }
        try {
            refreshClaudeHistory(sessionId)
            check(graph.coordinator.phaseOf(sessionId) == null) { "Wait for this chat to finish before opening Desktop." }
            check(sessionId !in mutable.value.pcBusyChats) { pcBlockedReason(sessionId) }
            val binding = graph.computers.binding(sessionId) ?: kotlin.error("This chat no longer runs on a computer.")
            val thread = computerClaudeThread(sessionId) ?: kotlin.error("Send a message first to create the Claude session.")
            try {
                graph.remote.openClaudeDesktop(binding.computerId, thread)
            } catch (unknown: ClaudeDesktopUnknownException) {
                // It may be open there now. Sending waits for a check that
                // finds nobody else writing; the handoff is not tried again on its own.
                syncState(sessionId, busy = true, problem = unknown.message)
                return@task
            }
            mutable.update { it.copy(pcBusyChats = it.pcBusyChats + sessionId, infoMessage = "Opening the same session in Claude Desktop. Close it there, then refresh here to continue in Mike.") }
        } finally { mutable.update { it.copy(pcDesktopOpening = it.pcDesktopOpening - sessionId) } }
    }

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
            if (engine == EngineKind.CLAUDE) refreshClaudeHistory(it.key)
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
            graph.sessions.rename(session.id, thread.title.ifBlank { folderName(thread.cwd) })
            current.value = session.id
            try {
                if (engine == EngineKind.CLAUDE) {
                    refreshClaudeHistory(session.id)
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

    fun setDefaultComputer(id: String) = task { withContext(Dispatchers.IO) { graph.computers.setDefault(id) } }

    private suspend fun setUpComputer(id: String) {
        val result = graph.remote.setUp(id)
        // The user may have closed the sheet while it connected.
        if (result is RemoteSetup.Ready && mutable.value.isComputersOpen) {
            browseFolder(id, graph.computers.computer(id)?.lastFolder.orEmpty())
        }
    }

    /** Remove a computer and the chats that run on it. Nothing on the computer changes. */
    fun removeComputer(id: String) = task {
        val chats = graph.computers.state.value.bindings.filterValues { it.computerId == id }.keys
        check(chats.none { graph.coordinator.phaseOf(it) != null }) { "Stop the chat running on this computer first." }
        graph.desktopChatSync.forgetComputer(id)
        graph.remote.disconnect(id)
        chats.forEach { chat -> graph.queue.cancelSession(chat); graph.limitRecovery.forget(chat); graph.sessions.deleteSession(chat) }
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

    fun browseFolder(id: String, path: String) = task { listFolder(id, path) }

    private suspend fun listFolder(id: String, path: String) {
        mutable.update { state ->
            val previous = state.folderBrowser?.takeIf { it.computerId == id }
            state.copy(folderBrowser = FolderBrowserState(id, previous?.listing, loading = true))
        }
        val listing = runCatching { graph.remote.listFolders(id, path) }
        mutable.update { state ->
            val browser = state.folderBrowser?.takeIf { it.computerId == id } ?: return@update state
            state.copy(
                folderBrowser = listing.fold(
                    { browser.copy(listing = it, loading = false, error = null) },
                    { browser.copy(loading = false, error = it.message ?: "Could not list that folder.") },
                ),
            )
        }
    }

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

    // First launch and consent live in the same "ui" preferences as the model
    // choice: on this phone only, never sent anywhere.
    private fun readOnboarding() = OnboardingProgress(
        welcomed = preferences.getBoolean(KEY_WELCOMED, false),
        consentVersion = preferences.getInt(KEY_CONSENT_VERSION, 0).takeIf { it > 0 },
        consentAt = preferences.getLong(KEY_CONSENT_AT, 0L).takeIf { it > 0L },
        finished = preferences.getBoolean(KEY_ONBOARDED, false),
    )

    private fun saveOnboarding(change: (OnboardingProgress) -> OnboardingProgress) {
        val next = change(mutable.value.onboarding)
        preferences.edit()
            .putBoolean(KEY_WELCOMED, next.welcomed)
            .putInt(KEY_CONSENT_VERSION, next.consentVersion ?: 0)
            .putLong(KEY_CONSENT_AT, next.consentAt ?: 0L)
            .putBoolean(KEY_ONBOARDED, next.finished)
            .apply()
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
        graph.coordinator.stop(id)
        if (id == graph.voiceConversation.sessionId.value) stopVoice()
    }
    /**
     * Another app shared [text] and/or [uris] to Mike: open a new chat with
     * the text in the composer and the files attached. Nothing is sent: the
     * user says what to do with it.
     */
    fun receiveShare(text: String?, uris: List<Uri>) = task {
        val open = current.value
        val blank = open != null && mutable.value.messages.isEmpty() && graph.sessions.getSession(open)?.let(::isBlank) == true
        val id = if (blank) open!! else graph.sessions.createSession(mutable.value.defaultEngine).id.also(graph.permissions::startChat)
        current.value = id
        mutable.update {
            it.copy(isSettingsOpen = false, isDrawerOpen = false, isWorkspaceOpen = false, isComputersOpen = false, isAutomationsOpen = false)
        }
        if (!text.isNullOrBlank()) {
            mutable.update {
                it.copy(
                    composerSeeds = it.composerSeeds + (id to text),
                    composerDraftVersions = it.composerDraftVersions + (id to ((it.composerDraftVersions[id] ?: 0L) + 1L)),
                )
            }
            draftWrites.trySend(id to text)
        }
        uris.take(MAX_SHARED_FILES).forEach { uri -> copyAttachment(uri, null) }
    }

    fun composerDraftChanged(id: String, text: String) {
        mutable.update { it.copy(composerSeeds = it.composerSeeds + (id to text)) }
        draftWrites.trySend(id to text)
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
        preferences.edit().putStringSet(KEY_PINS, pins).apply()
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
        task { graph.queue.cancelSession(id); graph.limitRecovery.forget(id); graph.sessions.deleteSession(id) }
    }
    fun send(text: String, attachments: List<PendingAttachment>) {
        val id = current.value ?: return
        if (id in mutable.value.compacting) { error("Wait for compaction to finish before sending a message."); return }
        // A subagent's existing gate is also answerable in its source chat.
        if (attachments.isEmpty()) {
            if (answerRunGate(id, text)) return
        }
        if (id in mutable.value.pcSyncing || id in mutable.value.pcDesktopOpening) {
            error("Wait for the computer history or Desktop handoff to finish before sending.")
            return
        }
        if (graph.voice.state.value.active && id == graph.voiceConversation.sessionId.value) {
            if (attachments.isNotEmpty()) { error("End voice before sending attachments."); return }
            task { graph.voiceConversation.type(text) }
            return
        }
        val draft = draftTurn(id, text, attachments) ?: run { restoreDraft(id, text); return }
        task {
            if (!computerChatFree(draft)) return@task
            // A model of the other engine picked during the last run moves the chat now.
            try { applyNextPick(id) } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { restoreDraft(id, text); throw failure }
            val turn = prepareTurn(draft) ?: return@task
            graph.queue.submit(turn)
            mutable.update { if (it.activeSessionId == id) it.copy(attachments = emptyList(), errorMessage = null) else it }
        }
    }

    /**
     * Queue [text] in the open chat as a turn of its own, after the one that
     * runs now: it never joins that run. It keeps the model, level and engine
     * picked now, and its attachments. A Stop pressed while it is prepared
     * holds it, as Stop holds the rest of the queue.
     */
    fun enqueue(text: String, attachments: List<PendingAttachment>) {
        val id = current.value ?: return
        val seenPauses = graph.queue.pauses
        val blocked = when {
            id in mutable.value.compacting -> "Wait for compaction to finish before queuing a message."
            id in mutable.value.pcSyncing || id in mutable.value.pcDesktopOpening ->
                "Wait for the computer history or Desktop handoff to finish before queuing."
            graph.voice.state.value.active && id == graph.voiceConversation.sessionId.value -> "End voice before queuing a message."
            else -> null
        }
        if (blocked != null) { restoreDraft(id, text); error(blocked); return }
        val draft = draftTurn(id, text, attachments) ?: run { restoreDraft(id, text); return }
        task {
            if (!computerChatFree(draft)) return@task
            val turn = prepareTurn(draft) ?: run { restoreDraft(id, text); return@task }
            try {
                graph.queue.enqueue(turn, seenPauses)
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
        val skill: AgentSkill?,
        val engine: EngineKind,
        val model: String?,
        val effort: String?,
        val planMode: Boolean,
    )

    /** The open chat's next turn from [text], with the model picked for the next message; null, with the reason shown, when it cannot go. */
    private fun draftTurn(id: String, text: String, attachments: List<PendingAttachment>): TurnDraft? {
        val paths = attachments.mapNotNull { it.path?.let(::File) }
        val images = attachments.filter { it.mimeType?.startsWith("image/") == true }.mapNotNull { it.path?.let(::File) }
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
        val choice = ModelChoice(catalog = snapshot.modelCatalog.filter { it.engine == kind },
            model = snapshot.selectedModel, effort = snapshot.selectedReasoningEffort)
        val model = choice.modelFor(snapshot.planMode)
        if (snapshot.planMode && model == null) { error("Choose a model before using plan mode."); return null }
        return TurnDraft(
            sessionId = id, text = text, onComputer = graph.computers.binding(id) != null, images = images,
            otherFiles = paths.filter { it !in images },
            otherNames = attachments.filter { it.path != null && it.mimeType?.startsWith("image/") != true }.map { it.name },
            skill = invokedSkill, engine = kind, model = model,
            effort = snapshot.selectedReasoningEffort ?: choice.turnEffort, planMode = snapshot.planMode,
        )
    }

    /** False, with the words back in the composer, while the computer's Claude conversation is held elsewhere. */
    private suspend fun computerChatFree(draft: TurnDraft): Boolean {
        val id = draft.sessionId
        if (draft.engine != EngineKind.CLAUDE || !isComputerClaude(id) || graph.coordinator.phaseOf(id) != null) return true
        refreshClaudeHistory(id)
        if (id !in mutable.value.pcBusyChats) return true
        // Nothing was sent; the words go back where they were typed.
        restoreDraft(id, draft.text)
        kotlin.error(pcBlockedReason(id))
    }

    /**
     * The turn for [draft]. Pictures travel inside the turn. Any other file has
     * to be on the machine the agent runs on, so a computer chat copies it there
     * first and names where it landed. A failed copy gives null and keeps the
     * attachments, so the user can try again.
     */
    private suspend fun prepareTurn(draft: TurnDraft): QueuedTurn? {
        val id = draft.sessionId
        val where = if (draft.onComputer && draft.otherFiles.isNotEmpty()) {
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
        val prompt = if (where.isEmpty()) draft.text else {
            val place = if (draft.onComputer) "Attached files on this computer" else "Attached files in this session"
            draft.text + "\n\n$place:\n" + where.joinToString("\n")
        }
        mutable.update { it.copy(infoMessage = null) }
        return QueuedTurn(sessionId = id, prompt = prompt, imagePaths = draft.images.map { it.absolutePath },
            model = draft.model, effort = draft.effort, skill = draft.skill, planMode = draft.planMode, engine = draft.engine)
    }
    fun cancelQueued(id: String) = task { graph.queue.cancel(id) }
    fun resumeQueue() = task { graph.queue.resume() }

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

    fun stop() {
        graph.queue.pause()
        // End voice while an assistant press is still setting up cancels it.
        if (!graph.voice.state.value.active && assistantVoiceJob?.isActive == true) {
            assistantVoiceJob?.cancel()
        }
        if (graph.voice.state.value.active && (!mutable.value.voiceBrowsing || current.value == graph.voiceConversation.sessionId.value)) {
            // User Stop covers the voice source's children too. Ending only
            // the microphone through toggleVoice keeps its separate meaning.
            (graph.voiceConversation.sessionId.value ?: current.value)?.let(graph.coordinator::stop)
            stopVoice()
        } else current.value?.let(graph.coordinator::stop)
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
        if (answerRunGate(id, text)) return
        // The source can be idle while its subagent works. A new instruction
        // needs a source turn (to inspect/cancel it), not a missing coordinator.
        if (graph.coordinator.phaseOf(id) == null) send(text, emptyList())
        else graph.coordinator.steer(id, text)
    }
    fun toggleVoice() {
        if (graph.voice.state.value.active) stopVoice() else startVoice()
    }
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
                    // Voice is Codex's, so a chat made for it starts there.
                    current.value = graph.sessions.createSession(EngineKind.CODEX).id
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
                graph.runtime.prepare(); graph.engine.connect()
                val account = graph.engine.account()
                mutable.update { it.copy(accountStatus = account) }
                rememberAccount(account)
                loadModels()
                loadSlashCatalog()
                runCatching { graph.engine.refreshUsage() }
            } finally { mutable.update { it.copy(isPreparingRuntime = false) } }
        }
    }
    fun login() = task {
        val status = graph.engine.login()
        mutable.update { it.copy(accountStatus = status, isSettingsOpen = true, errorMessage = null) }
    }
    fun logout() = task {
        check(!graph.coordinator.state.value.active && !graph.voice.state.value.active) { "Stop the current run or voice conversation before signing out." }
        graph.engine.logout()
        // Signing out ends this sign-in for good, so it leaves the saved list;
        // the other saved accounts stay one tap away.
        withContext(Dispatchers.IO) { graph.accounts.state().activeId?.let(graph.accounts::remove) }
        refreshSavedAccounts()
        engines = engines.withLimits(EngineKind.CODEX, emptyList())
        mutable.update { it.copy(accountStatus = AccountStatus(false, "Sign in to Codex")) }
        project()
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
                computerCatalogs[key] = ComputerEngineCatalog(models = listed, notInstalled = false, refreshedAtNanos = System.nanoTime())
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: dev.androidagent.remote.AntigravityNotInstalledException) {
                computerCatalogs[key] = ComputerEngineCatalog(models = emptyList(), notInstalled = true, refreshedAtNanos = System.nanoTime())
                missing.message
            } catch (failure: Exception) {
                computerCatalogs.remove(key)
                failure.message ?: "Could not list Antigravity models."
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

    private val accountChange get() = graph.accountChange

    /**
     * Sign in to one more account. The live one is saved and taken off
     * Codex first, so the device-code sign-in lands in an empty slot instead
     * of replacing it.
     */
    fun addAccount() = changeAccount("adding an account") {
        withContext(Dispatchers.IO) { graph.accounts.detach() }
        val status = graph.engine.login()
        mutable.update { it.copy(accountStatus = status, isSettingsOpen = true) }
    }

    /**
     * Make a saved account the live one. Only Codex's credentials file is
     * swapped: every chat, its thread and its history stay as they are and
     * resume under this account on the next turn. The quota shown is read
     * again, because quota is the one thing that belongs to the account.
     */
    fun switchAccount(id: String) {
        if (mutable.value.savedAccounts.activeId == id && mutable.value.accountStatus?.signedIn == true) return
        changeAccount("switching account") { activate(id) }
    }

    private suspend fun activate(id: String) {
        val target = withContext(Dispatchers.IO) { graph.accounts.activate(id) }
        val account = graph.engine.account()
        mutable.update { it.copy(accountStatus = account, infoMessage = "Switched to ${target.label}. Your chats are unchanged.") }
        runCatching { graph.engine.refreshUsage() }
        runCatching { loadModels() }
    }

    fun removeAccount(id: String) = task {
        check(mutable.value.savedAccounts.activeId != id) { "Switch to another account first, or log out of this one." }
        withContext(Dispatchers.IO) { graph.accounts.remove(id) }
        refreshSavedAccounts()
    }

    /**
     * Codex writes auth.json while it runs, so the swap happens with the
     * app-server stopped and nothing queued able to start it again.
     */
    private fun changeAccount(what: String, block: suspend () -> Unit) = task {
        check(!graph.coordinator.state.value.active && !graph.voice.state.value.active) { "Stop the current run or voice conversation before $what." }
        if (!accountChange.tryLock()) return@task
        val wasPaused = graph.queue.paused.value
        graph.queue.pause()
        engines = engines.withLimits(EngineKind.CODEX, emptyList())
        mutable.update { it.copy(isSwitchingAccount = true, errorMessage = null) }
        project()
        try {
            // A usage-window start may have a sign-in lent; wait for it to come back.
            graph.accountFiles.withLock {
                graph.engine.close()
                block()
            }
        } finally {
            refreshSavedAccounts()
            mutable.update { it.copy(isSwitchingAccount = false) }
            accountChange.unlock()
            if (!wasPaused) graph.queue.resume()
        }
    }

    /** Keep the live sign-in in the saved list, under the email Codex reports. */
    private suspend fun rememberAccount(status: AccountStatus) {
        if (!status.signedIn) return
        runCatching { withContext(Dispatchers.IO) { graph.accounts.captureActive(status.label) } }
        refreshSavedAccounts()
    }

    private suspend fun refreshSavedAccounts() {
        val saved = runCatching { withContext(Dispatchers.IO) { graph.accounts.state() } }.getOrNull() ?: return
        val changed = saved != mutable.value.savedAccounts
        mutable.update { it.copy(savedAccounts = saved) }
        withContext(Dispatchers.IO) { showResetCredits() }
        // Which account is in use, and which are saved, is on the widget too.
        if (changed) {
            dev.androidagent.app.widget.UsageWidget.refresh(getApplication())
            withContext(Dispatchers.IO) { runCatching { graph.usageWindows.rearm() } }
        }
    }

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
        viewModelScope.launch(Dispatchers.IO) { showResetCredits() }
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
                showResetCredits()
                dev.androidagent.app.widget.UsageWidget.refresh(getApplication())
                if (limits.isNotEmpty()) graph.usageWindows.rearm()
            }
        }
    }

    /** Each saved account's banked resets, from the book, for the usage panel and the account list. */
    private fun showResetCredits() {
        val credits = runCatching { graph.usageBook.all() }.getOrDefault(emptyMap())
            .mapNotNull { (id, usage) -> usage.resetCredits?.let { id to it } }.toMap()
        mutable.update { if (it.resetCredits == credits) it else it.copy(resetCredits = credits) }
    }
    fun refreshAccount() = task {
        if (graph.runtime.status.value.phase !in setOf(RuntimePhase.READY, RuntimePhase.RUNNING)) return@task
        // A switch has Codex stopped on purpose; reading now would restart it mid-swap.
        if (accountChange.isLocked) return@task
        mutable.update { it.copy(isRefreshingAccount = true) }
        try {
            val account = graph.engine.account()
            mutable.update { it.copy(accountStatus = account) }
            rememberAccount(account)
            runCatching { graph.engine.refreshUsage() }
        } finally {
            mutable.update { it.copy(isRefreshingAccount = false) }
        }
    }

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
        runCatching { graph.automations.setEnabled(id, enabled) }
        runCatching { graph.automationHost.rearm() }
        refreshAutomations()
    }

    /** Delete a rule for good, then re-arm: it may have been the next one due. */
    fun deleteRule(id: String) {
        val removed = runCatching { graph.automations.delete(id) }.getOrDefault(false)
        runCatching { graph.automationHost.rearm() }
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
            runCatching { graph.automationHost.rearm() }
            mutable.update { it.copy(infoMessage = "Saved \"" + AutomationSummaries.chipName(id) + "\"") }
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
        runCatching { graph.automationHost.runNow(id) }
        val name = dev.androidagent.core.AutomationSummaries.chipName(id)
        mutable.update { it.copy(infoMessage = "Running \"" + name + "\"") }
        viewModelScope.launch {
            kotlinx.coroutines.delay(1_500)
            refreshAutomations()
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
    private suspend fun loadSlashCatalog(sessionId: String? = current.value, forceReload: Boolean = true) {
        val id = sessionId ?: return
        mutable.update { it.copy(isLoadingSkills = true) }
        try {
            val workspace = graph.sessions.workspace(id)
            val kind = graph.sessions.getSession(id)?.engine
            val skills = graph.engine.skillCatalog(workspace, forceReload = forceReload)
            val commands = try {
                graph.engine.commandCatalog(workspace, forceReload = forceReload)
            } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { emptyList() }
            if (current.value == id && graph.sessions.getSession(id)?.engine == kind) {
                mutable.update { it.copy(availableSkills = skills, availableCommands = commands) }
            }
        } finally {
            mutable.update { it.copy(isLoadingSkills = false) }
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
    /** Each engine's pick under its own keys; Codex keeps the keys the assistant panel reads. */
    private fun persistChoice(kind: EngineKind) {
        if (!kind.capabilities.supportsPersistedChoice) return
        val choice = engines.of(kind)
        val (modelKey, effortKey) = if (kind == EngineKind.CLAUDE) KEY_CLAUDE_MODEL to KEY_CLAUDE_EFFORT else KEY_MODEL to KEY_EFFORT
        preferences.edit().apply {
            if (choice.model.isNullOrBlank()) remove(modelKey) else putString(modelKey, choice.model)
            if (choice.effort.isNullOrBlank()) remove(effortKey) else putString(effortKey, choice.effort)
        }.apply()
    }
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
        mutable.update { it.copy(isPairing = true, pairingError = null, errorMessage = null) }
        try {
            val connected = graph.adb.pairAndConnect(port, code) { progress ->
                mutable.update { it.copy(infoMessage = progress) }
            }
            mutable.update { it.copy(infoMessage = "Connected on port $connected.") }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            mutable.update { it.copy(pairingError = failure.message ?: "Pairing failed") }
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
            copyAttachment(uri, name)
        } finally {
            deleteAfter?.delete()
        }
    }

    private suspend fun copyAttachment(uri: Uri, givenName: String?) {
        val id = current.value ?: return
        val resolver = getApplication<Application>().contentResolver
        val type = resolver.getType(uri) ?: "application/octet-stream"
        val name = givenName ?: resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "attachment"
        val safeName = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(100).ifBlank { "attachment" }
        val target = File(File(graph.sessions.workspace(id), "attachments").apply { mkdirs() }, "${UUID.randomUUID()}-$safeName")
        withContext(Dispatchers.IO) {
            try {
                resolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(8192); var total = 0L
                        while (true) { val count = input.read(buffer); if (count < 0) break; total += count; check(total <= 50L * 1024 * 1024) { "Attachments must be under 50 MB." }; output.write(buffer, 0, count) }
                    }
                } ?: kotlin.error("Could not open this file.")
            } catch (error: Exception) { target.delete(); throw error }
        }
        mutable.update { it.copy(attachments = it.attachments + PendingAttachment(UUID.randomUUID().toString(), name, target.absolutePath, type, target.length())) }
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
    fun checkForUpdates(manual: Boolean = true) = task {
        mutable.update { it.copy(updateStatus = UpdateStatus.Checking) }
        try {
            val info = updateManager.checkForUpdates()
            if (info.isUpdateAvailable) {
                val dismissedKey = preferences.getString("dismissed_update_key", null)
                    ?: preferences.getString("dismissed_update_tag", null)
                val isDismissed = dismissedKey == (info.commitSha ?: info.latestTag)
                mutable.update { it.copy(updateStatus = UpdateStatus.Available(info), updateInfo = info, isUpdateBannerVisible = !isDismissed) }
            } else {
                mutable.update { it.copy(updateStatus = UpdateStatus.UpToDate(info.latestVersionName), updateInfo = info) }
                if (manual) mutable.update { it.copy(infoMessage = "You have the latest version (${info.latestVersionName}).") }
            }
        } catch (e: Exception) {
            if (manual) {
                mutable.update { it.copy(updateStatus = UpdateStatus.Error(e.message ?: "Failed to check for updates")) }
                error(e.message ?: "Failed to check for updates.")
            } else {
                // Background check stays silent on rate limit or network absence
                mutable.update { it.copy(updateStatus = UpdateStatus.Idle) }
            }
        }
    }
    fun downloadUpdate() = task {
        val info = mutable.value.updateInfo ?: return@task
        mutable.update { it.copy(updateStatus = UpdateStatus.Downloading(0f, 0L, info.apkSize)) }
        try {
            val apk = updateManager.downloadUpdate(info) { progress, downloaded, total ->
                mutable.update { it.copy(updateStatus = UpdateStatus.Downloading(progress, downloaded, total)) }
            }
            mutable.update { it.copy(updateStatus = UpdateStatus.ReadyToInstall(apk, info)) }
        } catch (e: Exception) {
            mutable.update { it.copy(updateStatus = UpdateStatus.Error(e.message ?: "Failed to download update")) }
            error("Download failed: ${e.message}")
        }
    }
    fun installUpdate() {
        val status = mutable.value.updateStatus
        val apk = (status as? UpdateStatus.ReadyToInstall)?.apkFile ?: return
        val app = getApplication<Application>()
        try {
            if (!updateManager.canRequestPackageInstalls()) {
                val intent = updateManager.createPermissionIntent()
                app.startActivity(intent)
                return
            }
            val intent = updateManager.createInstallIntent(apk)
            app.startActivity(intent)
        } catch (e: Exception) {
            error("Could not start package installer: ${e.message}")
        }
    }
    fun openInstallPermission() {
        val app = getApplication<Application>()
        runCatching { app.startActivity(updateManager.createPermissionIntent()) }
            .onFailure { error("Could not open install settings: ${it.message}") }
    }
    fun dismissUpdateBanner() {
        val info = mutable.value.updateInfo
        if (info != null) {
            preferences.edit().putString("dismissed_update_key", info.commitSha ?: info.latestTag).apply()
        }
        mutable.update { it.copy(isUpdateBannerVisible = false) }
    }
    private fun parsePort(value: String): Int = value.trim().toIntOrNull()?.takeIf { it in 1..65535 } ?: kotlin.error("Enter a port from 1 to 65535.")
    private fun task(block: suspend () -> Unit): Job = viewModelScope.launch {
        try { block() } catch (cancelled: CancellationException) { throw cancelled }
        // A failure with no message still names its kind, so "Copy" gives
        // something a bug report can use.
        catch (failure: Exception) { error(failure.message ?: "That didn't work (${failure::class.simpleName}).") }
    }
}

/** A share of more files than this keeps the first ones. */
private const val MAX_SHARED_FILES = 10
private const val KEY_WELCOMED = "onboardingWelcomed"
private const val KEY_CONSENT_VERSION = "consentVersion"
private const val KEY_CONSENT_AT = "consentAt"
private const val KEY_ONBOARDED = "onboardingFinished"
private const val KEY_MODEL = "model"
private const val KEY_EFFORT = "reasoningEffort"
private const val KEY_CLAUDE_MODEL = "claudeModel"
private const val KEY_CLAUDE_EFFORT = "claudeReasoningEffort"
private const val KEY_DEFAULT_ENGINE = "defaultEngine"
private const val KEY_PINS = "pins"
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
