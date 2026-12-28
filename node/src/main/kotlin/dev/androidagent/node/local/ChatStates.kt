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


package dev.androidagent.node.local

import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineCapabilities
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitStop
import dev.androidagent.core.QueueHold
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RunState
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.capabilities
import dev.androidagent.node.ApprovalCard
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CommandView
import dev.androidagent.node.ComposerBlock
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Consent
import dev.androidagent.node.Draft
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileRef
import dev.androidagent.node.HelperView
import dev.androidagent.node.LimitView
import dev.androidagent.node.MemorySummary
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.NodeState
import dev.androidagent.node.PairedNode
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.SkillView
import dev.androidagent.node.TokenUsageView
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.transformWhile
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.io.File

/** The commands every chat lists before its engine's own, as the spec names them; `/new` and `/model` are the UI's (ruling 26). */
internal val BUILT_IN_COMMANDS = listOf(
    CommandView("compact", "Compact the chat's history", builtIn = true),
    CommandView("plan", "Turn plan mode on or off", builtIn = true),
    CommandView("rename", "Rename the chat", argumentHint = "<name>", builtIn = true),
    CommandView("status", "Write the engine, model and usage into the chat", builtIn = true),
    CommandView("limits", "Show the usage limits", builtIn = true),
    CommandView("new", "Start a new chat", builtIn = true),
    CommandView("model", "Pick the model", builtIn = true),
)

/**
 * What a UI sees: `NodeState` and each chat's `ChatState`, projected from the store, the runs,
 * the queue and what each group of intents keeps (rulings 21 and 22; task 7's rules).
 *
 * - **Facts.** One coroutine turns the sources (the store's chats and meta, the runs and their
 *   outcomes, the queue and its holds, and the groups' flows) into each chat's [ChatFacts].
 *   Each approval card is built once, when the node first sees it, so its `waitingSince` stays.
 *   `statusSince` is when the chat entered the status it shows (its own, with whether a helper
 *   waits), kept in memory; a chat first seen after start-up starts at its last result's time, or
 *   its last activity.
 * - **The list.** `NodeState.chats` is task 7's [ChatListProjector] over those facts, and a chat's
 *   `summary` is the very entry of that list.
 * - **A chat.** [chat] is built when collected and shared while collected; an unknown chat gives
 *   one `ChatState(gone = true)` and ends, and so does a chat deleted while collected. A chat the
 *   store has before its facts are built reads `loading`.
 * - **Phase.** `NodeState.phase` is STARTING until the first `NodeState` is built after start-up,
 *   then READY; FAILED with a `problem` when start-up failed.
 *
 * State: [cards], [since] and [shared] are guarded by [lock]; the markers that tell [caughtUp] what each
 * step was built from are written by the one coroutine of that step and are volatile.
 */
internal class ChatStates(private val core: NodeCore) {
    private val platform = core.platform
    private val lock = Any()
    /** Each approval card by its request id, built when first seen. */
    private val cards = HashMap<String, ApprovalCard>()
    /** Each chat's shown status, and since when. */
    private val since = HashMap<String, Pair<Pair<ChatStatus, Boolean>, Long>>()
    private val shared = HashMap<String, Shared>()

    /** The sources of the facts, in the order [Sources] reads them. */
    private val sources: List<StateFlow<*>> = listOf(
        platform.sessions.sessions, platform.meta.meta, core.runs.sessionStates, core.runs.outcomes, core.queue.turns, core.queue.holds,
        core.chatIntents.missingFolders, core.submitIntents.staged, core.runIntents.compacting, core.runIntents.previews,
        core.pickLimitIntents.stops, core.engineIntents.engines, core.engineIntents.capabilities, core.helperTasks,
    )

    /** The facts of every chat, with the global queue order and the source values they were built from. */
    class Built(val facts: Map<String, ChatFacts>, val turns: List<QueuedTurn>, val from: List<Any?>?)

    private val built = MutableStateFlow(Built(emptyMap(), emptyList(), null))

    @Volatile
    private var projectorSaw: Map<String, ChatFacts>? = null

    /** `NodeState.chats`. */
    val projector = ChatListProjector(core.scope, built.map { it.facts }.onEach { projectorSaw = it })

    val phoneLibrary = MutableStateFlow(dev.androidagent.core.PhoneLibrary())

