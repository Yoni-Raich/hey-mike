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

import dev.androidagent.runtime.desktop.EngineProcesses
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/**
 * The only processes QA starts: [QaSleeper] children, through [EngineProcesses] like every engine process, so one
 * job object ends them with Mike. [running] lists those still alive (QA and the tests look at it).
 */
object QaProcesses {
    private val live = CopyOnWriteArrayList<Process>()

    /** Starts one sleeper. Blocking; call it on an IO thread. */
    fun startSleeper(): Process {
        val java = File(System.getProperty("java.home"), "bin/" + if (EngineProcesses.isWindows) "java.exe" else "java")
        val env = System.getenv().filterKeys { it.uppercase() in KEPT }
        val process = EngineProcesses.start(
            listOf(java.path, "-Xmx16m", "-cp", QaSleeper.classPath(), QaSleeper.MAIN_CLASS),
            File(System.getProperty("java.io.tmpdir")),
            env,
        )
        live += process
        return process
    }

    /** Ends [process] and its tree. */
    fun stop(process: Process) {
        EngineProcesses.stop(listOf(process))
        live.remove(process)
    }

    fun running(): List<Process> = live.filter { it.isAlive }

    private val KEPT = setOf("SYSTEMROOT", "WINDIR", "TEMP", "TMP")
}
