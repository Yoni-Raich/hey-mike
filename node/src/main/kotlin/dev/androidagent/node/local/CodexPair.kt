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
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.HandoffTurn
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.enginecodex.ExternalChatgptTokens
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * State: none of its own. [lock] orders the account engine's connect, the supply and the chat
 * engine's connect, so two callers never interleave them, and keeps [accountChanged] out of them.
 */
class CodexPair(
    private val account: AgentEngine,
    private val chat: AgentEngine,
    /** Mike's current token: `PhoneAccountTokens(accountEngine, File(codexHome, "auth.json"))::current`. */
    private val signIn: suspend (refresh: Boolean, previousAccountId: String?) -> ExternalChatgptTokens,
    /** `chatEngine::ensureExternalAuth`. */
    private val supply: suspend (ExternalChatgptTokens, refresh: suspend (String?) -> ExternalChatgptTokens) -> Unit,
) : AgentEngine {
    private val lock = Mutex()

    override val events: Flow<EngineEvent> = merge(
        account.events.filter { it is EngineEvent.AccountChanged || (it is EngineEvent.UsageChanged && it.threadId.isNullOrBlank()) },
        chat.events.filter { it !is EngineEvent.AccountChanged },
    )

    /** After an account switch or a sign-out: the chat server must be given a token again before its next use. */
    suspend fun accountChanged() {
        lock.withLock { chat.close() }
    }

    override suspend fun connect() {
        ready()
    }

    /** Connect the account engine; when signed in, supply the token and connect the chat engine. True when the chat engine may be used. */
    private suspend fun ready(): Boolean = lock.withLock {
        account.connect()
        if (!account.account().signedIn) return@withLock false
        // Every time, not once: a chat server that ended and started again has no token, and
        // must never run on the user's own login. The supply skips a token it already holds.
        supply(signIn(false, null)) { previous -> signIn(true, previous) }
        chat.connect()
        true
    }

    /** The chat engine, given Mike's token; fails with the sentence when Mike is signed out. */
    private suspend fun chatEngine(): AgentEngine {
        check(ready()) { SIGN_IN_FIRST }
        return chat
    }

    override suspend fun account(): AccountStatus = account.account()
    override suspend fun refreshUsage() = account.refreshUsage()
    override suspend fun login(): AccountStatus = account.login()
    override suspend fun logout() = account.logout()
    override suspend fun completeLogin(code: String): AccountStatus = account.completeLogin(code)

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

    override suspend fun compact(threadId: String): CompactResult? = chatEngine().compact(threadId)
    override suspend fun seedHistory(threadId: String, turns: List<HandoffTurn>): Boolean = chatEngine().seedHistory(threadId, turns)

    // A running turn's own calls: the chat engine already holds a token, and none of them may start it again.
    override suspend fun steer(threadId: String, turnId: String, prompt: String) = chat.steer(threadId, turnId, prompt)
    override suspend fun interrupt(threadId: String, turnId: String) = chat.interrupt(threadId, turnId)
    override suspend fun answerTool(requestId: String, result: ToolResult) = chat.answerTool(requestId, result)
    override suspend fun answerApproval(requestId: String, allow: Boolean) = chat.answerApproval(requestId, allow)
    override suspend fun endProcess(threadId: String) = chat.endProcess(threadId)

    /** Closes both; the next use connects them again, and gives the chat engine a token again. */
    override suspend fun close() {
        lock.withLock {
            try {
                chat.close()
            } finally {
                account.close()
            }
        }
    }

    companion object {
        const val SIGN_IN_FIRST = "Sign in to ChatGPT in Mike first."
    }
}