    private val nodeSources: List<StateFlow<*>> = listOf(
        projector.chats, built, core.engineIntents.engines, core.engineIntents.accounts, core.settings.state, core.otherIntents.memory,
        platform.updater.state, platform.pairedNodes, phoneLibrary, core.helperTasks, core.pickLimitIntents.stops,
    )

    private val nodeState = MutableStateFlow(NodeState(phase = NodePhase.STARTING))
    val state: StateFlow<NodeState> = nodeState.asStateFlow()

    @Volatile
    private var nodeFrom: List<Any?>? = null

    @Volatile
    private var failed = false

    /** For tests: runs before each build of the facts, so a test can make the projection slow, or stuck. */
    @Volatile
    internal var beforeBuild: suspend () -> Unit = {}

    /** Start the projections; the first `NodeState` they build is READY. */
    fun start() {
        core.scope.launch {
            combine(sources) { it.toList() }.collect { values ->
                beforeBuild()
                built.value = Built(buildFacts(values), sourcesOf(values).turns, values)
            }
        }
        core.scope.launch {
            combine(nodeSources) { it.toList() }.collect { values ->
                @Suppress("UNCHECKED_CAST")
                val b = values[1] as Built
                if (b.from == null) return@collect
                nodeState.value = buildNode(values, b)
                nodeFrom = values
            }
        }
    }

    /** Start-up failed: the node says so and takes no intent. */
    fun failed(problem: String) {
        failed = true
        nodeState.value = nodeState.value.copy(phase = NodePhase.FAILED, problem = problem)
    }

    /**
     * Whether every projection has caught up with its sources, now. Values are compared by
     * equality: a state flow's collector skips a value equal to the one it gave last, so an equal
     * new instance is never seen by a projection, and needs not be.
     */
    fun caughtUp(): Boolean {
        if (failed) return true
        if (!runsCaughtUp()) return false
        val b = built.value
        val from = b.from ?: return false
        if (from != sources.map { it.value }) return false
        if (projectorSaw !== b.facts) return false
        val node = nodeFrom ?: return false
        return node == nodeSources.map { it.value }
    }

    /**
     * Whether `AgentRuns`' combined flows ([AgentRuns.sessionStates], [AgentRuns.outcomes]) show
     * what each coordinator holds now. They are built from the coordinators' own states a dispatch
     * later, so a change a handler just made in a run (a stop, an answered card) is not in them yet.
     */
    private fun runsCaughtUp(): Boolean {
        val slots = core.runs.slots
        val states = slots.map { it.state.value }.filter { it.sessionId != null }.sortedBy { it.active }.associateBy { it.sessionId!! }
        if (states != core.runs.sessionStates.value) return false
        val outcomes = slots.fold(emptyMap<String, RunState>()) { all, slot -> all + slot.outcomes.value }
        return outcomes == core.runs.outcomes.value
    }

    /**
     * Wait until [caughtUp], letting the node's other work run, at most [MAX_SHOW_TURNS] turns. False
     * when the bound ran out first: a stuck projection must not hang the intent that waits on it.
     */
    suspend fun shown(): Boolean {
        repeat(MAX_SHOW_TURNS) {
            if (caughtUp()) return true
            yield()
        }
        return caughtUp()
    }

    /** The facts of [chatId] read from the sources now; null when the chat does not exist. For handlers. */
    fun factsNow(chatId: String): ChatFacts? {
        val values = sources.map { it.value }
        val session = sourcesOf(values).sessions.firstOrNull { it.id == chatId } ?: return null
        return factsOf(sourcesOf(values), session, track = false)
    }

    /** One chat in full, while collected. */
    fun chat(chatId: String): Flow<ChatState> = flow {
        if (!core.chatExists(chatId)) {
            emit(ChatState(chatId = chatId, gone = true))
            return@flow
        }
        val entry = synchronized(lock) {
            // A shared flow no one collects is stopping: its replay may be a value from before the last change.
            shared[chatId]?.takeIf { it.users > 0 } ?: Shared(sharedChat(chatId)).also { shared[chatId] = it }
        }.apply { users++ }
        try {
            emitAll(entry.flow.transformWhile { emit(it); !it.gone })
        } finally {
            synchronized(lock) { entry.users-- }
        }
    }

