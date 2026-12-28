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
import dev.androidagent.core.ChatCopy
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.CompactResult
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatMetaStore
import dev.androidagent.core.ChatSession
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionStore
import dev.androidagent.core.TurnPoint
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.NodeHarness
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * - [quiet] runs every timer due within [QUIET_HORIZON] and waits for `node.settled()`, until
 *   none is due: a turn that waits for the user stays waiting, as the suites' harness contract
 *   says, though core ends an unanswered `ask_user` after 8 minutes (the scheduler's own idle
 *   would jump there). The node's work runs on a [TimedTestDispatcher] that knows its timers.
 *   [restart] closes node and store and opens both again on the same folders.
 * - Each engine takes [ENGINE_ANSWER_MS] of virtual time to answer an interrupt or a compact, as a
 *   real one does, so a UI sees STOPPING and the compaction ([EngineTimes]). With [stopConfirms]
 *   false an interrupt is never answered: core counts an interrupt that returns as confirmed, so
 *   only one that does not return leaves a stop unconfirmed.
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
    /** What the node tells when a chat needs the user. */
    private val notifier: NodeNotifier = NodeNotifier.None,
    /** With a vault, Codex accounts are kept in `<data>/codex-home` and `<data>/accounts` ([accounts]). */
    vault: Boolean = false,
    /**
     * With it, the settings file says the user accepted the terms before the node starts: before
     * that the node asks no engine anything, so no chat would be ready.
     */
    consent: Boolean = true,
) : NodeHarness {
    private val dispatcher = TimedTestDispatcher(StandardTestDispatcher(test.testScheduler), test.testScheduler)
    private val work = CoroutineScope(SupervisorJob(test.backgroundScope.coroutineContext.job) + dispatcher)
    val storeRoot = File(root, "צומת node")
    val dataRoot = File(root, "צומת data")

    /** Stands for the user's home: the engines' standard settings folders are under it. Never the real home. */
    val userHome = File(root, "בית המשתמש")
    val codex = FakeAgentEngine(EngineKind.CODEX, work)
    val claude = FakeAgentEngine(EngineKind.CLAUDE, work)

    /** Codex's home of the vault: its `auth.json` is the live account. */
    val codexHome = File(dataRoot, "codex-home")

    /** The node's saved Codex accounts, when the harness was made with a vault. */
    val accounts: CodexAccountVault? = if (vault) CodexAccountVault(codexHome, File(dataRoot, "accounts")) { now() } else null

    /** Each `NodePlatform.wake` call: its id and time (null cancels), in order, across restarts. */
    val wakes: MutableList<Pair<String, Long?>> = java.util.Collections.synchronizedList(mutableListOf())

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
        if (consent) {
            val settings = File(dataRoot, "settings.json")
            if (!settings.exists()) {
                dataRoot.mkdirs()
                settings.writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
            }
        }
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
            codexAccounts = accounts,
            wake = { id, at -> wakes += id to at },
            clock = ::now,
            context = work.coroutineContext,
            storeRoot = storeRoot,
            notifier = notifier,
            engineSettings = EngineSettingsFolders.standard(emptyMap(), userHome),
            // The node's work runs on the test's scheduler, which close's thread cannot drive.
            closeWaitMillis = 0,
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
        val scheduler = test.testScheduler
        repeat(MAX_QUIET_STEPS) {
            scheduler.runCurrent()
            node.settled()
            scheduler.runCurrent()
            val next = dispatcher.nextDeadline() ?: return
            val now = scheduler.currentTime
            if (next > now + QUIET_HORIZON) return
            if (next > now) scheduler.advanceTimeBy(next - now)
        }
        throw AssertionError("The node never went quiet: a timer is set again and again within ${QUIET_HORIZON} ms.")
    }

    override suspend fun restart(): Boolean {
        node.close()
        // What the closed node still does as it is cancelled (a run's last words) goes to the store before it closes.
        test.testScheduler.runCurrent()
        store.close()
        open()
        return true
    }

    /** Close the node and its store, let [millis] of virtual time pass with Mike closed, and open both again. */
    suspend fun restartAfter(millis: Long) {
        node.close()
        test.testScheduler.runCurrent()
        store.close()
        test.testScheduler.advanceTimeBy(millis)
        test.testScheduler.runCurrent()
        open()
    }

    override fun close() {
        node.close()
        test.testScheduler.runCurrent()
        store.close()
        work.cancel()
    }

    /**
     * [inner] as an engine that takes a moment to answer: an interrupt or a compact answers after
     * [ENGINE_ANSWER_MS], and an interrupt that [fake] does not confirm never returns (core gives
     * up on it after its grace, and the stop stays unconfirmed).
     */
    private class EngineTimes(private val inner: AgentEngine, private val fake: FakeAgentEngine) : AgentEngine by inner {
        override suspend fun interrupt(threadId: String, turnId: String) {
            delay(ENGINE_ANSWER_MS)
            inner.interrupt(threadId, turnId)
            if (!fake.confirmsInterrupt) awaitCancellation()
        }

        override suspend fun compact(threadId: String): CompactResult? {
            delay(ENGINE_ANSWER_MS)
            return inner.compact(threadId)
        }
    }

    internal companion object {
        /** How long an engine of the harness takes to answer an interrupt or a compact, virtual milliseconds. */
        const val ENGINE_ANSWER_MS = 100L

        /** How far [quiet] runs time on: past any scripted step, short of a wait on the user (8 minutes for a question). */
        const val QUIET_HORIZON = 5 * 60_000L
        const val MAX_QUIET_STEPS = 100_000
    }

    private fun ready(engine: FakeAgentEngine) =
        NodeEngine(EngineTimes(wrap(engine), engine), MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready")), prepare = {}, forgetChat = { forgotten += engine.kind to it })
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
    override suspend fun oweFrom(sessionId: String, since: Long) = runBlocking { inner.oweFrom(sessionId, since) }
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
    override suspend fun replaceFrom(messageId: String, replacement: ChatMessage) = runBlocking { inner.replaceFrom(messageId, replacement) }
    override suspend fun copySession(sessionId: String, messageId: String, inclusive: Boolean, title: String): ChatCopy =
        runBlocking { inner.copySession(sessionId, messageId, inclusive, title) }
    override suspend fun turnPoints(sessionId: String): List<TurnPoint> = runBlocking { inner.turnPoints(sessionId) }
    override suspend fun saveTurnPoint(point: TurnPoint) = runBlocking { inner.saveTurnPoint(point) }
    override suspend fun lastSaid(sessionId: String): String? = runBlocking { inner.lastSaid(sessionId) }
    override suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta = runBlocking { inner.update(sessionId, change) }
}
