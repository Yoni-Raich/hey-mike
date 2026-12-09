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

import dev.androidagent.node.ChatState
import dev.androidagent.node.FileRef
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.UiRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Where an intent comes from: Mike's own window, or a UI on another machine. */
sealed interface Origin {
    /** A UI in the node's own process. */
    data object Local : Origin

    /** A UI on another machine, as a later stage's server names it. */
    data class Remote(val uiId: String) : Origin
}

/**
 * The node: the one implementation of [LocalNode] on top of `:core`. Everything that differs
 * between a phone and a computer comes in through [NodePlatform].
 *
 * It runs on its own scope, on `platform.context`, which [close] ends. It starts at once: the
 * state is `STARTING` until start-up is over and the first projection is built, then `READY`.
 * Intents performed meanwhile wait for start-up.
 */
class LocalMikeNode(platform: NodePlatform) : LocalNode, AutoCloseable {
    private val scope = CoroutineScope(platform.context + SupervisorJob(platform.context[Job]))
    internal val core = NodeCore(platform, scope)
    private val closed = AtomicBoolean(false)

    init {
        scope.launch { core.start() }
    }

    override val info: NodeInfo = platform.info
    override val state: StateFlow<NodeState> = core.states.state
    override val requests: Flow<UiRequest> = core.requests.flow

    override fun chat(chatId: String): Flow<ChatState> = core.states.chat(chatId)

    /** An intent of the UI in this process. */
    override suspend fun perform(intent: Intent): IntentResult = perform(intent, Origin.Local)

    /** An intent from a UI that is not on this computer. */
    suspend fun perform(intent: Intent, origin: Origin): IntentResult = core.gate.perform(intent, origin)

    override suspend fun ask(query: Query): QueryResult = try {
        core.queries.answer(query)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        QueryResult.Failed(RefusalCode.FAILED, IntentGate.FAILED)
    }

    override fun localFile(ref: FileRef): File? = core.refs.resolve(ref)?.takeIf { it.isFile }

    /**
     * For tests: no intent is in the gate and every projection has caught up. It lets the node's
     * other work run while it waits, and gives up with an error rather than wait for ever.
     */
    internal suspend fun settled() {
        var turns = 0
        while (true) {
            core.gate.idle()
            if (core.gate.isIdle && core.states.caughtUp()) return
            if (!scope.coroutineContext[Job]!!.isActive) return
            check(++turns < MAX_SETTLE_TURNS) { "The node's projections did not catch up." }
            yield()
        }
    }

    /**
     * Ends the node: the gate answers every waiting and later intent `Refused(FAILED)`, the groups
     * close, the scope ends and the engines are closed. The store is not closed: the platform owns
     * it. Safe to call more than once.
     */
    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        core.gate.close()
        runBlocking { runCatching { core.closeGroups() } }
        scope.cancel()
        runBlocking { runCatching { core.router.close() } }
    }

    private companion object {
        const val MAX_SETTLE_TURNS = 1_000_000
    }
}
