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

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.LaunchArgs
import dev.androidagent.problems.ProblemLog
import dev.androidagent.runtime.desktop.DesktopPaths
import java.io.File
import java.io.IOException
import java.nio.file.Path

/** Mike's folders on this computer (facts §9): the node's, through [paths], and the ones the product adds. */
class AppFolders(val paths: DesktopPaths) {
    /** `<root>\desktop`: the UI's files and the one-instance lock. */
    val desktop: File = File(paths.root, "desktop")
    val uiPrefs: File = File(desktop, "ui-prefs.json")
    val window: File = File(desktop, "window.json")
    val updates: File = File(paths.root, "updates")
    val diagnostics: File = File(paths.root, "diagnostics")
    /** `<root>\runtime\jna`: where JNA puts its native library, never the shared temp folder. */
    val jna: File = File(File(paths.root, "runtime"), "jna")
    /** `<root>\runtime\sqlite`: where sqlite-jdbc unpacks its native library (`org.sqlite.tmpdir`). */
    val sqlite: File = File(File(paths.root, "runtime"), "sqlite")
    /** `<root>\runtime\skiko`: where Skiko unpacks its native library (`skiko.data.path`). */
    val skiko: File = File(File(paths.root, "runtime"), "skiko")

    /** `<root>\desktop\pastes`: the UI's scratch files (`AppEnvironment.tempDir`), a long paste before it is staged. */
    val pastes: File = File(desktop, "pastes")

    private var problemLog: ProblemLog? = null

    /** `<root>\problems`: what went wrong lately. One log for the process, so its writers share one lock. */
    @Synchronized
    fun problems(version: AppVersion): ProblemLog =
        problemLog ?: ProblemLog(File(paths.root, "problems"), "${version.name} (${version.code})").also { problemLog = it }

    companion object {
        /**
         * --root, else DesktopPaths.forUser(). IllegalStateException with one English sentence for: a relative root,
         * a root inside the temp folder, a root that is, holds or is inside the launcher's folder.
         */
        fun resolve(
            args: LaunchArgs,
            env: Map<String, String> = System.getenv(),
            tempDir: String = System.getProperty("java.io.tmpdir"),
            launcher: File? = launcher(),
        ): AppFolders {
            val root = args.root ?: try {
                // The temp-folder rule is checked below, with the same sentence for both ways of naming the root.
                DesktopPaths.forUser(env, tempDir = "").root
            } catch (_: IllegalStateException) {
                throw IllegalStateException(NO_DEFAULT)
            }
            check(root.isAbsolute) { RELATIVE }
            val place = normal(root)
            if (tempDir.isNotBlank() && inside(place, normal(File(tempDir)))) throw IllegalStateException(IN_TEMP)
            val program = launcher?.absoluteFile?.parentFile
            if (program != null) {
                val programPlace = normal(program)
                if (inside(place, programPlace) || inside(programPlace, place)) throw IllegalStateException(PROGRAM)
            }
            return AppFolders(DesktopPaths(root))
        }

        /** The installed `Mike.exe` (System.getProperty("jpackage.app-path")); null when Mike was not started from it. */
        fun launcher(): File? = System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let(::File)

        internal const val RELATIVE = "Mike's folder must be an absolute path."
        internal const val IN_TEMP = "Mike's folder cannot be inside the temp folder."
        internal const val PROGRAM = "Mike's folder cannot be the program's folder, hold it, or be inside it."
        internal const val NO_DEFAULT = "Windows did not say where Mike's folder goes (LOCALAPPDATA)."

        /** The real path where it can be read (links resolved), else the absolute, normalised one. */
        private fun normal(file: File): Path {
            val absolute = file.absoluteFile.toPath().normalize()
            return try {
                file.canonicalFile.toPath()
            } catch (_: IOException) {
                absolute
            } catch (_: SecurityException) {
                absolute
            }
        }

        /** [child] is [parent] or below it. Windows paths compare without letter case. */
        private fun inside(child: Path, parent: Path): Boolean = child == parent || child.startsWith(parent)
    }
}
