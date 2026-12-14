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

package dev.androidagent.desktopapp.shell

import dev.androidagent.node.ChatState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MikeNode
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.UiRequest
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.logging.Level
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf

/**
 * The node the window shows: a stand-in while the real one starts, the real one, or a stand-in that failed.
 * [current] is a state flow, so any thread may call [ready] or [failed]; the window follows it.
 */
class NodeHolder(private val info: NodeInfo) {
    private val node = MutableStateFlow<MikeNode>(StartingNode(info))
    val current: StateFlow<MikeNode> = node.asStateFlow()

    fun ready(node: MikeNode) {
        this.node.value = node
    }

    fun failed(problem: String) {
        node.value = FailedNode(info, problem)
    }
}

/** A node that only refuses: [phase] and [problem] in its state, no chats, every intent and query refused with [code]. */
abstract class StandInNode(
    final override val info: NodeInfo,
    phase: NodePhase,
    problem: String?,
    private val code: RefusalCode,
    private val sentence: String,
) : MikeNode {
    final override val state: StateFlow<NodeState> = MutableStateFlow(NodeState(phase = phase, problem = problem)).asStateFlow()
    final override val requests: Flow<UiRequest> = emptyFlow()

    final override fun chat(chatId: String): Flow<ChatState> = flowOf(ChatState(chatId = chatId, gone = true))

    final override suspend fun perform(intent: Intent): IntentResult = IntentResult.Refused(intent.id, code, sentence)

    final override suspend fun ask(query: Query): QueryResult = QueryResult.Failed(code, sentence)
}

/** Phase STARTING, no chats; every intent Refused(NOT_READY, "Mike is starting."). */
class StartingNode(info: NodeInfo) : StandInNode(info, NodePhase.STARTING, null, RefusalCode.NOT_READY, STARTING) {
    private companion object {
        const val STARTING = "Mike is starting."
    }
}

/** Phase FAILED with [problem]; every intent Refused(FAILED, problem). */
class FailedNode(info: NodeInfo, problem: String) : StandInNode(info, NodePhase.FAILED, problem, RefusalCode.FAILED, problem)

/**
 * The sentence for a start failure; details go to the log only. The first cause in [error]'s chain that is one of
 * the known kinds decides: a session store whose lock another process holds, a `GeneralSecurityException` (DPAPI),
 * an `IOException`. Anything else names only the class of [error].
 */
fun problemOf(error: Throwable, root: File): String {
    startLog.log(Level.SEVERE, "The node could not start on ${root.path}", error)
    for (cause in generateSequence(error) { it.cause }.take(MAX_CAUSES)) {
        when {
            cause is IllegalStateException && cause.message.orEmpty().contains(STORE_IN_USE) -> return IN_USE
            cause is GeneralSecurityException -> return KEYS
            cause is IOException -> return FOLDER
        }
    }
    return "Mike could not start (${error.javaClass.simpleName.ifEmpty { "error" }})."
}

private val startLog = MikeLog.logger("mike.start")
private const val MAX_CAUSES = 16
/** What `JvmSessionStore` says when another process holds its lock. */
private const val STORE_IN_USE = "is in use by another store"
private const val IN_USE = "Mike's data is in use by another Mike."
private const val KEYS = "Windows could not open Mike's saved keys."
private const val FOLDER = "Mike could not read or write its folder."
