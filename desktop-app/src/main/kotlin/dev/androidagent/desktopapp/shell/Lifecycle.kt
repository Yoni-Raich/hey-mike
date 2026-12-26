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

package dev.androidagent.desktopapp.shell

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.logging.Level

/**
 * The one shutdown sequence for every way out (ruling 4): Quit, the close button when it quits, an update,
 * Windows signing out (the shutdown hook), and a crash of the UI thread ([fatal]).
 *
 * The steps run once, newest first, on one dedicated thread, each in its own `try`. Whoever started the run
 * waits at most [capMillis] for it, then calls [exit], or [halt] when the steps took longer. "This process"
 * is the JVM: the packaged launcher `Mike.exe` starts a second `Mike.exe` that owns the JVM (E1), and the
 * steps, [exit] and [halt] act on that one; the small parent launcher ends when it does.
 *
 * A step must not wait on the UI thread: [stop] and [fatal] are often called on it and block it while the
 * steps run, so a step that does `invokeAndWait` waits until the cap and Mike halts.
 *
 * State: [steps], [runner] and the installed handler and hook are guarded by [lock]; [finished] is a latch;
 * [stoppingFlag] is volatile. No lock is held while a step, [exit], [halt] or [crashNotice] runs.
 */
class Lifecycle(
    private val capMillis: Long = 5_000,
    private val exit: (Int) -> Unit = { kotlin.system.exitProcess(it) },
    private val halt: (Int) -> Unit = { Runtime.getRuntime().halt(it) },
    private val crashNotice: (Throwable) -> Unit = {},
    private val isUiThread: (Thread) -> Boolean = { it.name.startsWith("AWT-EventQueue") || it.name == "main" },
) {
    private val log = MikeLog.logger("mike.lifecycle")
    private val lock = Any()
    private val steps = ArrayList<Pair<String, () -> Unit>>()
    private var runner: Thread? = null
    private val finished = CountDownLatch(1)
    @Volatile private var stoppingFlag = false
    private var installedHandler: Thread.UncaughtExceptionHandler? = null
    private var previousHandler: Thread.UncaughtExceptionHandler? = null
    private var hook: Thread? = null

    val stopping: Boolean get() = stoppingFlag

    /** Told of every uncaught error before anything else is done about it; `true` when Mike stops because of it. */
    @Volatile var onUncaught: (Throwable, Boolean) -> Unit = { _, _ -> }

    private fun report(error: Throwable, fatal: Boolean) {
        try { onUncaught(error, fatal) } catch (_: Throwable) { /* The log below still has it. */ }
    }

    /** Steps run in the reverse order they were added. */
    fun onStop(name: String, step: () -> Unit) {
        synchronized(lock) {
            if (runner == null) {
                steps += name to step
                return
            }
        }
        log.warning("Stop step $name was added after the shutdown began; it does not run")
    }

    /** Runs the steps once (a second caller waits for the first run), then exit(code); halt(code) when the steps take more than capMillis together. */
    fun stop(exitCode: Int) {
        val first = startOnce()
        // A step that asks to stop: the run it is part of goes on, and its starter ends the process.
        if (onRunner()) return
        val inTime = awaitSteps()
        if (first) end(exitCode, inTime)
    }

    /** Log the error with its stack, run the steps, crashNotice(error), exit(1). A second fatal while one runs is only logged. */
    fun fatal(error: Throwable) {
        // The run records the error itself, before its first step: a step may close what keeps the record.
        val first = !onRunner() && startOnce {
            report(error, fatal = true)
            log.log(Level.SEVERE, "Fatal error; Mike stops", error)
        }
        if (!first) {
            log.log(Level.SEVERE, "Fatal error while Mike stops", error)
            return
        }
        val inTime = awaitSteps()
        try {
            crashNotice(error)
        } catch (t: Throwable) {
            log.log(Level.WARNING, "The crash notice failed", t)
        }
        end(1, inTime)
    }

    /** Default uncaught handler: fatal on a UI thread, a SEVERE log line elsewhere. A shutdown hook that runs the steps within capMillis and never calls exit. */
    fun install() {
        synchronized(lock) {
            if (installedHandler != null) return
            val handler = Thread.UncaughtExceptionHandler { thread, error -> uncaught(thread, error) }
            previousHandler = Thread.getDefaultUncaughtExceptionHandler()
            installedHandler = handler
            Thread.setDefaultUncaughtExceptionHandler(handler)
            val h = Thread({ onJvmShutdown() }, "mike-shutdown-hook")
            hook = h
            Runtime.getRuntime().addShutdownHook(h)
        }
    }

    /** For tests: undo [install]. */
    internal fun uninstall() {
        synchronized(lock) {
            val handler = installedHandler ?: return
            if (Thread.getDefaultUncaughtExceptionHandler() === handler) {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler)
            }
            hook?.let {
                try {
                    Runtime.getRuntime().removeShutdownHook(it)
                } catch (_: IllegalStateException) {
                    // The JVM is already shutting down.
                }
            }
            installedHandler = null
            previousHandler = null
            hook = null
        }
    }

    private fun uncaught(thread: Thread, error: Throwable) {
        try {
            if (isUiThread(thread)) {
                fatal(error)
            } else {
                report(error, fatal = false)
                log.log(Level.SEVERE, "Uncaught error on thread ${thread.name}; Mike goes on", error)
            }
        } catch (_: Throwable) {
            // An uncaught handler that throws is ignored by the JVM; nothing more can be done here.
        }
    }

    /** The JVM is exiting by a way not started here (Windows signing out, `exitProcess` elsewhere). */
    private fun onJvmShutdown() {
        startOnce()
        if (!awaitSteps()) log.severe("Stop steps took more than $capMillis ms at JVM exit")
        MikeLog.flush()
    }

    /** Starts the run if none has, with [before] ahead of the steps; true when this call started it. */
    private fun startOnce(before: () -> Unit = {}): Boolean {
        synchronized(lock) {
            if (runner != null) return false
            stoppingFlag = true
            val toRun = steps.asReversed().toList()
            val t = Thread({ runSteps(before, toRun) }, "mike-shutdown")
            t.isDaemon = true
            runner = t
            t.start()
            return true
        }
    }

    private fun onRunner(): Boolean = synchronized(lock) { runner } === Thread.currentThread()

    private fun runSteps(before: () -> Unit, toRun: List<Pair<String, () -> Unit>>) {
        try {
            try {
                before()
            } catch (t: Throwable) {
                log.log(Level.WARNING, "Recording the fatal error failed", t)
            }
            for ((name, step) in toRun) {
                try {
                    step()
                } catch (t: Throwable) {
                    log.log(Level.WARNING, "Stop step $name failed", t)
                }
            }
        } finally {
            finished.countDown()
        }
    }

    /** True when the steps finished within [capMillis] of this call. */
    private fun awaitSteps(): Boolean =
        try {
            finished.await(capMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            finished.count == 0L
        }

    private fun end(code: Int, inTime: Boolean) {
        if (inTime) {
            log.info("Mike exits with $code")
            MikeLog.flush()
            exit(code)
        } else {
            log.severe("Stop steps took more than $capMillis ms; Mike halts with $code")
            MikeLog.flush()
            halt(code)
        }
    }
}
