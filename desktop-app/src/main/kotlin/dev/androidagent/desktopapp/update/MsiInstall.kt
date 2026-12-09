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

/**
 * The PowerShell script that installs a checked update after Mike has quit (plan ruling 17). It runs through
 * [PowerShell.start] (`-EncodedCommand`, hidden), outside every engine's job, so it outlives Mike.
 *
 * Programs start through .NET's `ProcessStartInfo`, not `Start-Process`: Windows PowerShell 5.1 reads the path of
 * `Start-Process` as a wildcard pattern, so a path holding `[` or `]` would not be found (task E4's follow-up). Every
 * path is a single-quoted string made by [PowerShell.quote]; the script expands nothing.
 */
object MsiInstall {
    /** Waits for process [pid] to end, runs msiexec /i <msi> /passive /norestart and waits for it, then starts [relaunch] when not null. */
    fun script(msi: File, pid: Long, relaunch: File?): String {
        require(pid > 0) { "A process id is positive." }
        require(isWindowsAbsolute(msi.path)) { "The installer path is absolute." }
        // msiexec reads its own command line: the path goes inside double quotes, which a Windows file name never holds.
        require('"' !in msi.path) { "The installer path holds a double quote." }
        val msiexec = File(WinApi.systemDirectory(), "msiexec.exe").path
        val lines = mutableListOf(
            "try { \$mike = Get-Process -Id $pid -ErrorAction Stop; \$mike.WaitForExit() } catch { }",
            "try { \$info = New-Object System.Diagnostics.ProcessStartInfo; " +
                "\$info.FileName = ${PowerShell.quote(msiexec)}; " +
                "\$info.Arguments = ${PowerShell.quote("/i \"${msi.path}\" /passive /norestart")}; " +
                "\$info.UseShellExecute = \$true; " +
                "\$msiexec = [System.Diagnostics.Process]::Start(\$info); \$msiexec.WaitForExit() } catch { }",
        )
        if (relaunch != null) {
            require(isWindowsAbsolute(relaunch.path)) { "The program path is absolute." }
            val folder = relaunch.path.substring(0, relaunch.path.lastIndexOfAny(charArrayOf('\\', '/')))
            lines += "\$again = New-Object System.Diagnostics.ProcessStartInfo; " +
                "\$again.FileName = ${PowerShell.quote(relaunch.path)}; " +
                "\$again.WorkingDirectory = ${PowerShell.quote(folder)}; " +
                "\$again.UseShellExecute = \$true; " +
                "[void][System.Diagnostics.Process]::Start(\$again)"
        }
        return lines.joinToString("\n")
    }

    /** `C:\…` or `\\server\…`: a path Windows reads as absolute, checked as text so the rule is the same on every OS. */
    private fun isWindowsAbsolute(path: String): Boolean =
        Regex("""^([A-Za-z]:[\\/]|\\\\[^\\/]).+""").matches(path)
}
