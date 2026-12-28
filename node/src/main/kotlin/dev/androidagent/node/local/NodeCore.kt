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

import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AgentCoordinator
import dev.androidagent.core.AgentRuns
import dev.androidagent.core.ChatContext
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatTitleManager
import dev.androidagent.core.ChatToolGateway
import dev.androidagent.core.CompositeDeviceToolGateway
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.PhoneShare
import dev.androidagent.core.RunOutcome
import dev.androidagent.core.SavedResult
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionRunQueue
import dev.androidagent.core.UserMemoryToolGateway
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.logging.Logger

/**
 * Everything the handlers share. Built once, in [LocalMikeNode], on the node's own [scope].
 *
 * **Wiring** (task 8 brief, "Wiring"). [runs] makes one [AgentCoordinator] per running chat over
 * [router], with `keepUnconfirmedStop = true` (ruling 7), `fullAccess` from [permissionOf], its
 * steered marks through [RunIntents.onSteered], the platform's overlay, send grants and clock,
 * and the one tool gateway [tools]: `ChatToolGateway`, `UserMemoryToolGateway(platform.memory)`,
 * then `platform.tools`. Helper chats are [helpers], panels [panels], and `show_media` reads
 * through [media]. What the coordinator offers for the phone alone is turned off here: no window
 * to bring forward, no ADB. The screen's device lease is `AgentRuns`' own and stays free: no tool
 * of this node reads or drives a screen. Voice and automations are never started: the node calls neither. No computers: the
 * router has no `RemoteHub`. [queue] holds chats one by one (`holdPerChat = true`, ruling 9).
 *
 * **What is whose.** Each group of intents has its own object and file ([chatIntents] in
 * `ChatIntents.kt`, and so on), which holds what that group adds to the state; `ChatStates.kt`
 * already reads it. A group that must act when a chat stops adds to [stopHooks]; one that runs at
 * start-up or at close fills its `start` or `close`. Helper chats put their tasks in [helperTasks].
 *
 * **State.** Every field is set once here. The mutable ones are state flows, a copy-on-write list
 * ([stopHooks]) and [switchCodexAccount], which task 13 sets once at start-up.
 */
internal class NodeCore(val platform: NodePlatform, val scope: CoroutineScope) {
    init {
        platform.dataRoot.mkdirs()
    }

    val clock: () -> Long = platform.clock
    val settings = NodeSettingsFile(File(platform.dataRoot, "settings.json"), platform.defaults, platform.clock)
    val seal = PermissionSeal(File(platform.dataRoot, "permission.key"), platform.secrets)
    val refs = FileRefs(platform.sessions) { chatId -> platform.meta.meta.value[chatId]?.folder }
    val router = NodeEngineRouter(
        platform.engines.mapValues { it.value.engine },
        sessions = { platform.sessions.sessions.value },
        beforeOpen = { chatId -> chatIntents.checkBeforeRun(chatId) },
    )
    val requests = Requests(platform.clock)
    val titles = ChatTitleManager(platform.sessions, router)

    /** `show_media`'s fetcher: files of the chat's own folder, by the file-reference rules; copies would go to the private folder. */
    val media = ChatMedia(refs, { chatId -> platform.meta.meta.value[chatId]?.folder }, File(platform.dataRoot, "media-scratch"))

    /**
     * The tools every run has. `ChatToolGateway` offers the chat's own tools, among them
     * `session_agents` (helpers) and `show_ui` (panels); the coordinator answers those itself,
     * through [helpers] and [panels].
     */
    val tools: DeviceToolGateway = CompositeDeviceToolGateway(
        listOf(ChatToolGateway(), UserMemoryToolGateway(platform.memory)) + platform.tools,
    )

    /** Told when a chat is stopped (its id), or every chat (null), before its runs stop; for example to forget a limit stop or stop helpers. */
    val stopHooks = CopyOnWriteArrayList<(chatId: String?) -> Unit>()

