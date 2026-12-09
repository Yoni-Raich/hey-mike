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
package dev.androidagent.desktopapp.windows

import dev.androidagent.runtime.desktop.ClaudeLocator
import dev.androidagent.runtime.desktop.DesktopEnvironment
import java.io.File
import java.util.Locale

/**
 * Claude Code's own sign-in, in a terminal (plan ruling 9, facts §5): a console window running the user's own
 * `claude.exe auth login` in their profile folder. Mike only starts it; the user signs in inside `claude`, and Mike
 * reads nothing of the result except through `claude auth status` elsewhere.
 */
class ClaudeTerminalSignIn(
    private val locator: ClaudeLocator,
    private val inherited: () -> Map<String, String> = System::getenv,
    private val launch: (script: String, environment: Map<String, String>) -> Unit = { s, e -> PowerShell.start(s, e) },
) {
    /**
     * Opens a console window running the user's claude.exe "auth login" in their profile folder. False when Claude
     * Code is not found or the launch failed. Blocking: finding Claude Code runs `claude.exe --version`.
     */
    fun open(): Boolean = try {
        val exe = locator.locate()?.executable
        if (exe == null || !exe.isAbsolute || !exe.name.lowercase(Locale.ROOT).endsWith(".exe")) {
            false
        } else {
            val environment = inherited()
            val folder = userProfile(environment) ?: File(System.getProperty("user.home"))
            launch(script(exe, folder), DesktopEnvironment.claude(environment, emptyMap()))
            true
        }
    } catch (e: Exception) {
        false
    }

    /** `Start-Process -FilePath <q exe> -ArgumentList 'auth','login' -WorkingDirectory <q folder>`. */
    internal fun script(exe: File, folder: File): String =
        "Start-Process -FilePath ${PowerShell.quote(exe.path)} -ArgumentList 'auth','login' " +
            "-WorkingDirectory ${PowerShell.quote(folder.path)}"

    /** `USERPROFILE` of [environment] in any spelling, when it is an absolute path. */
    private fun userProfile(environment: Map<String, String>): File? {
        val value = environment["USERPROFILE"]
            ?: environment.entries.firstOrNull { it.key.equals("USERPROFILE", ignoreCase = true) }?.value
        return value?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.isAbsolute }
    }
}
