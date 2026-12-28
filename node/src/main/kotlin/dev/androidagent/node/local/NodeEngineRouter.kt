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

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ChatContext
import dev.androidagent.core.ChatSession
import dev.androidagent.core.CompactResult
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineSwitch
import dev.androidagent.core.EngineTurn
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.core.label
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.transform
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * One [AgentEngine] over the engines of the platform, one per kind (ruling 13). The node uses it
 * in place of `RoutingAgentEngine`, which needs a `RemoteHub` and finds a chat by its folder's
 * name (a Claude chat in a project folder went to Codex there).
 *
 * - A thread goes to the engine of the chat it was opened for: [openSession] with a chat goes to
 *   `engines[chat.kind]` and remembers thread → kind. A thread not remembered (after a restart)
 *   is found through [EngineSwitch.engineOf] over [sessions], parked threads included.
 * - Each event's request id gets the prefix `<kind>|` (`codex|`, `claude|`), so two engines that
 *   number their requests alike never meet; an answer strips it and goes to that engine.
 * - [events] is the merge of every engine's. A failure an engine sends with no thread is given
 *   to each thread of that engine Mike knows, marked uncertain, so it ends no other engine's run.
 * - `connect(kind, …)` and `account(kind, …)` go to that engine. A kind with no engine fails with
 *   "<Engine> is not available on this computer."
 * - A turn's `images` may hold every file the user attached (task 10): an engine is given only
 *   the images ([forTurn]), and the other files are named by path at the end of the prompt
 *   ([forTurn]), so a queued turn keeps only the user's own words and an edit keeps the files.
 * - [inject] sends an event as if the engine of its thread had: the node ends the runs of the
 *   other Codex chats this way when a force stop closes Codex's one app-server.
 * - [modelOf] is the model a thread was last opened with: the model of its running turn.
 * - Catalogs and sign-in belong to one engine: callers ask it through [engineOf]. Called here,
 *   with no kind, the catalog calls answer every engine's models and no skill or command, and a
 *   sign-in fails.
 *
 * State: [threads] and [models] are concurrent maps; [injected] a shared flow.
 */