    /** The helper tasks of each chat, by the chat that started them; filled by task 15, shown as `ChatState.helpers`. */
    val helperTasks = MutableStateFlow<Map<String, List<SessionAgentTask>>>(emptyMap())

    /** Filled by task 13; until then no account can be switched. */
    @Volatile
    var switchCodexAccount: suspend (accountId: String) -> Boolean = { false }

    // The groups of intents. Each is made before the runs, whose coordinators call into them.
    val chatIntents = ChatIntents(this)
    val submitIntents = SubmitIntents(this)
    val runIntents = RunIntents(this)
    val pickLimitIntents = PickLimitIntents(this)
    val engineIntents = EngineIntents(this)
    val otherIntents = OtherIntents(this)
    val queries = NodeQueries(this)

    /** Helper chats (`session_agents`) and panels (`show_ui`), task 15. Made before the runs, like the groups. */
    val helpers = Helpers(this)
    val panels = Panels(this)

    val runs: AgentRuns = AgentRuns(
        scope,
        router,
        onStopSession = { chatId -> for (hook in stopHooks) runCatching { hook(chatId) } },
        create = ::coordinator,
    )

    val queue = SessionRunQueue(
        scope,
        runs,
        platform.sessions,
        clock = platform.clock,
        onExpired = { turn -> requests.notice("A waiting message was too old to send, so Mike dropped it.", chatId = turn.sessionId) },
        holdPerChat = true,
    )

    /** Completed when start-up is over: true when it went well. Intents wait for it. */
    private val started = CompletableDeferred<Boolean>()

    val gate = IntentGate(scope, platform.clock, ::handle, ::recentFolders)

    val states = ChatStates(this)

    private fun coordinator(share: PhoneShare) = AgentCoordinator(
        scope = scope,
        engine = router,
        sessions = platform.sessions,
        tools = tools,
        screenOverlay = platform.overlay,
        sendGrants = platform.sendGrants,
        // Off: a computer has no other app in front to bring Mike's window over.
        bringToForeground = {},
        share = share,
        // `show_media` reads in the run's folder and fetches into the chat's private folder (ruling 23).
        chatMedia = null,
        chatMediaInto = media::fetch,
        chatTitles = titles,
        sessionAgents = { helpers.agents },
        fullAccess = { chatId -> permissionOf(chatId) == PermissionLevel.FULL },
        panelHost = panels.host,
        now = platform.clock,
        keepUnconfirmedStop = true,
        onSteered = { chatId, messageId -> runIntents.onSteered(chatId, messageId) },
        // Off: no ADB on this node.
        adbStatus = { AdbStatus() },
    )

    /**
     * The chat's level: FULL when the chat or any chat above it (its parent, and theirs) holds a
     * FULL that this node signed for it; ASK otherwise, also when the key could not be read.
     */
    fun permissionOf(chatId: String): PermissionLevel {
        val metas = platform.meta.meta.value
        val parents = platform.sessions.sessions.value.associate { it.id to it.parentSessionId }
        val family = LinkedHashSet<String>()
        var next: String? = chatId
        while (next != null && family.add(next)) next = parents[next]
        family += runs.ancestorsOf(chatId)
        return if (family.any { seal.read(it, metas[it]?.permission) == PermissionLevel.FULL }) PermissionLevel.FULL else PermissionLevel.ASK
    }

    suspend fun editMeta(chatId: String, change: (ChatMeta) -> ChatMeta) {
        platform.meta.update(chatId, change)
    }

    fun chatExists(chatId: String): Boolean = platform.sessions.sessions.value.any { it.id == chatId }

    /** Wait for start-up to end: true when it went well. For work that may begin before the other groups have started. */
    suspend fun awaitStarted(): Boolean = started.await()

    /** The remembered result of the intent [intentId]; null when it is unknown or forgotten. */
    fun outcomeOf(intentId: String): IntentResult? = gate.outcome(intentId)

