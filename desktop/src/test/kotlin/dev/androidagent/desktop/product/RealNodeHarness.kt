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

package dev.androidagent.desktop.product

import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatMetaStore
import dev.androidagent.core.ChatSession
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.CompactResult
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionStore
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.MikeApp
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Refusal
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.TEST_NOW
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.ChatState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.LocalNode
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.ToolCallingEngine
import dev.androidagent.node.local.EngineSettingsFolders
import dev.androidagent.node.local.LocalMikeNode
import dev.androidagent.node.local.NodeEngine
import dev.androidagent.node.local.NodePlatform
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.node.testkit.nodeViolations
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import java.io.File
import java.nio.file.Files
import java.util.Collections
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.serialization.json.JsonObject

/**
 * A UI test of the whole app on [LocalMikeNode]: a [JvmSessionStore] under a temporary folder named
 * "צומת", [FakeAgentEngine]s for CODEX and CLAUDE with READY runtimes, an in-test [SecretBox], the
 * test scheduler as the node's context and clock.
 *
 * The node is built the way the product builds it (`DesktopNodeFactory`): one folder, "צומת", is
 * the store's, the node's data root and its store root; the memory is in its `memory` folder; a
 * Codex account vault, an updater and the engines' settings folders are given (temporary folders
 * under a home named "בית" stand for the user's). What the product has and this harness does not:
 * real engines and their hosts, the chat-folder sweep, a real window and the tray.
 *
 * - [signedIn] true: the terms are accepted in the node's settings file before it starts and both
 *   engines are signed in. False: a fresh node (no terms, both engines signed out), for first run.
 * - The node's work runs on [UiTest.scope], on the test's virtual time; its clock is that time
 *   from [TEST_NOW], and so is the environment's. The client runs on the UI's own scope.
 * - An engine takes [ENGINE_ANSWER_MS] to answer an interrupt or a compact; with
 *   `confirmsInterrupt` false an interrupt never returns, so the stop stays unconfirmed.
 * - The store's calls are waited for on the caller's thread ([SyncStore]), so no write finishes
 *   behind the scheduler's back.
 * - [RealNodeTest.restartNode] closes node and store, opens both on the same folder, and draws a
 *   new app from the preferences the old one saved, as a start of the product does.
 *
 * Every test ends with [RealNodeTest.violations] of the node's state empty.
 */
fun realNodeTest(signedIn: Boolean = true, block: RealNodeTest.() -> Unit) =
    uiTest(1440, 900, 1f) {
        val harness = RealNodeHarness(this, signedIn)
        try {
            harness.start()
            harness.block()
            harness.settle()
        } finally {
            harness.close()
        }
    }

/** A test of the whole app on the real node. See [realNodeTest]. */
interface RealNodeTest : UiTest {
    val node: LocalMikeNode
    val codex: FakeAgentEngine
    val claude: FakeAgentEngine
    val ui: AppState

    /** Every Refused the client saw, in order. */
    fun refused(): List<Refusal>

    /** Close node and store, open both again on the same folder, recompose. */
    fun restartNode()

    // ---- Beside the brief's shape ----

    /** The window's environment: its platform is [platform]. */
    val env: AppEnvironment

    /** Answers the folder picker. */
    val platform: FakePlatform

    /** A temporary folder for project folders, named with a space and Hebrew letters. */
    val projects: File

    /** Every intent the UI sent, in order. */
    fun sent(): List<Intent>

    /** Advance by zero until the node, the client and the screen stop changing. */
    fun settle()

    /** Virtual time on by [millis], then [settle]. */
    fun pass(millis: Long)

    /** Each chat's state now, read from the node. */
    fun chatStates(): List<ChatState>

    /** `nodeViolations` of the node's state and its chats. */
    fun violations(): List<String>
}

