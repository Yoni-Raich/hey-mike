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
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale

/** The user's own Claude Code: the real path of its executable and the version it reported. */
data class ClaudeInstall(val executable: File, val version: String)

/**
 * Finds the Claude Code the user installed. Mike never installs, updates or changes it, and never reads its sign-in
 * or settings: this class checks that files exist, resolves their real paths, and runs `<executable> --version`.
 *
 * Only a real program is ever a candidate: on Windows a file whose real path ends in `.exe`, never `claude.cmd`,
 * `claude.ps1`, `claude.bat`, `cli.js` or a `node` command line. Folders on `PATH` that are not absolute are skipped.
 */
class ClaudeLocator(
    private val env: () -> Map<String, String> = System::getenv,
    private val windows: Boolean = EngineProcesses.isWindows,
    /** Runs `<executable> --version`; the version number, or null. */
    private val version: (File) -> String? = { executable -> readVersion(executable, env()) },
) {
    /**
     * Existing candidates in search order, as real paths, no duplicates. Starts no process.
     *
     * Windows: for each folder of `PATH` (in any spelling), `claude.exe` there; else, beside a `claude.cmd` there,
     * the npm package's `node_modules\@anthropic-ai\claude-code\bin\claude.exe`, or, only when that folder is
     * `<...>\WinGet\Links`, WinGet's `<...>\WinGet\Packages\Anthropic.ClaudeCode_Microsoft.Winget.Source_8wekyb3d8bbwe\claude.exe`. Then
     * `%USERPROFILE%\.local\bin\claude.exe` and `%APPDATA%\npm\node_modules\@anthropic-ai\claude-code\bin\claude.exe`.
     * Other systems: `claude` in each `PATH` folder, then `$HOME/.local/bin/claude`, executable files only.
     */
    fun candidates(): List<File> {
        val environment = env()
        val found = if (windows) windowsCandidates(environment) else otherCandidates(environment)
        val seen = HashSet<String>()
        val result = ArrayList<File>()
        for (candidate in found) {
            val real = realProgram(candidate) ?: continue
            val key = if (windows) real.toString().lowercase(Locale.ROOT) else real.toString()
            if (seen.add(key)) result += real.toFile()
        }
        return result
    }

    /** The first candidate whose version reads. Blocking: runs `--version` on candidates until one answers. */
    fun locate(): ClaudeInstall? {
        for (candidate in candidates()) {
            val read = versionOf(candidate) ?: continue
            return ClaudeInstall(candidate, read)
        }
        return null
    }

    /** The version [executable] reports, or null. Blocking. */
    fun versionOf(executable: File): String? = runCatching { version(executable) }.getOrNull()

    private fun windowsCandidates(environment: Map<String, String>): List<File> = buildList {
        for (folder in pathFolders(environment, ';')) {
            val exe = File(folder, "claude.exe")
            if (exe.isFile) {
                add(exe)
            } else if (File(folder, "claude.cmd").isFile) {
                // An npm or WinGet shim: the real program beside it, never the shim.
                val npm = npmExe(folder)
                val winget = wingetExe(folder)
                when {
                    npm.isFile -> add(npm)
                    winget?.isFile == true -> add(winget)
                }
            }
        }
        value(environment, "USERPROFILE")?.let { add(File(File(File(it, ".local"), "bin"), "claude.exe")) }
        value(environment, "APPDATA")?.let { add(npmExe(File(it, "npm"))) }
    }

    private fun otherCandidates(environment: Map<String, String>): List<File> = buildList {
        for (folder in pathFolders(environment, ':')) add(File(folder, "claude"))
        value(environment, "HOME")?.let { add(File(File(File(it, ".local"), "bin"), "claude")) }
    }

    /**
     * The real path of [candidate] when it is a real program: on Windows a regular file whose real name ends in
     * `.exe`, elsewhere an executable regular file. Null otherwise, also when it does not exist.
     */
    private fun realProgram(candidate: File): Path? {
        if (!candidate.isAbsolute) return null
        val real = try {
            candidate.toPath().toRealPath()
        } catch (_: Exception) {
            return null
        }
        if (!Files.isRegularFile(real)) return null
        return if (windows) {
            real.fileName.toString().lowercase(Locale.ROOT).takeIf { it.endsWith(".exe") }?.let { real }
        } else {
            real.takeIf { Files.isExecutable(it) }
        }
    }

    /** The absolute folders of `PATH` (in any spelling), in order; surrounding quotes are dropped. */
    private fun pathFolders(environment: Map<String, String>, separator: Char): List<File> =
        value(environment, "PATH").orEmpty()
            .split(separator)
            .map { it.trim().removeSurrounding("\"") }
            .filter { it.isNotEmpty() }
            .map(::File)
            .filter { it.isAbsolute }

    companion object {
        private const val WINGET_PACKAGE = "Anthropic.ClaudeCode_Microsoft.Winget.Source_8wekyb3d8bbwe"
        private const val VERSION_LIMIT_MILLIS = 10_000L
        private val VERSION = Regex("[0-9]+\\.[0-9]+\\.[0-9]+")

        private fun npmExe(folder: File): File =
            File(File(File(File(File(folder, "node_modules"), "@anthropic-ai"), "claude-code"), "bin"), "claude.exe")

        /**
         * WinGet's package exe for its `<...>\WinGet\Links` folder: `<...>\WinGet\Packages\<package>\claude.exe`.
         * Null for any other folder: the parent of a `PATH` folder is not the user's own place to look in.
         */
        private fun wingetExe(folder: File): File? {
            val parent = folder.parentFile ?: return null
            if (!folder.name.equals("Links", ignoreCase = true) || !parent.name.equals("WinGet", ignoreCase = true)) return null
            return File(File(File(parent, "Packages"), WINGET_PACKAGE), "claude.exe")
        }

        /** The value of [name] in any spelling (the all-capitals one first), when not blank. */
        private fun value(environment: Map<String, String>, name: String): String? =
            (environment[name] ?: environment.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value)
                ?.takeIf { it.isNotBlank() }

        /** The first `<number>.<number>.<number>` in [text], or null. */
        internal fun parseVersion(text: String): String? = VERSION.find(text)?.value

        /**
         * Runs `<executable> --version` in the executable's own folder with `claude`'s environment, within 10 s;
         * the version number on exit 0, else null. Blocking.
         */
        internal fun readVersion(
            executable: File,
            inherited: Map<String, String>,
            /** The command; `[<executable>, "--version"]` in production, a fake child in tests. */
            command: (File) -> List<String> = { listOf(it.path, "--version") },
            limitMillis: Long = VERSION_LIMIT_MILLIS,
        ): String? {
            val process = EngineProcesses.start(
                command(executable),
                executable.absoluteFile.parentFile,
                DesktopEnvironment.claude(inherited, emptyMap()),
            )
            val run = EngineProcesses.runToEnd(process, limitMillis) ?: return null
            if (run.exitCode != 0) return null
            return parseVersion(run.output)
        }
    }
}