    /**
     * Open the chat's thread again on its engine, with the chat's present level, when the chat has
     * a thread and no run. This is how a level change reaches the engine before the next turn
     * (task 4): Claude ends an idle process of the old level, Codex sets the thread's sandbox.
     * False when there was nothing to open.
     */
    suspend fun reopenThread(chatId: String): Boolean {
        if (runs.stateOf(chatId) != null) return false
        val session = platform.sessions.getSession(chatId) ?: return false
        val thread = session.engineThreadId ?: return false
        val chat = ChatContext(chatId, session.engine, permissionOf(chatId) == PermissionLevel.FULL)
        router.openSession(chat, platform.sessions.workspace(chatId), thread, session.model, tools.definitions)
        return true
    }

    private fun recentFolders(): List<RecentFolder> = settings.state.value.recentFolders.map { it.toView() }

    /**
     * One intent, in the gate. Its answer is given only once the node's projections show what the
     * handler changed, so a UI that reads the state right after the answer sees it; this holds for
     * every group. The wait is bounded ([ChatStates.shown]): after the bound the answer is given
     * anyway and the node logs that its state lagged.
     */
    private suspend fun handle(intent: dev.androidagent.node.Intent, origin: Origin): IntentResult {
        if (!started.await()) return IntentResult.Refused(intent.id, RefusalCode.NOT_READY, START_FAILED)
        val result = dispatch(intent, origin)
        if (!states.shown()) LOG.warning("The state did not show ${intent::class.simpleName} in time; it was answered anyway.")
        return result
    }

    /**
     * Start-up, once, in the node's scope: close the runs Mike closed under (ruling 12), tell the
     * user once of a lost permission key and of settings that could not be read, start the groups,
     * then the projections; the node is READY when the first is built.
     */
    suspend fun start() {
        try {
            closeRunsMikeClosedUnder()
            if (seal.keyWasLost) requests.notice(KEY_LOST)
            if (settings.wasReset) requests.notice(SETTINGS_RESET)
            chatIntents.start()
            submitIntents.start()
            runIntents.start()
            pickLimitIntents.start()
            engineIntents.start()
            otherIntents.start()
            helpers.start()
            panels.start()
            states.start()
            started.complete(true)
        } catch (e: CancellationException) {
            started.complete(false)
            throw e
        } catch (e: Throwable) {
            started.complete(false)
            states.failed(START_FAILED)
        }
    }

    /** The groups' `close`, last started first; one that fails does not keep the others from closing. */
    suspend fun closeGroups() {
        for (close in listOf(otherIntents::close, engineIntents::close, pickLimitIntents::close, runIntents::close, submitIntents::close, chatIntents::close)) {
            try {
                close()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    /** A chat whose run was live when Mike closed: its result is UNCERTAIN, at the run's start, and it is not live. */
    private suspend fun closeRunsMikeClosedUnder() {
        val chats = platform.sessions.sessions.value.map { it.id }.toSet()
        for ((chatId, meta) in platform.meta.meta.value) {
            val live = meta.liveRun ?: continue
            if (chatId !in chats) continue
            editMeta(chatId) {
                it.copy(lastResult = SavedResult(RunOutcome.UNKNOWN, live.startedAt, live.runId, CLOSED_WHILE_RUNNING), liveRun = null)
            }
        }
    }

    internal companion object {
        private val LOG: Logger = Logger.getLogger("dev.androidagent.node")
        const val CLOSED_WHILE_RUNNING = "Mike closed while this ran."
        const val KEY_LOST = "Mike could not read its permission key, so every chat asks before it acts. " +
            "Set a chat's permission again to give it full access."
        const val SETTINGS_RESET = "Mike could not read its settings, so it went back to the defaults."
        const val START_FAILED = "Mike could not start. Close it and open it again."
    }
}

internal fun RecentFolderEntry.toView(): RecentFolder = RecentFolder(path, File(path).name.ifEmpty { path }, lastUsedAt)
