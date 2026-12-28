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

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.node.NodePhase
import dev.androidagent.node.PairedNode
import dev.androidagent.node.local.CodexPair
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodeInstructions
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.remote.SecretBox
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * The node of this computer, started: the platform ([desktop]: store, hosts, engines) and the [node] on it.
 *
 * State: [closed], an atomic flag, so [close] runs its steps once whatever thread calls it; [stopWaitMillis] is
 * volatile. [start] and [close] block their caller (the store, the sweep, the hosts' stop): never the UI thread.
 */
class DesktopNode private constructor(val node: LocalMikeNode, val desktop: DesktopPlatform) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    /** How long [close] waits for the hosts to stop. Tests shorten it. */
    @Volatile
    internal var stopWaitMillis: Long = STOP_WAIT_MILLIS

    companion object {
        /** How long [close] waits for the hosts to stop their processes. */
        const val STOP_WAIT_MILLIS = 3_000L

        /**
         * `NodePlatform.closeWaitMillis` on this computer: the bound of each of the node's close waits. The node's
         * close waits at most [NODE_CLOSE_WAITS] times this (the running intent, the groups, the engines, its last
         * work), so with the hosts' [STOP_WAIT_MILLIS] the whole [close] takes at most
         * 4 x 250 ms + 3 000 ms = 4 000 ms before the store closes.
         */
        const val CLOSE_WAIT_MILLIS = 250L

        /** How many bounded waits `LocalMikeNode.close` has at most. */
        const val NODE_CLOSE_WAITS = 4

        /** Time left for closing the store after the node and the hosts. */
        const val STORE_CLOSE_MILLIS = 300L

        /**
         * How long the product's stop waits for [close]: the node's worst, the hosts' bound and the store, 4 300 ms.
         * The stop's own cap is 5 000 ms (`Lifecycle`), which leaves 700 ms for the steps after this one.
         */
        const val CLOSE_BOUND_MILLIS = NODE_CLOSE_WAITS * CLOSE_WAIT_MILLIS + STOP_WAIT_MILLIS + STORE_CLOSE_MILLIS

        val PARTS: NodeParts = NodeParts(
            codexPair = { account, chat, signIn, supply -> CodexPair(account, chat, signIn, supply = supply) },
            codexInstructions = NodeInstructions::codex,
            claudeInstructions = NodeInstructions::claude,
        )

        /** Builds the platform, sweeps chat folders with no chat, starts the node. Throws what the parts throw (a locked store, DPAPI). */
        fun start(
            hosts: DesktopHosts,
            version: AppVersion,
            secrets: SecretBox,
            updater: NodeUpdater,
            computerName: String,
            factory: DesktopNodeFactory = DesktopNodeFactory(
                codex = { h, m, n -> DesktopEngines.codex(h, PARTS, m, n) },
                claude = { h, m, n -> DesktopEngines.claude(h, PARTS, m, n) },
                antigravity = { h, m, n -> DesktopEngines.antigravity(h, m, n) },
            ),
            clock: () -> Long = System::currentTimeMillis,
            pairedNodes: StateFlow<List<PairedNode>> = MutableStateFlow<List<PairedNode>>(emptyList()).asStateFlow(),
            /** Where runs that fail are kept for the Problems list. */
            problems: dev.androidagent.problems.ProblemLog? = null,
        ): DesktopNode {
            // The node name is the node's own setting. The node does not exist while its engines are built, and its
            // settings are not read before it is READY, so until then the name saved by the last run is read
            // (Codex's instructions are fixed at build).
            val holder = AtomicReference<LocalMikeNode?>(null)
            val nodeName: () -> String = {
                holder.get()?.state?.value?.takeIf { it.phase == NodePhase.READY }?.settings?.nodeName
                    ?: savedNodeName(hosts.paths.node)
            }
            val desktop = factory.build(hosts, version, secrets, updater, computerName, nodeName, clock, pairedNodes, problems)
            try {
                // Never fails the start: a folder it cannot remove stays for the next start.
                runCatching {
                    val live = desktop.store.sessions.value.mapTo(HashSet()) { it.id }
                    ChatFolderSweep.sweep(hosts.paths, live, clock(), hosts.claudeForget)
                }
                val node = LocalMikeNode(desktop.platform)
                holder.set(node)
                return DesktopNode(node, desktop)
            } catch (failure: Throwable) {
                runCatching { desktop.close() }
                throw failure
            }
        }

        private val settingsJson = Json

        /**
         * ---- Work-round: the node offers no read of its saved settings before it starts. ----
         * Reads only the `nodeName` string of `<node>\settings.json` (the node's file, written by `NodeSettingsFile`),
         * never writes or moves it; "" when there is none or it cannot be read. Used only until the node is built.
         */
        internal fun savedNodeName(nodeFolder: File): String = runCatching {
            val file = File(nodeFolder, SETTINGS_FILE)
            if (!file.isFile || file.length() > MAX_SETTINGS_BYTES) return@runCatching ""
            val saved = settingsJson.parseToJsonElement(file.readText(Charsets.UTF_8)) as? JsonObject
            (saved?.get("nodeName") as? JsonPrimitive)?.takeIf { it.isString }?.content.orEmpty()
        }.getOrDefault("")

        private const val SETTINGS_FILE = "settings.json"
        private const val MAX_SETTINGS_BYTES = 1L shl 20
    }

    /**
     * node.close() (at most 4 x [CLOSE_WAIT_MILLIS]); then hosts.stopAll() bounded to [stopWaitMillis]; then the
     * store, only after node.close() returned. Idempotent; never throws. Call it on a thread of its own (the product's
     * stop step), never on the node's context.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        runCatching { node.close() }
        runCatching { stopHosts() }
        runCatching { desktop.close() }
    }

    /** Asks every host to stop, on its own thread, and waits at most [stopWaitMillis]: a host that hangs is left behind. */
    private fun stopHosts() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val stopping = scope.async { desktop.hosts.stopAll() }
            runBlocking { withTimeoutOrNull(stopWaitMillis) { stopping.await() } }
        } finally {
            scope.cancel()
        }
    }
}
