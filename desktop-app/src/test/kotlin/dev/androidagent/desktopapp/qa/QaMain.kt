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

package dev.androidagent.desktopapp.qa

import dev.androidagent.core.EngineKind
import dev.androidagent.core.RuntimePhase
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.desktop.env.FileUiPrefsStore
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.LaunchArgs
import dev.androidagent.desktopapp.node.DesktopHosts
import dev.androidagent.desktopapp.node.DesktopNodeFactory
import dev.androidagent.desktopapp.node.FakeClaudeHost
import dev.androidagent.desktopapp.node.FakeRuntimeHost
import dev.androidagent.desktopapp.shell.AppFolders
import dev.androidagent.desktopapp.shell.MikeLog
import dev.androidagent.desktopapp.shell.ProductApp
import dev.androidagent.desktopapp.shell.ProductOverrides
import dev.androidagent.desktopapp.update.DesktopUpdater
import dev.androidagent.desktopapp.update.MsiInstall
import dev.androidagent.node.Engine
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** What the command line of the QA launcher said. */
internal class QaOptions(val root: File, val signedOut: Boolean, val update: Boolean, val language: Language?) {
    companion object {
        /** `--root <absolute folder>` is required; `--signed-out`, `--update`, `--lang en|he`. IllegalArgumentException says what is wrong. */
        fun parse(args: Array<String>): QaOptions {
            var root: File? = null
            var signedOut = false
            var update = false
            var language: Language? = null
            var i = 0
            fun value(option: String): String {
                val next = args.getOrNull(i + 1)
                require(!next.isNullOrEmpty() && !next.startsWith("--")) { "$option needs a value." }
                i++
                return next
            }
            while (i < args.size) {
                when (args[i]) {
                    "--root" -> root = File(value("--root"))
                    "--signed-out" -> signedOut = true
                    "--update" -> update = true
                    "--lang" -> language = when (value("--lang")) {
                        "en" -> Language.ENGLISH
                        "he" -> Language.HEBREW
                        else -> throw IllegalArgumentException("--lang is en or he.")
                    }
                }
                i++
            }
            val folder = requireNotNull(root) { "--root <absolute folder> is required: QA never uses your own Mike folder." }
            require(folder.isAbsolute) { "--root must be an absolute path." }
            val text = folder.path.replace('/', '\\').lowercase()
            require(listOf("\\.codex", "\\.claude", "\\heymike").none { it in text }) {
                "--root must not be a folder of the real Mike, Codex or Claude."
            }
            return QaOptions(folder, signedOut, update, language)
        }
    }
}

/**
 * `runFakeEngines`: the real product on the real node and the real store, with scripted engines. Only the hosts
 * (no process, runtimes READY) and the two engines are replaced; nothing here starts a real engine or reads the real
 * Mike, Codex or Claude folders. `--root` is required.
 */
fun main(args: Array<String>) {
    val options = try {
        QaOptions.parse(args)
    } catch (e: IllegalArgumentException) {
        System.err.println("QA: " + e.message)
        exitProcess(2)
    }
    val launch = LaunchArgs(root = options.root)
    options.language?.let { language ->
        try {
            val store = FileUiPrefsStore(AppFolders.resolve(launch).uiPrefs)
            store.save(store.load().copy(language = language))
        } catch (e: IllegalStateException) {
            System.err.println("QA: " + e.message)
            exitProcess(2)
        }
    }
    ProductApp.run(launch, overrides(options))
}

private val log = MikeLog.logger("mike.qa")

private fun overrides(options: QaOptions): ProductOverrides {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val claude = AtomicReference<QaEngines?>()
    val factory = DesktopNodeFactory(
        codex = { _, _, _ -> QaEngines(EngineKind.CODEX, scope, signedIn = !options.signedOut) },
        claude = { _, _, _ -> QaEngines(EngineKind.CLAUDE, scope, signedIn = !options.signedOut).also { claude.set(it) } },
    )
    val terminal: (Engine) -> Boolean = { engine ->
        log.info("QA: the terminal sign-in of $engine was asked for")
        if (engine == Engine.CLAUDE) claude.get()?.terminalSignInDone()
        engine == Engine.CLAUDE
    }
    val version = AppVersion.current()
    val server = if (options.update) QaReleaseServer(version) else null
    val install: (File, String) -> Unit = { msi, sha256 ->
        val script = runCatching { MsiInstall.script(msi, ProcessHandle.current().pid(), null, sha256) }
            .getOrElse { "(no script: ${it.message})" }
        log.info("QA: the install script that would run:\n$script")
        // The shutdown hook runs Mike's stop steps; nothing is installed.
        exitProcess(0)
    }
    return ProductOverrides(
        hosts = ::readyHosts,
        factory = factory,
        updater = server?.let { qa ->
            { folders, updaterScope ->
                DesktopUpdater(
                    version, folders.updates, updaterScope, install, qa.latestUrl,
                    { it.scheme == "http" && it.host == "127.0.0.1" }, DesktopUpdater.httpClient(),
                )
            }
        },
        install = if (server != null) install else null,
        terminalSignIn = terminal,
        extraTrayEntries = QaHooks.entries,
    )
}

/** Hosts with no process and every runtime READY. */
private fun readyHosts(paths: DesktopPaths): DesktopHosts {
    val ready = RuntimeStatus(RuntimePhase.READY, "Ready (QA)")
    val account = FakeRuntimeHost(paths.codexScratch).also { it.status.value = ready }
    val chat = FakeRuntimeHost(paths.codexScratch).also { it.status.value = ready }
    val claude = FakeClaudeHost(paths.claudeScratch).also { it.status.value = ready }
    return DesktopHosts(
        paths = paths,
        codexAccount = account,
        codexChat = chat,
        claude = claude,
        claudeStartChat = { _, _, _, _, _ -> throw IllegalStateException("QA has no engine process.") },
        claudeForget = {},
    )
}
