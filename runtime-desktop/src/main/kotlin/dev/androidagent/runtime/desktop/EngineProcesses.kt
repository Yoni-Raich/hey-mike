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

import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Starts and ends every engine process Mike runs on a computer.
 *
 * The [Process] that [start] returns keeps these promises:
 * - Streams, `pid()`, `waitFor`, `exitValue`, `isAlive` and `onExit()` are the root process's own.
 * - `destroy()` and `destroyForcibly()` end the root and everything it started, directly or not, including what a
 *   child starts after the call began.
 * - When the root exits by itself, whatever is left of its tree is ended.
 * - On Windows, when the JVM that called [start] dies in any way, the tree dies.
 *
 * On Windows the tree is a Job Object with `JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE`. The job is made just before the
 * start and the root is assigned to it right after. Known limit: a child the root starts in the gap between
 * `ProcessBuilder.start()` and the assignment is not in the job and may escape it. When the job cannot be used
 * (it is logged), the tree is ended from a descendants snapshot plus `taskkill /PID <pid> /T /F`.
 *
 * On other systems the tree is ended from `ProcessHandle.descendants()` snapshots, taken when the tree is ended
 * and every 10 ms (50 ms after the first 5 s) while the root runs: a process orphaned between two snapshots
 * escapes, and the last promise does not hold: when this JVM dies, the tree lives on.
 */
object EngineProcesses {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** True when the JDK quotes Windows arguments itself (see [WindowsCommandLine]). */
    private val jdkQuotes: Boolean =
        System.getProperty("jdk.lang.Process.allowAmbiguousCommands", "true").equals("false", ignoreCase = true)

    /** Windows pipe handles are inherited by any child started at the same moment: one start at a time. */
    private val startLock = Any()

    /**
     * Starts [command] in [directory] with exactly [environment]: nothing is inherited beside it.
     * stdin, stdout and stderr are three pipes. No console window appears. Blocking; call it from Dispatchers.IO.
     *
     * Throws IllegalArgumentException when [environment] holds two names that differ only in letter case (one
     * name on Windows), and IOException naming the program when it cannot be started.
     */
    fun start(command: List<String>, directory: File, environment: Map<String, String>): Process {
        require(command.isNotEmpty()) { "No program to start" }
        val clashes = environment.keys.groupBy { it.uppercase(Locale.ROOT) }.values.filter { it.size > 1 }
        require(clashes.isEmpty()) {
            "Environment names differ only in letter case: " + clashes.joinToString { it.sorted().joinToString("/") }
        }
        val builder = ProcessBuilder(if (isWindows) WindowsCommandLine.arguments(command, jdkQuotes) else command)
            .directory(directory)
        builder.environment().apply {
            clear()
            putAll(environment)
        }
        val job = if (isWindows) WindowsJobs.newJob() else null
        val root = try {
            synchronized(startLock) { builder.start() }
        } catch (t: Throwable) {
            job?.let(WindowsJobs::discard)
            throw t
        }
        val tree = try {
            if (job != null) WindowsJobs.attach(job, root, ::runTool) else SnapshotTree(root, null, ::runTool)
        } catch (t: Throwable) {
            root.destroyForcibly()
            throw t
        }
        return TreeProcess(root, tree)
    }

    /** Ends every tree in [processes], waits up to [graceMillis] in total, then forces what is still alive. Never throws. */
    fun stop(processes: Collection<Process>, graceMillis: Long = 2_000) {
        val list = runCatching { processes.toList() }.getOrDefault(emptyList())
        list.forEach { runCatching { it.destroy() } }
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(graceMillis.coerceAtLeast(0))
        var interrupted = false
        for (process in list) {
            val left = deadline - System.nanoTime()
            if (left <= 0) break
            try {
                process.waitFor(left, TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                interrupted = true
                break
            } catch (_: Throwable) {
                // Never throws: a process that cannot be waited for is forced below.
            }
        }
        list.forEach { runCatching { it.destroyForcibly() } }
        if (interrupted) Thread.currentThread().interrupt()
    }

    /** Runs a short system tool (taskkill) to its end, under the start lock, with its output discarded. */
    private fun runTool(command: List<String>) {
        val builder = ProcessBuilder(command)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
        val tool = synchronized(startLock) { builder.start() }
        tool.outputStream.close()
        if (!tool.waitFor(TOOL_SECONDS, TimeUnit.SECONDS)) tool.destroyForcibly()
    }

    private const val TOOL_SECONDS = 10L
}
