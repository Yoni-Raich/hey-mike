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
import dev.androidagent.core.CodexAccountVault
import dev.androidagent.core.EngineCapabilities
import dev.androidagent.core.EngineKind
import dev.androidagent.core.capabilities
import dev.androidagent.core.label
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.CodexAccounts
import dev.androidagent.node.CommandView
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineDefault
import dev.androidagent.node.EngineState
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RefreshModels
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RemoveCodexAccount
import dev.androidagent.node.RenameNode
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SignIn
import dev.androidagent.node.SignOut
import dev.androidagent.node.SkillView
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.SwitchCodexAccount
import dev.androidagent.node.TokenUsageView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Engines, sign-in, Codex accounts, usage, catalogs and the node's settings, rows 38–53 of
 * facts §1 (task 13).
 *
 * What this group adds to the state lives here, and `ChatStates` reads it:
 * - [engines] is `NodeState.engines`, kept by [states] (`EngineStates.kt`): runtime, sign-in,
 *   models, usage and `busy`. A chat's engine is ready when its entry is `ready`.
 * - [accounts] is `NodeState.codexAccounts`: the vault's accounts, the live one, `switching`,
 *   and each account's banked resets from the usage book.
 * - [capabilities] is what each engine can do; each kind's own `EngineKind.capabilities`.
 * - [skills] and [commands] are per chat; this task leaves them empty. [usage] is each chat's
 *   token usage, from the engine's `UsageChanged` events.
 *
 * **Intents.** The engine named must be one of the platform's, else `UNSUPPORTED`. The long ones
 * (`PrepareEngine`, `StartSignIn`, `CompleteSignIn`, `SignOut`, `SwitchCodexAccount`,
 * `RefreshAccount`, `RefreshUsage`, `RefreshModels`) answer `Accepted` once started; their work
 * runs in the node's scope and shows in state. One that would start while the same engine is
 * busy (a sign-in, a sign-out, a switch or a prepare) is `BUSY`. A failure shows as a short
 * sentence, never the exception's text: it may hold a path or a token.
 *
 * **Sign-in material** stays in the node: a sign-in's link and code are in `SignIn.InProgress`
 * only (which `forRemote` strips), the pasted code goes to the engine and nowhere else, and no
 * notice names an account file or a folder.
 *
 * **Codex accounts** need `platform.codexAccounts`. A switch is `CodexPair.swapAccount`: both
 * Codex engines close, the vault activates the account and both open again, all under the pair's
 * locks, so no app-server writes `auth.json` while the vault swaps it and none starts on the old
 * account in between. While it runs the queue is paused, a turn sent now for Codex is refused
 * ([switchingAccount]), and Codex reads signed in as unknown; a run that reaches the engine anyway
 * (a helper waking its parent, a limit's continue) waits for the swap and runs on the new account.
 * `core.switchCodexAccount` is the same switch, for a chat that ran out of usage.
 *
 * State: the flows are changed with `update`; [loginJobs] and [switching] are guarded by [lock].
 * Intents run one at a time in the gate, so a check and the mark it sets are not interleaved.
 */
internal class EngineIntents(private val core: NodeCore) {
    private val platform = core.platform

    val engines = MutableStateFlow(
        platform.engines.map { (kind, engine) -> EngineState(kind = kind.toEngine(), runtime = engine.runtime.value.toView()) },
    )

    val accounts = MutableStateFlow(CodexAccounts())

    val capabilities = MutableStateFlow<Map<EngineKind, EngineCapabilities>>(EngineKind.entries.associateWith { it.capabilities })

    val skills = MutableStateFlow<Map<String, List<SkillView>>>(emptyMap())

    val commands = MutableStateFlow<Map<String, List<CommandView>>>(emptyMap())

    val usage = MutableStateFlow<Map<String, TokenUsageView>>(emptyMap())

    val states = EngineStates(core, engines, usage)

    private val vault: CodexAccountVault? = platform.codexAccounts
    private val lock = Any()
    private val loginJobs = HashMap<EngineKind, Job>()
    private var switching = false

    /**
     * Called once at start-up, after the node fixed the runs Mike closed under, before the first
     * projection: the saved long-context choice reaches every engine, the accounts are read, and
     * each engine's runtime and events are followed. An engine whose runtime is ready is read
     * (sign-in, models, saved usage) in the node's scope, not here.
     */
    suspend fun start() {
        core.router.setLongContext(core.settings.state.value.longContext)
        states.onSignedIn = ::signedIn
        states.onCodexRecorded = ::showAccounts
        showAccounts()
        states.start()
        core.switchCodexAccount = ::switchForLimit
    }

    /** Called once by `LocalMikeNode.close`, before the node's scope ends and before the engines are closed. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is SetDefaultEngine -> setDefaultEngine(intent)
        is SetEngineDefault -> setEngineDefault(intent)
        is SetLongContext -> setLongContext(intent)
        is SetDefaultPermission -> setDefaultPermission(intent)
        is RenameNode -> renameNode(intent)
        is PrepareEngine -> prepare(intent)
        is StartSignIn -> startSignIn(intent)
        is CompleteSignIn -> completeSignIn(intent)
        is CancelSignIn -> cancelSignIn(intent)
        is SignOut -> signOut(intent)
        is AddCodexAccount -> addAccount(intent)
        is SwitchCodexAccount -> switchAccount(intent)
        is RemoveCodexAccount -> removeAccount(intent)
        is RefreshAccount -> refreshAccount(intent)
        is RefreshUsage -> refreshUsage(intent)
        is RefreshModels -> refreshModels(intent)
        else -> notThisGroup(intent)
    }

    // ---- Settings ----

    private suspend fun setDefaultEngine(intent: SetDefaultEngine): IntentResult {
        kindOf(intent.engine) ?: return unsupported(intent)
        core.settings.update { it.copy(defaultEngine = intent.engine) }
        return accepted(intent)
    }

    private suspend fun setEngineDefault(intent: SetEngineDefault): IntentResult {
        kindOf(intent.engine) ?: return unsupported(intent)
        val chosen = EngineDefault(intent.model?.takeIf { it.isNotBlank() }, intent.effort?.takeIf { it.isNotBlank() })
        core.settings.update { saved ->
            val defaults = if (chosen == EngineDefault()) saved.engineDefaults - intent.engine else saved.engineDefaults + (intent.engine to chosen)
            saved.copy(engineDefaults = defaults)
        }
        return accepted(intent)
    }

    private suspend fun setLongContext(intent: SetLongContext): IntentResult {
        core.settings.update { it.copy(longContext = intent.on) }
        core.router.setLongContext(intent.on)
        return accepted(intent)
    }

    /** Signed for the default (`signDefault`). A key that could not be read is replaced by this explicit choice. */
    private suspend fun setDefaultPermission(intent: SetDefaultPermission): IntentResult {
        if (core.seal.keyWasLost) core.seal.replaceLostKey()
        val signed = core.seal.signDefault(intent.level)
        core.settings.update { it.copy(defaultPermission = signed) }
        return accepted(intent)
    }

    private suspend fun renameNode(intent: RenameNode): IntentResult {
        val name = intent.name.trim()
        if (name.isEmpty() || name.length > MAX_NODE_NAME) return refused(intent, RefusalCode.INVALID, "A name has 1 to $MAX_NODE_NAME characters.")
        core.settings.update { it.copy(nodeName = name) }
        return accepted(intent)
    }

    // ---- Runtime and sign-in ----

    private fun prepare(intent: PrepareEngine): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        if (states.busy(kind) || !states.startPreparing(kind)) return busy(intent, kind)
        core.scope.launch {
            try {
                platform.engines.getValue(kind).prepare()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                core.requests.notice("Mike could not prepare ${kind.label}. Try again.", intentId = intent.id)
                return@launch
            } finally {
                states.endPreparing(kind)
            }
            // Only now: while the engine is marked as being prepared, its sign-in is not read.
            states.refresh(kind)
        }
        return accepted(intent)
    }

    private fun startSignIn(intent: StartSignIn): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        if ((engineOf(kind) as? CodexPair)?.usingPhone == true) return busy(intent, kind)
        if (states.busy(kind)) return busy(intent, kind)
        states.setBusy(kind, true)
        states.update(kind) { it.copy(signIn = SignIn.InProgress()) }
        val engine = engineOf(kind)
        val job = core.scope.launch {
            try {
                val status = engine.login()
                when {
                    status.signedIn -> signedIn(kind, status)
                    status.loginUrl != null || status.userCode != null -> {
                        // The node waits: for an AccountChanged that says signed in, a pasted code, or a cancel.
                        states.setWaiting(kind, true)
                        states.update(kind) { it.copy(signIn = status.toSignIn(kind)) }
                    }
                    else -> endSignIn(kind, SignIn.Failed(SIGN_IN_FAILED))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                endSignIn(kind, SignIn.Failed(SIGN_IN_FAILED))
            }
        }
        synchronized(lock) { loginJobs[kind] = job }
        return accepted(intent)
    }

    /** The code goes to the engine and nowhere else: not into state, a notice or a log. */
    private fun completeSignIn(intent: CompleteSignIn): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        if (!states.isWaiting(kind)) return refused(intent, RefusalCode.CONFLICT, "No sign-in is waiting for a code.")
        val engine = engineOf(kind)
        val code = intent.code
        val job = core.scope.launch {
            try {
                val status = engine.completeLogin(code)
                if (status.signedIn) signedIn(kind, status) else endSignIn(kind, SignIn.Failed(CODE_FAILED))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                endSignIn(kind, SignIn.Failed(CODE_FAILED))
            }
        }
        synchronized(lock) { loginJobs[kind] = job }
        return accepted(intent)
    }

    private fun cancelSignIn(intent: CancelSignIn): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        val job = synchronized(lock) { loginJobs.remove(kind) }
        val signingIn = states.isWaiting(kind) || job?.isActive == true
        if (!signingIn) return accepted(intent)
        job?.cancel()
        endSignIn(kind, SignIn.SignedOut)
        return accepted(intent)
    }

    /** A sign-in finished signed in: show it, read the catalog and usage; a Codex one is kept in the vault and reaches the chat server. */
    private suspend fun signedIn(kind: EngineKind, status: AccountStatus) {
        endSignIn(kind, status.toSignIn(kind))
        if (kind == EngineKind.CODEX) {
            vault?.let { runCatching { it.captureActive(status.label) } }
            showAccounts()
            val engine = engineOf(kind)
            if (engine is CodexPair && !chatsRun(kind)) runCatching { engine.accountChanged() }
        }
        states.showSavedUsage(kind)
        states.readModels(kind)
    }

    private fun endSignIn(kind: EngineKind, signIn: SignIn) {
        states.setWaiting(kind, false)
        synchronized(lock) { loginJobs.remove(kind) }
        states.update(kind) { it.copy(signIn = signIn, busy = false) }
    }

    private fun signOut(intent: SignOut): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        if (states.busy(kind)) return busy(intent, kind)
        if (chatsRun(kind)) return refused(intent, RefusalCode.BUSY, "Stop the ${kind.label} chats that are running first.")
        states.setBusy(kind, true)
        val engine = engineOf(kind)
        core.scope.launch {
            try {
                val temporary = engine is CodexPair && engine.usingPhone
                engine.logout()
                if (kind == EngineKind.CODEX) {
                    states.forgetUsage(kind)
                    // Signing out ends this sign-in for good, so it leaves the saved list.
                    if (!temporary) vault?.let { runCatching { it.state().activeId?.let(it::remove) } }
                    showAccounts()
                    if (engine is CodexPair) engine.accountChanged()
                } else {
                    states.forgetUsage(kind)
                }
                states.update(kind) { it.copy(signIn = SignIn.SignedOut) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                core.requests.notice("Mike could not sign out of ${kind.label}. Try again.", intentId = intent.id)
            } finally {
                states.setBusy(kind, false)
            }
        }
        return accepted(intent)
    }

    // ---- Codex accounts ----

    /** Keep the sign-in Codex is using now, under the label its account reports (`captureActive`). */
    private suspend fun addAccount(intent: AddCodexAccount): IntentResult {
        val vault = vault ?: return noAccounts(intent)
        if (states.busy(EngineKind.CODEX)) return busy(intent, EngineKind.CODEX)
        if ((engineOf(EngineKind.CODEX) as? CodexPair)?.usingPhone == true) return busy(intent, EngineKind.CODEX)
        val status = try {
            engineOf(EngineKind.CODEX).account(EngineKind.CODEX)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (status?.signedIn != true) return refused(intent, RefusalCode.NOT_READY, SIGN_IN_TO_CODEX)
        val saved = runCatching { vault.captureActive(status.label) }.getOrNull()
            ?: return refused(intent, RefusalCode.NOT_READY, SIGN_IN_TO_CODEX)
        states.update(EngineKind.CODEX) { it.copy(signIn = status.toSignIn(EngineKind.CODEX)) }
        showAccounts()
        return IntentResult.Accepted(intent.id, saved.id)
    }

    private fun switchAccount(intent: SwitchCodexAccount): IntentResult {
        val vault = vault ?: return noAccounts(intent)
        val state = runCatching { vault.state() }.getOrNull() ?: return refused(intent, RefusalCode.FAILED, SWITCH_FAILED)
        if (state.accounts.none { it.id == intent.accountId }) return refused(intent, RefusalCode.NOT_FOUND, "That account is no longer saved.")
        if (states.busy(EngineKind.CODEX)) return busy(intent, EngineKind.CODEX)
        if (chatsRun(EngineKind.CODEX)) return refused(intent, RefusalCode.BUSY, "Stop the Codex chats that are running first.")
        if (state.activeId == intent.accountId) return accepted(intent)
        markSwitching()
        core.scope.launch {
            if (!switchMarked(vault, intent.accountId)) {
                core.requests.notice(SWITCH_FAILED, intentId = intent.id)
            }
        }
        return accepted(intent)
    }

    /** `core.switchCodexAccount`: the same switch, waited for. False when it cannot run now or failed. */
    private suspend fun switchForLimit(accountId: String): Boolean {
        val vault = vault ?: return false
        if (runCatching { vault.state() }.getOrNull()?.accounts?.none { it.id == accountId } != false) return false
        if (states.busy(EngineKind.CODEX) || chatsRun(EngineKind.CODEX)) return false
        markSwitching()
        return switchMarked(vault, accountId)
    }

    /** Whether a Codex account switch runs now; a turn sent now for Codex is refused while it does. */
    fun switchingAccount(): Boolean = synchronized(lock) { switching }

    private fun markSwitching() {
        synchronized(lock) { switching = true }
        states.update(EngineKind.CODEX) { it.copy(busy = true, signIn = SignIn.Unknown) }
        showAccounts()
    }

    /** Under the marks [markSwitching] set: swap the account with Codex closed and the queue paused, then clear the marks. */
    private suspend fun switchMarked(vault: CodexAccountVault, accountId: String): Boolean {
        val queue = core.queue
        val wasPaused = queue.paused.value
        queue.pause()
        val engine = engineOf(EngineKind.CODEX)
        return try {
            // A Codex run that started after the caller's check and before the pause: not under it.
            if (chatsRun(EngineKind.CODEX)) return false
            // No app-server may write auth.json while the vault swaps it, and none may start on the
            // old account in between: the pair closes, swaps and opens again under its own locks.
            if (engine is CodexPair) {
                engine.swapAccount { vault.activate(accountId) }
            } else {
                engine.close()
                vault.activate(accountId)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        } finally {
            synchronized(lock) { switching = false }
            states.setBusy(EngineKind.CODEX, false)
            showAccounts()
            if (!wasPaused) runCatching { queue.resume() }
            states.showSavedUsage(EngineKind.CODEX)
            if (states.readAccount(EngineKind.CODEX)) {
                runCatching { engine.refreshUsage() }
                states.readModels(EngineKind.CODEX)
            }
        }
    }

    private fun removeAccount(intent: RemoveCodexAccount): IntentResult {
        val vault = vault ?: return noAccounts(intent)
        val state = runCatching { vault.state() }.getOrNull() ?: return refused(intent, RefusalCode.FAILED, "Mike could not read its saved accounts.")
        if (state.accounts.none { it.id == intent.accountId }) return refused(intent, RefusalCode.NOT_FOUND, "That account is no longer saved.")
        if (state.activeId == intent.accountId) {
            return refused(intent, RefusalCode.CONFLICT, "Switch to another account first, or sign out of this one.")
        }
        if (states.busy(EngineKind.CODEX)) return busy(intent, EngineKind.CODEX)
        vault.remove(intent.accountId)
        runCatching { states.codexBook.remove(intent.accountId) }
        showAccounts()
        return accepted(intent)
    }

    /** The vault's accounts, the switch mark and the banked resets, as `NodeState.codexAccounts`. */
    private fun showAccounts() {
        val vault = vault ?: return
        val state = runCatching { vault.state() }.getOrNull() ?: return
        val credits = runCatching { states.codexBook.all() }.getOrDefault(emptyMap())
            .mapNotNull { (id, reading) -> reading.resetCredits?.let { id to it } }.toMap()
        val marked = synchronized(lock) { switching }
        accounts.value = state.toView(marked, credits, core.clock())
    }

    // ---- Readings ----

    private fun refreshAccount(intent: RefreshAccount): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        if (states.busy(kind)) return busy(intent, kind)
        core.scope.launch {
            if (states.readAccount(kind)) runCatching { engineOf(kind).refreshUsage() }
        }
        return accepted(intent)
    }

    private fun refreshUsage(intent: RefreshUsage): IntentResult {
        val kind = kindOf(intent.engine) ?: return unsupported(intent)
        core.scope.launch {
            states.showSavedUsage(kind)
            if (!states.busy(kind) && states.stateOf(kind)?.signIn is SignIn.SignedIn) runCatching { engineOf(kind).refreshUsage() }
        }
        return accepted(intent)
    }

    private fun refreshModels(intent: RefreshModels): IntentResult {
        core.scope.launch {
            for (kind in platform.engines.keys) {
                if (states.stateOf(kind)?.signIn is SignIn.SignedIn) states.readModels(kind)
            }
        }
        return accepted(intent)
    }

    // ---- Helpers ----

    /** The platform's engine of [engine]; null when the platform has none (Antigravity, or one it lacks). */
    private fun kindOf(engine: Engine): EngineKind? = engine.toKind()?.takeIf { it in platform.engines }

    private fun engineOf(kind: EngineKind) = platform.engines.getValue(kind).engine

    /** Whether a chat of [kind] has a run, a stop under way included. */
    private fun chatsRun(kind: EngineKind): Boolean =
        platform.sessions.sessions.value.any { it.engine == kind && core.runs.stateOf(it.id)?.active == true }

    private fun accepted(intent: Intent) = IntentResult.Accepted(intent.id)

    private fun refused(intent: Intent, code: RefusalCode, message: String) = IntentResult.Refused(intent.id, code, message)

    private fun unsupported(intent: Intent) = refused(intent, RefusalCode.UNSUPPORTED, "This engine is not available on this node.")

    private fun busy(intent: Intent, kind: EngineKind) = refused(intent, RefusalCode.BUSY, "${kind.label} is busy. Try again when it is done.")

    private fun noAccounts(intent: Intent) = refused(intent, RefusalCode.UNSUPPORTED, "This node does not keep Codex accounts.")

    internal companion object {
        const val MAX_NODE_NAME = 40
        const val SIGN_IN_TO_CODEX = "Sign in to Codex in Mike first."
        const val SIGN_IN_FAILED = "Mike could not start the sign-in. Try again."
        const val CODE_FAILED = "The code did not work. Start the sign-in again."
        const val SWITCH_FAILED = "Mike could not switch to that account. Remove it and sign in again."
    }
}
