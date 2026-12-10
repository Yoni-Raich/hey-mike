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
import kotlin.system.exitProcess

/**
 * A stand-in for Mike itself: a JVM that starts a [FakeChild] through [EngineProcesses].
 *
 * Modes, by first argument:
 * - `hold <file>`: start `FakeChild tree <file>`, sleep for [FakeChild.LIFE_MILLIS], exit.
 * - `window <file>`: start `FakeChild window <file>`, wait for it, exit.
 */
object FakeParent {
    @JvmStatic
    fun main(args: Array<String>) {
        val here = File(".").absoluteFile
        when (args[0]) {
            "hold" -> {
                EngineProcesses.start(FakeChild.command("tree", args[1]), here, System.getenv())
                Thread.sleep(FakeChild.LIFE_MILLIS)
            }
            "window" -> {
                val child = EngineProcesses.start(FakeChild.command("window", args[1]), here, System.getenv())
                exitProcess(child.waitFor())
            }
            else -> exitProcess(64)
        }
    }
}
