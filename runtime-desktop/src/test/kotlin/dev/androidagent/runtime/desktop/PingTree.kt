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
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse

/**
 * A harmless Windows parent with one child: `cmd.exe /c <System32>\PING.EXE -n 60 127.0.0.1`. `cmd` stays the
 * parent while `ping` runs (about a minute), so ending only `cmd` leaves `ping` alive. Windows only.
 */
internal object PingTree {
    private val system32: File get() = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32")

    /** The command line, as a list. */
    fun command(): List<String> = listOf(File(system32, "cmd.exe").path, "/c", File(system32, "PING.EXE").path, "-n", "60", "127.0.0.1")

    /** The `ping` child of [parent], waiting at most 10 s for it to appear. */
    fun child(parent: Process): ProcessHandle {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (System.nanoTime() < deadline) {
            parent.descendants()
                .filter { it.info().command().orElse("").endsWith("PING.EXE", ignoreCase = true) }
                .findFirst()
                .orElse(null)
                ?.let { return it }
            Thread.sleep(50)
        }
        throw AssertionError("ping did not start under ${parent.pid()}")
    }

    /** Fails unless [child] has ended within 5 s. */
    fun assertEnds(child: ProcessHandle) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (child.isAlive && System.nanoTime() < deadline) Thread.sleep(50)
        val alive = child.isAlive
        if (alive) child.destroyForcibly()
        assertFalse("ping ${child.pid()} outlived its parent", alive)
    }
}
