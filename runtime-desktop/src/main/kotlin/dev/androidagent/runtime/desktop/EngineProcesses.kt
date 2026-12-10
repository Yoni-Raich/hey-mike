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

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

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
 * (it is logged), the tree is ended from a descendants snapshot plus `taskkill /PID <pid> /T /F`, run while the
 * root is still alive and waited for at most 2 s: there `destroy()` and `destroyForcibly()` return within about
 * 2 s plus one process-table scan. On every other path they return within about one scan.
 *
 * On other systems the tree is ended from `ProcessHandle.descendants()` snapshots (see [SnapshotTree] for the
 * real bound: one process-table scan per look, a look every 50 ms plus the scan's own time during the root's
 * first 5 s and every 500 ms plus the scan after that): a process started and orphaned between two looks escapes,
 * and the last promise does not hold: when this JVM dies, the tree lives on.
 *
 * Arguments arrive exactly as given, each one, on every system: also empty ones, ones with spaces, tabs, quotes,
 * trailing backslashes, or an argument that starts and ends with a quote. The one exception is a JVM started with
 * `-Djdk.lang.Process.allowAmbiguousCommands=false` on Windows, where an argument that starts and ends with a
 * quote is refused (see [WindowsCommandLine]).
 */
object EngineProcesses {
    val isWindows: Boolean = System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** Windows pipe handles are inherited by any child started at the same moment: one start at a time. */
    private val startLock = Any()

    /**
     * Starts [command] in [directory] with exactly [environment]: nothing is inherited beside it.
     * stdin, stdout and stderr are three pipes. No console window appears. Blocking; call it from Dispatchers.IO.
     *
     * Throws IllegalArgumentException when the program is a `.cmd` or `.bat` script (this quoting is not safe for
     * `cmd.exe`) or when [environment] holds two names that differ only in letter case (one name on Windows), and
     * IOException naming the program when it cannot be started.
     */
    fun start(command: List<String>, directory: File, environment: Map<String, String>): Process {
        require(command.isNotEmpty()) { "No program to start" }
        val program = File(command.first()).name
        // Windows ignores trailing dots and spaces in a file name: "x.cmd." is x.cmd.
        val extension = program.trimEnd('.', ' ').substringAfterLast('.', "").lowercase(Locale.ROOT)
        require(extension != "cmd" && extension != "bat") {
            "Mike starts only real programs, never a script: $program"
        }
        val clashes = environment.keys.groupBy { it.uppercase(Locale.ROOT) }.values.filter { it.size > 1 }
        require(clashes.isEmpty()) {
            "Environment names differ only in letter case: " + clashes.joinToString { it.sorted().joinToString("/") }
        }
        val builder = ProcessBuilder(if (isWindows) WindowsCommandLine.arguments(command, jdkQuotes()) else command)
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
        val tool: (List<String>) -> ToolRun = { runTool(it) }
        val tree = try {
            if (job != null) WindowsJobs.attach(job, root, tool) else SnapshotTree(root, null, tool)
        } catch (t: Throwable) {
            root.destroyForcibly()
            throw t
        }
        return TreeProcess(root, tree)
    }

    /**
     * Ends every tree in [processes], waits up to [graceMillis] in total, then forces what is still alive. Never throws.
     * On the Windows fallback (no job) each process's end may wait up to 2 s for `taskkill`, so `stop` may run
     * past [graceMillis] by that much per process there; never on the job path or on other systems.
     */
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

    /**
     * Waits up to [limitMillis] for [process] (one that [start] returned), reading its output; returns its exit code
     * and stdout (UTF-8), or null when it did not end in time. stdin is closed first; stderr is read and dropped. A
     * process that has not ended, also when the wait is interrupted, is ended with its tree before this returns, so
     * the files it held can be deleted. Blocking.
     */
    internal fun runToEnd(process: Process, limitMillis: Long): ToolRun? {
        val output = ByteArrayOutputStream() // Its methods are synchronized: written by the reader, read here.
        try {
            runCatching { process.outputStream.close() }
            val reader = thread(isDaemon = true, name = "engine-run-output-${process.pid()}") {
                runCatching { process.inputStream.use { it.copyTo(output) } }
            }
            thread(isDaemon = true, name = "engine-run-errors-${process.pid()}") {
                runCatching { process.errorStream.use { it.copyTo(ByteArrayOutputStream()) } }
            }
            if (!process.waitFor(limitMillis, TimeUnit.MILLISECONDS)) return null
            reader.join(2_000)
            return ToolRun(process.exitValue(), output.toString(Charsets.UTF_8))
        } finally {
            if (process.isAlive) {
                stop(listOf(process), 0)
                runCatching { process.waitFor(5, TimeUnit.SECONDS) }
            }
        }
    }

    /**
     * True when the JDK quotes Windows arguments itself (see [WindowsCommandLine]). Read on every start, as the
     * JDK reads it on every start.
     */
    private fun jdkQuotes(): Boolean =
        System.getProperty("jdk.lang.Process.allowAmbiguousCommands", "true").equals("false", ignoreCase = true)

    /**
     * Runs a short system tool (taskkill) under the start lock and waits for it at most [waitMillis]. Returns its
     * exit code and its output (stdout and stderr, in the system's default charset), or a null exit code when it
     * has not ended by then: a daemon thread then lets it finish and forces it after [TOOL_SECONDS]. Throws
     * IOException when the tool cannot be started.
     */
    internal fun runTool(command: List<String>, waitMillis: Long = TOOL_WAIT_MILLIS): ToolRun {
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(waitMillis)
        val builder = ProcessBuilder(command).redirectErrorStream(true)
        val tool = synchronized(startLock) { builder.start() }
        tool.outputStream.close()
        val output = ByteArrayOutputStream() // Its methods are synchronized: written by the reader, read here.
        val reader = thread(isDaemon = true, name = "engine-tool-output-${tool.pid()}") {
            runCatching { tool.inputStream.use { it.copyTo(output) } }
        }
        val ended = try {
            val done = tool.waitFor(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
            // The output ends with the tool; the join only waits for the last bytes to be copied.
            if (done) reader.join(TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()).coerceAtLeast(1))
            done
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (ended) return ToolRun(tool.exitValue(), output.toString(Charset.defaultCharset()))
        thread(isDaemon = true, name = "engine-tool-${tool.pid()}") {
            try {
                if (!tool.waitFor(TOOL_SECONDS, TimeUnit.SECONDS)) tool.destroyForcibly()
            } catch (_: InterruptedException) {
                tool.destroyForcibly()
            }
        }
        return ToolRun(null, output.toString(Charset.defaultCharset()))
    }

    private const val TOOL_WAIT_MILLIS = 2_000L
    private const val TOOL_SECONDS = 10L
}

/** What [EngineProcesses.runTool] saw: the tool's exit code (null when it had not ended in time) and output. */
internal class ToolRun(val exitCode: Int?, val output: String) {
    override fun toString(): String = "ToolRun(exitCode=$exitCode, output=${output.trim()})"
}
