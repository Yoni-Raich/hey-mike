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
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.logging.Logger
import java.util.stream.Stream
import kotlin.concurrent.thread

/** Everything a root process started, directly or not, and how to end it. */
internal interface ProcessTree {
    /** Ends every process of the tree that is still running. Never throws. */
    fun end(force: Boolean)
}

/** A tree that is already out of reach: its root exited before it could be put in a job. */
internal object NoTree : ProcessTree {
    override fun end(force: Boolean) = Unit
}

/**
 * The [Process] that [EngineProcesses.start] returns. Its streams, pid, exit value and exit future are the root's
 * own; [destroy] and [destroyForcibly] end the whole [tree] and then the root.
 */
internal class TreeProcess(private val root: Process, private val tree: ProcessTree) : Process() {
    override fun getOutputStream(): OutputStream = root.outputStream
    override fun getInputStream(): InputStream = root.inputStream
    override fun getErrorStream(): InputStream = root.errorStream
    override fun waitFor(): Int = root.waitFor()
    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = root.waitFor(timeout, unit)
    override fun exitValue(): Int = root.exitValue()
    override fun isAlive(): Boolean = root.isAlive
    override fun pid(): Long = root.pid()
    override fun toHandle(): ProcessHandle = root.toHandle()
    override fun info(): ProcessHandle.Info = root.info()
    override fun children(): Stream<ProcessHandle> = root.children()
    override fun descendants(): Stream<ProcessHandle> = root.descendants()
    override fun supportsNormalTermination(): Boolean = root.supportsNormalTermination()
    override fun onExit(): CompletableFuture<Process> = root.onExit().thenApply { this }

    override fun destroy() {
        tree.end(force = false)
        root.destroy()
    }

    override fun destroyForcibly(): Process {
        tree.end(force = true)
        root.destroyForcibly()
        return this
    }

    override fun toString(): String = "TreeProcess(pid=${root.pid()})"
}

/**
 * A tree known only from `ProcessHandle.descendants()`: used where there is no Job Object. A watcher remembers
 * the root's descendants while the root runs, so that what is left when the root exits by itself can be ended.
 *
 * A look is one scan of the process table (`root.descendants()`): measured at 25 to 60 ms of CPU with 400 to
 * 500 processes on Windows, less on Linux. The watcher looks, then pauses 50 ms during the root's first 5 s and
 * 500 ms after that: on Windows about 9 looks a second early and 2 a second later, that is about half a core for
 * the first 5 s and about a tenth of a core after. So a process escapes when it is started and orphaned (its
 * parent exits) within one look plus one pause: up to about 110 ms early and about 560 ms later. A process
 * remembered once is kept after its parent exits, but the children it starts after that are not seen. [end]
 * takes one more look first; a process started after that look escapes.
 *
 * [end] works in this order: take a snapshot (one look); with [taskkill] (Windows, when a job could not be
 * used) and while the root is still alive, run `taskkill /PID <root> /T /F` through [runTool], which waits for it
 * at most 2 s; then end every remembered process that is still alive. The caller ends the root after that. So
 * [end] returns within about one scan, plus 2 s with [taskkill]. A `taskkill` that fails, does not start or has
 * not ended in time is logged.
 */
internal class SnapshotTree(
    private val root: Process,
    private val taskkill: File?,
    private val runTool: (List<String>) -> ToolRun,
) : ProcessTree {
    private val known: MutableSet<ProcessHandle> = ConcurrentHashMap.newKeySet()

    /** Looks done so far (counted when a look has ended): for tests of the watcher's cost and timing. */
    private var looks: Int = 0

    /** Process-table scans so far: one per look, for tests of the watcher's cost. */
    private var scans: Int = 0

    /** Looks and scans, read together. */
    @Synchronized
    internal fun counts(): Pair<Int, Int> = looks to scans

    init {
        remember()
        thread(isDaemon = true, name = "engine-tree-${root.pid()}") { watch() }
    }

    private fun watch() {
        val started = System.nanoTime()
        try {
            while (root.isAlive) {
                remember()
                // A process starts its own children mostly right after it starts: look more often then.
                val early = System.nanoTime() - started < TimeUnit.SECONDS.toNanos(EARLY_SECONDS)
                root.waitFor(if (early) EARLY_PAUSE_MILLIS else PAUSE_MILLIS, TimeUnit.MILLISECONDS)
            }
        } catch (_: InterruptedException) {
            return
        }
        endKnown(force = true)
    }

    /** One look: one scan of the process table. */
    @Synchronized
    private fun remember() {
        runCatching {
            val descendants = root.descendants()
            scans++
            descendants.forEach { known.add(it) }
            known.removeIf { !it.isAlive }
        }
        looks++
    }

    override fun end(force: Boolean) {
        if (root.isAlive) remember()
        val tool = taskkill
        if (tool != null && root.isAlive) {
            try {
                val run = runTool(listOf(tool.path, "/PID", root.pid().toString(), "/T", "/F"))
                when (run.exitCode) {
                    0 -> Unit
                    null -> log.warning("taskkill for process ${root.pid()} has not ended within 2 s")
                    else -> log.warning("taskkill for process ${root.pid()} exited ${run.exitCode}: ${run.output.trim()}")
                }
            } catch (e: Exception) {
                log.warning("taskkill for process ${root.pid()} could not run: ${e.javaClass.simpleName}: ${e.message}")
            }
        }
        endKnown(force)
    }

    private fun endKnown(force: Boolean) {
        for (handle in known.snapshot()) {
            runCatching { if (force) handle.destroyForcibly() else handle.destroy() }
        }
    }

    private companion object {
        val log: Logger = Logger.getLogger("EngineProcesses")
        const val EARLY_SECONDS = 5L
        const val EARLY_PAUSE_MILLIS = 50L
        const val PAUSE_MILLIS = 500L
    }
}
