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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.AgentEngine
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.EngineKind
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.PairedNode
import dev.androidagent.node.local.NodeEngine
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.core.RunProblems
import dev.androidagent.problems.ProblemKind
import dev.androidagent.problems.ProblemLog
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/** Builds the node's platform on this computer from its hosts. Starts no engine and no process. */
class DesktopNodeFactory(
    private val codex: (DesktopHosts, UserMemoryStore, nodeName: String) -> AgentEngine,
    private val claude: (DesktopHosts, UserMemoryStore, nodeName: () -> String) -> AgentEngine,
    private val antigravity: ((DesktopHosts, UserMemoryStore, nodeName: () -> String) -> AgentEngine)? = null,
    /** The environment the engines inherit, for [DesktopEngineSettings]; only its paths are used. */
    private val environment: () -> Map<String, String> = System::getenv,
    /** Java's `user.home`, for [DesktopEngineSettings]. */
    private val userHome: () -> String? = { System.getProperty("user.home") },
) {
    /**
     * Opens the session store on `paths.node` and builds the platform. [secrets] is handed to the node as it is: a
     * box that cannot open the permission key throws, and the node then reads every level as ASK. The Codex
     * engine's instructions take [nodeName] as it reads now (or the default name when that is blank); Claude reads
     * [nodeName] for each new chat process. When building fails, the store is closed again.
     */
    fun build(
        hosts: DesktopHosts,
        version: AppVersion,
        secrets: SecretBox,
        updater: NodeUpdater,
        computerName: String,
        nodeName: () -> String,
        clock: () -> Long = System::currentTimeMillis,
        pairedNodes: StateFlow<List<PairedNode>> = MutableStateFlow<List<PairedNode>>(emptyList()).asStateFlow(),
        problems: ProblemLog? = null,
    ): DesktopPlatform {
        val paths = hosts.paths
        val store = JvmSessionStore(paths.node)
        try {
            val defaultName = defaultNodeName(computerName)
            val memory = UserMemoryStore(File(paths.node, MEMORY_FOLDER))
            val codexEngine = codex(hosts, memory, nodeName().trim().ifBlank { defaultName })
            val claudeEngine = claude(hosts, memory, nodeName)
            val antigravityHost = hosts.antigravity
            val antigravityEngine = if (antigravity != null && antigravityHost != null) antigravity.invoke(hosts, memory, nodeName) else null
            val platformEngines = buildMap {
                put(EngineKind.CODEX, NodeEngine(codexEngine, hosts.codexChat.status, prepare = { hosts.codexChat.prepare() }))
                put(
                    EngineKind.CLAUDE,
                    NodeEngine(
                        claudeEngine,
                        hosts.claude.status,
                        prepare = { hosts.claude.prepare() },
                        forgetChat = { chatId -> withContext(Dispatchers.IO) { hosts.claudeForget(chatId) } },
                    ),
                )
                if (antigravityEngine != null && antigravityHost != null) {
                    put(
                        EngineKind.ANTIGRAVITY,
                        NodeEngine(
                            antigravityEngine,
                            antigravityHost.status,
                            prepare = { antigravityHost.prepare() },
                        ),
                    )
                }
            }
            val platform = NodePlatform(
                info = NodeInfo(
                    NodeIdentity.of(paths.node),
                    NodeKind.DESKTOP,
                    version.name,
                    CONTRACT_VERSION,
                    setOf(NodeCapability.PROJECT_FOLDERS),
                ),
                dataRoot = paths.node,
                sessions = store,
                meta = store,
                engines = platformEngines,
                secrets = secrets,
                memory = memory,
                codexAccounts = CodexAccountVault(paths.codexHome, paths.codexAccounts),
                updater = updater,
                defaults = NodeSettings(nodeName = defaultName),
                clock = clock,
                // The store's own folder: its database and each chat's private folder (`JvmSessionStore(paths.node)`).
                storeRoot = paths.node,
                engineSettings = DesktopEngineSettings.folders(environment(), userHome(), paths),
                // The node's context stays `Dispatchers.Default` (many threads): `DesktopNode.close` runs on the stop's
                // own thread, never on it. See DesktopNode.CLOSE_WAIT_MILLIS for the arithmetic.
                closeWaitMillis = DesktopNode.CLOSE_WAIT_MILLIS,
                pairedNodes = pairedNodes,
                onRunFailed = problems?.let { log -> RunProblems(log)::ended } ?: { _, _ -> },
                onBackgroundError = { part, error -> problems?.recordError(ProblemKind.BACKGROUND, part, error) },
            )
            return DesktopPlatform(platform, store, hosts)
        } catch (failure: Throwable) {
            runCatching { store.close() }
            throw failure
        }
    }

    internal companion object {
        const val MEMORY_FOLDER = "memory"
        const val MAX_NAME = 40
        const val FALLBACK_NAME = "This computer"

        /** [computerName] trimmed and cut to 40 characters (never inside a surrogate pair); `This computer` when blank. */
        fun defaultNodeName(computerName: String): String {
            val name = computerName.trim()
            if (name.isEmpty()) return FALLBACK_NAME
            if (name.length <= MAX_NAME) return name
            val end = if (Character.isHighSurrogate(name[MAX_NAME - 1])) MAX_NAME - 1 else MAX_NAME
            return name.substring(0, end).trimEnd().ifEmpty { FALLBACK_NAME }
        }
    }
}

/** The node's platform with what it owns: the store, and the hosts. */
class DesktopPlatform(val platform: NodePlatform, val store: JvmSessionStore, val hosts: DesktopHosts) : AutoCloseable {
    /** Closes the store only; E8's DesktopNode closes the node and the hosts first. */
    override fun close() {
        store.close()
    }
}
