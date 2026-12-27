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
import dev.androidagent.core.RuntimeStatus
import dev.androidagent.runtime.desktop.AntigravityLocator
import dev.androidagent.runtime.desktop.ClaudeLocator
import dev.androidagent.runtime.desktop.CodexPackageInstaller
import dev.androidagent.runtime.desktop.DesktopAntigravityHost
import dev.androidagent.runtime.desktop.DesktopClaudeHost
import dev.androidagent.runtime.desktop.DesktopCodexHost
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * The engine hosts of this computer.
 *
 * [codexAccount] runs Codex in Mike's own home, `<root>\codex-home`: Mike's sign-in lives there and nowhere else.
 * [codexChat] runs Codex on the user's own Codex configuration, which Mike never writes. [claude] runs the user's own
 * `claude`; [claudeStartChat] and [claudeForget] are that host's chat file handling.
 */
class DesktopHosts(
    val paths: DesktopPaths,
    val codexAccount: RuntimeHost,
    val codexChat: RuntimeHost,
    val claude: ClaudeProcessHost,
    val claudeStartChat: suspend (String, String, Map<String, String>, Map<String, String>, (Map<String, String>) -> List<String>) -> Process,
    val claudeForget: (chatId: String) -> Unit,
    val antigravity: DesktopAntigravityHost? = null,
) {
    /** codexAccount.stop(), codexChat.stop(), claude.stopAll(), antigravity.stopAll(), each guarded; never throws. */
    suspend fun stopAll() {
        var cancelled: CancellationException? = null
        val steps = buildList<suspend () -> Unit> {
            add { codexAccount.stop() }
            add { codexChat.stop() }
            add { claude.stopAll() }
            antigravity?.let { host -> add { host.stopAll() } }
        }
        for (step in steps) {
            try {
                step()
            } catch (failure: CancellationException) {
                cancelled = cancelled ?: failure
            } catch (_: Throwable) {
                // One host that cannot stop must not keep the others running.
            }
        }
        // Every host was asked to stop; a cancelled caller still learns it was cancelled.
        cancelled?.let { throw it }
    }

    /** One Claude host as the node needs it: the host, and its chat file handling. */
    internal class ClaudeParts(
        val host: ClaudeProcessHost,
        val startChat: suspend (String, String, Map<String, String>, Map<String, String>, (Map<String, String>) -> List<String>) -> Process,
        val forget: (chatId: String) -> Unit,
    )

    companion object {
        /** One CodexPackageInstaller(paths.codexRuntime) shared by DesktopCodexHost(codexHome = paths.codexHome) and DesktopCodexHost(codexHome = null); DesktopClaudeHost(paths, ClaudeLocator(inherited), inherited). */
        fun forWindows(paths: DesktopPaths, inherited: () -> Map<String, String> = System::getenv): DesktopHosts =
            forWindows(
                paths,
                inherited,
                newCodexHost = { p, installer, home, env -> DesktopCodexHost(p, installer, home, env) },
                newClaudeHost = { p, locator, env ->
                    DesktopClaudeHost(p, locator, env).let { host -> ClaudeParts(host, host::startChat, host::forgetChat) }
                },
            )

        private val RUST_LOGGING = setOf("RUST_LOG", "RUST_BACKTRACE", "RUST_LIB_BACKTRACE")

        /** [environment] without the Rust logging and backtrace names, in any letter case. */
        internal fun withoutRustLogging(environment: Map<String, String>): Map<String, String> =
            environment.filterKeys { name -> name.uppercase(Locale.ROOT) !in RUST_LOGGING }

        /**
         * [forWindows] with the host constructors given, for tests. Each host's status passes through [StatusGuard]
         * before anything else reads it, so no message that names an engine's config folder reaches the node.
         */
        internal fun forWindows(
            paths: DesktopPaths,
            inherited: () -> Map<String, String>,
            newCodexHost: (DesktopPaths, CodexPackageInstaller, File?, () -> Map<String, String>) -> RuntimeHost,
            newClaudeHost: (DesktopPaths, ClaudeLocator, () -> Map<String, String>) -> ClaudeParts,
        ): DesktopHosts {
            val installer = CodexPackageInstaller(paths.codexRuntime)
            val guard = StatusGuard(paths.codexHome, inherited)
            // The only home Mike ever gives Codex is its own; the chat host gets none and so the user's own config.
            // Codex's own tracing (`RUST_LOG`) writes request bodies and file contents to stderr, which the engine logs.
            val codexEnvironment = { withoutRustLogging(inherited()) }
            val account = newCodexHost(paths, installer, paths.codexHome, codexEnvironment)
            val chat = newCodexHost(paths, installer, null, codexEnvironment)
            val claude = newClaudeHost(paths, ClaudeLocator(inherited), inherited)
            val antigravity = DesktopAntigravityHost(paths, AntigravityLocator(inherited), inherited)
            return DesktopHosts(
                paths = paths,
                codexAccount = GuardedRuntimeHost(account) { guard.safe(it, StatusGuard.CODEX_FALLBACK) },
                codexChat = GuardedRuntimeHost(chat) { guard.safe(it, StatusGuard.CODEX_FALLBACK) },
                claude = GuardedClaudeHost(claude.host) { guard.safe(it, StatusGuard.CLAUDE_FALLBACK) },
                claudeStartChat = claude.startChat,
                claudeForget = claude.forget,
                antigravity = antigravity,
            )
        }
    }
}

