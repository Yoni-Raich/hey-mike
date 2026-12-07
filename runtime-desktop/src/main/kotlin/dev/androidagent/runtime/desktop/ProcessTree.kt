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
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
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
 * the root's descendants while the root runs, so that what is left when the root exits by itself can be ended;
 * a process started and orphaned between two looks, or started after [end] took its snapshot, escapes.
 *
 * With [taskkill] (Windows, when a job could not be used), [end] also runs `taskkill /PID <root> /T /F` while
 * the root is alive.
 */
internal class SnapshotTree(
    private val root: Process,
    private val taskkill: File?,
    private val runTool: (List<String>) -> Unit,
) : ProcessTree {
    private val known: MutableSet<ProcessHandle> = ConcurrentHashMap.newKeySet()

    init {
        remember()
        thread(isDaemon = true, name = "engine-tree-${root.pid()}") { watch() }
    }

    private fun watch() {
        val started = System.nanoTime()
        try {
            while (root.isAlive) {
                remember()
                // A process starts its own children mostly right after it starts: look often then.
                val early = System.nanoTime() - started < TimeUnit.SECONDS.toNanos(EARLY_SECONDS)
                root.waitFor(if (early) EARLY_WATCH_MILLIS else WATCH_MILLIS, TimeUnit.MILLISECONDS)
            }
        } catch (_: InterruptedException) {
            return
        }
        endKnown(force = true)
    }

    private fun remember() {
        runCatching {
            root.descendants().forEach { known.add(it) }
            known.toList().forEach { handle -> handle.descendants().forEach { known.add(it) } }
            known.removeIf { !it.isAlive }
        }
    }

    override fun end(force: Boolean) {
        if (root.isAlive) remember()
        val tool = taskkill
        if (tool != null && root.isAlive) {
            runCatching { runTool(listOf(tool.path, "/PID", root.pid().toString(), "/T", "/F")) }
        }
        endKnown(force)
    }

    private fun endKnown(force: Boolean) {
        for (handle in known.toList()) {
            runCatching { if (force) handle.destroyForcibly() else handle.destroy() }
        }
    }

    private companion object {
        const val EARLY_SECONDS = 5L
        const val EARLY_WATCH_MILLIS = 10L
        const val WATCH_MILLIS = 50L
    }
}