internal class NodeEngineRouter(
    private val engines: Map<EngineKind, AgentEngine>,
    /**
     * Called before a chat's session is opened, for every run however it started (a message, a
     * waiting turn, a helper's wake, a limit's continue) and for a level change: it throws, with a
     * sentence for the user, when the chat may not run now (its folder is gone or holds an engine's settings).
     */
    private val beforeOpen: (chatId: String) -> Unit = {},
    /** The chats of the store, read to find the engine of a thread not opened since start-up. */
    private val sessions: () -> List<ChatSession> = { emptyList() },
) : AgentEngine {
    private val threads = ConcurrentHashMap<String, EngineKind>()
    /** The model each thread was last opened with, null for the engine's default. */
    private val models = ConcurrentHashMap<String, OpenedWith>()
    private val injected = MutableSharedFlow<EngineEvent>(extraBufferCapacity = 256)

    /** The engine of [kind]; null when the platform has none. Catalogs and sign-in ask the engine itself. */
    fun engineOf(kind: EngineKind): AgentEngine? = engines[kind]

    override val events: Flow<EngineEvent> = (
        engines.map { (kind, engine) -> engine.events.transform { event -> for (one in fromEngine(kind, event)) emit(one) } } +
            injected
        ).merge()

    /** Send [event], already in the node's form, to whoever collects [events], as if an engine had. */
    fun inject(event: EngineEvent) {
        injected.tryEmit(event)
    }

    /** Whether [threadId] was opened since start-up, and with which model (null: the engine's default). */
    fun modelOf(threadId: String): Pair<Boolean, String?> {
        val opened = models[threadId] ?: return false to null
        return true to opened.model
    }

    override suspend fun connect() = notOneKind()
    override suspend fun account(): AccountStatus = notOneKind()
    override suspend fun connect(kind: EngineKind) = engine(kind).connect(kind)
    override suspend fun account(kind: EngineKind): AccountStatus = engine(kind).account(kind)
    override suspend fun connect(kind: EngineKind, workspace: File) = engine(kind).connect(kind, workspace)
    override suspend fun account(kind: EngineKind, workspace: File): AccountStatus = engine(kind).account(kind, workspace)

    override suspend fun refreshUsage() {
        for (engine in engines.values) runCatching { engine.refreshUsage() }
    }

    override fun setLongContext(enabled: Boolean) {
        for (engine in engines.values) engine.setLongContext(enabled)
    }

    override suspend fun login(): AccountStatus = notOneKind()
    override suspend fun logout() = notOneKind()
    override suspend fun completeLogin(code: String): AccountStatus = notOneKind()

    override suspend fun models(): List<String> = engines.values.flatMap { it.models() }
    override suspend fun modelCatalog(): List<AgentModel> = engines.values.flatMap { it.modelCatalog() }
    override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> = emptyList()
    override suspend fun commandCatalog(workspace: File, forceReload: Boolean): List<AgentCommand> = emptyList()

    /** With no chat, only a thread Mike knows can be opened again, on its own engine. */
    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
        val kind = threadId?.let(::kindOrNull) ?: throw IllegalStateException("Mike does not know which engine this chat runs on.")
        return engine(kind).openSession(workspace, threadId, model, tools).also { opened(it, kind, model) }
    }

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
        beforeOpen(chat.sessionId)
        return engine(chat.kind).openSession(chat, workspace, threadId, model, tools).also { opened(it, chat.kind, model) }
    }

    override suspend fun forkSession(
        chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>,
    ): String? {
        beforeOpen(chat.sessionId)
        return engine(chat.kind).forkSession(chat, workspace, sourceThreadId, point, model, tools)?.also { opened(it, chat.kind, model) }
    }

    override suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> = forThread(threadId).earlierTurns(workspace, threadId)
    override suspend fun turnPoint(threadId: String, turnId: String): String? = forThread(threadId).turnPoint(threadId, turnId)
    override suspend fun retireThread(threadId: String) = forThread(threadId).retireThread(threadId)

    private class OpenedWith(val model: String?)

    private fun opened(thread: String, kind: EngineKind, model: String?) {
        threads[thread] = kind
        models[thread] = OpenedWith(model)
    }

    override suspend fun renameThread(threadId: String, title: String) = forThread(threadId).renameThread(threadId, title)
    override suspend fun threadName(threadId: String): String? = forThread(threadId).threadName(threadId)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String =
        forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures)
        }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String =
        forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort)
        }

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?): String =
        forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort, skill)
        }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, adbStatus: AdbStatus,
    ): String = forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort, skill, adbStatus)
        }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, capabilities: DeviceCapabilities,
    ): String = forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort, skill, capabilities)
        }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?,
    ): String = forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort, skill, capabilities, planModel)
        }

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?, recording: File?,
    ): String = forThread(threadId).let { target ->
            val (words, pictures) = images.forTurn(requireNotNull(kindOrNull(threadId)), prompt)
            target.startTurn(threadId, words, pictures, reasoningEffort, skill, capabilities, planModel, recording)
        }

    override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?): Boolean =
        engine(kind).hears(kind, workspace, threadId, model, recording)

    override suspend fun compact(threadId: String): CompactResult? = forThread(threadId).compact(threadId)
    override suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean = forThread(threadId).seedHistory(threadId, turns)
    override suspend fun steer(threadId: String, turnId: String, prompt: String) = forThread(threadId).steer(threadId, turnId, prompt)
    override suspend fun interrupt(threadId: String, turnId: String) = forThread(threadId).interrupt(threadId, turnId)
    override suspend fun endProcess(threadId: String) = forThread(threadId).endProcess(threadId)

    override suspend fun answerTool(requestId: String, result: ToolResult) {
        val (kind, raw) = untag(requestId)
        engine(kind).answerTool(raw, result)
    }

    override suspend fun answerApproval(requestId: String, allow: Boolean) {
        val (kind, raw) = untag(requestId)
        engine(kind).answerApproval(raw, allow)
    }

    /** Closes every engine; one that fails to close does not keep the others open. */
    override suspend fun close() {
        var failure: Throwable? = null
        for (engine in engines.values) {
            try {
                engine.close()
            } catch (e: Throwable) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                failure = failure ?: e
            }
        }
        failure?.let { throw it }
    }

    // ---- Routing ----

    private fun engine(kind: EngineKind): AgentEngine = engines[kind] ?: throw IllegalStateException(unavailable(kind))

    private fun forThread(threadId: String): AgentEngine =
        engine(kindOrNull(threadId) ?: throw IllegalStateException("Mike does not know which engine runs this chat."))

    private fun kindOrNull(threadId: String): EngineKind? =
        threads[threadId] ?: sessions().firstNotNullOfOrNull { EngineSwitch.engineOf(it, threadId) }?.also { threads[threadId] = it }

    /** [event] of the engine of [kind] as the node passes it on. */
    private fun fromEngine(kind: EngineKind, event: EngineEvent): List<EngineEvent> = when (event) {
        is EngineEvent.ToolCall -> listOf(event.copy(requestId = tag(kind, event.requestId)))
        is EngineEvent.Approval -> listOf(event.copy(requestId = tag(kind, event.requestId)))
        is EngineEvent.ApprovalResolved -> listOf(event.copy(requestId = tag(kind, event.requestId)))
        is EngineEvent.Failure -> if (event.threadId.isNullOrBlank()) {
            threadsOf(kind).map { event.copy(threadId = it, turnId = null, uncertain = true) }
        } else {
            listOf(event)
        }
        // The coordinator keeps only the steps marked remote. On this computer every engine step belongs in the chat.
        is EngineEvent.ItemActivity -> listOf(event.copy(remote = true))
        else -> listOf(event)
    }

    /** Every thread of [kind] Mike knows: opened since start-up, or held by a chat, parked or not. */
    private fun threadsOf(kind: EngineKind): Set<String> {
        val ids = threads.filterValues { it == kind }.keys.toMutableSet()
        for (chat in sessions()) {
            if (chat.engine == kind) chat.engineThreadId?.let(ids::add)
            chat.parked[kind]?.threadId?.let(ids::add)
        }
        return ids
    }

    private fun notOneKind(): Nothing = throw UnsupportedOperationException("Ask the engine of one kind for this.")

    internal companion object {
        fun tag(kind: EngineKind, requestId: String): String = "${kind.name.lowercase()}|$requestId"

        /** The engine and the engine's own id of a request id [tag] made. */
        fun untag(requestId: String): Pair<EngineKind, String> {
            val prefix = requestId.substringBefore('|', missingDelimiterValue = "")
            val kind = EngineKind.entries.firstOrNull { it.name.lowercase() == prefix }
            require(kind != null && requestId.length > prefix.length + 1) { "Mike did not send this request." }
            return kind to requestId.substring(prefix.length + 1)
        }

        fun unavailable(kind: EngineKind): String = "${kind.label} is not available on this computer."
    }
}
