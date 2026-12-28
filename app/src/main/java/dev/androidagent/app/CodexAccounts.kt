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

import android.app.Application
import dev.androidagent.app.ui.AgentUiState
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.RuntimePhase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class CodexAccounts(
    private val app: Application,
    private val graph: AgentGraph,
    private val mutable: MutableStateFlow<AgentUiState>,
    private val task: (suspend () -> Unit) -> Job,
    private val loadModels: suspend () -> Unit,
    private val clearLimits: () -> Unit,
    private val project: () -> Unit,
) {
    private val accountChange get() = graph.accountChange

    /**
     * Sign in to one more account. The live one is saved and taken off
     * Codex first, so the device-code sign-in lands in an empty slot instead
     * of replacing it.
     */
    fun addAccount() = changeAccount("adding an account") {
        withContext(Dispatchers.IO) { graph.accounts.detach() }
        val status = graph.engine.login()
        mutable.update { it.copy(accountStatus = status, isSettingsOpen = true) }
    }

    /**
     * Make a saved account the live one. Only Codex's credentials file is
     * swapped: every chat, its thread and its history stay as they are and
     * resume under this account on the next turn. The quota shown is read
     * again, because quota is the one thing that belongs to the account.
     */
    fun switchAccount(id: String) {
        if (mutable.value.savedAccounts.activeId == id && mutable.value.accountStatus?.signedIn == true) return
        changeAccount("switching account") { activate(id) }
    }

    private suspend fun activate(id: String) {
        val account = switchAndVerify(graph.accounts, id, { graph.engine.account() }, graph.engine::close)
        mutable.update { it.copy(accountStatus = account, infoMessage = "Switched to ${account.label}. Your chats are unchanged.") }
        runCatching { graph.engine.refreshUsage() }
        runCatching { loadModels() }
    }

    fun removeAccount(id: String) = task {
        graph.accountFiles.withLock {
            withContext(Dispatchers.IO) {
                check(graph.accounts.state().activeId != id) { "Switch to another account first, or log out of this one." }
                graph.accounts.remove(id)
            }
            refreshSavedAccounts()
        }
    }

    /**
     * Codex writes auth.json while it runs, so the swap happens with the
     * app-server stopped and nothing queued able to start it again.
     */
    private fun changeAccount(what: String, block: suspend () -> Unit) = task {
        fun requireIdle() = check(!graph.coordinator.anyActive && !graph.voice.state.value.active) {
            "Wait for all chats and voice calls to finish before $what."
        }
        requireIdle()
        check(accountChange.tryLock()) { "An account change is in progress. Try again when it finishes." }
        val wasPaused = graph.queue.paused.value
        try {
            graph.queue.pause()
            mutable.update { it.copy(isSwitchingAccount = true, errorMessage = null, infoMessage = null) }
            // A usage-window start may have a sign-in lent; wait for it to come back.
            graph.accountFiles.withLock {
                requireIdle()
                clearLimits()
                project()
                graph.engine.close()
                block()
            }
        } finally {
            withContext(NonCancellable) {
                try {
                    refreshSavedAccounts()
                } finally {
                    mutable.update { it.copy(isSwitchingAccount = false) }
                    accountChange.unlock()
                    if (!wasPaused) graph.queue.resume()
                }
            }
        }
    }

    // A queued account event may describe the previous process. Read the current
    // identity and save its file under the same lock as the switch.
    suspend fun readAndRemember(announce: Boolean = false): AccountStatus = graph.accountFiles.withLock {
        val status = graph.engine.account()
        mutable.update {
            val signedIn = announce && status.signedIn && it.accountStatus?.signedIn != true
            it.copy(accountStatus = status, infoMessage = if (signedIn) "Signed in. You can start chatting." else it.infoMessage)
        }
        rememberAccount(status)
        status
    }

    private suspend fun rememberAccount(status: AccountStatus) {
        if (!status.signedIn) return
        runCatching { withContext(Dispatchers.IO) { graph.accounts.captureActive(status.label) } }.onFailure { error ->
            if (error is kotlinx.coroutines.CancellationException) throw error
            app.recordBackgroundError("saved accounts", error)
            mutable.update { it.copy(errorMessage = "You are signed in, but this account was not added to your saved accounts: ${error.message ?: "it could not be saved"}") }
        }
        refreshSavedAccounts()
    }

    suspend fun refreshSavedAccounts() {
        val saved = runCatching { withContext(Dispatchers.IO) { graph.accounts.state() } }.getOrNull() ?: return
        val changed = saved != mutable.value.savedAccounts
        mutable.update { it.copy(savedAccounts = saved) }
        withContext(Dispatchers.IO) { showResetCredits() }
        // Which account is in use, and which are saved, is on the widget too.
        if (changed) {
            dev.androidagent.app.widget.UsageWidget.refresh(app)
            withContext(Dispatchers.IO) { runCatching { graph.usageWindows.rearm() } }
        }
    }

    fun showResetCredits() {
        val credits = runCatching { graph.usageBook.all() }.getOrDefault(emptyMap())
            .mapNotNull { (id, usage) -> usage.resetCredits?.let { id to it } }.toMap()
        mutable.update { if (it.resetCredits == credits) it else it.copy(resetCredits = credits) }
    }

    fun refreshAccount() = task {
        if (graph.runtime.status.value.phase !in setOf(RuntimePhase.READY, RuntimePhase.RUNNING)) return@task
        // A switch has Codex stopped on purpose; reading now would restart it mid-swap.
        if (accountChange.isLocked) return@task
        mutable.update { it.copy(isRefreshingAccount = true) }
        try {
            readAndRemember()
            runCatching { graph.engine.refreshUsage() }
        } finally {
            mutable.update { it.copy(isRefreshingAccount = false) }
        }
    }
}