/**
 * Keeps the engines' config folders out of status text. A message that names Mike's Codex home, the folder in
 * `CODEX_HOME` or `CLAUDE_CONFIG_DIR`, or any `.codex` or `.claude` folder becomes one plain sentence; the phase,
 * progress and version stay. It only compares text: it reads no file and lists no folder.
 */
internal class StatusGuard(private val mikeCodexHome: File, private val inherited: () -> Map<String, String>) {
    fun safe(status: RuntimeStatus, fallback: String): RuntimeStatus =
        if (namesConfigFolder(status.message)) status.copy(message = fallback) else status

    fun namesConfigFolder(text: String): Boolean {
        val plain = normal(text)
        if (CONFIG_SEGMENT.containsMatchIn(plain)) return true
        val environment = inherited()
        val folders = listOfNotNull(
            mikeCodexHome.absolutePath,
            valueOf(environment, "CODEX_HOME"),
            valueOf(environment, "CLAUDE_CONFIG_DIR"),
        )
        return folders.map(::normal).filter { it.length >= MIN_FOLDER }.any { plain.contains(it) }
    }

    private fun valueOf(environment: Map<String, String>, name: String): String? =
        environment.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.takeIf { it.isNotBlank() }

    private fun normal(text: String): String = text.replace('/', '\\').lowercase(Locale.ROOT).trimEnd('\\')

    internal companion object {
        const val CODEX_FALLBACK = "Codex is not ready on this computer."
        const val CLAUDE_FALLBACK = "Claude Code is not ready on this computer."
        private const val MIN_FOLDER = 3

        /** `\.codex` or `\.claude` as a whole folder name, after `/` became `\`. */
        private val CONFIG_SEGMENT = Regex("""\\\.(codex|claude)(\\|$|[^a-z0-9_.-])""")
    }
}

/** [source] with [transform] applied to every value; it holds no state and needs no scope. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
internal class MappedStateFlow<T, R>(private val source: StateFlow<T>, private val transform: (T) -> R) : StateFlow<R> {
    override val value: R get() = transform(source.value)
    override val replayCache: List<R> get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<R>): Nothing {
        source.map(transform).distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}

/** [inner] with its status passed through [safe]. */
internal class GuardedRuntimeHost(private val inner: RuntimeHost, safe: (RuntimeStatus) -> RuntimeStatus) : RuntimeHost by inner {
    override val status: StateFlow<RuntimeStatus> = MappedStateFlow(inner.status, safe)
}

/** [inner] with its status passed through [safe]; every other member goes to [inner]. */
internal class GuardedClaudeHost(private val inner: ClaudeProcessHost, safe: (RuntimeStatus) -> RuntimeStatus) : ClaudeProcessHost by inner {
    override val status: StateFlow<RuntimeStatus> = MappedStateFlow(inner.status, safe)
}
