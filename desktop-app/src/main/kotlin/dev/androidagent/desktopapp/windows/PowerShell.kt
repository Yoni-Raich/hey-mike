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

import java.io.File
import java.util.Base64

/**
 * Windows PowerShell, started with an `-EncodedCommand` (facts §7): the script never passes through a command line,
 * so only the fixed flags and Base64 text reach it. Every value a script names goes in through [quote].
 */
object PowerShell {
    /** `<system directory>\WindowsPowerShell\v1.0\powershell.exe`, never one found on `PATH`. */
    val executable: File by lazy {
        File(File(File(WinApi.systemDirectory(), "WindowsPowerShell"), "v1.0"), "powershell.exe")
    }

    /**
     * [text] as a single-quoted PowerShell string: `'…'` with each `'` doubled. PowerShell also ends such a string
     * at the typographic single quotes U+2018, U+2019, U+201A and U+201B, so each of those is doubled too. Nothing
     * inside a single-quoted string is expanded (`$`, backtick, `;` and `&` are plain text).
     */
    fun quote(text: String): String {
        val out = StringBuilder(text.length + 2).append('\'')
        for (c in text) {
            out.append(c)
            if (c in SINGLE_QUOTES) out.append(c)
        }
        return out.append('\'').toString()
    }

    /** Base64 of [script]'s UTF-16LE bytes. */
    fun encode(script: String): String = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))

    fun command(script: String): List<String> = listOf(
        executable.path, "-NoProfile", "-NonInteractive", "-WindowStyle", "Hidden", "-EncodedCommand", encode(script),
    )

    /**
     * Starts it detached from Mike's streams with [environment] except for the module path; not
     * through EngineProcesses, so what it starts is not in an engine's job.
     */
    fun start(script: String, environment: Map<String, String>): Process {
        val builder = ProcessBuilder(command(script))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment().clear()
        builder.environment().putAll(environment)
        // Let Windows PowerShell find its own modules. PowerShell 7's path can hide Get-FileHash.
        builder.environment().remove("PSModulePath")
        val process = builder.start()
        runCatching { process.outputStream.close() }
        return process
    }

    private const val SINGLE_QUOTES = "'‘’‚‛"
}
