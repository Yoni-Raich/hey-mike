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
import dev.androidagent.core.AccountUsageBook
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LastUsageStore
import dev.androidagent.core.UsageLimit
import dev.androidagent.node.EngineState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.TokenUsageView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/**
 * The engines' share of `NodeState`: one [EngineState] per engine of the platform, in the
 * platform's order, kept in [engines] (the flow `ChatStates` reads).
 *
 * - `runtime` follows `NodeEngine.runtime`. When an engine's runtime becomes ready (at start, or
 *   after a prepare) its sign-in, models and saved usage are read ([refresh]), once the user has
 *   accepted the terms: before that no engine is asked anything.
 * - `signIn` comes from `account(kind)` and from the engine's `AccountChanged`. While a sign-in,
 *   a sign-out or a switch of that engine runs (`busy`), an `AccountChanged` is left to that work:
 *   it sets the end state itself. A sign-in that waits for the browser or a code finishes on an
 *   `AccountChanged` that says signed in.
 * - `models` is the engine's catalog, read at start, when the sign-in changes to signed in, and on
 *   `RefreshModels`. A reading that fails keeps the last list.
 * - `usage` and `usageReadAt` are the last limits the engine reported, kept in the books
 *   ([codexBook], one reading per saved Codex account; [claudeBook]) so they show after a
 *   restart. A reading's reset times are turned to milliseconds by `Mapping.kt`; `usageReadAt` is
 *   the node's clock when it came.
 * - [usage] is each chat's token usage, from the `UsageChanged` events that name its thread.
 *
 * The engines are asked directly (`platform.engines`), not through the router: these calls belong
 * to one engine, and a `CodexPair` sends them to its account engine.
 *
 * State: every flow is changed with `update`, so concurrent changes are not lost. [waiting] and
 * [preparing] are guarded by [lock]; nothing is held across a suspension.
 */
