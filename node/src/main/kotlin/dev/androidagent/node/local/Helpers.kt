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

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentModel
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.EngineKind
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunsSessionAgentRunner
import dev.androidagent.core.SessionAgentDelivery
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionAgentUpdate
import dev.androidagent.core.SessionAgents
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RepeatHelper
import dev.androidagent.node.UiRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * Helper chats: the `session_agents` tool, as the phone wires it (`AgentGraph`), on this node's
 * engines and with no computers.
 *
 * - [agents] is `:core`'s [SessionAgents] over the node's runs ([RunsSessionAgentRunner]); the
 *   coordinator reaches it through `sessionAgents = { agents }`. Its tasks are
 *   [NodeCore.helperTasks], by the chat that started them, which `ChatStates` shows as
 *   `ChatState.helpers` and, for a helper that waits for the user, as its parent's need.
 * - [prepareChild] checks a new helper as the phone's `SessionAgentSetup` does, for this node:
 *   no other computer and no project of one ([NO_COMPUTERS]); the engine one of the platform's;
 *   the model in that engine's catalog and offering the effort (the phone's sentences). A helper
 *   that fails a check is removed again, so it leaves no chat behind; its task says why. A helper
 *   that passes works in its parent's folder (`ChatMeta.folder`). Its permission is its family's
 *   (`NodeCore.permissionOf`, ruling 16): FULL only when the helper or a chat above it holds FULL.
 * - [options] lists the platform's engines with their models and efforts, and no computers.
 * - What a helper says reaches its parent through [SessionAgentDelivery], as on the phone: it
 *   joins the parent's run, or wakes the parent with a turn of its own. It waits while the parent
 *   starts, stops, or waits for the user.
 * - Stopping a chat stops its helpers: a stop hook calls `agents.stop(chatId)`, `null` for all.
 *
 * State: [agents] is made once, lazily (the coordinator may ask before [start]); it keeps its own
 * state under its own lock. [NodeCore.helperTasks] is written only by the one collector [start]
 * launches in the node's scope, which `close` ends with the scope.
 */
internal class Helpers(private val core: NodeCore) {
    private val platform = core.platform

    val agents: SessionAgents by lazy {
        SessionAgents(
            platform.sessions,
            core.scope,
            runner = { RunsSessionAgentRunner(core.runs) },
            prepareChild = ::prepareChild,
            options = ::options,
            openChat = { chatId -> core.requests.send(UiRequest.OpenChat("open-${UUID.randomUUID()}", chatId)) },
            now = core.clock,
            onError = { platform.onBackgroundError("child chats", it) },
        )
    }

