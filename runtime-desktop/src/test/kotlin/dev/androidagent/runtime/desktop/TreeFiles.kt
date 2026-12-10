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
import org.junit.Assert.assertEquals

/**
 * The processes a `FakeChild tree` writes to its file, held as [ProcessHandle]s taken when the pids are read.
 * A handle knows its process's start time, so a pid that Windows or Linux reuses later is neither reported alive
 * nor killed by [forceAll].
 */
internal class TreeFiles {
    private val handles = mutableListOf<ProcessHandle>()

    /** Waits for the two pids a `tree` child writes; a process already gone by then is left out. */
    fun read(file: File): List<ProcessHandle> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (System.nanoTime() < deadline) {
            if (file.isFile) {
                val pids = file.readLines().filter { it.isNotBlank() }.map { it.trim().toLong() }
                if (pids.size == 2) {
                    return pids.mapNotNull { ProcessHandle.of(it).orElse(null) }.also { handles += it }
                }
            }
            Thread.sleep(50)
        }
        throw AssertionError("No pids in $file")
    }

    /** Ends every process read so far that is still the same process. */
    fun forceAll() {
        for (handle in handles) runCatching { handle.destroyForcibly() }
    }

    companion object {
        fun assertAllGone(handles: List<ProcessHandle>) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (System.nanoTime() < deadline && handles.any { it.isAlive }) Thread.sleep(50)
            assertEquals("still alive", emptyList<Long>(), handles.filter { it.isAlive }.map { it.pid() })
        }
    }
}