    /**
     * A chat's flow while someone collects it, and how many do (under [lock]). A new collector
     * joins it only while [users] is above zero; otherwise it gets a new one, built from the inputs'
     * current values (task 16: a refused `Submit` gave its text back as the draft, and the next
     * reader got the draft from before, replayed by a flow whose upstream was stopping).
     */
    private class Shared(val flow: SharedFlow<ChatState>) {
        var users = 0
    }

    private fun sharedChat(chatId: String): SharedFlow<ChatState> {
        val inputs: List<Flow<*>> = listOf(
            built, projector.projected, platform.sessions.messages(chatId), core.chatIntents.drafts, core.submitIntents.staged,
            core.pickLimitIntents.views, core.pickLimitIntents.stops, core.engineIntents.skills, core.engineIntents.commands,
            core.engineIntents.usage, core.engineIntents.engines,
        )
        return combine(inputs) { stateOf(chatId, it.toList()) }
            .distinctUntilChanged()
            .shareIn(core.scope, SharingStarted.WhileSubscribed(replayExpirationMillis = 0), replay = 1)
    }

    // ---- Building ----

    /** The sources, by name. */
    private class Sources(values: List<Any?>) {
        @Suppress("UNCHECKED_CAST") val sessions = values[0] as List<ChatSession>
        @Suppress("UNCHECKED_CAST") val meta = values[1] as Map<String, ChatMeta>
        @Suppress("UNCHECKED_CAST") val runs = values[2] as Map<String, RunState>
        @Suppress("UNCHECKED_CAST") val outcomes = values[3] as Map<String, RunState>
        @Suppress("UNCHECKED_CAST") val turns = values[4] as List<QueuedTurn>
        @Suppress("UNCHECKED_CAST") val holds = values[5] as Map<String, QueueHold>
        @Suppress("UNCHECKED_CAST") val missing = values[6] as Set<String>
        @Suppress("UNCHECKED_CAST") val staged = values[7] as Map<String, List<FileRef>>
        @Suppress("UNCHECKED_CAST") val compacting = values[8] as Map<String, Long>
        @Suppress("UNCHECKED_CAST") val previews = values[9] as Map<String, String>
        @Suppress("UNCHECKED_CAST") val stops = values[10] as Map<String, LimitStop>
        @Suppress("UNCHECKED_CAST") val engines = values[11] as List<EngineState>
        @Suppress("UNCHECKED_CAST") val capabilities = values[12] as Map<EngineKind, EngineCapabilities>
        @Suppress("UNCHECKED_CAST") val helpers = values[13] as Map<String, List<SessionAgentTask>>
        val turnsByChat: Map<String, List<QueuedTurn>> = turns.groupBy { it.sessionId }
        val readyKinds: Set<EngineKind> = engines.filter { it.ready }.mapNotNull { it.kind.toKind() }.toSet()
    }

    private fun sourcesOf(values: List<Any?>) = Sources(values)

    /** Every chat's facts, as the projection coroutine builds them; keeps the caches of cards and status times. */
    private fun buildFacts(values: List<Any?>): Map<String, ChatFacts> {
        val sources = sourcesOf(values)
        val facts = LinkedHashMap<String, ChatFacts>()
        for (session in sources.sessions) facts[session.id] = factsOf(sources, session, track = true)
        synchronized(lock) {
            since.keys.retainAll(facts.keys)
            val waiting = sources.runs.values.mapNotNull { it.pendingApproval?.requestId }.toSet()
            cards.keys.retainAll(waiting)
            shared.keys.retainAll(facts.keys)
        }
        return facts
    }

    private fun factsOf(sources: Sources, session: ChatSession, track: Boolean): ChatFacts {
        val id = session.id
        val run = sources.runs[id]
        val abilities = sources.capabilities[session.engine] ?: session.engine.capabilities
        val facts = ChatFacts(
            session = session,
            meta = sources.meta[id] ?: ChatMeta(),
            run = run,
            outcome = sources.outcomes[id],
            queued = sources.turnsByChat[id].orEmpty(),
            hold = sources.holds[id],
            limit = sources.stops[id],
            helpers = sources.helpers[id].orEmpty(),
            engineReady = session.engine in sources.readyKinds,
            engineCanSteer = abilities.supportsSteer,
            engineCanPlan = abilities.supportsPlanMode,
            engineCanCompact = abilities.supportsCompact,
            staged = sources.staged[id]?.size ?: 0,
            compactingSince = sources.compacting[id],
            loading = false,
            folderMissing = id in sources.missing,
            hasMessages = session.hasMessages,
            cards = cardsOf(id, session, run),
            statusSince = 0,
            homeNodeId = platform.info.id,
            preview = sources.previews[id],
        )
        return facts.copy(statusSince = sinceOf(facts, track))
    }

