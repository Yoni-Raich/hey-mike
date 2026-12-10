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

import dev.androidagent.core.EngineKind
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * I3 of the review: `LocalMikeNode.close` on a node whose work runs on real threads
 * (`Dispatchers.Default`), as a computer's does, over the real store in a folder with a Hebrew name.
 * These tests wait on real time, a fraction of a second each, because close itself does.
 */
class NodeCloseTest {
    @get:Rule val temp = TemporaryFolder()

    private val engines = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var store: JvmSessionStore
    private val storeRoot get() = File(temp.root, "צומת node")

    /** Each forgetChat waits on this when set, as a platform that takes its time to forget a chat. */
    @Volatile private var forgetGate: CompletableDeferred<Unit>? = null
    private val forgetting = CompletableDeferred<Unit>()

    @After
    fun end() {
        engines.cancel()
        runCatching { store.close() }
    }

    private fun node(): LocalMikeNode {
        store = JvmSessionStore(storeRoot)
        val dataRoot = File(temp.root, "צומת data")
        fun engine(kind: EngineKind) = NodeEngine(
            FakeAgentEngine(kind, engines),
            MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready")),
            prepare = {},
            forgetChat = {
                forgetting.complete(Unit)
                forgetGate?.await()
            },
        )
        val node = LocalMikeNode(
            NodePlatform(
                info = NodeInfo("node-test", NodeKind.DESKTOP, "0.0.0-test", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
                dataRoot = dataRoot,
                sessions = store,
                meta = store,
                engines = mapOf(EngineKind.CODEX to engine(EngineKind.CODEX), EngineKind.CLAUDE to engine(EngineKind.CLAUDE)),
                secrets = FakeSecretBox(),
                memory = UserMemoryStore(File(dataRoot, "memory")),
                storeRoot = storeRoot,
                closeWaitMillis = 5_000,
            ),
        )
        runBlocking { withTimeout(10_000) { node.state.first { it.phase == NodePhase.READY } } }
        return node
    }

    /** Close on another thread, as an app's exit does; answers how long it took, in milliseconds. */
    private fun closeOnAThread(node: LocalMikeNode): Long {
        val started = System.nanoTime()
        val thread = Thread { node.close() }
        thread.start()
        thread.join(30_000)
        check(!thread.isAlive) { "close did not end" }
        return (System.nanoTime() - started) / 1_000_000
    }

    @Test
    fun `the intent that runs at close is waited for and answered with what it did`() = runBlocking<Unit> {
        val node = node()
        val chatId = (node.perform(CreateChat("create", folder = null)) as IntentResult.Accepted).value!!
        forgetGate = CompletableDeferred()
        val answer = async(Dispatchers.Default) { node.perform(DeleteChat("delete", chatId)) }
        withTimeout(10_000) { forgetting.await() }
        // The delete is half-way, in the platform's forgetChat, when Mike closes; it ends 300 ms later.
        launch(Dispatchers.Default) {
            delay(300)
            forgetGate!!.complete(Unit)
        }
        closeOnAThread(node)
        assertEquals("The delete was done and is answered so", IntentResult.Accepted("delete"), withTimeout(10_000) { answer.await() })
        assertNull("The chat is gone", store.getSession(chatId))
    }

    @Test
    fun `an intent still running past the bound is answered that it may have taken effect`() = runBlocking<Unit> {
        val node = node()
        val chatId = (node.perform(CreateChat("create", folder = null)) as IntentResult.Accepted).value!!
        forgetGate = CompletableDeferred()
        val answer = async(Dispatchers.Default) { node.perform(DeleteChat("delete", chatId)) }
        withTimeout(10_000) { forgetting.await() }
        closeOnAThread(node)
        assertEquals(
            IntentResult.Refused("delete", dev.androidagent.node.RefusalCode.FAILED, IntentGate.CLOSED_MIDWAY),
            withTimeout(10_000) { answer.await() },
        )
        forgetGate!!.complete(Unit)
    }

    @Test
    fun `a last write under way when Mike closes lands before close returns`() = runBlocking<Unit> {
        val node = node()
        val chatId = (node.perform(CreateChat("create", folder = null)) as IntentResult.Accepted).value!!
        val writing = CompletableDeferred<Unit>()
        // As a run's end or a steered message: a write the node finishes even as it is cancelled.
        node.core.scope.launch {
            withContext(NonCancellable) {
                writing.complete(Unit)
                delay(300)
                store.saveComposerDraft(chatId, "the last words")
            }
        }
        withTimeout(10_000) { writing.await() }
        closeOnAThread(node)
        store.close()
        store = JvmSessionStore(storeRoot)
        assertEquals("the last words", store.composerDraft(chatId))
    }
}
