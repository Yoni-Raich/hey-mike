package dev.androidagent.remote

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineSwitch
import dev.androidagent.core.EngineTurn
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.RealtimeAudioChunk
import dev.androidagent.core.RealtimeTransport
import dev.androidagent.core.RealtimeVoiceEngine
import dev.androidagent.core.SessionStore
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.core.VoiceEvent
import dev.androidagent.core.VoiceLine
import dev.androidagent.core.VoiceProvider
import dev.androidagent.core.VoiceStart
import dev.androidagent.core.VoiceState
import dev.androidagent.core.threadIdOrNull
import dev.androidagent.engineclaude.ClaudeCodeEngine
import dev.androidagent.enginecodex.CodexEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The one engine the coordinator sees: the phone's Codex, a computer's, or
 * Claude on the phone.
 *
 * A chat bound to a computer (see [RemoteStore.bind]) opens its thread on
 * that computer's Codex; every later call about the thread goes to the same
 * place. Sign-in, models, usage and voice stay the phone's. Two app-servers
 * both number their requests from zero, so a computer's tool and approval
 * requests are tagged with the computer before the coordinator sees them.
 *
 * A chat whose [dev.androidagent.core.ChatSession.engine] is Claude opens on
 * [claude] instead, looked up through [sessions] every time the chat is
 * opened, because a chat can move between the engines from one turn to the
 * next. A thread stays with the engine that made it, so every later call
 * about that thread goes there. Claude's request ids are tagged the same way
 * as a computer's, so they can never meet a Codex id. The plain account calls
 * stay Codex's; [account] with a kind reaches Claude.
 *
 * A Claude chat bound to a computer runs on that computer's own Claude Code
 * ([RemoteHub.claude]), with the computer's own sign-in; the phone's Claude
 * is not involved, and need not be set up.
 *
 * Voice follows the thread too: realtime is started by the app-server that
 * owns the chat's thread, so a computer chat talks to the computer's Codex.
 * Its audio and events are that engine's until the next voice start. A
 * Claude thread has no voice of its own.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RoutingAgentEngine(
    /** The phone's Codex, or an engine that stands in for it. */
    private val local: AgentEngine,
    private val localVoice: RealtimeVoiceEngine,
    private val hub: RemoteHub,
    /** The phone's Claude, or null in a build without it. */
    private val claude: AgentEngine? = null,
    /** Where a chat's engine is read. Without it every phone chat is Codex. */
    private val sessions: SessionStore? = null,
    /** Gemini's own voice, or null in a build without it. It carries calls only: the work is the chat's engine's. */
    private val gemini: RealtimeVoiceEngine? = null,
) : AgentEngine, RealtimeVoiceEngine {

    constructor(local: CodexEngine, hub: RemoteHub, claude: AgentEngine? = null, sessions: SessionStore? = null, gemini: RealtimeVoiceEngine? = null) :
        this(local, local, hub, claude, sessions, gemini)

    private val voiceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    /** The engine running voice now, or the one that ran it last. */
    private val voiceEngine = MutableStateFlow(localVoice)
    /** Whether [gemini] carries the call. */
    @Volatile private var onGemini = false
    private val carrier: RealtimeVoiceEngine get() = gemini?.takeIf { onGemini } ?: voiceEngine.value
    override val voiceEvents: Flow<VoiceEvent> = voiceEngine.flatMapLatest { it.voiceEvents }
        // Always heard: it speaks from the moment it opens, before a switch to it could take hold.
        .let { codex -> if (gemini == null) codex else merge(codex, gemini.voiceEvents) }
    override val voiceState: StateFlow<VoiceState> = voiceEngine
        .flatMapLatest { it.voiceState }
        .stateIn(voiceScope, SharingStarted.Eagerly, localVoice.voiceState.value)

    override suspend fun startVoice(threadId: String, model: String?, transport: RealtimeTransport, offerSdp: String?, start: VoiceStart) {
        check(!isClaude(threadId) && !threadId.startsWith(AntigravityEngine.PREFIX)) { "Voice works only in Codex chats." }
        val owner = voiceOwner(threadId)
        onGemini = owner === gemini
        if (!onGemini) voiceEngine.value = owner
        owner.startVoice(threadId, model, transport, offerSdp, start)
    }

    private suspend fun voiceOwner(threadId: String): RealtimeVoiceEngine =
        gemini?.takeIf { threadId in geminiFronts } ?: computerOf(threadId)?.let { hub.engine(it) } ?: localVoice

    override suspend fun takesVoiceHistory(threadId: String, transport: RealtimeTransport): Boolean =
        voiceOwner(threadId).takesVoiceHistory(threadId, transport)

    /** Always the phone's own Codex: a call for a chat of another engine or computer needs only its voice. */
    override suspend fun openVoiceFront(cwd: String, instructions: String): String =
        localVoice.openVoiceFront(cwd, instructions).also { voiceFronts += it }

    /** The same on [provider]'s voice. Gemini's needs no Codex at all. */
    suspend fun openVoiceFront(provider: VoiceProvider, cwd: String, instructions: String): String =
        if (provider == VoiceProvider.CODEX) openVoiceFront(cwd, instructions)
        else checkNotNull(gemini) { "This build has no Gemini voice." }.openVoiceFront(cwd, instructions).also { geminiFronts += it }

    override suspend fun appendAudio(audio: RealtimeAudioChunk) = carrier.appendAudio(audio)
    override suspend fun appendText(text: String, role: String) =
        // Codex knows quoted text only as conversation text.
        carrier.let { it.appendText(text, if (role == VoiceLine.QUOTED && it !== gemini) VoiceLine.USER else role) }
    override suspend fun appendSpeech(text: String) = carrier.appendSpeech(text)
    override suspend fun stopVoice() = carrier.stopVoice()

    private val store get() = hub.store
    /** Remote thread -> computer. Rebuilt from the store after a restart. */
    private val threads = ConcurrentHashMap<String, String>()
    /** Threads that only carried a call. What Codex writes there is no chat's. */
    private val voiceFronts = ConcurrentHashMap.newKeySet<String>()
    private val geminiFronts = ConcurrentHashMap.newKeySet<String>()
    private val localCodexThreads = ConcurrentHashMap.newKeySet<String>()
    /** Threads Claude owns. Rebuilt from the chats after a restart. */
    private val claudeThreads = ConcurrentHashMap.newKeySet<String>()
    /** Claude thread -> computer, for the Claude threads that run on one. */
    private val claudeComputers = ConcurrentHashMap<String, String>()
    private val antigravityComputers = ConcurrentHashMap<String, String>()
    /** Events of the phone's and the computers' Codex only: sign-in and quota here are Codex's. */
    val codexEvents: Flow<EngineEvent> =
        merge(phoneEvents(local.events, EngineKind.CODEX), computerEvents(EngineKind.CODEX))

    private val computerOtherEvents: Flow<EngineEvent> =
        merge(computerEvents(EngineKind.CLAUDE), computerEvents(EngineKind.ANTIGRAVITY))

    private fun computerEvents(kind: EngineKind): Flow<EngineEvent> = hub.events.transform { remote ->
        if (remote.engine == kind) translate(remote).forEach { emit(it) }
    }

    private fun phoneEvents(source: Flow<EngineEvent>, kind: EngineKind): Flow<EngineEvent> = source.transform { event ->
        // A request still goes on: no run owns it, so it is refused rather than left open.
        if (event.threadIdOrNull()?.let(voiceFronts::contains) == true && event !is EngineEvent.ToolCall && event !is EngineEvent.Approval) return@transform
        val events = if (event is EngineEvent.Failure && event.threadId.isNullOrBlank()) {
            phoneThreadIds(kind).map { event.copy(threadId = it, turnId = null, uncertain = true) }
        } else listOf(event)
        events.forEach { emit(if (kind == EngineKind.CLAUDE) fromClaude(it) else it) }
    }

    override val events: Flow<EngineEvent> =
        claude?.let { merge(codexEvents, computerOtherEvents, phoneEvents(it.events, EngineKind.CLAUDE)) } ?: merge(codexEvents, computerOtherEvents)

    /** The computer binding of the chat whose folder is [workspace], or null for the phone. */
    fun bindingOf(workspace: File): RemoteBinding? = sessionIdOf(workspace)?.let(store::binding)

    /** The engine the chat whose folder is [workspace] runs on. */
    suspend fun engineOf(workspace: File): EngineKind =
        sessionIdOf(workspace)?.let { sessions?.getSession(it)?.engine } ?: EngineKind.CODEX

    override suspend fun connect() = local.connect()
    override suspend fun account(): AccountStatus = local.account()
    override suspend fun connect(kind: EngineKind) = if (kind == EngineKind.CLAUDE) claude().connect() else local.connect()
    override suspend fun account(kind: EngineKind): AccountStatus =
        if (kind == EngineKind.CLAUDE) claude().account() else local.account()

    /** A Claude chat on a computer needs that computer's Claude Code, not the phone's. */
    private suspend fun computerAntigravity(workspace: File) = hub.antigravity(checkNotNull(bindingOf(workspace)) { "Select a computer project for Antigravity." }.computerId)

    override suspend fun connect(kind: EngineKind, workspace: File) {
        if (kind == EngineKind.ANTIGRAVITY) return computerAntigravity(workspace).connect()
        val binding = bindingOf(workspace).takeIf { kind == EngineKind.CLAUDE } ?: return connect(kind)
        hub.claude(binding.computerId).connect()
    }

    override suspend fun account(kind: EngineKind, workspace: File): AccountStatus {
        if (kind == EngineKind.ANTIGRAVITY) return computerAntigravity(workspace).account()
        val binding = bindingOf(workspace).takeIf { kind == EngineKind.CLAUDE } ?: return account(kind)
        val status = hub.claude(binding.computerId).account()
        // The sign-in is the computer's own, so the way to fix it is there, not in Mike's Settings.
        check(status.signedIn) {
            "Claude Code on ${store.computer(binding.computerId)?.label ?: "the computer"} is not signed in. Run `claude` there and sign in, then send again."
        }
        return status
    }
    override suspend fun refreshUsage() = local.refreshUsage()
    override fun setLongContext(enabled: Boolean) {
        local.setLongContext(enabled)
        claude?.setLongContext(enabled)
        hub.setLongContext(enabled)
    }
    override suspend fun login(): AccountStatus = local.login()
    override suspend fun logout() = local.logout()
    override suspend fun models(): List<String> = local.models()
    override suspend fun modelCatalog(): List<AgentModel> = local.modelCatalog()

    override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> {
        if (engineOf(workspace) == EngineKind.ANTIGRAVITY) return emptyList()
        val binding = bindingOf(workspace)
        if (engineOf(workspace) == EngineKind.CLAUDE) {
            // A computer's Claude Code lists the skills it loaded; none are read from here.
            return if (binding == null) claude().skillCatalog(workspace, forceReload) else computerClaude(binding.computerId)?.skillCatalog(workspace, forceReload).orEmpty()
        }
        if (binding == null) return local.skillCatalog(workspace, forceReload)
        return hub.engine(binding.computerId).skillCatalogAt(binding.cwd, forceReload)
    }

    /** Only Claude Code has a list of its own commands; Codex's terminal commands are not exposed by its app-server. */
    override suspend fun commandCatalog(workspace: File, forceReload: Boolean): List<AgentCommand> {
        if (engineOf(workspace) != EngineKind.CLAUDE) return emptyList()
        val binding = bindingOf(workspace)
        return if (binding == null) claude().commandCatalog(workspace, forceReload)
        else computerClaude(binding.computerId)?.commandCatalog(workspace, forceReload).orEmpty()
    }

    /** The computer's Claude Code, or null when it cannot be reached: a list that is missing is not an error. */
    private suspend fun computerClaude(computerId: String): ClaudeCodeEngine? = runCatching { hub.claude(computerId) }.getOrNull()

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
        val sessionId = sessionIdOf(workspace)
        if (engineOf(workspace) == EngineKind.ANTIGRAVITY) {
            val binding = checkNotNull(bindingOf(workspace)) { "Select a computer project for Antigravity." }
            if (threadId != null) {
                check(antigravityComputers[threadId] == null || antigravityComputers[threadId] == binding.computerId) {
                    "This native Antigravity ID is already routed to another computer in Mike. Continue it on its original computer instead of using a copied ID."
                }
            }
            return hub.antigravity(binding.computerId).openAt(binding.cwd, threadId, tools, model).also { antigravityComputers[it] = binding.computerId }
        }
        if (engineOf(workspace) == EngineKind.CLAUDE) {
            val computer = sessionId?.let(store::binding)
            // Only the session the chat was opened from on the computer. One
            // Mike started there, also after an engine switch, is Mike's own.
            val imported = computer != null && threadId != null && computer.imported(EngineKind.CLAUDE, threadId) == true
            if (computer != null && threadId != null) {
                check(claudeComputers[threadId] == null || claudeComputers[threadId] == computer.computerId) { "This native Claude ID is already routed to another computer in Mike. Continue it on its original computer instead of using a copied ID." }
                val busy = try {
                    hub.isClaudeThreadBusy(computer.computerId, threadId)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    // A session brought in from the computer fails closed. A chat
                    // Mike started may have no transcript yet, or sit on a computer
                    // where the reader cannot run; it keeps working as it always did.
                    if (imported) throw failure
                    false
                }
                check(!busy) { "This session is open in Claude on the computer. Close it there and refresh its history before sending." }
            }
            val opened = if (computer == null) claude().openSession(workspace, threadId, model, tools)
            else hub.claude(computer.computerId).openSessionAt(computer.cwd, threadId, model, tools, requireExisting = imported)
            claudeThreads += opened
            if (computer != null) {
                claudeComputers[opened] = computer.computerId
                val bound = computer.opened(EngineKind.CLAUDE, opened)
                if (bound != computer) store.bind(sessionId!!, bound)
            }
            return opened
        }
        val binding = sessionId?.let(store::binding) ?: return local.openSession(workspace, threadId, model, tools).also { localCodexThreads += it }
        val engine = hub.engine(binding.computerId)
        // Only a thread the computer made can be resumed there, also one
        // parked while the chat ran on Claude.
        val resumable = binding.thread(EngineKind.CODEX)?.takeIf { it == threadId }
        // A thread the computer already has is continued or reported, never
        // silently swapped for an empty one.
        val opened = try {
            engine.openSessionAt(binding.cwd, resumable, model, tools, freshIfLost = resumable == null)
        } catch (error: IllegalStateException) {
            val remedy = if (resumable != null && binding.imported(EngineKind.CODEX, resumable) == true) {
                "Close it in Codex on the computer, or continue in a copy from the banner above the message box."
            } else if (error.message?.contains("active writer", ignoreCase = true) == true) {
                "An earlier Codex process still holds this chat. Reconnecting alone may not release it. The previous task may still be running."
            } else {
                "Reconnect this computer in Mike and try again."
            }
            throw IllegalStateException(
                "${error.message}. $remedy",
                error,
            )
        }
        threads[opened] = binding.computerId
        val bound = binding.opened(EngineKind.CODEX, opened)
        if (bound != binding) store.bind(sessionId, bound)
        return opened
    }

    /** On the computer the chat is bound to now, or on the phone. A thread that lived elsewhere is not found there. */
    override suspend fun forkSession(
        chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>,
    ): String? {
        val kind = engineOf(workspace)
        val sessionId = sessionIdOf(workspace)
        val binding = sessionId?.let(store::binding)
        val fork = when {
            kind == EngineKind.ANTIGRAVITY -> null
            kind == EngineKind.CLAUDE && binding == null -> claude().forkSession(chat, workspace, sourceThreadId, point, model, tools)
            kind == EngineKind.CLAUDE -> hub.claude(binding!!.computerId).forkSessionAt(binding.cwd, sourceThreadId, point, model, tools)
            binding == null -> local.forkSession(chat, workspace, sourceThreadId, point, model, tools)
            else -> hub.engine(binding.computerId).forkSessionAt(binding.cwd, sourceThreadId, point, model, tools)
        } ?: return null
        if (kind == EngineKind.CLAUDE) claudeThreads += fork else if (binding == null) localCodexThreads += fork
        if (binding != null) {
            (if (kind == EngineKind.CLAUDE) claudeComputers else threads)[fork] = binding.computerId
            store.bind(sessionId, binding.opened(kind, fork))
        }
        return fork
    }

    override suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> {
        val kind = engineOf(workspace)
        val computer = sessionIdOf(workspace)?.let(store::binding)?.computerId
        return when {
            kind == EngineKind.ANTIGRAVITY -> emptyList()
            kind == EngineKind.CLAUDE && computer == null -> claude().earlierTurns(workspace, threadId)
            kind == EngineKind.CLAUDE -> try {
                EngineTurn.of(hub.readClaudeSnapshot(computer!!, threadId).messages.map { EngineTurn.Said(it.id, it.role, it.text) })
            } catch (unread: ClaudeReaderException) {
                // Not there, or not readable: asking again changes nothing.
                if (unread.missing || unread.history) emptyList() else throw unread
            }
            computer == null -> local.earlierTurns(workspace, threadId)
            else -> hub.engine(computer).earlierTurns(workspace, threadId)
        }
    }

    override suspend fun turnPoint(threadId: String, turnId: String): String? = when {
        threadId.startsWith(AntigravityEngine.PREFIX) -> null
        isClaude(threadId) -> openClaude(threadId)?.turnPoint(threadId, turnId)
        else -> local.turnPoint(threadId, turnId)
    }

    override suspend fun retireThread(threadId: String) {
        if (threadId.startsWith(AntigravityEngine.PREFIX)) return
        if (isClaude(threadId)) openClaude(threadId)?.retireThread(threadId) else if (computerOf(threadId) == null) local.retireThread(threadId)
    }

    /**
     * The Claude that has [threadId] open, or null. Asked after a turn, which
     * may have ended because its computer was disconnected: nothing is
     * connected again for it.
     */
    private fun openClaude(threadId: String): AgentEngine? = claudeComputerOf(threadId).let { if (it == null) claude else hub.openClaude(it) }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String =
        route(threadId).startTurn(threadId, prompt, images)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String =
        route(threadId).startTurn(threadId, prompt, images, reasoningEffort)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
    ): String = route(threadId).startTurn(threadId, prompt, images, reasoningEffort, skill)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, adbStatus: AdbStatus,
    ): String = route(threadId).startTurn(threadId, prompt, images, reasoningEffort, skill, adbStatus)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities,
    ): String = route(threadId).startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?,
    ): String = route(threadId).startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?, recording: File?,
    ): String = route(threadId).startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel, recording)

    /** Only Codex has a model that listens; which one is asked of the Codex the chat runs on. */
    override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?): Boolean {
        if (kind != EngineKind.CODEX) return false
        val engine = bindingOf(workspace)?.let { hub.engine(it.computerId) } ?: local
        return engine.hears(kind, workspace, threadId, model, recording)
    }

    override suspend fun compact(threadId: String) = engineFor(threadId).compact(threadId)
    override suspend fun renameThread(threadId: String, title: String) {
        engineFor(threadId).renameThread(threadId, title)
        if (!isClaude(threadId)) computerOf(threadId)?.let { hub.threadRenamed(it, threadId, title) }
    }
    override suspend fun threadName(threadId: String): String? {
        val name = engineFor(threadId).threadName(threadId)
        if (name != null && !isClaude(threadId)) computerOf(threadId)?.let { hub.threadRenamed(it, threadId, name) }
        return name
    }
    override suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean = engineFor(threadId).seedHistory(threadId, turns)
    override suspend fun steer(threadId: String, turnId: String, prompt: String) = engineFor(threadId).steer(threadId, turnId, prompt)
    override suspend fun interrupt(threadId: String, turnId: String) = engineFor(threadId).interrupt(threadId, turnId)

    override suspend fun answerTool(requestId: String, result: ToolResult) {
        untag(requestId, AGY_TAG)?.let { (computer, raw) -> return hub.antigravity(computer).answerTool(raw, result) }
        untagClaude(requestId)?.let { return claude().answerTool(it, result) }
        untag(requestId, CLAUDE_REMOTE_TAG)?.let { (computer, raw) -> return hub.claude(computer).answerTool(raw, result) }
        val (computer, raw) = untag(requestId) ?: return local.answerTool(requestId, result)
        hub.engine(computer).answerTool(raw, result)
    }

    override suspend fun answerApproval(requestId: String, allow: Boolean) {
        untag(requestId, AGY_TAG)?.let { (computer, raw) -> return hub.antigravity(computer).answerApproval(raw, allow) }
        untagClaude(requestId)?.let { return claude().answerApproval(it, allow) }
        untag(requestId, CLAUDE_REMOTE_TAG)?.let { (computer, raw) -> return hub.claude(computer).answerApproval(raw, allow) }
        val (computer, raw) = untag(requestId) ?: return local.answerApproval(requestId, allow)
        hub.engine(computer).answerApproval(raw, allow)
    }

    override suspend fun close() {
        runCatching { hub.closeAll() }
        claude?.let { runCatching { it.close() } }
        local.close()
    }

    private fun claude(): AgentEngine = claude ?: error("Claude is not available in this build.")

    private suspend fun route(threadId: String): AgentEngine = engineFor(threadId)

    private suspend fun engineFor(threadId: String): AgentEngine {
        if (threadId.startsWith(AntigravityEngine.PREFIX)) {
            val computer = antigravityComputers[threadId] ?: sessions?.sessions?.value
                ?.firstOrNull { EngineSwitch.engineOf(it, threadId) == EngineKind.ANTIGRAVITY }?.let { store.binding(it.id)?.computerId }
                ?.also { antigravityComputers[threadId] = it }
            return hub.antigravity(checkNotNull(computer) { "The computer for this Antigravity chat is missing." })
        }
        if (isClaude(threadId)) return claudeFor(threadId)
        return computerOf(threadId)?.let { hub.engine(it) } ?: local
    }

    private suspend fun claudeFor(threadId: String): AgentEngine =
        claudeComputerOf(threadId)?.let { hub.claude(it) } ?: claude()

    /** The computer a Claude thread runs on: remembered when opened, else read from the chat that holds it. */
    private fun claudeComputerOf(threadId: String): String? =
        claudeComputers[threadId]
            ?: sessions?.sessions?.value?.firstOrNull { EngineSwitch.engineOf(it, threadId) == EngineKind.CLAUDE }
                ?.let { store.binding(it.id)?.computerId }
                ?.also { claudeComputers[threadId] = it }

    /**
     * Claude threads are remembered when opened; after a restart the chat that
     * stored one names it, whether the chat runs on Claude now or has moved
     * to Codex and keeps the Claude thread for later.
     */
    private fun isClaude(threadId: String): Boolean {
        if (threadId in claudeThreads) return true
        val owned = sessions?.sessions?.value?.any { EngineSwitch.engineOf(it, threadId) == EngineKind.CLAUDE } == true
        if (owned) claudeThreads += threadId
        return owned
    }

    private fun computerOf(threadId: String): String? =
        threads[threadId] ?: store.bindingForThread(threadId)?.second?.computerId?.also { threads[threadId] = it }

    private fun fromClaude(event: EngineEvent): EngineEvent = when (event) {
        is EngineEvent.ToolCall -> event.copy(requestId = CLAUDE_TAG + event.requestId)
        is EngineEvent.Approval -> event.copy(requestId = CLAUDE_TAG + event.requestId)
        is EngineEvent.ApprovalResolved -> event.copy(requestId = CLAUDE_TAG + event.requestId)
        else -> event
    }

    private fun phoneThreadIds(kind: EngineKind): Set<String> {
        val ids = if (kind == EngineKind.CODEX) localCodexThreads.toMutableSet()
            else claudeThreads.filter { claudeComputerOf(it) == null }.toMutableSet()
        sessions?.sessions?.value?.filter { store.binding(it.id) == null }?.forEach { chat ->
            if (chat.engine == kind) chat.engineThreadId?.let(ids::add)
            chat.parked[kind]?.threadId?.let(ids::add)
        }
        return ids
    }

    /** A server failure belongs to every thread on that server, regardless of which chat sent last. */
    private fun computerThreadIds(computer: String, kind: EngineKind): Set<String> {
        val known = when (kind) {
            EngineKind.CLAUDE -> claudeComputers
            EngineKind.ANTIGRAVITY -> antigravityComputers
            EngineKind.CODEX -> threads
        }
        val ids = known.entries.filter { it.value == computer }.map { it.key }.toMutableSet()
        if (kind == EngineKind.CODEX) {
            ids += store.state.value.bindings.values.filter { it.computerId == computer }
                .mapNotNull { it.thread(EngineKind.CODEX) }.filterNot(::isClaude)
        }
        sessions?.sessions?.value?.filter { store.binding(it.id)?.computerId == computer }?.forEach { chat ->
            if (chat.engine == kind) chat.engineThreadId?.let(ids::add)
            chat.parked[kind]?.threadId?.let(ids::add)
        }
        return ids
    }

    private fun translate(remote: RemoteEvent): List<EngineEvent> {
        val computer = remote.computerId
        // Two engines on one computer each number their own requests.
        val prefix = when (remote.engine) {
            EngineKind.CLAUDE -> CLAUDE_REMOTE_TAG
            EngineKind.ANTIGRAVITY -> AGY_TAG
            EngineKind.CODEX -> TAG
        }
        val event = remote.event
        if (event is EngineEvent.Activity && event.connectionStatus && event.threadId == null) {
            return computerThreadIds(computer, remote.engine).map { event.copy(threadId = it) }
        }
        if (event is EngineEvent.Failure && event.threadId.isNullOrBlank()) {
            // Passing this unscoped would end unrelated phone and computer runs.
            // Dropping it would leave children waiting forever after their server died.
            return computerThreadIds(computer, remote.engine).map { event.copy(threadId = it, turnId = null, uncertain = true) }
        }
        val translated = when (event) {
            is EngineEvent.ToolCall -> event.copy(requestId = tag(computer, event.requestId, prefix))
            is EngineEvent.Approval -> event.copy(requestId = tag(computer, event.requestId, prefix))
            is EngineEvent.ApprovalResolved -> event.copy(requestId = tag(computer, event.requestId, prefix))
            // The computer's own sign-in and quota are not the phone's.
            is EngineEvent.AccountChanged -> null
            is EngineEvent.UsageChanged -> event.takeIf { it.threadId != null }
            is EngineEvent.ItemActivity -> event.copy(remote = true)
            else -> event
        }
        return listOfNotNull(translated)
    }

    companion object {
        private const val AGY_TAG = "remote-agy|"
        private const val TAG = "remote|"
        private const val CLAUDE_TAG = "claude|"
        private const val CLAUDE_REMOTE_TAG = "remote-claude|"

        internal fun tag(computerId: String, requestId: String, prefix: String = TAG) = "$prefix$computerId|$requestId"

        internal fun untag(requestId: String, prefix: String = TAG): Pair<String, String>? {
            if (!requestId.startsWith(prefix)) return null
            val parts = requestId.removePrefix(prefix).split('|', limit = 2)
            return if (parts.size == 2 && parts[0].isNotBlank()) parts[0] to parts[1] else null
        }

        internal fun untagClaude(requestId: String): String? =
            requestId.takeIf { it.startsWith(CLAUDE_TAG) }?.removePrefix(CLAUDE_TAG)?.takeIf { it.isNotEmpty() }

        /** Chat folders are `<sessions>/<chat id>/workspace`. */
        internal fun sessionIdOf(workspace: File): String? =
            workspace.takeIf { it.name == "workspace" }?.parentFile?.name
    }
}