    /** The cards [run] waits on, in the node's words; an approval's card is built once. */
    private fun cardsOf(chatId: String, session: ChatSession, run: RunState?): Cards {
        if (run == null) return Cards()
        val approval = run.pendingApproval?.let { event ->
            synchronized(lock) {
                cards.getOrPut(event.requestId) {
                    val kind = runCatching { NodeEngineRouter.untag(event.requestId).first }.getOrDefault(session.engine)
                    approvalCard(event, kind, chatId, core.refs, core.clock())
                }
            }
        }
        return Cards(approval = approval, question = run.pendingQuestion?.toCard(), panel = run.pendingPanel?.toCard())
    }

    /** When the chat entered the status it shows now; [track] records a change (the projection coroutine only). */
    private fun sinceOf(facts: ChatFacts, track: Boolean): Long {
        val key = statusOf(facts, null).status to facts.helpers.any { it.state == AgentTaskStatus.WAITING_FOR_USER }
        val id = facts.session.id
        synchronized(lock) {
            val old = since[id]
            val at = when {
                old == null -> facts.meta.lastResult?.at ?: facts.session.updatedAt
                old.first == key -> return old.second
                else -> core.clock()
            }
            if (track) since[id] = key to at
            return at
        }
    }

    private fun buildNode(values: List<Any?>, b: Built): NodeState {
        @Suppress("UNCHECKED_CAST") val chats = values[0] as List<ChatSummary>
        @Suppress("UNCHECKED_CAST") val engines = values[2] as List<EngineState>
        val accounts = values[3] as CodexAccounts
        val saved = values[4] as SavedSettings
        val memory = values[5] as MemorySummary
        val update = values[6] as AppUpdate
        @Suppress("UNCHECKED_CAST") val tasks = values[9] as Map<String, List<SessionAgentTask>>
        @Suppress("UNCHECKED_CAST") val stops = values[10] as Map<String, LimitStop>
        @Suppress("UNCHECKED_CAST") val pairedNodes = values[7] as List<PairedNode>
        return NodeState(
            phase = NodePhase.READY,
            chats = withLibrary(chats, values[8] as dev.androidagent.core.PhoneLibrary),
            sharedProjects = sharedProjects(values[8] as dev.androidagent.core.PhoneLibrary),
            queue = b.turns.mapNotNull { turn -> b.facts[turn.sessionId]?.let { item(turn, it) } },
            helpers = tasks.filter { it.key in b.facts }.values.flatten().sortedBy { it.createdAt }
                .map { helperView(it, b.facts[it.sessionId]?.session, stops) },
            engines = engines,
            codexAccounts = accounts,
            settings = NodeSettings(
                nodeName = saved.nodeName,
                defaultEngine = saved.defaultEngine,
                engineDefaults = saved.engineDefaults,
                longContext = saved.longContext,
                defaultPermission = core.seal.readDefault(saved.defaultPermission),
            ),
            memory = memory,
            consent = Consent(accepted = saved.consentVersion != null, acceptedAt = saved.consentAt, textVersion = saved.consentVersion ?: 0),
            recentFolders = saved.recentFolders.map { it.toView() },
            nodes = pairedNodes,
            update = update,
        )
    }

    /** A helper whose chat is gone (a check removed it, or it was deleted) links to no chat. */
    private fun helperView(task: SessionAgentTask, chat: ChatSession?, stops: Map<String, LimitStop>): HelperView =
        task.toView(chat, stops[task.sessionId]).let { if (chat == null) it.copy(chatId = null) else it }

    private fun loading(chatId: String) =
        ChatState(chatId = chatId, loading = true, composer = ComposerState(canSubmit = false, blocked = ComposerBlock.LOADING))

    private fun item(turn: QueuedTurn, facts: ChatFacts): QueuedItem =
        turn.toItem(held = queueHoldOf(facts) != null) { path -> core.refs.attachmentOf(turn.sessionId, File(path)) }

