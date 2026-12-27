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
import dev.androidagent.core.AdbStatus
import dev.androidagent.core.AgentCommand
import dev.androidagent.core.AgentEngine
import dev.androidagent.core.AgentModel
import dev.androidagent.core.AgentSkill
import dev.androidagent.core.ChatContext
import dev.androidagent.core.CompactResult
import dev.androidagent.core.DeviceCapabilities
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineTurn
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.enginecodex.ExternalChatgptTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * The two Codex engines of a computer as one. Public: plan 2E builds it.
 *
 * - **The account engine** runs on Mike's own Codex home. It alone is asked to [login], [logout],
 *   [completeLogin], [account] and [refreshUsage]. Of its events only `AccountChanged` and a
 *   `UsageChanged` that names no thread pass on: anything else it says (a failure of its own
 *   process) is about sign-in, not about a chat, and must not end a chat's run.
 * - **The chat engine** runs on the computer's own Codex configuration with no sign-in of its own.
 *   It takes everything about threads, turns, catalogs and answers, [setLongContext] and
 *   [endProcess]. Every event of it passes on except `AccountChanged`, which is dropped: its
 *   sign-in is the token Mike gave it, never one to show. It is never sent a login or a logout.
 * - **[connect]** connects the account engine. When Mike is signed in there, it gives the chat
 *   engine Mike's token (`supply(signIn(false, null))`, with a refresh that asks
 *   `signIn(true, previousAccountId)`), then connects it. When Mike is signed out the chat engine
 *   is not touched, and [openSession] (and every other call that would start it) fails with
 *   "Sign in to ChatGPT in Mike first." There is no fallback to the user's own Codex login.
 * - **[accountChanged]**, after an account switch or a sign-out, closes the chat engine: its next
 *   use is given the token of the account that is live then. [close] closes both.
 *
 * The token is given before every call that may start the chat engine, not once: a chat server
 * that ended and started again holds no token, and must never fall back to the user's own login.
 * `ensureExternalAuth` skips a token the running server already holds. The chat engine is built
 * with `EngineProfile(externalAuthOnly = true)`: a chat server that ends between the supply and the
 * call, and is started again inside the call, is given the last token before any thread or turn
 * request, and a server with no token refuses them (`CodexEngine.NO_EXTERNAL_TOKEN`).
 *
 * **An account switch** is [swapAccount]: under [lock] and [accountLock] it closes both engines,
 * lets the caller swap `auth.json`, and opens them again on the account live then. Every way to the
 * account engine (each call above, the token read of [connect], the chat server's refresh) takes
 * [accountLock], and every way to the chat engine but a running turn's own calls goes through
 * [ready], which takes [lock]: so nothing starts either engine on the old account while the file
 * is swapped, and a call that comes during the swap waits for it and then uses the new account.
 *
 * State: none of its own. [lock] orders the account engine's connect, the supply and the chat
 * engine's connect, so two callers never interleave them, and keeps [accountChanged] and
 * [swapAccount] out of them. [accountLock] is taken inside [lock], never the other way, and is
 * never held across a call to the chat engine: the chat server asks its refresh on its own reader,
 * which must not wait for a lock held by someone who waits for that reader.
 */
class CodexPair(
    private val account: AgentEngine,
    private val chat: AgentEngine,
    /** Mike's current token: `PhoneAccountTokens(accountEngine, File(codexHome, "auth.json"))::current`. */
    private val signIn: suspend (refresh: Boolean, previousAccountId: String?) -> ExternalChatgptTokens,
    /** How long [close] waits for a call that holds the pair's lock before it closes the engines anyway. */
    private val closeLockWaitMillis: Long = 5_000,
    /** `chatEngine::ensureExternalAuth`. */
    private val supply: suspend (ExternalChatgptTokens, refresh: suspend (String?) -> ExternalChatgptTokens) -> Unit,
) : AgentEngine {
    private val lock = Mutex()
    private val accountLock = Mutex()

    private class Borrowed(val id: String, val current: suspend () -> ExternalChatgptTokens)
    @Volatile private var borrowed: Borrowed? = null
    val usingPhone get() = borrowed != null

    suspend fun usePhone(id: String, current: suspend () -> ExternalChatgptTokens) = lock.withLock {
        accountLock.withLock {
            account.connect()
            check(!account.account().signedIn && borrowed == null)
            chat.close()
            borrowed = Borrowed(id, current)
        }
    }

    suspend fun releasePhone(id: String) = lock.withLock {
        if (borrowed?.id == id) {
            borrowed = null
            chat.close()
        }
    }

    override val events: Flow<EngineEvent> = merge(
        account.events.filter { it is EngineEvent.AccountChanged || (it is EngineEvent.UsageChanged && it.threadId.isNullOrBlank()) },
        chat.events.filter { it !is EngineEvent.AccountChanged },
    )

    /** After an account switch or a sign-out: the chat server must be given a token again before its next use. */
    suspend fun accountChanged() {
        lock.withLock { chat.close() }
    }

    /**
     * Switch Mike's Codex account: under the pair's locks, close the chat engine and the account
     * engine, run [swap] (the vault's `activate`), and open both again on the account that is live
     * then. A failure of [swap] is thrown after the engines are closed; a failure to open them
     * again is not: the next use opens them and reports it.
     */
    suspend fun swapAccount(swap: () -> Unit) {
        lock.withLock {
            check(!usingPhone)
            try {
                chat.close()
            } finally {
                accountLock.withLock {
                    account.close()
                    swap()
                }
            }
            try {
                readyLocked()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The account is swapped; the next use tries again and says what went wrong.
            }
        }
    }

    override suspend fun connect() {
        ready()
    }

    /** Connect the account engine; when signed in, supply the token and connect the chat engine. True when the chat engine may be used. */
    private suspend fun ready(): Boolean = lock.withLock { readyLocked() }

    private suspend fun readyLocked(): Boolean {
        borrowed?.let { lease ->
            val tokens = lease.current()
            supply(tokens) { error("Reconnect the phone to renew Codex access.") }
            chat.connect()
            return true
        }
        val tokens = accountLock.withLock {
            account.connect()
            if (!account.account().signedIn) return false
            signIn(false, null)
        }
        // Every time, not once: a chat server that ended and started again has no token, and
        // must never run on the user's own login. The supply skips a token it already holds.
        supply(tokens) { previous -> accountLock.withLock { signIn(true, previous) } }
        chat.connect()
        return true
    }

    /** The chat engine, given Mike's token; fails with the sentence when Mike is signed out. */
    private suspend fun chatEngine(): AgentEngine {
        check(ready()) { SIGN_IN_FIRST }
        return chat
    }

    override suspend fun account(): AccountStatus = accountLock.withLock { if (usingPhone) AccountStatus(true, "Phone (temporary)") else account.account() }
    override suspend fun refreshUsage() = accountLock.withLock { if (!usingPhone) account.refreshUsage() }
    override suspend fun login(): AccountStatus = accountLock.withLock {
        check(!usingPhone)
        account.login()
    }
    override suspend fun logout() {
        val lease = borrowed
        if (lease != null) releasePhone(lease.id) else accountLock.withLock { account.logout() }
    }
    override suspend fun completeLogin(code: String): AccountStatus = accountLock.withLock { account.completeLogin(code) }

    override fun setLongContext(enabled: Boolean) = chat.setLongContext(enabled)

    override suspend fun models(): List<String> = chatEngine().models()
    override suspend fun modelCatalog(): List<AgentModel> = chatEngine().modelCatalog()
    override suspend fun skillCatalog(workspace: File, forceReload: Boolean): List<AgentSkill> = chatEngine().skillCatalog(workspace, forceReload)
    override suspend fun commandCatalog(workspace: File, forceReload: Boolean): List<AgentCommand> =
        chatEngine().commandCatalog(workspace, forceReload)

    override suspend fun openSession(workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        chatEngine().openSession(workspace, threadId, model, tools)

    override suspend fun openSession(chat: ChatContext, workspace: File, threadId: String?, model: String?, tools: List<ToolDefinition>): String =
        chatEngine().openSession(chat, workspace, threadId, model, tools)

    override suspend fun forkSession(
        chat: ChatContext, workspace: File, sourceThreadId: String, point: String, model: String?, tools: List<ToolDefinition>,
    ): String? = chatEngine().forkSession(chat, workspace, sourceThreadId, point, model, tools)

    override suspend fun turnPoint(threadId: String, turnId: String): String? = chat.turnPoint(threadId, turnId)
    override suspend fun earlierTurns(workspace: File, threadId: String): List<EngineTurn> = chat.earlierTurns(workspace, threadId)
    override suspend fun retireThread(threadId: String) = chat.retireThread(threadId)

    override suspend fun renameThread(threadId: String, title: String) = chatEngine().renameThread(threadId, title)
    override suspend fun threadName(threadId: String): String? = chatEngine().threadName(threadId)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>): String =
        chatEngine().startTurn(threadId, prompt, images)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?): String =
        chatEngine().startTurn(threadId, prompt, images, reasoningEffort)

    override suspend fun startTurn(threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?): String =
        chatEngine().startTurn(threadId, prompt, images, reasoningEffort, skill)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, adbStatus: AdbStatus,
    ): String = chatEngine().startTurn(threadId, prompt, images, reasoningEffort, skill, adbStatus)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?, capabilities: DeviceCapabilities,
    ): String = chatEngine().startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?,
    ): String = chatEngine().startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel)

    override suspend fun startTurn(
        threadId: String, prompt: String, images: List<File>, reasoningEffort: String?, skill: AgentSkill?,
        capabilities: DeviceCapabilities, planModel: String?, recording: File?,
    ): String = chatEngine().startTurn(threadId, prompt, images, reasoningEffort, skill, capabilities, planModel, recording)

    override suspend fun hears(kind: EngineKind, workspace: File, threadId: String?, model: String?, recording: File?): Boolean =
        chatEngine().hears(kind, workspace, threadId, model, recording)

    override suspend fun compact(threadId: String): CompactResult? = chatEngine().compact(threadId)
    override suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean = chatEngine().seedHistory(threadId, turns)

    // A running turn's own calls: the chat engine already holds a token, and none of them may start it again.
    override suspend fun steer(threadId: String, turnId: String, prompt: String) = chat.steer(threadId, turnId, prompt)
    override suspend fun interrupt(threadId: String, turnId: String) = chat.interrupt(threadId, turnId)
    override suspend fun answerTool(requestId: String, result: ToolResult) = chat.answerTool(requestId, result)
    override suspend fun answerApproval(requestId: String, allow: Boolean) = chat.answerApproval(requestId, allow)
    override suspend fun endProcess(threadId: String) = chat.endProcess(threadId)

    /**
     * Closes both; the next use connects them again, and gives the chat engine a token again. It
     * waits for [lock] at most [closeLockWaitMillis]: a connect stuck in a wedged engine holds the
     * lock, and the node's close must still end the engines. Then it closes both without the lock;
     * the stuck call fails as its engine ends.
     */
    override suspend fun close() {
        borrowed = null
        val locked = withTimeoutOrNull(closeLockWaitMillis) { lock.lock() } != null
        try {
            try {
                chat.close()
            } finally {
                account.close()
            }
        } finally {
            if (locked) lock.unlock()
        }
    }

    companion object {
        const val SIGN_IN_FIRST = "Sign in to ChatGPT in Mike first."
    }
}
