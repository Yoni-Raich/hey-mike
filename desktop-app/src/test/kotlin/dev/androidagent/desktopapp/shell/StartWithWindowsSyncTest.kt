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

import dev.androidagent.desktopapp.windows.MemoryRegistry
import dev.androidagent.desktopapp.windows.StartWithWindows
import java.io.File
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartWithWindowsSyncTest {
    private val registry = MemoryRegistry()
    private val exe = File(TestRoots.make("Program Files מייק"), "Mike.exe")
    private val records = mutableListOf<LogRecord>()
    private val log: Logger = Logger.getAnonymousLogger().apply {
        useParentHandlers = false
        addHandler(object : Handler() {
            override fun publish(record: LogRecord) {
                records += record
            }
            override fun flush() = Unit
            override fun close() = Unit
        })
    }

    private fun value(): Any? = registry.raw(StartWithWindows.KEY, StartWithWindows.VALUE)

    @Test fun `on writes, off removes`() {
        val sync = StartWithWindowsSync(StartWithWindows(registry) { exe }, log)
        sync.apply(true)
        assertEquals(StartWithWindows.command(exe), value())
        // Already on: nothing written again.
        sync.apply(true)
        assertEquals(1, registry.writes.size)
        sync.apply(false)
        assertNull(value())
        assertEquals(listOf("write", "delete"), registry.writes.map { it.substringBefore(' ') })
        assertTrue(records.isEmpty())
    }

    @Test fun `off leaves a value that names another Mike`() {
        val other = "\"C:\\Other\\Mike.exe\" --background"
        registry.putString(StartWithWindows.KEY, StartWithWindows.VALUE, other)
        StartWithWindowsSync(StartWithWindows(registry) { exe }, log).apply(false)
        assertEquals(other, value())
        assertTrue(registry.writes.isEmpty())
    }

    @Test fun `no launcher nothing`() {
        val sync = StartWithWindowsSync(StartWithWindows(registry) { null }, log)
        sync.apply(true)
        sync.apply(false)
        assertTrue(registry.writes.isEmpty())
        assertNull(value())
        assertTrue(records.isEmpty())
    }

    @Test fun `a failing registry is logged and nothing throws`() {
        registry.failing = true
        val sync = StartWithWindowsSync(StartWithWindows(registry) { exe }, log)
        sync.apply(true)
        sync.apply(false)
        assertEquals(1, records.size)
        assertTrue(records.none { it.message.contains(exe.path) })
    }
}
