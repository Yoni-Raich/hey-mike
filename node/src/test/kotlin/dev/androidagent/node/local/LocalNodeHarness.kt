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
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatMetaStore
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionStore
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.NodeHarness
import dev.androidagent.node.conformance.workScope
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestScope
import kotlinx.serialization.json.JsonObject
import java.io.File

/**
 * The suites' [NodeHarness] over the real node, [LocalMikeNode].
 *
 * - The store is a [JvmSessionStore] in `<root>/צומת node`; the node's own files are in
 *   `<root>/צומת data`. Both names hold a space and Hebrew letters on purpose.
 * - Two [FakeAgentEngine]s, one for Codex and one for Claude, both ready, on the test's virtual
 *   time; [secrets] is a [FakeSecretBox] unless a test gives another before [restart].
 * - The node's context and clock are the test's scheduler.
 * - [script] gives the script to the engine of the chat for its next turn: to the chat's thread
 *   when it has one, else to the next new thread of that engine.
 * - [quiet] is the scheduler's idle plus `node.settled()`; [restart] closes node and store and
 *   opens both again on the same folders, and lets what the closed node still writes at that
 *   moment finish first.
 *
 * The store's writes run on its own threads. So that "quiet" means what it says, the node is
 * given the store through [SyncStore], which waits for each call on the caller's thread: no
 * write of the store finishes behind the scheduler's back.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class LocalNodeHarness(
    private val test: TestScope,
    val root: File,
    var secrets: SecretBox = FakeSecretBox(),
    /** What the node is given for each fake engine; a test may put a wrapper around it. */
    private val wrap: (FakeAgentEngine) -> AgentEngine = { it },
) : NodeHarness {
    private val work = test.workScope()
    val storeRoot = File(root, "צומת node")
    val dataRoot = File(root, "צומת data")
    val codex = FakeAgentEngine(EngineKind.CODEX, work)
    val claude = FakeAgentEngine(EngineKind.CLAUDE, work)

    /** Each `NodeEngine.forgetChat` call: the engine's kind and the chat's id, in order, across restarts. */
    val forgotten: MutableList<Pair<EngineKind, String>> = java.util.Collections.synchronizedList(mutableListOf())
    val info = NodeInfo(
        id = "node-test",
        kind = NodeKind.DESKTOP,
        appVersion = "0.0.0-test",
        contractVersion = CONTRACT_VERSION,
        capabilities = setOf(NodeCapability.PROJECT_FOLDERS),
    )

    lateinit var store: JvmSessionStore
        private set

    /** What the node was given: [store] seen through [SyncStore]. */
    lateinit var platform: NodePlatform
        private set

    override lateinit var node: LocalMikeNode
        private set

    init {
        open()
    }

    private fun open() {
        store = JvmSessionStore(storeRoot)
        val sync = SyncStore(store)
        platform = NodePlatform(
            info = info,
            dataRoot = dataRoot,
            sessions = sync,
            meta = sync,
            engines = mapOf(EngineKind.CODEX to ready(codex), EngineKind.CLAUDE to ready(claude)),
            secrets = secrets,
            memory = UserMemoryStore(File(dataRoot, "memory")) { now() },
            clock = ::now,
            context = work.coroutineContext,
            storeRoot = storeRoot,
        )
        node = LocalMikeNode(platform)
    }

    override fun now(): Long = test.testScheduler.currentTime

    override fun advance(millis: Long) {
        test.testScheduler.advanceTimeBy(millis)
        test.testScheduler.runCurrent()
    }

    override fun script(chatId: String, run: ScriptedRun) {
        val session = store.sessions.value.firstOrNull { it.id == chatId }
        val engine = if (session?.engine == EngineKind.CLAUDE) claude else codex
        engine.script(session?.engineThreadId, run)
    }

    override var stopConfirms: Boolean
        get() = codex.confirmsInterrupt && claude.confirmsInterrupt
        set(value) {
            codex.confirmsInterrupt = value
            claude.confirmsInterrupt = value
        }

    override suspend fun quiet() {
        test.testScheduler.advanceUntilIdle()
        node.settled()
    }

    override suspend fun restart(): Boolean {
        node.close()
        // A run the close cancelled still writes its end (in NonCancellable) at this moment of
        // virtual time: let it, before the store closes under it. The clock does not move.
        test.testScheduler.runCurrent()
        store.close()
        open()
        return true
    }

    override fun close() {
        node.close()
        test.testScheduler.runCurrent()
        store.close()
        work.cancel()
    }

    private fun ready(engine: FakeAgentEngine) =
        NodeEngine(wrap(engine), MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready")), prepare = {}, forgetChat = { forgotten += engine.kind to it })
}

/**
 * [inner] with every suspending call waited for on the caller's thread, so a test scheduler never
 * goes idle while the store is still writing. Everything else is [inner]'s own.
 */
internal class SyncStore(private val inner: JvmSessionStore) : SessionStore by inner, ChatMetaStore by inner {
    override suspend fun createSession(engine: EngineKind): ChatSession = runBlocking { inner.createSession(engine) }
    override suspend fun createSession(): ChatSession = runBlocking { inner.createSession() }
    override suspend fun createChildSession(parentSessionId: String, engine: EngineKind, title: String): ChatSession =
        runBlocking { inner.createChildSession(parentSessionId, engine, title) }
    override suspend fun setParent(sessionId: String, parentSessionId: String) = runBlocking { inner.setParent(sessionId, parentSessionId) }
    override suspend fun setModelChoice(sessionId: String, model: String?, reasoningEffort: String?) =
        runBlocking { inner.setModelChoice(sessionId, model, reasoningEffort) }
    override suspend fun loadAgentTasks(): List<SessionAgentTask> = runBlocking { inner.loadAgentTasks() }
    override suspend fun saveAgentTask(task: SessionAgentTask) = runBlocking { inner.saveAgentTask(task) }
    override suspend fun getSession(id: String): ChatSession? = runBlocking { inner.getSession(id) }
    override suspend fun append(message: ChatMessage) = runBlocking { inner.append(message) }
    override suspend fun updateMessage(id: String, text: String, state: String) = runBlocking { inner.updateMessage(id, text, state) }
    override suspend fun setThread(sessionId: String, threadId: String) = runBlocking { inner.setThread(sessionId, threadId) }
    override suspend fun setEngine(sessionId: String, engine: EngineKind) = runBlocking { inner.setEngine(sessionId, engine) }
    override suspend fun markCaughtUp(sessionId: String) = runBlocking { inner.markCaughtUp(sessionId) }
    override suspend fun rename(sessionId: String, title: String) = runBlocking { inner.rename(sessionId, title) }
    override suspend fun setAutomaticTitle(sessionId: String, title: String, complete: Boolean): Boolean =
        runBlocking { inner.setAutomaticTitle(sessionId, title, complete) }
    override suspend fun deleteSession(sessionId: String) = runBlocking { inner.deleteSession(sessionId) }
    override suspend fun createSession(engine: EngineKind, id: String): ChatSession = runBlocking { inner.createSession(engine, id) }
    override suspend fun appendTrace(sessionId: String, entry: JsonObject) = runBlocking { inner.appendTrace(sessionId, entry) }
    override suspend fun saveComposerDraft(sessionId: String, text: String) = runBlocking { inner.saveComposerDraft(sessionId, text) }
    override suspend fun composerDraft(sessionId: String): String? = runBlocking { inner.composerDraft(sessionId) }
    override suspend fun loadQueuedTurns(): List<QueuedTurn> = runBlocking { inner.loadQueuedTurns() }
    override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) = runBlocking { inner.saveQueuedTurns(turns) }
    override suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta = runBlocking { inner.update(sessionId, change) }
}
