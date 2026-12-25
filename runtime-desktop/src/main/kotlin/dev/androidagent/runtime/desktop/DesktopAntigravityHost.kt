/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */
package dev.androidagent.runtime.desktop

import dev.androidagent.core.snapshot
import dev.androidagent.core.AgentModel
import dev.androidagent.core.EngineAccountState
import dev.androidagent.core.EngineErrorException
import dev.androidagent.core.EngineFailureKind
import dev.androidagent.core.ResetCredits
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.remote.AntigravityErrors
import dev.androidagent.remote.AntigravityModels
import dev.androidagent.remote.AntigravityNotInstalledException
import dev.androidagent.remote.AntigravityUsage
import dev.androidagent.remote.AntigravityUsageReading
import dev.androidagent.remote.ExecResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Manages the user's locally installed `agy` CLI on Windows/desktop.
 *
 * Never downloads or modifies `agy`, never launches an interactive login flow during health checks,
 * and keeps every spawned ACP/CLI process inside a managed process tree for clean shutdown.
 */
class DesktopAntigravityHost internal constructor(
    private val paths: DesktopPaths,
    private val locator: AntigravityLocator,
    private val inherited: () -> Map<String, String>,
    private val command: (executable: File, args: List<String>) -> List<String>,
    private val runOneShot: suspend (executable: File, args: List<String>, timeoutMs: Long) -> ExecResult,
) {
    constructor(
        paths: DesktopPaths,
        locator: AntigravityLocator = AntigravityLocator(),
        inherited: () -> Map<String, String> = System::getenv,
    ) : this(
        paths = paths,
        locator = locator,
        inherited = inherited,
        command = { executable, args -> listOf(executable.path) + args },
        runOneShot = { executable, args, timeoutMs ->
            withContext(Dispatchers.IO) {
                val proc = EngineProcesses.start(
                    listOf(executable.path) + args,
                    executable.absoluteFile.parentFile,
                    inherited() + ("NO_COLOR" to "1"),
                )
                val run = EngineProcesses.runToEnd(proc, timeoutMs)
                if (run == null) {
                    ExecResult(exitCode = 124, stdout = "", stderr = "Command timed out after ${timeoutMs}ms")
                } else {
                    ExecResult(exitCode = run.exitCode ?: -1, stdout = run.output, stderr = "")
                }
            }
        },
    )

    private val state = MutableStateFlow(RuntimeStatus(RuntimePhase.MISSING, "Antigravity has not been checked yet"))
    val status: StateFlow<RuntimeStatus> = state.asStateFlow()

    private val lookLock = Mutex()
    private val startLock = Mutex()
    private var answers: Map<Stamp, String?> = emptyMap()
    private val processes: MutableSet<Process> = ConcurrentHashMap.newKeySet()

    suspend fun prepare() {
        look()
    }

    private suspend fun look(): Look = lookLock.withLock {
        withContext(Dispatchers.IO) {
            val candidates = locator.candidates()
            val found = find(candidates)
            val next = when {
                candidates.isEmpty() -> RuntimeStatus(RuntimePhase.MISSING, NOT_INSTALLED)
                found == null -> RuntimeStatus(RuntimePhase.ERROR, NO_ANSWER)
                else -> RuntimeStatus(RuntimePhase.READY, "Antigravity ${found.version}", version = found.version)
            }
            state.value = next
            Look(next, found)
        }
    }

    private fun find(candidates: List<File>): AntigravityInstall? {
        val seen = LinkedHashMap<Stamp, String?>()
        var found: AntigravityInstall? = null
        for (candidate in candidates) {
            val stamp = Stamp(candidate.path, candidate.length(), candidate.lastModified())
            val version = if (stamp in answers) answers[stamp] else locator.versionOf(candidate)
            seen[stamp] = version
            if (version != null) {
                found = AntigravityInstall(candidate, version)
                break
            }
        }
        val asked = seen.keys.mapTo(HashSet()) { it.path }
        val current = candidates.mapTo(HashSet()) { it.path }
        answers = answers.filterKeys { it.path in current && it.path !in asked } + seen
        return found
    }

    suspend fun startAcp(cwd: String, sandbox: Boolean): Process {
        val looked = look()
        val chosen = looked.install ?: throw AntigravityNotInstalledException(looked.status.message)
        val workingDirectory = File(cwd)
        val args = if (sandbox) listOf("acp", "--sandbox") else listOf("acp")
        var process: Process? = null
        try {
            return startLock.withLock {
                withContext(Dispatchers.IO + NonCancellable) {
                    require(workingDirectory.isDirectory) { "The working folder does not exist: ${workingDirectory.path}" }
                    EngineProcesses.start(
                        command(chosen.executable, args),
                        workingDirectory,
                        inherited() + ("NO_COLOR" to "1"),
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

    suspend fun listModels(timeoutMs: Long = CLI_TIMEOUT_MS): List<AgentModel> {
        val looked = look()
        val chosen = looked.install ?: throw AntigravityNotInstalledException(looked.status.message)
        val result = runOneShot(chosen.executable, listOf("models"), timeoutMs)
        if (result.exitCode != 0) {
            throw AntigravityErrors.classifyCliResult(result, "this computer", "Could not list Antigravity models")
        }
        return AntigravityModels.parse(result.stdout).ifEmpty {
            throw EngineErrorException(EngineFailureKind.CATALOG_ERROR, "Antigravity returned no models on this computer.")
        }
    }

    suspend fun readUsage(timeoutMs: Long = CLI_TIMEOUT_MS): AntigravityUsageReading {
        val looked = look()
        val chosen = looked.install ?: throw AntigravityNotInstalledException(looked.status.message)
        val result = runOneShot(chosen.executable, listOf("-p", "/usage", "--output-format", "json", "--print-timeout", "15s"), timeoutMs)
        if (result.exitCode != 0) {
            throw AntigravityErrors.classifyCliResult(result, "this computer", "Could not read Antigravity usage")
        }
        val limits = AntigravityUsage.parse(result.stdout).ifEmpty {
            throw EngineErrorException(EngineFailureKind.CATALOG_ERROR, "Antigravity returned no usage data on this computer.")
        }
        return AntigravityUsageReading(limits, AntigravityUsage.parseBankedResets(result.stdout) ?: ResetCredits(0))
    }

    /**
     * Non-interactive account check: verifies install and safe model catalog read without launching login.
     * Transient errors return [EngineAccountState.Unknown] instead of falsely claiming sign-out.
     */
    suspend fun probeAccount(): EngineAccountState {
        val looked = look()
        if (looked.install == null) return EngineAccountState.Unknown
        return try {
            listModels()
            EngineAccountState.SignedIn("Antigravity", "antigravity-local")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: EngineErrorException) {
            when (error.category) {
                EngineFailureKind.SIGN_IN_REQUIRED -> EngineAccountState.SignInRequired("Sign in on this computer with agy acp --login.")
                EngineFailureKind.TIMEOUT, EngineFailureKind.TRANSPORT_LOST -> EngineAccountState.Unknown
                else -> EngineAccountState.Error(error.category, error.message ?: "Antigravity check failed.")
            }
        } catch (_: Throwable) {
            EngineAccountState.Unknown
        }
    }

    suspend fun stopAll() {
        withContext(NonCancellable) {
            startLock.withLock {
                val running = processes.snapshot()
                if (running.isNotEmpty()) withContext(Dispatchers.IO) { end(running) }
            }
        }
    }

    private fun end(running: List<Process>) {
        EngineProcesses.stop(running, STOP_GRACE_MILLIS)
        for (process in running) runCatching { process.waitFor(STOP_WAIT_SECONDS, TimeUnit.SECONDS) }
        processes.removeAll(running.toSet())
    }

    private data class Stamp(val path: String, val size: Long, val modified: Long)
    private class Look(val status: RuntimeStatus, val install: AntigravityInstall?)

    internal companion object {
        const val NOT_INSTALLED = "Antigravity CLI (agy) is not installed on this computer."
        const val NO_ANSWER = "Antigravity CLI was found but did not answer. Run `agy --version` in a terminal to see why."
        private const val CLI_TIMEOUT_MS = 20_000L
        private const val STOP_GRACE_MILLIS = 2_000L
        private const val STOP_WAIT_SECONDS = 5L
    }
}
