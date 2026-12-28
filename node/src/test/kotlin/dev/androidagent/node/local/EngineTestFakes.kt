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

import dev.androidagent.core.AccountStatus
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.ChatContext
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.UsageLimit
import dev.androidagent.core.UserMemoryStore
import dev.androidagent.enginecodex.ExternalChatgptTokens
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.EngineState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodeSettings
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.conformance.FakeAgentEngine
import dev.androidagent.node.conformance.workScope
import dev.androidagent.node.testkit.ScriptedRun
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import org.junit.Assert.assertEquals
import java.io.File
import java.util.Collections

/**
 * A [FakeAgentEngine] that also records what this task's tests ask of an engine: connects,
 * closes, usage reads, long context, the codes it was given, and every call in [log], tagged
 * with [name]. Its sign-in label is [label]; with [showsCode] a login answers a link and a code
 * and waits, as the real engines do.
 */
internal class TestEngine(
    val fake: FakeAgentEngine,
    private val name: String,
    private val log: MutableList<String> = Collections.synchronizedList(mutableListOf()),
) : AgentEngine by fake {
    @Volatile var label: String = "${fake.kind.name.lowercase()}-test-account"
    @Volatile var showsCode: Boolean = false
    /** The code a [showsCode] login shows; null for a sign-in that wants a code pasted back (Claude's). */
    @Volatile var loginCode: String? = "WXYZ-1234"
    @Volatile var failsCode: Boolean = false
    /**
     * An interrupt that never answers, as an engine that is stuck: the node's stop stays
     * unconfirmed. With the fake's `confirmsInterrupt` false its turn stops playing and never ends.
     */
    @Volatile var interruptHangs: Boolean = false
    /** What [refreshUsage] reports, seconds as `:core` keeps them. */
    @Volatile var limits: List<UsageLimit> = emptyList()
    val recordings: MutableList<java.io.File> = Collections.synchronizedList(mutableListOf())
    override suspend fun hears(kind: EngineKind, workspace: java.io.File, threadId: String?, model: String?, recording: java.io.File?) = name == "chat"
    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<java.io.File>, reasoningEffort: String?, skill: dev.androidagent.core.AgentSkill?,
        capabilities: dev.androidagent.core.DeviceCapabilities, planModel: String?, recording: java.io.File?,
    ): String {
        if (recording == null) return fake.startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel)
        recordings += recording
        return "heard"
    }

    val connects get() = count("connect")
    val closes get() = count("close")
    val usageReads get() = count("refreshUsage")
    val logins get() = count("login")
    val logouts get() = count("logout")
    val completes get() = count("completeLogin")
    val longContext = Collections.synchronizedList(mutableListOf<Boolean>())
    val codes = Collections.synchronizedList(mutableListOf<String>())
    val calls: List<String> get() = synchronized(log) { log.filter { it.startsWith("$name.") }.map { it.removePrefix("$name.") } }

    private fun count(call: String) = calls.count { it == call }
    private fun note(call: String) { log += "$name.$call" }

    private fun status() = AccountStatus(fake.signedIn, if (fake.signedIn) label else "")

    /**
     * With [loads], this engine stands for an app-server on Mike's Codex home: a call that finds it
     * closed starts it, and it reads the account live then ([loads]) into [loaded], as the real one
     * reads `auth.json` once at its start. [close] forgets it. Null [loads]: nothing is modelled.
     */
    @Volatile var loads: (() -> String)? = null
    @Volatile var loaded: String? = null
    /** Every account [loaded] took, in order. */
    val loadedHistory: MutableList<String> = Collections.synchronizedList(mutableListOf())

    private fun load() {
        val loads = loads ?: return
        if (loaded == null) loaded = loads().also { loadedHistory += it }
    }

    /** Each connect waits on this when set, as an engine that is wedged while it starts. */
    @Volatile var connectGate: CompletableDeferred<Unit>? = null

    override suspend fun connect() {
        note("connect")
        connectGate?.await()
        load()
    }
    override suspend fun connect(kind: EngineKind) = connect()
    override suspend fun connect(kind: EngineKind, workspace: File) = connect()
    override suspend fun account(): AccountStatus {
        load()
        return status()
    }
    override suspend fun account(kind: EngineKind): AccountStatus = account()
    override suspend fun account(kind: EngineKind, workspace: File): AccountStatus = account()

    override suspend fun login(): AccountStatus {
        load()
        note("login")
        if (showsCode) return AccountStatus(false, "Complete sign-in in your browser", "https://example.test/device", loginCode)
        fake.signedIn = true
        return status()
    }

    override suspend fun completeLogin(code: String): AccountStatus {
        load()
        note("completeLogin")
        codes += code
        check(!failsCode) { "The code $code was refused for C:\\Users\\someone\\.claude\\token" }
        fake.signedIn = true
        return status()
    }

    override suspend fun logout() {
        load()
        note("logout")
        fake.signedIn = false
    }

    override suspend fun refreshUsage() {
        load()
        note("refreshUsage")
        if (limits.isNotEmpty()) fake.emit(EngineEvent.UsageChanged(null, limits = limits))
    }

    override fun setLongContext(enabled: Boolean) {
        longContext += enabled
    }

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String {
        note("openSession")
        return fake.openSession(chat, workspace, threadId, model, tools)
    }

    override suspend fun interrupt(threadId: String, turnId: String) {
        fake.interrupt(threadId, turnId)
        if (interruptHangs) awaitCancellation()
    }

    /** Each close waits on this when set, as a process that takes its time to end. */
    @Volatile var closeGate: CompletableDeferred<Unit>? = null

    override suspend fun close() {
        note("close")
        closeGate?.await()
        loaded = null
        fake.close()
    }
}