internal class EngineStates(
    private val core: NodeCore,
    private val engines: MutableStateFlow<List<EngineState>>,
    private val usage: MutableStateFlow<Map<String, TokenUsageView>>,
) {
    private val platform = core.platform
    val codexBook = AccountUsageBook(File(platform.dataRoot, "codex-usage.json"), platform.clock)
    val claudeBook = LastUsageStore(File(platform.dataRoot, "claude-usage.json"), platform.clock)
    val antigravityBook = LastUsageStore(File(platform.dataRoot, "antigravity-usage.json"), platform.clock)

    private val lock = Any()
    /** Engines whose sign-in waits for the browser or a pasted code. */
    private val waiting = HashSet<EngineKind>()
    /** Engines whose runtime is being prepared. */
    private val preparing = HashSet<EngineKind>()

    /** Called when a sign-in that waited finishes signed in: the intents' own end of a sign-in. */
    @Volatile
    var onSignedIn: suspend (EngineKind, AccountStatus) -> Unit = { _, _ -> }

    /** Called after a Codex reading went into the book, which holds the accounts' banked resets. */
    @Volatile
    var onCodexRecorded: () -> Unit = {}

    fun stateOf(kind: EngineKind): EngineState? = engines.value.firstOrNull { it.kind == kind.toEngine() }

    fun update(kind: EngineKind, change: (EngineState) -> EngineState) {
        val engine = kind.toEngine()
        engines.update { list -> list.map { if (it.kind == engine) change(it) else it } }
    }

    fun busy(kind: EngineKind): Boolean = stateOf(kind)?.busy == true || isPreparing(kind)

    fun setBusy(kind: EngineKind, busy: Boolean) = update(kind) { it.copy(busy = busy) }

    fun isWaiting(kind: EngineKind): Boolean = synchronized(lock) { kind in waiting }
    fun setWaiting(kind: EngineKind, on: Boolean) = synchronized(lock) { if (on) waiting.add(kind) else waiting.remove(kind) }

    fun isPreparing(kind: EngineKind): Boolean = synchronized(lock) { kind in preparing }

    /** Mark [kind] as preparing; false when it already was. */
    fun startPreparing(kind: EngineKind): Boolean = synchronized(lock) { preparing.add(kind) }
    fun endPreparing(kind: EngineKind) = synchronized(lock) { preparing.remove(kind) }

    fun runtimeReady(kind: EngineKind): Boolean =
        stateOf(kind)?.runtime?.stage.let { it == RuntimeStage.READY || it == RuntimeStage.RUNNING }

    /** Follow every engine's runtime and events, in the node's scope. */
    fun start() {
        for ((kind, engine) in platform.engines) {
            core.scope.launch {
                var wasReady = false
                engine.runtime.collect { status ->
                    val view = status.toView()
                    update(kind) { it.copy(runtime = view) }
                    val ready = view.stage == RuntimeStage.READY || view.stage == RuntimeStage.RUNNING
                    // Nothing is asked of an engine before the user accepted the terms.
                    if (ready && !wasReady) core.scope.launch { awaitConsent(); refresh(kind) }
                    wasReady = ready
                }
            }
            core.scope.launch {
                engine.engine.events.collect { event ->
                    when (event) {
                        is EngineEvent.AccountChanged -> onAccount(kind, event.status)
                        is EngineEvent.UsageChanged -> onUsage(kind, event)
                        else -> Unit
                    }
                }
            }
        }
    }

    /** Returns once the user has accepted the terms (at once when they had). */
    private suspend fun awaitConsent() {
        core.settings.state.first { it.consentVersion != null }
    }

    /** The engine's sign-in, then (when signed in) its models; and its saved usage. */
    suspend fun refresh(kind: EngineKind) {
        showSavedUsage(kind)
        if (readAccount(kind)) readModels(kind)
    }

    /** Read the engine's sign-in; true when it is signed in. Left alone while the engine is busy. */
    suspend fun readAccount(kind: EngineKind): Boolean {
        val engine = platform.engines[kind]?.engine ?: return false
        if (busy(kind) || isWaiting(kind)) return stateOf(kind)?.signIn is SignIn.SignedIn
        val status = reading { engine.account(kind) } ?: return false
        if (busy(kind) || isWaiting(kind)) return stateOf(kind)?.signIn is SignIn.SignedIn
        val nextSignIn = status.toSignIn(kind)
        update(kind) { current ->
            val prev = current.signIn
            val accountChanged = prev is SignIn.SignedIn &&
                (nextSignIn !is SignIn.SignedIn || nextSignIn.label != prev.label)
            current.copy(
                signIn = nextSignIn,
                models = if (accountChanged) emptyList() else current.models,
            )
        }
        return status.signedIn
    }

    /** Read the engine's model catalog, when its runtime is ready; a failure keeps the last list. */
    suspend fun readModels(kind: EngineKind) {
        val engine = platform.engines[kind]?.engine ?: return
        if (!runtimeReady(kind)) return
        val models = reading { engine.modelCatalog() } ?: return
        update(kind) { it.copy(models = models.map { model -> model.toView() }) }
    }

    /** The key under which Codex's usage is kept: the live saved account, or "codex" with none. */
    fun codexKey(): String = platform.codexAccounts?.let { runCatching { it.state().activeId }.getOrNull() } ?: CODEX_KEY

    /** Show what the books hold for [kind], as it was read last. */
    fun showSavedUsage(kind: EngineKind) {
        val reading = runCatching {
            when (kind) {
                EngineKind.CODEX -> codexBook.all()[codexKey()]?.let { it.limits to it.readAtMillis }
                EngineKind.CLAUDE -> claudeBook.read()?.let { it.limits to it.readAtMillis }
                EngineKind.ANTIGRAVITY -> antigravityBook.read()?.let { it.limits to it.readAtMillis }
            }
        }.getOrNull() ?: return
        update(kind) { it.copy(usage = reading.first.map { limit -> limit.toView() }, usageReadAt = reading.second) }
    }

    /** Forget [kind]'s usage: it belonged to an account that signed out. */
    fun forgetUsage(kind: EngineKind) {
        runCatching {
            when (kind) {
                EngineKind.CODEX -> codexBook.remove(codexKey())
                EngineKind.CLAUDE -> claudeBook.clear()
                EngineKind.ANTIGRAVITY -> antigravityBook.clear()
            }
        }
        update(kind) { it.copy(usage = emptyList(), usageReadAt = null) }
    }

    private suspend fun onAccount(kind: EngineKind, status: AccountStatus) {
        if (isWaiting(kind)) {
            if (status.signedIn) onSignedIn(kind, status)
            return
        }
        if (busy(kind)) return
        val before = stateOf(kind)?.signIn
        val nextSignIn = status.toSignIn(kind)
        val accountChanged = before is SignIn.SignedIn &&
            (nextSignIn !is SignIn.SignedIn || nextSignIn.label != before.label)
        update(kind) { it.copy(signIn = nextSignIn, models = if (accountChanged) emptyList() else it.models) }
        if (status.signedIn && (before !is SignIn.SignedIn || accountChanged)) readModels(kind)
    }

    private fun onUsage(kind: EngineKind, event: EngineEvent.UsageChanged) {
        val limits = event.limits
        if (!limits.isNullOrEmpty() || event.resetCredits != null) record(kind, limits.orEmpty(), event)
        val tokens = event.usage ?: return
        val thread = event.threadId?.takeIf { it.isNotBlank() } ?: return
        val chatId = platform.sessions.sessions.value.firstOrNull { chat ->
            chat.engineThreadId == thread || chat.parked.values.any { it.threadId == thread }
        }?.id ?: return
        usage.update { it + (chatId to tokens.toView()) }
    }

    private fun record(kind: EngineKind, limits: List<UsageLimit>, event: EngineEvent.UsageChanged) {
        runCatching {
            when (kind) {
                EngineKind.CODEX -> {
                    val key = codexKey()
                    val saved = platform.codexAccounts?.let { runCatching { it.state().accounts.map { a -> a.id } }.getOrNull() }.orEmpty() + key
                    codexBook.record(key, limits, saved, event.resetCredits)
                    onCodexRecorded()
                }
                EngineKind.CLAUDE -> claudeBook.save(limits)
                EngineKind.ANTIGRAVITY -> antigravityBook.save(limits)
            }
        }
        if (limits.isNotEmpty()) update(kind) { it.copy(usage = limits.map { limit -> limit.toView() }, usageReadAt = core.clock()) }
    }

    private suspend fun <T> reading(read: suspend () -> T): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        const val CODEX_KEY = "codex"
    }
}
