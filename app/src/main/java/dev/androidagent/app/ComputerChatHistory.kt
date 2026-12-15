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
package dev.androidagent.app

import dev.androidagent.app.ui.AgentUiState
import dev.androidagent.core.EngineKind
import dev.androidagent.core.SessionStore
import dev.androidagent.remote.RemoteHub
import dev.androidagent.remote.ClaudeHistorySync
import dev.androidagent.remote.ClaudeReaderException
import dev.androidagent.remote.ClaudeDesktopUnknownException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal fun AgentUiState.withComputerSync(sessionId: String, busy: Boolean, problem: String?) = copy(
    pcBusyChats = if (busy) pcBusyChats + sessionId else pcBusyChats - sessionId,
    pcSyncProblems = if (problem == null) pcSyncProblems - sessionId else pcSyncProblems + (sessionId to problem),
)

/** One owner for the per-chat locks, history refresh and Desktop handoff. */
internal class ComputerChatHistory(
    private val sessions: SessionStore,
    private val remote: RemoteHub,
    private val mutable: MutableStateFlow<AgentUiState>,
    private val running: (String) -> Boolean,
) {
    private val pcSyncLocks = mutableMapOf<String, Mutex>()

    /**
     * The Claude session a computer chat runs on, once it has one. Every
     * Claude thread of a chat bound to a computer lives on that computer:
     * imported ones, ones Mike started there, and ones from builds that did
     * not record the engine in the binding yet.
     */
    private fun computerClaudeThread(id: String): String? {
        if (remote.store.binding(id) == null) return null
        return sessions.sessions.value.firstOrNull { it.id == id }?.takeIf { it.engine == EngineKind.CLAUDE }?.engineThreadId
    }

    fun isComputerClaude(id: String): Boolean = computerClaudeThread(id) != null

    /** What the last look at a computer chat found: held elsewhere or not, and what went wrong if anything. */
    fun syncState(sessionId: String, busy: Boolean, problem: String?) = mutable.update {
        it.withComputerSync(sessionId, busy, problem)
    }

    /** Why sending is held back in [sessionId], in words that name the real cause. */
    fun pcBlockedReason(sessionId: String): String =
        mutable.value.pcSyncProblems[sessionId] ?: "Close this session in Claude on the computer before sending in Mike."

    suspend fun refreshClaudeHistory(sessionId: String) {
        if (!isComputerClaude(sessionId) || running(sessionId)) return
        pcSyncLocks.getOrPut(sessionId) { Mutex() }.withLock {
            if (running(sessionId)) return@withLock
            var binding = remote.store.binding(sessionId) ?: return@withLock
            val thread = computerClaudeThread(sessionId) ?: return@withLock
            // Park, never drop, the Codex thread this chat may have on the computer.
            binding.opened(EngineKind.CLAUDE, thread).takeIf { it != binding }?.let { bound ->
                binding = bound
                withContext(Dispatchers.IO) { remote.store.bind(sessionId, bound) }
            }
            // A session brought in from the computer may have another writer, so
            // not knowing fails closed. A chat Mike started keeps working as it
            // did before it could be synced.
            val imported = binding.importedFromPc == true
            mutable.update { it.copy(pcSyncing = it.pcSyncing + sessionId) }
            try {
                val snapshot = try {
                    remote.readClaudeSnapshot(binding.computerId, thread)
                } catch (failure: ClaudeReaderException) {
                    if (failure.missing && !imported) {
                        // Its first turn never reached Claude Code: nothing to read, nobody else to wait for.
                        syncState(sessionId, busy = false, problem = null)
                        return@withLock
                    }
                    if (!failure.history) throw failure
                    // The text cannot be shown, but Claude itself still has the whole session.
                    val busy = remote.isClaudeThreadBusy(binding.computerId, thread)
                    syncState(sessionId, busy, "Earlier messages from the computer can't be shown here: ${failure.message}. Claude still has them.")
                    return@withLock
                }
                val busy = snapshot.busy
                val history = snapshot.messages
                if (remote.store.binding(sessionId) != binding || running(sessionId)) return@withLock
                val local = withContext(Dispatchers.IO) { sessions.messages(sessionId).first() }
                if (binding.importedFromPc != true) withContext(Dispatchers.IO) {
                    remote.adoptLocalClaudeHistory(binding.computerId, thread, history, local)
                }
                val owned = withContext(Dispatchers.IO) { remote.ownedClaudeMessages(binding.computerId, thread) }
                ClaudeHistorySync.additions(sessionId, binding.computerId, thread, history, local, owned).forEach {
                    if (running(sessionId)) return@withLock
                    sessions.append(it)
                }
                syncState(sessionId, busy, problem = null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) {
                // Shown above the composer, where it stays until it is solved.
                syncState(sessionId, busy = imported, problem = "Mike couldn't check this session on the computer: ${failure.message}")
            } finally { mutable.update { it.copy(pcSyncing = it.pcSyncing - sessionId) } }
        }
    }

    suspend fun openClaudeDesktop(sessionId: String) {
        check(!running(sessionId)) { "Wait for this chat to finish before opening Desktop." }
        check(isComputerClaude(sessionId)) { "This chat is not a Claude session on a computer." }
        mutable.update { it.copy(pcDesktopOpening = it.pcDesktopOpening + sessionId) }
        try {
            refreshClaudeHistory(sessionId)
            check(!running(sessionId)) { "Wait for this chat to finish before opening Desktop." }
            check(sessionId !in mutable.value.pcBusyChats) { pcBlockedReason(sessionId) }
            val binding = remote.store.binding(sessionId) ?: kotlin.error("This chat no longer runs on a computer.")
            val thread = computerClaudeThread(sessionId) ?: kotlin.error("Send a message first to create the Claude session.")
            try {
                remote.openClaudeDesktop(binding.computerId, thread)
            } catch (unknown: ClaudeDesktopUnknownException) {
                // It may be open there now. Sending waits for a check that
                // finds nobody else writing; the handoff is not tried again on its own.
                syncState(sessionId, busy = true, problem = unknown.message)
                return
            }
            mutable.update { it.copy(pcBusyChats = it.pcBusyChats + sessionId, infoMessage = "Opening the same session in Claude Desktop. Close it there, then refresh here to continue in Mike.") }
        } finally { mutable.update { it.copy(pcDesktopOpening = it.pcDesktopOpening - sessionId) } }
    }
}
