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
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    private val probeDispatcher: CoroutineDispatcher = Dispatchers.IO,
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
     *
     * It runs outside the host's start lock, so it writes a status only while this host has no live process: a
     * prepare that waited in the installer while a start finished never covers that start's `RUNNING`.
     */
    override suspend fun prepare() {
        if (withContext(probeDispatcher) { installer.isInstalled() }) {
            // Installed meanwhile (by another host): an old "missing" or failure no longer holds.
            synchronized(statusLock) {
                val phase = state.value.phase
                if (current == null && (phase == RuntimePhase.MISSING || phase == RuntimePhase.ERROR)) state.value = ready()
            }
            return
        }
        setWhileIdle(preparing(null))
        try {
            installer.ensureInstalled { progress -> setWhileIdle(preparing(progress)) }
        } catch (cancelled: CancellationException) {
            val installed = withContext(NonCancellable + Dispatchers.IO) { installer.isInstalled() }
            setWhileIdle(if (installed) ready() else missing())
            throw cancelled
        } catch (failure: Exception) {
            setWhileIdle(RuntimeStatus(RuntimePhase.ERROR, (failure as? CodexInstallException)?.message ?: INSTALL_FAILED))
            throw failure
        }
        setWhileIdle(ready())
    }

    /** Sets [status] unless this host has a live process, whose `RUNNING` stays. */
    private fun setWhileIdle(status: RuntimeStatus) {
        synchronized(statusLock) { if (current == null) state.value = status }
    }

    /**
     * Ends an earlier process of this host, prepares, and starts `<executable> --listen stdio://` in [homeDirectory]
     * with Codex's environment. A start failure is an `ERROR` status ("Codex did not start: <reason>") and the
     * exception is thrown on.
     *
     * The status says `RUNNING` exactly while this host has a live process in `current`, and a process this host
     * started is either in `current` or ended. A start cancelled before the process starts throws and starts
     * nothing. A start cancelled while the process starts, by a caller on any dispatcher but `Dispatchers.IO`, ends
     * that process and throws. A caller on `Dispatchers.IO` cancelled then gets the process back all the same: it is
     * in `current` with `RUNNING`, and that caller must call [stop] to end it.
     *
     * When the runtime is not installed yet, this waits for the download, which has no overall time limit (a slow,
     * steady body may take long). A caller that wants to stop such a start cancels it; [stop] waits for it.
     */
    override suspend fun startAppServer(): Process = lock.withLock {
        stopLocked()
        prepare()
        try {
            // The process is recorded where it is started, so a result lost to a cancelled caller is never lost to
            // this host: withContext drops its result when the caller is cancelled before it resumes.
            withContext(Dispatchers.IO + NonCancellable) { startRecorded() }
        } catch (cancelled: CancellationException) {
            withContext(NonCancellable) { stopLocked() }
            throw cancelled
        }
    }

    /** Starts the process and records it as `current` with the `RUNNING` status, in one step. Blocking. */
    private fun startRecorded(): Process {
        val process = try {
            Files.createDirectories(homeDirectory.toPath())
            codexHome?.let { Files.createDirectories(it.toPath()) }
            EngineProcesses.start(command(installer.executable), homeDirectory, DesktopEnvironment.codex(inherited(), codexHome))
        } catch (failure: Exception) {
            state.value = RuntimeStatus(RuntimePhase.ERROR, "Codex did not start: ${reason(failure)}", version = version)
            throw failure
        }
        synchronized(statusLock) {
            current = process
            state.value = RuntimeStatus(RuntimePhase.RUNNING, "Codex $version is running", version = version)
        }
        process.onExit().thenAccept { exited(process) }
        return process
    }

    /**
     * Ends the current process and its tree. Afterwards the status is `READY` ("Codex <version>") whenever it was
     * `READY` or `RUNNING`, also when the process had already ended by itself; `MISSING` and `ERROR` stay. Safe to
     * call twice and with nothing running.
     *
     * Waits for a start in progress, including its download, which has no overall time limit: cancel the start first
     * to stop at once.
     */
    override suspend fun stop() {
        lock.withLock {
            stopLocked()
            synchronized(statusLock) {
                val phase = state.value.phase
                if (current == null && (phase == RuntimePhase.READY || phase == RuntimePhase.RUNNING)) state.value = ready()
            }
        }
    }

    /**
     * Takes the current process, if any, sets `READY` in the same step, then ends it and waits for it, also when the
     * caller is cancelled meanwhile.
     */
    private suspend fun stopLocked() {
        val process = synchronized(statusLock) {
            current.also {
                if (it != null) {
                    current = null
                    state.value = ready()
                }
            }
        } ?: return
        withContext(Dispatchers.IO + NonCancellable) {
            EngineProcesses.stop(listOf(process), STOP_GRACE_MILLIS)
            runCatching { process.waitFor(STOP_WAIT_SECONDS, TimeUnit.SECONDS) }
        }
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