/**
 * A node over [TestEngine]s for this task's tests, on the test's virtual time, in a temporary
 * folder with a Hebrew name. With [pair], Codex is a [CodexPair] of [account] (Mike's own sign-in)
 * and [codex] (the chat server); without, [codex] alone. With [vault], Codex accounts are kept in
 * `<data>/codex-home` and `<data>/accounts`, which the tests fill with made-up `auth.json` files.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal class EngineTestNode(
    private val test: TestScope,
    val root: File,
    val pair: Boolean = false,
    val vault: Boolean = false,
    val secrets: SecretBox = FakeSecretBox(),
    /** With it, the settings file says the user accepted the terms before the node starts. */
    consent: Boolean = true,
    /** Called before the node is made, so a test can watch the engines from their first call. */
    beforeOpen: (EngineTestNode) -> Unit = {},
) : AutoCloseable {
    private val work = test.workScope()
    val log: MutableList<String> = Collections.synchronizedList(mutableListOf())
    val storeRoot = File(root, "צומת node")
    val dataRoot = File(root, "צומת data")
    val codexHome = File(dataRoot, "codex-home")
    val codex = TestEngine(FakeAgentEngine(EngineKind.CODEX, work), "chat", log)
    val account = TestEngine(FakeAgentEngine(EngineKind.CODEX, work), "account", log)
    val claude = TestEngine(FakeAgentEngine(EngineKind.CLAUDE, work), "claude", log)
    val codexRuntime = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready"))
    val claudeRuntime = MutableStateFlow(RuntimeStatus(RuntimePhase.READY, "Ready"))
    /** Each prepare waits on this when set. */
    @Volatile var prepareGate: CompletableDeferred<Unit>? = null
    val prepares = Collections.synchronizedList(mutableListOf<EngineKind>())
    /** The tokens the chat server was given, in order. */
    val supplied = Collections.synchronizedList(mutableListOf<ExternalChatgptTokens>())

    val accounts: CodexAccountVault? = if (vault) CodexAccountVault(codexHome, File(dataRoot, "accounts")) { now() } else null

    /** The Codex engine the node runs. */
    val codexEngine: AgentEngine = if (pair) {
        CodexPair(account, codex, signIn = { _, _ -> tokens() }) { tokens, _ ->
            log += "chat.supply:${tokens.accountId}"
            supplied += tokens
        }
    } else {
        codex
    }

    lateinit var store: JvmSessionStore
        private set
    lateinit var sync: SyncStore
        private set
    lateinit var node: LocalMikeNode
        private set

    init {
        if (consent) {
            dataRoot.mkdirs()
            File(dataRoot, "settings.json").writeText("""{"consentVersion":1,"consentAt":0}""", Charsets.UTF_8)
        }
        beforeOpen(this)
        open()
    }

    private fun open() {
        store = JvmSessionStore(storeRoot)
        sync = SyncStore(store)
        val platform = NodePlatform(
            info = NodeInfo(id = "node-test", kind = NodeKind.DESKTOP, appVersion = "0.0.0-test", contractVersion = CONTRACT_VERSION, capabilities = setOf(NodeCapability.PROJECT_FOLDERS)),
            dataRoot = dataRoot,
            sessions = sync,
            meta = sync,
            engines = mapOf(
                EngineKind.CODEX to NodeEngine(codexEngine, codexRuntime, prepare = { prepare(EngineKind.CODEX) }),
                EngineKind.CLAUDE to NodeEngine(claude, claudeRuntime, prepare = { prepare(EngineKind.CLAUDE) }),
            ),
            secrets = secrets,
            memory = UserMemoryStore(File(dataRoot, "memory")) { now() },
            codexAccounts = accounts,
            defaults = NodeSettings(),
            clock = ::now,
            context = work.coroutineContext,
            engineSettings = EngineSettingsFolders.standard(emptyMap(), File(root, "בית המשתמש")),
            closeWaitMillis = 0,
        )
        node = LocalMikeNode(platform)
    }

    private suspend fun prepare(kind: EngineKind) {
        prepares += kind
        prepareGate?.await()
    }

    /** The made-up token of the account whose `auth.json` is live now: its text is the account id. */
    fun tokens(): ExternalChatgptTokens {
        val id = File(codexHome, CodexAccountVault.AUTH_FILE).takeIf { it.isFile }?.readText()?.trim() ?: "none"
        return ExternalChatgptTokens("token-$id", id)
    }

    /** Make [id]'s sign-in live, as a sign-in in Mike would: a made-up auth.json and the engine's label. */
    fun signInAs(id: String) {
        codexHome.mkdirs()
        File(codexHome, CodexAccountVault.AUTH_FILE).writeText(id)
        (if (pair) account else codex).label = "$id@example.test"
    }

    fun now(): Long = test.testScheduler.currentTime

    fun advance(millis: Long) {
        test.testScheduler.advanceTimeBy(millis)
        test.testScheduler.runCurrent()
    }

    suspend fun quiet() {
        test.testScheduler.advanceUntilIdle()
        node.settled()
    }

    suspend fun chatOn(kind: EngineKind, id: String): String {
        quiet()
        sync.createSession(kind, id)
        quiet()
        return id
    }

    /** Start a turn of [chatId] that thinks for a minute, and let it start. */
    suspend fun startRun(chatId: String, kind: EngineKind) {
        val engine = if (kind == EngineKind.CLAUDE) claude else codex
        engine.fake.script(sync.sessions.value.single { it.id == chatId }.engineThreadId, ScriptedRun.build { thinking(60_000); reply("Done") })
        node.core.queue.submit(QueuedTurn("turn-$chatId-${now()}", chatId, "Go"))
        advance(1_000)
    }

    fun engine(kind: dev.androidagent.node.Engine): EngineState = node.state.value.engines.single { it.kind == kind }

    suspend fun accepted(intent: Intent): IntentResult.Accepted = when (val result = node.perform(intent)) {
        is IntentResult.Accepted -> result
        else -> throw AssertionError("$intent was not accepted: $result")
    }

    suspend fun refused(intent: Intent, code: RefusalCode) {
        val result = node.perform(intent)
        assertEquals("$intent", code, (result as? IntentResult.Refused)?.code)
    }

    suspend fun restart() {
        node.close()
        store.close()
        open()
    }

    override fun close() {
        node.close()
        store.close()
        work.cancel()
    }
}