    private fun stateOf(chatId: String, values: List<Any?>): ChatState {
        val b = values[0] as Built
        // A chat the store has and the facts do not have yet (just made) is loading; one the store no longer has is gone.
        val facts = b.facts[chatId] ?: return if (core.chatExists(chatId)) loading(chatId) else ChatState(chatId = chatId, gone = true)
        // The list's entry only when the list was built from these very facts: a list a step behind would show an old status.
        val projected = values[1] as ChatListProjector.Projected
        val list = if (projected.facts === b.facts) projected.chats else emptyList()
        @Suppress("UNCHECKED_CAST") val messages = values[2] as List<ChatMessage>
        @Suppress("UNCHECKED_CAST") val drafts = values[3] as Map<String, Draft>
        @Suppress("UNCHECKED_CAST") val staged = values[4] as Map<String, List<FileRef>>
        @Suppress("UNCHECKED_CAST") val views = values[5] as Map<String, LimitView>
        @Suppress("UNCHECKED_CAST") val stops = values[6] as Map<String, LimitStop>
        @Suppress("UNCHECKED_CAST") val skills = values[7] as Map<String, List<SkillView>>
        @Suppress("UNCHECKED_CAST") val commands = values[8] as Map<String, List<CommandView>>
        @Suppress("UNCHECKED_CAST") val usage = values[9] as Map<String, TokenUsageView>
        @Suppress("UNCHECKED_CAST") val engines = values[10] as List<EngineState>
        val session = facts.session
        val meta = facts.meta
        val hold = queueHoldOf(facts)
        val steered = meta.steered.toSet()
        val stop = facts.limit
        return ChatState(
            chatId = chatId,
            loading = facts.loading,
            summary = list.firstOrNull { it.id == chatId } ?: summaryOf(facts, statusOf(facts, null), TitleView.of(session)),
            messages = messages.map { message -> message.toView(message.id in steered) { core.refs.attachmentOf(chatId, File(it)) } },
            run = runViewOf(facts, stop?.let(core.pickLimitIntents::failureOf)),
            composer = composerOf(facts),
            selection = ModelSelection(
                engine = session.engine.toEngine(),
                model = session.model,
                effort = session.reasoningEffort,
                pending = meta.pendingPick?.toView(waitsForIdle = true),
                catalog = engines.flatMap { it.models },
            ),
            planMode = meta.planMode,
            permission = core.permissionOf(chatId),
            usage = usage[chatId],
            // The plan and options of the chat, with the stop it is in now.
            limit = views[chatId].let { view -> if (view == null && stop == null) null else (view ?: LimitView()).copy(stop = stops[chatId]?.toView()) },
            staged = staged[chatId].orEmpty(),
            queued = facts.queued.map { item(it, facts) },
            queueHeld = hold != null,
            queueHoldReason = hold,
            draft = drafts[chatId] ?: Draft(),
            compactingSince = facts.compactingSince,
            helpers = facts.helpers.map { helperView(it, b.facts[it.sessionId]?.session, stops) },
            skills = skills[chatId].orEmpty(),
            commands = BUILT_IN_COMMANDS + commands[chatId].orEmpty(),
            engineThreadId = session.engineThreadId,
        )
    }

    internal companion object {
        /** Turns [shown] lets the projections take before an answer is given anyway. */
        const val MAX_SHOW_TURNS = 10_000
    }
}

internal fun sharedProjects(library: dev.androidagent.core.PhoneLibrary): List<dev.androidagent.node.SharedProject> {
    val byGroup = library.threads.entries.groupBy { it.value.group }
    return library.projects.map { (id, project) ->
        dev.androidagent.node.SharedProject(id, project.name, project.pinned, project.onThisPc,
            byGroup[id].orEmpty().map { (token, row) ->
                dev.androidagent.node.SharedThread(token, row.title, row.engine, row.updatedAt, row.pinned)
            })
    }
}

internal fun withLibrary(chats: List<ChatSummary>, library: dev.androidagent.core.PhoneLibrary): List<ChatSummary> {
    if (library.chats.isEmpty()) return chats
    return chats.map { chat ->
        val hint = library.chats[chat.id] ?: return@map chat
        chat.copy(
            phonePinned = hint.pinned,
            phoneProjectHere = library.projects[hint.group]?.onThisPc == true,
            phoneProjectId = hint.group.ifEmpty { null },
            phoneProjectName = library.projects[hint.group]?.name ?: hint.name.ifEmpty { null },
        )
    }
}
