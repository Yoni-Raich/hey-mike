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
import dev.androidagent.core.ChatMetaStore
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.EngineKind
import dev.androidagent.core.InMemorySavedPanelVault
import dev.androidagent.core.InMemorySendGrantStore
import dev.androidagent.core.RunState
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SavedPanelVault
import dev.androidagent.core.SendGrantStore
import dev.androidagent.core.SessionStore
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.PairedNode
import dev.androidagent.remote.SecretBox
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import kotlin.coroutines.CoroutineContext

/** Everything that differs between a phone and a computer. The node reads nothing else from its surroundings. */
class NodePlatform(
    val info: NodeInfo,
    /** Mike's own folder for the node's files: settings.json, permission.key, limit-recovery.json, the usage books. */
    val dataRoot: File,
    val sessions: SessionStore,
    val meta: ChatMetaStore,
    val engines: Map<EngineKind, NodeEngine>,
    val secrets: SecretBox,
    val memory: UserMemoryStore,
    val codexAccounts: CodexAccountVault? = null,
    /** Tools of the platform, beside the node's own (chat tools, memory, helpers, panels). */
    val tools: List<DeviceToolGateway> = emptyList(),
    val overlay: ControlOverlay = NoOverlay,
    val sendGrants: SendGrantStore = InMemorySendGrantStore(),
    val savedPanels: SavedPanelVault = InMemorySavedPanelVault(),
    val notifier: NodeNotifier = NodeNotifier.None,
    val updater: NodeUpdater = NodeUpdater.None,
    /** Called beside the node's own in-process timer, so a platform can wake its process. */
    val wake: (id: String, atMillis: Long?) -> Unit = { _, _ -> },
    val defaults: NodeSettings = NodeSettings(),
    val clock: () -> Long = System::currentTimeMillis,
    /**
     * Where the node's work runs, the runs' coordinators included. It must have more than one
     * thread (`Dispatchers.Default` has): a force stop bounds the engine's `endProcess` with a
     * timer on this dispatcher, which an engine call that blocks the only thread would hold back.
     */
    val context: CoroutineContext = Dispatchers.Default,
    /**
     * The store's own folder, where [sessions] keeps its database and each chat's private folder.
     * A project folder may neither lie in it nor hold it, nor [dataRoot]. Null when the platform
     * cannot name it: then only [dataRoot] is checked here, and the store refuses a folder inside itself.
     */
    val storeRoot: File? = null,
    /**
     * Where the engines keep their own settings on this computer (the chat engine's `CODEX_HOME`,
     * Claude's config folder): a project folder may neither be, lie in nor hold one of them. A
     * computer passes [EngineSettingsFolders.standard] of its environment and the user's home, plus
     * any other place its engines read; the node itself reads neither. Only the paths are compared;
     * the node reads nothing in them. Empty: none is protected.
     */
    val engineSettings: List<File> = emptyList(),
    /**
     * How long `LocalMikeNode.close` waits at each step (the running intent, the groups, the
     * engines, the node's last work) before it goes on. Zero: it waits for nothing that runs on
     * [context], for a context the caller drives itself (a test's scheduler).
     */
    val closeWaitMillis: Long = 5_000,
    /** Live paired peers known to this host (empty when standalone / unpaired). */
    val pairedNodes: StateFlow<List<PairedNode>> = MutableStateFlow<List<PairedNode>>(emptyList()).asStateFlow(),
    /** Told of each run that ended in an error, once, on the node's own dispatcher. */
    val onRunFailed: (RunState, EngineKind?) -> Unit = { _, _ -> },
    /** Told when work behind the chats failed: which part, and the error. It is tried again by itself. */
    val onBackgroundError: (String, Throwable) -> Unit = { _, _ -> },
)

/** One engine of the platform: the engine, its runtime, and what prepares and forgets for it. */
class NodeEngine(
    val engine: AgentEngine,
    val runtime: StateFlow<RuntimeStatus>,
    /** Download or find what the engine needs. Long; the node runs it in its own scope. */
    val prepare: suspend () -> Unit,
    /** Remove what the platform keeps for a deleted chat. */
    val forgetChat: suspend (chatId: String) -> Unit = {},
)

/** Tells the user, outside Mike's window, that a chat needs them. */
interface NodeNotifier {
    fun needsYou(chatId: String, title: String, status: ChatStatus)

    /** A platform with no notifications. */
    object None : NodeNotifier {
        override fun needsYou(chatId: String, title: String, status: ChatStatus) = Unit
    }
}

/** The app's own update, where the platform has one. */
interface NodeUpdater {
    val state: StateFlow<AppUpdate>
    suspend fun check()
    suspend fun download()
    suspend fun install()

    /**
     * A platform that cannot update itself. [state] stays `AppUpdate()`; the node answers the
     * three update intents `UNSUPPORTED` without calling it, and a call throws
     * [UnsupportedOperationException].
     */
    object None : NodeUpdater {
        override val state: StateFlow<AppUpdate> = MutableStateFlow(AppUpdate()).asStateFlow()
        override suspend fun check() = unsupported()
        override suspend fun download() = unsupported()
        override suspend fun install() = unsupported()
        private fun unsupported(): Nothing = throw UnsupportedOperationException("This node cannot update itself.")
    }
}

/** A platform with no floating controls: a computer shows its runs in Mike's own window. */
object NoOverlay : ControlOverlay {
    override suspend fun show(status: String) = Unit
    override fun update(status: String) = Unit
    override fun hide() = Unit
}
