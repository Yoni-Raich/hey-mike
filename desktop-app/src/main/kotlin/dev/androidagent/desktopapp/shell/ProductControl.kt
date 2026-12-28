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

import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.Platform
import dev.androidagent.node.Engine
import dev.androidagent.problems.ProblemEntry
import dev.androidagent.problems.ProblemLog
import dev.androidagent.problems.Redactor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.logging.Level
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * What the product does for the UI ([AppControl]).
 *
 * - [quit] is the one product shutdown: it asks the window to close ([closeWindow], never waited on) and runs
 *   [lifecycle]'s stop on its own thread, so the UI thread is never held while the node closes. A second call does
 *   nothing; the `Command.QUIT` the quit dialog offers ends here too.
 * - [writeDiagnostics] flushes the log and writes [diagnostics] off the UI thread.
 * - The terminal sign-in is Claude Code's only: [canSignInInTerminal] reads [claudeFound] (the node's view of the
 *   Claude runtime, never a process start); [signInInTerminal] calls [terminal], which blocks while it finds
 *   `claude.exe` (call it off the UI thread).
 *
 * State: [quitting] is atomic; everything else is fixed at construction.
 */
class ProductControl(
    private val lifecycle: Lifecycle,
    private val folders: AppFolders,
    private val diagnostics: DiagnosticsBundle,
    private val terminal: (Engine) -> Boolean,
    private val claudeFound: () -> Boolean,
    private val platform: Platform,
    private val closeWindow: () -> Unit = {},
    private val problemLog: ProblemLog? = null,
    private val about: () -> List<String> = { emptyList() },
) : AppControl {
    private val quitting = AtomicBoolean(false)

    override fun quit() {
        if (!quitting.compareAndSet(false, true)) return
        try {
            closeWindow()
        } catch (e: Exception) {
            log.log(Level.WARNING, "Closing the window failed", e)
        }
        Thread({ lifecycle.stop(0) }, "mike-quit").start()
    }

    override val logsFolder: String?
        get() = folders.paths.logs.takeIf { it.isDirectory }?.path

    override fun openLogsFolder() {
        val logs = logsFolder ?: return
        try {
            platform.showInFolder(logs)
        } catch (e: Exception) {
            log.log(Level.WARNING, "Opening the log folder failed", e)
        }
    }

    override suspend fun writeDiagnostics(): String? = withContext(Dispatchers.IO) {
        try {
            MikeLog.flush()
            diagnostics.write().path
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.log(Level.WARNING, "The diagnostics file could not be written", e)
            null
        }
    }

    override fun problems(): List<ProblemEntry> = problemLog?.entries().orEmpty()

    override fun problemReport(): String =
        Redactor.redactForSharing(problemLog?.report(about()).orEmpty(), System.getProperty("user.home").orEmpty())

    override fun clearProblems() { problemLog?.clear() }

    override fun canSignInInTerminal(engine: Engine): Boolean = engine == Engine.CLAUDE && claudeFound()

    override fun signInInTerminal(engine: Engine): Boolean {
        if (engine != Engine.CLAUDE) return false
        return try {
            terminal(engine)
        } catch (e: Exception) {
            log.log(Level.WARNING, "The sign-in terminal could not open", e)
            false
        }
    }

    private companion object {
        val log = MikeLog.logger("mike.control")
    }
}
