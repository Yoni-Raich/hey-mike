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

package dev.androidagent.desktopapp.node

import dev.androidagent.core.ClaudeProcessHost
import dev.androidagent.core.RuntimeHost
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow

/** A Codex host with no process: it counts what is asked of it. */
class FakeRuntimeHost(override val homeDirectory: File, var failStop: Boolean = false) : RuntimeHost {
    override val status = MutableStateFlow(RuntimeStatus(RuntimePhase.MISSING, "Codex is not downloaded yet"))
    val prepares = AtomicInteger()
    val stops = AtomicInteger()
    val starts = AtomicInteger()

    override suspend fun prepare() {
        prepares.incrementAndGet()
    }

    override suspend fun startAppServer(): Process {
        starts.incrementAndGet()
        throw IllegalStateException("no process in tests")
    }

    override suspend fun stop() {
        stops.incrementAndGet()
        if (failStop) throw IllegalStateException("this host cannot stop")
    }
}

/** A Claude host with no process: it counts what is asked of it. */
class FakeClaudeHost(override val homeDirectory: File, var failStopAll: Boolean = false) : ClaudeProcessHost {
    override val status = MutableStateFlow(RuntimeStatus(RuntimePhase.MISSING, "Claude Code is not installed on this computer."))
    val prepares = AtomicInteger()
    val stopAlls = AtomicInteger()
    val starts = AtomicInteger()

    override suspend fun prepare() {
        prepares.incrementAndGet()
    }

    override suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String>): Process {
        starts.incrementAndGet()
        throw IllegalStateException("no process in tests")
    }

    override suspend fun stopAll() {
        stopAlls.incrementAndGet()
        if (failStopAll) throw IllegalStateException("this host cannot stop")
    }
}

/** A root with a space and Hebrew letters, as the constraints ask, and fake hosts on it. */
class FakeHostsSetup {
    val root: File = Files.createTempDirectory("mike-e6").toFile().let { File(it, "שורש mike").apply { mkdirs() } }
    val paths = DesktopPaths(root.absoluteFile)
    val account = FakeRuntimeHost(paths.codexScratch)
    val chat = FakeRuntimeHost(paths.codexScratch)
    val claude = FakeClaudeHost(paths.claudeScratch)
    val forgotten = CopyOnWriteArrayList<String>()
    val started = CopyOnWriteArrayList<List<Any>>()

    fun hosts(): DesktopHosts = DesktopHosts(
        paths = paths,
        codexAccount = account,
        codexChat = chat,
        claude = claude,
        claudeStartChat = { chatId, cwd, files, env, args ->
            started += listOf(chatId, cwd, files, env, args)
            throw IllegalStateException("no process in tests")
        },
        claudeForget = { forgotten += it },
    )

    fun delete() {
        root.parentFile.deleteRecursively()
    }
}
