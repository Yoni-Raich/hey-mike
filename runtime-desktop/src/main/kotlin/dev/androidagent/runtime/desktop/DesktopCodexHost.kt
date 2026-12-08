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
package dev.androidagent.runtime.desktop

import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs Mike's pinned Codex app-server on a computer, one process at a time per host.
 *
 * [codexHome] not null: Mike's own Codex home (`DesktopPaths.codexHome`, the account server). [codexHome] null: the
 * user's own Codex home, config, skills and MCP servers, whatever [inherited] says, including a `CODEX_HOME` the user
 * has set (the chat server). The working folder is [homeDirectory], `DesktopPaths.codexScratch`.
 */
class DesktopCodexHost internal constructor(
    private val paths: DesktopPaths,
    private val installer: CodexPackageInstaller,
    private val codexHome: File?,
    private val inherited: () -> Map<String, String>,
    /** The command for the app-server executable; [appServerCommand] in production. */
    private val command: (executable: File) -> List<String>,
) : RuntimeHost {
    constructor(
        paths: DesktopPaths,
        installer: CodexPackageInstaller,
        codexHome: File? = null,
        inherited: () -> Map<String, String> = System::getenv,
    ) : this(paths, installer, codexHome, inherited, { executable -> appServerCommand(executable) })

    private val version: String = installer.version
    private val state = MutableStateFlow(if (installer.isInstalled()) ready() else missing())
    override val status: StateFlow<RuntimeStatus> = state.asStateFlow()
    override val homeDirectory: File = paths.codexScratch

    /** One start or stop at a time. */
    private val lock = Mutex()

    /** Guards [current] together with the status that belongs to it. */
    private val statusLock = Any()
    private var current: Process? = null

    /**
     * Installs Mike's Codex when it is not there yet: `PREPARING` with the download's progress, then `READY`, or
     * `ERROR` with the message and the exception thrown on. When already installed, nothing changes and nothing starts.
     */
    override suspend fun prepare() {
        if (withContext(Dispatchers.IO) { installer.isInstalled() }) {
            // Installed meanwhile (by another host): an old "missing" or failure no longer holds.
            synchronized(statusLock) {
                val phase = state.value.phase
                if (phase == RuntimePhase.MISSING || phase == RuntimePhase.ERROR) state.value = ready()
            }
            return
        }
        state.value = preparing(null)
        try {
            installer.ensureInstalled { progress -> state.value = preparing(progress) }
        } catch (cancelled: CancellationException) {
            state.value = if (installer.isInstalled()) ready() else missing()
            throw cancelled
        } catch (failure: Exception) {
            state.value = RuntimeStatus(RuntimePhase.ERROR, (failure as? CodexInstallException)?.message ?: INSTALL_FAILED)
            throw failure
        }
        state.value = ready()
    }

    /**
     * Ends an earlier process of this host, prepares, and starts `<executable> --listen stdio://` in [homeDirectory]
     * with Codex's environment. A start failure is an `ERROR` status ("Codex did not start: <reason>") and the
     * exception is thrown on.
     */
    override suspend fun startAppServer(): Process = lock.withLock {
        stopLocked()
        prepare()
        val process = withContext(Dispatchers.IO + NonCancellable) {
            try {
                Files.createDirectories(homeDirectory.toPath())
                codexHome?.let { Files.createDirectories(it.toPath()) }
                EngineProcesses.start(command(installer.executable), homeDirectory, DesktopEnvironment.codex(inherited(), codexHome))
            } catch (failure: Exception) {
                state.value = RuntimeStatus(RuntimePhase.ERROR, "Codex did not start: ${reason(failure)}", version = version)
                throw failure
            }
        }
        synchronized(statusLock) {
            current = process
            state.value = RuntimeStatus(RuntimePhase.RUNNING, "Codex $version is running", version = version)
        }
        process.onExit().thenAccept { exited(process) }
        if (!currentCoroutineContext().isActive) {
            // Cancelled while starting: the caller never gets the process, so it must not outlive this call.
            stopLocked()
            currentCoroutineContext().ensureActive()
        }
        process
    }

    /** Ends the current process and its tree; `READY`. Safe to call twice and with nothing running: then nothing changes. */
    override suspend fun stop() {
        lock.withLock {
            if (stopLocked()) {
                synchronized(statusLock) { if (current == null) state.value = ready() }
            }
        }
    }

    /** Ends the current process, if any, and waits for it. True when there was one. */
    private suspend fun stopLocked(): Boolean {
        val process = synchronized(statusLock) { current.also { current = null } } ?: return false
        withContext(Dispatchers.IO + NonCancellable) {
            EngineProcesses.stop(listOf(process), STOP_GRACE_MILLIS)
            runCatching { process.waitFor(STOP_WAIT_SECONDS, TimeUnit.SECONDS) }
        }
        return true
    }

    /** The process ended by itself, unless [stop] or a newer start already let go of it. */
    private fun exited(process: Process) {
        synchronized(statusLock) {
            if (current !== process) return
            current = null
            val code = runCatching { process.exitValue() }.getOrNull()
            state.value = ready("Codex stopped (exit $code)")
        }
    }

    private fun ready(message: String = "Codex $version") = RuntimeStatus(RuntimePhase.READY, message, version = version)

    private fun missing() = RuntimeStatus(RuntimePhase.MISSING, "Codex is not downloaded yet")

    private fun preparing(progress: Float?) = RuntimeStatus(RuntimePhase.PREPARING, "Downloading Codex", progress)

    /** A short reason: the JDK puts the system's own words in the cause of a failed start. */
    private fun reason(failure: Throwable): String =
        (failure.cause?.message ?: failure.message ?: failure.javaClass.simpleName).lineSequence().first().trim().take(160)

    internal companion object {
        private const val INSTALL_FAILED = "Codex could not be installed."
        private const val STOP_GRACE_MILLIS = 2_000L
        private const val STOP_WAIT_SECONDS = 5L

        /** `[<executable>, "--listen", "stdio://"]`. */
        internal fun appServerCommand(executable: File): List<String> = listOf(executable.path, "--listen", "stdio://")
    }
}
