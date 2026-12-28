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

package dev.androidagent.desktop.app

import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.node.ChatState
import dev.androidagent.node.FileRef
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.MikeNode
import dev.androidagent.node.NodeState
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.UiRequest
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A refused intent, with the intent itself, for whoever shows refusals. */
data class Refusal(val intent: Intent, val result: IntentResult.Refused)

/**
 * The only way a screen reaches the node. Every screen gets the one client of the window.
 *
 * - [state] is the node's own state flow: nothing here patches it. After [perform], wait for the
 *   flow; never read state right after it (constraints).
 * - [chat] shares one collection of a chat among the panes that show it.
 * - [perform] queues: the intents run one at a time in the order [perform] was called, as the
 *   contract asks of one UI. Their callbacks run in [scope], in the same order; give the UI scope
 *   (the Swing dispatcher) so a callback may change `AppState`. Every refused intent also goes to
 *   [refusals]. A node that throws counts as `Refused(FAILED)`; a callback that throws is
 *   reported to the thread's uncaught-exception handler and the queue goes on. Cancelling [scope] ends the
 *   queue: intents not yet performed are dropped and their callbacks never run.
 *
 * [env] gives the intent ids ([newId]).
 */
class NodeClient(val node: MikeNode, private val scope: CoroutineScope, private val env: AppEnvironment) {
    val state: StateFlow<NodeState> = node.state

    /** What the node asks this UI to do; the node's own flow. Collect it once, in the shell. */
    val requests: Flow<UiRequest> = node.requests

    private val refused = MutableSharedFlow<Refusal>(extraBufferCapacity = REFUSAL_BUFFER, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Every `Refused` result, with its intent, after its callback ran. Not replayed to a late collector. */
    val refusals: SharedFlow<Refusal> = refused.asSharedFlow()

    private val queue = Channel<Pending>(Channel.UNLIMITED)
    private val lock = Any()
    private val chats = HashMap<String, StateFlow<ChatState?>>()

    init {
        scope.launch {
            for (pending in queue) {
                val result = performNow(pending.intent)
                try {
                    pending.onResult(result)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    // A callback that throws is a bug; report it and keep the queue going.
                    Thread.currentThread().let { it.uncaughtExceptionHandler.uncaughtException(it, t) }
                }
                if (result is IntentResult.Refused) refused.tryEmit(Refusal(pending.intent, result))
            }
        }
    }

    /** A fresh intent id, from `AppEnvironment.newId`. */
    fun newId(): String = env.newId()

    /**
     * One chat, shared: every pane that shows [chatId] gets this same flow, and the node's
     * `chat` flow is collected once while at least one of them collects it. It is null until the
     * first value, and null again once nobody shows the chat. A chat that is gone gives one
     * value with `gone = true`; the node's flow ends there, and this flow is released, so a later
     * call makes a new one.
     */
    fun chat(chatId: String): StateFlow<ChatState?> = synchronized(lock) {
        chats[chatId]?.let { return it }
        lateinit var shared: StateFlow<ChatState?>
        shared = node.chat(chatId)
            .onEach { if (it.gone) release(chatId, shared) }
            .stateIn(scope, SharingStarted.WhileSubscribed(stopTimeoutMillis = 0, replayExpirationMillis = 0), null)
        chats[chatId] = shared
        shared
    }

    /** Queue [intent]; [onResult] gets the node's answer. See the class comment for the order. */
    fun perform(intent: Intent, onResult: (IntentResult) -> Unit = {}) {
        queue.trySend(Pending(intent, onResult))
    }

    /** A read with no side effect. A node that throws answers `Failed(FAILED)`. */
    suspend fun ask(query: Query): QueryResult = try {
        node.ask(query)
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        QueryResult.Failed(RefusalCode.FAILED, t.message ?: t.javaClass.simpleName)
    }

    /** The file [ref] names on this machine; null when the node is not a [LocalNode], or the file is gone. */
    fun localFile(ref: FileRef): File? = (node as? LocalNode)?.localFile(ref)

    private fun release(chatId: String, flow: StateFlow<ChatState?>) {
        synchronized(lock) { if (chats[chatId] === flow) chats.remove(chatId) }
    }

    private suspend fun performNow(intent: Intent): IntentResult = try {
        node.perform(intent)
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        IntentResult.Refused(intent.id, RefusalCode.FAILED, t.message ?: t.javaClass.simpleName)
    }

    private class Pending(val intent: Intent, val onResult: (IntentResult) -> Unit)

    private companion object {
        const val REFUSAL_BUFFER = 64
    }
}
