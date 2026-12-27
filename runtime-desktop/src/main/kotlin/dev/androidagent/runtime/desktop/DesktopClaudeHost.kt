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

import dev.androidagent.core.snapshot
import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.ClaudeTranscript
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

    /** One look at a time; guards [answers]. */
    private val lookLock = Mutex()

    /**
     * What each candidate answered to `--version` (a version, or null for no answer), by the file's real path, size
     * and modified time: a file is asked again only when it changes.
     */
    private var answers: Map<Stamp, String?> = emptyMap()

    /** Held while a process is started and recorded, and by [stopAll], which so waits for a start in flight. */
    private val startLock = Mutex()

    /** Every process this host started that has not ended yet. */
    private val processes: MutableSet<Process> = ConcurrentHashMap.newKeySet()

    /**
     * Creates [homeDirectory], then looks for Claude Code: file checks on every call; `--version` only for a file
     * whose real path, size or modified time differs from its last answer (a non-answer is remembered too).
     * `MISSING` when nothing is found; `ERROR` when what is found does not answer, or is older than
     * [ClaudeCodeVersion.PINNED], or [homeDirectory] cannot be made (that exception is thrown on); else `READY` with
     * [runtimeIdentity] `<real path>|<version>`. [runtimeIdentity] is `""` unless `READY`.
     */
    override suspend fun prepare() {
        look()
    }

    /** [prepare], returning the status it reported and the install to start when it is `READY`. */
    private suspend fun look(): Look = lookLock.withLock {
        withContext(Dispatchers.IO) {
            try {
                Files.createDirectories(homeDirectory.toPath())
            } catch (failure: IOException) {
                report(RuntimeStatus(RuntimePhase.ERROR, "Mike could not create its folder ${homeDirectory.path}."), "")
                throw failure
            }
            val candidates = locator.candidates()
            val found = find(candidates)
            val chosen = found?.takeIf { ClaudeCodeVersion.isAtLeast(it.version) }
            val status = when {
                candidates.isEmpty() -> RuntimeStatus(RuntimePhase.MISSING, NOT_INSTALLED)
                found == null -> RuntimeStatus(RuntimePhase.ERROR, NO_ANSWER)
                chosen == null -> RuntimeStatus(
                    RuntimePhase.ERROR,
                    "Claude Code ${found.version} is too old. Mike needs ${ClaudeCodeVersion.PINNED} or newer. " +
                        "Run `claude update`.",
                    version = found.version,
                )
                else -> RuntimeStatus(RuntimePhase.READY, "Claude Code ${chosen.version}", version = chosen.version)
            }
            report(status, if (chosen != null) "${chosen.executable.path}|${chosen.version}" else "")
            Look(status, chosen)
        }
    }

    /**
     * The first of [candidates] whose version reads. Each file is asked `--version` only when it changed since its
     * last answer or non-answer. Blocking.
     */
    private fun find(candidates: List<File>): ClaudeInstall? {
        val seen = LinkedHashMap<Stamp, String?>()
        var found: ClaudeInstall? = null
        for (candidate in candidates) {
            val stamp = Stamp(candidate.path, candidate.length(), candidate.lastModified())
            val version = if (stamp in answers) answers[stamp] else locator.versionOf(candidate)
            seen[stamp] = version
            if (version != null) {
                found = ClaudeInstall(candidate, version)
                break
            }
        }
        // Keep the answers of candidates not asked this time; drop files that are no longer candidates.
        val asked = seen.keys.mapTo(HashSet()) { it.path }
        val current = candidates.mapTo(HashSet()) { it.path }
        answers = answers.filterKeys { it.path in current && it.path !in asked } + seen
        return found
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
        val looked = look()
        val chosen = looked.install ?: throw IllegalStateException(looked.status.message)
        var process: Process? = null
        try {
            return startLock.withLock {
                withContext(Dispatchers.IO + NonCancellable) {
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
            }
        } catch (cancelled: CancellationException) {
            process?.let { started -> withContext(Dispatchers.IO + NonCancellable) { end(listOf(started)) } }
            throw cancelled
        }
    }

    /** Only that session's transcript, where the user's own Claude Code keeps it; nothing beside it is read. */
    override suspend fun transcript(sessionId: String): File? = withContext(Dispatchers.IO) {
        val environment = inherited()
        fun value(name: String) = environment.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }
        val config = value("CLAUDE_CONFIG_DIR")?.let(::File) ?: value("USERPROFILE")?.let { File(it, ".claude") }
        config?.let { ClaudeTranscript.find(File(it, "projects"), sessionId) }
    }

    /**
     * Ends every process this host started, each with its tree, and waits for them. A start in flight is waited for
     * and its process ended too: when this returns, no process started before the call is alive. Safe to call twice.
     */
    override suspend fun stopAll() {
        withContext(NonCancellable) {
            startLock.withLock {
                val running = processes.snapshot()
                if (running.isNotEmpty()) withContext(Dispatchers.IO) { end(running) }
            }
        }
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
     * Throws IllegalArgumentException for a chat id [DesktopPaths.requireChatId] refuses or a file name
     * [DesktopPaths.requireFileName] refuses, before anything is written.
     */
    suspend fun startChat(
        chatId: String,
        cwd: String,
        files: Map<String, String>,
        env: Map<String, String>,
        args: (paths: Map<String, String>) -> List<String>,
    ): Process {
        val folder = paths.claudeChat(chatId)
        files.keys.forEach(DesktopPaths::requireFileName)
        val written = withContext(Dispatchers.IO) {
            val path = folder.toPath()
            Files.createDirectories(path)
            if (!LinkSafeFiles.isRealFolder(path)) throw IOException("Mike's chat folder is not a folder: $folder")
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
        LinkSafeFiles.deleteTree(paths.claudeChat(chatId).toPath())
    }

    private data class Stamp(val path: String, val size: Long, val modified: Long)

    private class Look(val status: RuntimeStatus, val install: ClaudeInstall?)

    internal companion object {
        private const val NOT_INSTALLED = "Claude Code is not installed on this computer."
        private const val NO_ANSWER =
            "Claude Code was found but did not answer. Run `claude --version` in a terminal to see why."
        private const val STOP_GRACE_MILLIS = 2_000L
        private const val STOP_WAIT_SECONDS = 5L

        /** `[<executable>] + args`. */
        internal fun claudeCommand(executable: File, args: List<String>): List<String> = listOf(executable.path) + args
    }
}
