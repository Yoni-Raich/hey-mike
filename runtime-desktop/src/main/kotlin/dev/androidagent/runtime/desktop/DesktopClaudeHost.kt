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

import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.engineclaude.ClaudeCodeVersion
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Runs the user's own Claude Code on a computer: the `claude.exe` that [locator] finds, never a copy, never a script.
 *
 * Mike never sets, reads or writes `claude`'s home, configuration or sign-in: every process gets
 * [DesktopEnvironment.claude] of [inherited], so it finds the user's own sign-in exactly as in their terminal.
 * [homeDirectory] is only Mike's working folder for short commands (`DesktopPaths.claudeScratch`); Mike's files for a
 * chat go where [startChat] puts them. The status is `MISSING`, `ERROR` (too old) or `READY`, never `RUNNING`, as on
 * the phone: chat processes come and go.
 */
class DesktopClaudeHost internal constructor(
    private val paths: DesktopPaths,
    private val locator: ClaudeLocator,
    private val inherited: () -> Map<String, String>,
    /** The command for the executable and the arguments; [claudeCommand] in production. */
    private val command: (executable: File, args: List<String>) -> List<String>,
) : ClaudeProcessHost {
    constructor(
        paths: DesktopPaths,
        locator: ClaudeLocator = ClaudeLocator(),
        inherited: () -> Map<String, String> = System::getenv,
    ) : this(paths, locator, inherited, { executable, args -> claudeCommand(executable, args) })

    private val state = MutableStateFlow(RuntimeStatus(RuntimePhase.MISSING, "Claude Code has not been looked for yet"))
    override val status: StateFlow<RuntimeStatus> = state.asStateFlow()
    override val homeDirectory: File = paths.claudeScratch

    @Volatile private var identity: String = ""
    override val runtimeIdentity: String get() = identity

    /** One look at a time; guards [lastAnswer]. */
    private val lookLock = Mutex()

    /** The last version read, with the file it was read from: asked again only when the file changes. */
    private var lastAnswer: Answer? = null

    /** Every process this host started that has not ended yet. */
    private val processes: MutableSet<Process> = ConcurrentHashMap.newKeySet()

    /**
     * Looks for Claude Code: file checks on every call; `--version` only when the chosen file's real path, size or
     * modified time differs from the last answer. `MISSING` when nothing is found, `ERROR` when it is older than
     * [ClaudeCodeVersion.PINNED], else `READY` with [runtimeIdentity] `<real path>|<version>`. Creates
     * [homeDirectory].
     */
    override suspend fun prepare() {
        look()
    }

    /** [prepare], returning the install to start when it is `READY`. */
    private suspend fun look(): ClaudeInstall? = lookLock.withLock {
        withContext(Dispatchers.IO) {
            Files.createDirectories(homeDirectory.toPath())
            val found = find()
            val chosen = found?.takeIf { ClaudeCodeVersion.isAtLeast(it.version) }
            when {
                found == null -> report(RuntimeStatus(RuntimePhase.MISSING, NOT_INSTALLED), "")
                chosen == null -> report(
                    RuntimeStatus(
                        RuntimePhase.ERROR,
                        "Claude Code ${found.version} is too old. Mike needs ${ClaudeCodeVersion.PINNED} or newer. " +
                            "Run `claude update`.",
                        version = found.version,
                    ),
                    "",
                )
                else -> report(
                    RuntimeStatus(RuntimePhase.READY, "Claude Code ${chosen.version}", version = chosen.version),
                    "${chosen.executable.path}|${chosen.version}",
                )
            }
            chosen
        }
    }

    /**
     * The first candidate whose version reads, asking `--version` only for a file that changed since the last
     * answer. A candidate before it that does not answer is asked again on every look. Blocking.
     */
    private fun find(): ClaudeInstall? {
        for (candidate in locator.candidates()) {
            val stamp = Stamp(candidate.path, candidate.length(), candidate.lastModified())
            val known = lastAnswer?.takeIf { it.stamp == stamp }?.version
            val version = known ?: locator.versionOf(candidate)?.also { lastAnswer = Answer(stamp, it) } ?: continue
            return ClaudeInstall(candidate, version)
        }
        return null
    }

    /** Sets the identity before the status, so a reader that sees the new status sees its identity. */
    private fun report(status: RuntimeStatus, runtimeIdentity: String) {
        identity = runtimeIdentity
        state.value = status
    }

    /**
     * Prepares, then starts `[<real path>] + args` in [workingDirectory] with [DesktopEnvironment.claude] of the
     * inherited environment and [extraEnv]. Throws IllegalStateException with the status message when Claude Code
     * is not `READY`, IllegalArgumentException when [workingDirectory] is not an existing folder. The process is
     * remembered until it exits, for [stopAll]. A caller on any dispatcher but `Dispatchers.IO` that is cancelled
     * while the process starts gets CancellationException, and the process is ended. A caller on `Dispatchers.IO`
     * cancelled then gets the process back all the same; it stays remembered, so [stopAll] ends it.
     */
    override suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String>): Process {
        val chosen = look() ?: throw IllegalStateException(state.value.message)
        var process: Process? = null
        try {
            return withContext(Dispatchers.IO + NonCancellable) {
                require(workingDirectory.isDirectory) { "The working folder does not exist: ${workingDirectory.path}" }
                EngineProcesses.start(
                    command(chosen.executable, args),
                    workingDirectory,
                    DesktopEnvironment.claude(inherited(), extraEnv),
                ).also { started ->
                    process = started
                    processes += started
                    started.onExit().thenRun { processes -= started }
                }
            }
        } catch (cancelled: CancellationException) {
            process?.let { started -> withContext(Dispatchers.IO + NonCancellable) { end(listOf(started)) } }
            throw cancelled
        }
    }

    /** Ends every process this host started, each with its tree, and waits for them. Safe to call twice. */
    override suspend fun stopAll() {
        val running = processes.toList()
        if (running.isEmpty()) return
        withContext(Dispatchers.IO + NonCancellable) { end(running) }
    }

    /** Ends [running] with their trees and waits for them. Blocking. */
    private fun end(running: List<Process>) {
        EngineProcesses.stop(running, STOP_GRACE_MILLIS)
        for (process in running) runCatching { process.waitFor(STOP_WAIT_SECONDS, TimeUnit.SECONDS) }
        processes.removeAll(running.toSet())
    }

    /**
     * The shape of `ClaudeComputer.startChat`, for plan 2C to hand to the engine. Writes [files] (name to UTF-8 text)
     * into `DesktopPaths.claudeChat(chatId)`, each replaced whole through a temporary file and a move, hands [args]
     * the map of name to absolute path, and [start]s `args(paths)` in [cwd] with [env].
     *
     * Throws IllegalArgumentException for a chat id [DesktopPaths.requireChatId] refuses or a file name that is not a
     * plain name (`[A-Za-z0-9._-]{1,64}`, not `.` or `..`), before anything is written.
     */
    suspend fun startChat(
        chatId: String,
        cwd: String,
        files: Map<String, String>,
        env: Map<String, String>,
        args: (paths: Map<String, String>) -> List<String>,
    ): Process {
        val folder = paths.claudeChat(chatId)
        for (name in files.keys) {
            require(FILE_NAME.matches(name) && name != "." && name != "..") { "Unexpected file name" }
        }
        val written = withContext(Dispatchers.IO) {
            val path = folder.toPath()
            Files.createDirectories(path)
            if (!CodexPackageInstaller.isRealFolder(path)) throw IOException("Mike's chat folder is not a folder: $folder")
            files.entries.associate { (name, text) -> name to write(folder, name, text).absolutePath }
        }
        return start(args(written), File(cwd), env)
    }

    /** Writes [text] to `<folder>/<name>` through a temporary file in [folder] and one move. Blocking. */
    private fun write(folder: File, name: String, text: String): File {
        val target = File(folder, name)
        val part = Files.createTempFile(folder.toPath(), "$name.", ".part")
        try {
            Files.write(part, text.toByteArray(Charsets.UTF_8))
            Files.move(part, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (failure: Throwable) {
            runCatching { Files.deleteIfExists(part) }
            throw failure
        }
        return target
    }

    /**
     * Removes Mike's files for a chat: the folder of [DesktopPaths.claudeChat] and everything in it. Never follows a
     * link or a junction: one inside the folder is removed itself, and what it points to stays. Nothing there is
     * fine. Throws IllegalArgumentException for a chat id [DesktopPaths.requireChatId] refuses, and IOException when
     * a file cannot be deleted (on Windows, while a process of that chat still has it open). Blocking.
     */
    fun forgetChat(chatId: String) {
        CodexPackageInstaller.deleteTree(paths.claudeChat(chatId).toPath())
    }

    private data class Stamp(val path: String, val size: Long, val modified: Long)

    private class Answer(val stamp: Stamp, val version: String)

    internal companion object {
        private const val NOT_INSTALLED = "Claude Code is not installed on this computer."
        private const val STOP_GRACE_MILLIS = 2_000L
        private const val STOP_WAIT_SECONDS = 5L
        private val FILE_NAME = Regex("[A-Za-z0-9._-]{1,64}")

        /** `[<executable>] + args`. */
        internal fun claudeCommand(executable: File, args: List<String>): List<String> = listOf(executable.path) + args
    }
}
