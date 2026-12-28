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
package dev.androidagent.desktopapp.update

import dev.androidagent.desktopapp.windows.PowerShell
import dev.androidagent.desktopapp.windows.WinApi
import java.io.File
import java.util.Locale

/**
 * The PowerShell script that installs a checked update after Mike has quit (plan ruling 17). It runs through
 * [PowerShell.start] (`-EncodedCommand`, hidden), outside every engine's job, so it outlives Mike.
 *
 * Programs start through .NET's `ProcessStartInfo`, not `Start-Process`: Windows PowerShell 5.1 reads the path of
 * `Start-Process` as a wildcard pattern, so a path holding `[` or `]` would not be found (task E4's follow-up). Every
 * path is a single-quoted string made by [PowerShell.quote]; the script expands nothing.
 */
object MsiInstall {
    /**
     * Waits for process [pid] to end, hashes [msi] with `Get-FileHash -Algorithm SHA256` and, only when it equals
     * [sha256], runs msiexec /i <msi> /passive /norestart and waits for it; then starts [relaunch] (with `--root` [root] when Mike has one) when not null, also
     * after a mismatch or a failed msiexec. The hash is taken right before msiexec starts, so a file changed on disk
     * after Mike checked it is never installed; what is left is the moment between that hash and msiexec opening it.
     */
    fun script(msi: File, pid: Long, relaunch: File?, sha256: String, root: File? = null): String = build(
        msi, pid, relaunch, sha256,
        program = File(WinApi.systemDirectory(), "msiexec.exe"),
        arguments = "/i \"${msi.path}\" /passive /norestart",
        relaunchArguments = relaunchArguments(root),
        hidden = false,
    )

    /** The relaunch keeps a `--root` Mike was started with, so a QA root and the real root never meet; never `--background`. */
    private fun relaunchArguments(root: File?): String {
        if (root == null) return ""
        require(isWindowsAbsolute(root.path)) { "The root path is absolute." }
        require('"' !in root.path) { "The root path holds a double quote." }
        return "--root \"${root.path}\""
    }

    /**
     * [script] with its program and arguments open, for a test that runs it with harmless stand-ins: [hidden] adds
     * `WindowStyle = 'Hidden'` to both starts, and [relaunchArguments] (when not empty) arguments to the relaunch.
     */
    internal fun build(
        msi: File,
        pid: Long,
        relaunch: File?,
        sha256: String,
        program: File,
        arguments: String,
        relaunchArguments: String,
        hidden: Boolean,
    ): String {
        require(pid > 0) { "A process id is positive." }
        require(isWindowsAbsolute(msi.path)) { "The installer path is absolute." }
        // msiexec reads its own command line: the path goes inside double quotes, which a Windows file name never holds.
        require('"' !in msi.path) { "The installer path holds a double quote." }
        require(HEX64.matches(sha256)) { "The expected SHA-256 is 64 hex digits." }
        val hide = if (hidden) "\$info.WindowStyle = 'Hidden'; " else ""
        val lines = mutableListOf(
            "try { \$mike = Get-Process -Id $pid -ErrorAction Stop; \$mike.WaitForExit() } catch { }",
            "try { if ((Get-FileHash -LiteralPath ${PowerShell.quote(msi.path)} -Algorithm SHA256).Hash -eq " +
                "'${sha256.lowercase(Locale.ROOT)}') { " +
                "\$info = New-Object System.Diagnostics.ProcessStartInfo; " +
                "\$info.FileName = ${PowerShell.quote(program.path)}; " +
                "\$info.Arguments = ${PowerShell.quote(arguments)}; " +
                "\$info.UseShellExecute = \$true; " +
                hide +
                "\$msiexec = [System.Diagnostics.Process]::Start(\$info); \$msiexec.WaitForExit() } } catch { }",
        )
        if (relaunch != null) {
            require(isWindowsAbsolute(relaunch.path)) { "The program path is absolute." }
            val folder = relaunch.path.substring(0, relaunch.path.lastIndexOfAny(charArrayOf('\\', '/')))
            lines += "\$again = New-Object System.Diagnostics.ProcessStartInfo; " +
                "\$again.FileName = ${PowerShell.quote(relaunch.path)}; " +
                (if (relaunchArguments.isEmpty()) "" else "\$again.Arguments = ${PowerShell.quote(relaunchArguments)}; ") +
                "\$again.WorkingDirectory = ${PowerShell.quote(folder)}; " +
                "\$again.UseShellExecute = \$true; " +
                (if (hidden) "\$again.WindowStyle = 'Hidden'; " else "") +
                "[void][System.Diagnostics.Process]::Start(\$again)"
        }
        return lines.joinToString("\n")
    }

    private val HEX64 = Regex("^[0-9A-Fa-f]{64}$")

    /** `C:\…` or `\\server\…`: a path Windows reads as absolute, checked as text so the rule is the same on every OS. */
    private fun isWindowsAbsolute(path: String): Boolean =
        Regex("""^([A-Za-z]:[\\/]|\\\\[^\\/]).+""").matches(path)
}
