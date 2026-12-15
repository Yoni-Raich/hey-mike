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
import dev.androidagent.app.ui.ComputerDraft
import dev.androidagent.app.ui.FolderBrowserState
import dev.androidagent.remote.RemoteComputer
import dev.androidagent.remote.RemoteHub
import dev.androidagent.remote.RemoteSetup
import dev.androidagent.remote.RemoteStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal fun ComputerDraft.toComputer(existing: RemoteComputer?): RemoteComputer {
    val host = host.trim()
    val vpnHost = vpnHost.trim().takeIf { it.isNotEmpty() && it != host }
    val user = user.trim()
    check(host.isNotEmpty() || vpnHost != null) { "Enter the computer's home network or VPN address." }
    check(user.isNotEmpty()) { "Enter the Windows user name." }
    val port = port.trim().ifEmpty { "22" }.toIntOrNull()?.takeIf { it in 1..65535 }
        ?: kotlin.error("The port is a number from 1 to 65535.")
    check(existing != null || password.isNotEmpty()) { "Enter the password." }
    val base = existing ?: RemoteComputer(id = RemoteStore.newId(), label = host, host = host, user = user)
    return base.copy(
        label = label.trim().ifEmpty { host.ifEmpty { vpnHost.orEmpty() } }, host = host, vpnHost = vpnHost, port = port, user = user, access = access,
    )
}

internal class ComputerConnections(
    private val computers: RemoteStore,
    private val remote: RemoteHub,
    private val mutable: MutableStateFlow<AgentUiState>,
    private val viewModelScope: CoroutineScope,
    private val task: (suspend () -> Unit) -> Job,
) {
    private var pcThreadsRefreshJob: Job? = null

    /** Save a new or edited computer, then connect to it straight away. */
    fun saveComputer(draft: ComputerDraft) = task {
        val computer = draft.toComputer(draft.id?.let(computers::computer))
        val saved = withContext(Dispatchers.IO) {
            computers.save(computer, draft.password.takeIf { it.isNotEmpty() }, makeDefault = draft.isDefault)
        }
        // The old connection used the old address, password or access.
        remote.reload(saved.id)
        setUpComputer(saved.id)
    }

    fun connectComputer(id: String) = task { setUpComputer(id) }

    fun openComputers() = mutable.update { it.copy(isComputersOpen = true) }

    fun computerClaudeLogin(id: String) = remote.claudeSignIn.start(id)
    fun computerClaudeCode(id: String, code: String) = remote.claudeSignIn.submit(id, code)
    fun cancelComputerClaudeLogin(id: String) = task { remote.claudeSignIn.cancel(id) }
    fun checkComputerClaude(id: String) = remote.claudeSignIn.check(id)

    /** Connect to the computer, then pick the folder of a new project. */
    fun newProject(id: String) {
        mutable.update { it.copy(isComputersOpen = true) }
        if (remote.setup.value[id] is RemoteSetup.Working) return
        connectComputer(id)
    }

    /**
     * List every computer's conversations again, connecting in the
     * background to one not tried yet in this app run. Quiet: a failure only
     * shows on the computer's own row.
     */
    fun refreshPcThreads() {
        if (pcThreadsRefreshJob?.isActive == true) return
        pcThreadsRefreshJob = viewModelScope.launch {
            coroutineScope {
                computers.state.value.computers.forEach { computer ->
                    launch {
                        if (remote.setup.value[computer.id] == null) remote.connectQuietly(computer.id)
                        else remote.refreshThreads(computer.id, force = false)
                    }
                }
            }
        }
    }

    /** Connect to a computer from the side panel, without opening the computers screen. */
    fun reconnectComputer(id: String) = task { remote.reload(id); remote.setUp(id, install = false) }

    fun setDefaultComputer(id: String) = task { withContext(Dispatchers.IO) { computers.setDefault(id) } }

    private suspend fun setUpComputer(id: String) {
        val result = remote.setUp(id)
        // The user may have closed the sheet while it connected.
        if (result is RemoteSetup.Ready && mutable.value.isComputersOpen) {
            browseFolder(id, computers.computer(id)?.lastFolder.orEmpty())
        }
    }

    fun browseFolder(id: String, path: String) = task { listFolder(id, path) }

    private suspend fun listFolder(id: String, path: String) {
        mutable.update { state ->
            val previous = state.folderBrowser?.takeIf { it.computerId == id }
            state.copy(folderBrowser = FolderBrowserState(id, previous?.listing, loading = true))
        }
        val listing = runCatching { remote.listFolders(id, path) }
        mutable.update { state ->
            val browser = state.folderBrowser?.takeIf { it.computerId == id } ?: return@update state
            state.copy(
                folderBrowser = listing.fold(
                    { browser.copy(listing = it, loading = false, error = null) },
                    { browser.copy(loading = false, error = it.message ?: "Could not list that folder.") },
                ),
            )
        }
    }
}