/** What the client sees: the node, with every intent and every refusal recorded. */
private class RecordingNode(val inner: LocalMikeNode, private val intents: MutableList<Intent>, private val refusals: MutableList<Refusal>) :
    LocalNode by inner {
    override suspend fun perform(intent: Intent): IntentResult {
        intents += intent
        val result = inner.perform(intent)
        if (result is IntentResult.Refused) refusals += Refusal(intent, result)
        return result
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private class RealNodeHarness(private val test: UiTest, signedIn: Boolean) : RealNodeTest, UiTest by test {
    private val scheduler = (test.scope.coroutineContext[ContinuationInterceptor] as TestDispatcher).scheduler
    private val work = CoroutineScope(test.scope.coroutineContext + SupervisorJob(test.scope.coroutineContext.job))
    private val clock: () -> Long = { TEST_NOW + scheduler.currentTime }
    private val root: File = Files.createTempDirectory("mike-e10").toFile()
    private val folder = File(root, "צומת")
    private val home = File(root, "בית")
    private val intents: MutableList<Intent> = Collections.synchronizedList(mutableListOf())
    private val refusals: MutableList<Refusal> = Collections.synchronizedList(mutableListOf())
    private val prefs = MemoryPrefsStore(UiPrefs())
    private val secrets = TestSecretBox()

    override val platform = FakePlatform()
    override val env: AppEnvironment = testEnvironment(clock = clock, platform = platform, look = FakeSystemLook(), prefs = prefs)
    override val projects: File = File(root, "פרויקטים שלי").also { it.mkdirs() }
    override val codex = FakeAgentEngine(EngineKind.CODEX, work).also { it.signedIn = signedIn }
    override val claude = FakeAgentEngine(EngineKind.CLAUDE, work).also { it.signedIn = signedIn }

    private class Live(val node: LocalMikeNode, val store: JvmSessionStore, val seen: RecordingNode, val ui: AppState)

    private var live: Live? by mutableStateOf(null)

    override val node: LocalMikeNode get() = live!!.node
    override val ui: AppState get() = live!!.ui

    init {
        folder.mkdirs()
        home.mkdirs()
        if (signedIn) File(folder, "settings.json").writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
    }

    fun start() {
        live = open(AppState(prefs.load()))
        test.setContent {
            val now = live ?: return@setContent
            key(now) {
                // The client runs on the UI's scope, as in the real window.
                val uiScope = rememberCoroutineScope()
                val client = remember { NodeClient(now.seen, uiScope, env) }
                MikeApp(client, now.ui, env)
            }
        }
        settle()
        check(node.state.value.phase == NodePhase.READY) { "The node did not start: ${node.state.value.phase}" }
    }

    private fun open(state: AppState): Live {
        val store = JvmSessionStore(folder)
        val sync = SyncStore(store)
        val platform = NodePlatform(
            info = NodeInfo("node-e10", NodeKind.DESKTOP, "0.0.0-test", CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS)),
            dataRoot = folder,
            sessions = sync,
            meta = sync,
            engines = mapOf(EngineKind.CODEX to ready(codex), EngineKind.CLAUDE to ready(claude)),
            secrets = secrets,
            memory = UserMemoryStore(File(folder, "memory")) { clock() },
            codexAccounts = CodexAccountVault(File(root, "codex-home"), File(root, "accounts")) { clock() },
            updater = TestUpdater,
            defaults = NodeSettings(nodeName = "Test computer"),
            clock = clock,
            context = work.coroutineContext,
            storeRoot = folder,
            engineSettings = EngineSettingsFolders.standard(emptyMap(), home),
            // The node's work runs on the test's scheduler, which close's thread cannot drive.
            closeWaitMillis = 0,
        )
        val node = LocalMikeNode(platform)
        return Live(node, store, RecordingNode(node, intents, refusals), state)
    }

    override fun refused(): List<Refusal> = synchronized(refusals) { refusals.toList() }

    override fun sent(): List<Intent> = synchronized(intents) { intents.toList() }

    override fun restartNode() {
        val old = live!!
        prefs.save(old.ui.toPrefs())
        old.node.close()
        scheduler.runCurrent()
        old.store.close()
        live = open(AppState(prefs.load()))
        settle()
        check(node.state.value.phase == NodePhase.READY) { "The node did not start again: ${node.state.value.phase}" }
    }

    override fun settle() {
        var last: Any? = null
        var stable = 0
        repeat(MAX_SETTLE) {
            test.advance(0)
            val now = listOf(live?.node?.state?.value, intents.size, refusals.size, live?.ui?.toasts?.toList(), live?.ui?.screen)
            if (now == last) {
                if (++stable >= 2) return
            } else {
                stable = 0
            }
            last = now
        }
    }

    override fun pass(millis: Long) {
        test.advance(millis)
        settle()
    }

    override fun chatStates(): List<ChatState> {
        val ids = node.state.value.chats.map { it.id }
        val reads = ids.map { id -> work.async { node.chat(id).first { !it.loading } } }
        repeat(MAX_SETTLE) {
            if (reads.all { it.isCompleted }) return reads.map { it.getCompleted() }
            test.advance(0)
        }
        reads.forEach { it.cancel() }
        throw AssertionError("The node did not give every chat's state.")
    }

    override fun violations(): List<String> {
        settle()
        return nodeViolations(node.state.value, chatStates())
    }

    fun close() {
        live?.let { now ->
            runCatching { now.node.close() }
            runCatching { scheduler.runCurrent() }
            runCatching { now.store.close() }
        }
        work.cancel()
        root.deleteRecursively()
    }

    private fun ready(engine: FakeAgentEngine) =
        NodeEngine(EngineTimes(engine), MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready")), prepare = {})

    companion object {
        const val MAX_SETTLE = 200

        /** How long an engine takes to answer an interrupt or a compact, virtual milliseconds. */
        const val ENGINE_ANSWER_MS = 100L
    }

    /**
     * [fake] as an engine that takes a moment to answer: an interrupt or a compact answers after
     * [ENGINE_ANSWER_MS], and an interrupt it does not confirm never returns (core gives up on it
     * after its grace, and the stop stays unconfirmed), as the node's own harness has it.
     * A script may call a tool of Mike (`tool("session_agents", …)`).
     */
    private class EngineTimes(private val fake: FakeAgentEngine) : AgentEngine by ToolCallingEngine(fake) {
        override suspend fun interrupt(threadId: String, turnId: String) {
            delay(ENGINE_ANSWER_MS)
            fake.interrupt(threadId, turnId)
            if (!fake.confirmsInterrupt) awaitCancellation()
        }

        override suspend fun compact(threadId: String): CompactResult? {
            delay(ENGINE_ANSWER_MS)
            return fake.compact(threadId)
        }
    }
}

/** An updater that never finds anything: the product has one, so the node does not refuse the update intents. */
private object TestUpdater : NodeUpdater {
    override val state = MutableStateFlow(AppUpdate())
    override suspend fun check() = Unit
    override suspend fun download() = Unit
    override suspend fun install() = Unit
}

/** A [SecretBox] for tests: a marker, then the bytes turned with a fixed mask. */
private class TestSecretBox : SecretBox {
    override fun seal(plain: ByteArray): ByteArray = MARK + plain.map { (it.toInt() xor MASK).toByte() }

    override fun open(sealed: ByteArray): ByteArray {
        check(sealed.size >= MARK.size && sealed.copyOfRange(0, MARK.size).contentEquals(MARK)) { "Not sealed by this box." }
        return sealed.copyOfRange(MARK.size, sealed.size).map { (it.toInt() xor MASK).toByte() }.toByteArray()
    }

    private companion object {
        val MARK = "test-box:".toByteArray()
        const val MASK = 0x5A
    }
}

/**
 * [inner] with every suspending call waited for on the caller's thread, so the test scheduler
 * never goes idle while the store is still writing (as the node's own harness has it).
 */
private class SyncStore(private val inner: JvmSessionStore) : SessionStore by inner, ChatMetaStore by inner {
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
    override suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta = runBlocking { inner.update(sessionId, change) }
}