    /** Called once at start-up, before the first projection. */
    fun start() {
        val agents = agents
        core.stopHooks += { chatId -> agents.stop(chatId) }
        core.scope.launch {
            agents.tasks.collect { tasks -> core.helperTasks.value = tasks.groupBy { it.parentSessionId } }
        }
        SessionAgentDelivery(
            core.scope,
            agents.events,
            // Only real changes: the state's first value is no change, and each signal costs the
            // delivery a 500 ms wait (a timer at start-up with nothing to deliver).
            changes = core.runs.sessionStates.drop(1),
            active = { chatId -> core.runs.stateOf(chatId) != null },
            deliver = { parentId, updates, allowed ->
                val parent = platform.sessions.getSession(parentId)
                val run = core.runs.stateOf(parentId)
                when {
                    parent == null || !allowed() -> true
                    // Not now: the parent waits for the user, or its run is starting or stopping (ruling 10).
                    run?.waitingForUser == true || run?.phase == RunPhase.STOPPING || run?.phase == RunPhase.STARTING -> false
                    else -> core.runs.deliverAgentContext(parent, SessionAgentUpdate.prompt(updates), allowed)
                }
            },
            failed = { parentId, _ ->
                // The error's own text may name a path: the note says only what to do. A note that
                // cannot be written (the parent went) must not end the delivery of the others.
                try {
                    platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), parentId, "system", UNDELIVERED, core.clock()))
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                }
            },
            delivered = agents::delivered,
        )
    }

    /**
     * `RepeatHelper`: the refusals a person can meet are answered at once. Starting may wait for the
     * engine, so it goes on in the node's scope, and what goes wrong there shows as the new helper's end.
     */
    fun startAgain(intent: RepeatHelper): IntentResult {
        val old = agents.tasks.value.firstOrNull { it.id == intent.helperId && it.parentSessionId == intent.chatId }
            ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This subagent is no longer listed.")
        if (!old.terminal || old.checking) {
            return IntentResult.Refused(intent.id, RefusalCode.CONFLICT, "This subagent may still be working. Stop it first.")
        }
        core.scope.launch {
            try {
                agents.startAgain(old.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                platform.onBackgroundError("child chats", e)
            }
        }
        return IntentResult.Accepted(intent.id)
    }

    /**
     * Check a helper before it runs, and give it its parent's folder. [task] already has its chat;
     * when a check fails the chat is removed and the check's sentence is the task's failure.
     */
    suspend fun prepareChild(task: SessionAgentTask) {
        val child = requireNotNull(task.sessionId) { "The helper has no chat." }
        try {
            if (task.computer != null || task.project != null) throw IllegalArgumentException(NO_COMPUTERS)
            val engine = engineOf(task.engine)
            if (task.model != null) {
                val model = engine.modelCatalog().firstOrNull { it.id == task.model }
                    ?: throw IllegalArgumentException("This target does not offer model '${task.model}'. Use session_agents options for its exact model IDs.")
                require(task.reasoningEffort == null || model.reasoningEfforts.any { it.value == task.reasoningEffort }) {
                    "Model '${task.model}' does not offer '${task.reasoningEffort}'. Use session_agents options for supported levels."
                }
            }
            val folder = platform.meta.meta.value[task.parentSessionId]?.folder
            if (folder != null) core.editMeta(child) { it.copy(folder = folder) }
        } catch (e: Throwable) {
            withContext(NonCancellable) {
                try {
                    platform.sessions.deleteSession(child)
                } catch (gone: Exception) {
                    // Already gone, or the store refused: the task still fails with the check's sentence.
                }
            }
            throw e
        }
    }

    /** The platform's engines, or the one [arguments] names, each with its models and efforts. */
    suspend fun options(origin: String, arguments: JsonObject): JsonObject {
        fun text(key: String) = (arguments[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
        if (text("computer") != null || text("project") != null) throw IllegalArgumentException(NO_COMPUTERS)
        val named = text("engine")?.let { name ->
            EngineKind.entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
                ?: throw IllegalArgumentException("Use ${platform.engines.keys.joinToString(", ") { it.name.lowercase() }}.")
        }
        val kinds = if (named != null) listOf(named.also { engineOf(it) }) else EngineKind.entries.filter { it in platform.engines }
        return buildJsonObject {
            put("computer", "this computer")
            put("engines", buildJsonArray {
                for (kind in kinds) {
                    add(buildJsonObject {
                        put("engine", kind.name.lowercase())
                        put("models", buildJsonArray { for (model in engineOf(kind).modelCatalog()) add(model.toOption()) })
                    })
                }
            })
        }
    }

    private fun engineOf(kind: EngineKind): AgentEngine =
        platform.engines[kind]?.engine ?: throw IllegalArgumentException(NodeEngineRouter.unavailable(kind))

    private fun AgentModel.toOption(): JsonObject = buildJsonObject {
        put("id", id)
        put("name", displayName)
        put("reasoningEfforts", buildJsonArray { reasoningEfforts.forEach { add(JsonPrimitive(it.value)) } })
        defaultReasoningEffort?.let { put("defaultReasoningEffort", it) }
    }

    internal companion object {
        const val NO_COMPUTERS = "This computer has no other computers linked."
        const val UNDELIVERED = "A subagent's update could not be delivered automatically. Look at its chat before you go on."
    }
}
