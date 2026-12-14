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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Locale

/** Only [MemoryRegistry]: no test writes the real `Run` key. */
class StartWithWindowsTest {
    private val registry = MemoryRegistry()
    private val launcher = File(File(System.getProperty("java.io.tmpdir"), "מייק ' ’ & %APPDATA% \$x `y ;z"), "Mike.exe").absoluteFile
    private val key = StartWithWindows.KEY
    private val name = StartWithWindows.VALUE

    @Test
    fun `on writes exactly the quoted launcher and --background`() {
        registry.putString(key, "OneDrive", "\"C:\\OneDrive.exe\" /background")
        assertTrue(StartWithWindows(registry) { launcher }.set(true))
        assertEquals("\"${launcher.absolutePath}\" --background", registry.raw(key, name))
        assertEquals(listOf("write $key $name"), registry.writes)
        assertEquals("\"C:\\OneDrive.exe\" /background", registry.raw(key, "OneDrive"))
        assertEquals("Software\\Microsoft\\Windows\\CurrentVersion\\Run", key)
        assertEquals("HeyMike", name)
    }

    @Test
    fun `isOn is true for our value and false for a value naming another exe`() {
        val start = StartWithWindows(registry) { launcher }
        assertFalse(start.isOn())
        registry.putString(key, name, StartWithWindows.command(launcher))
        assertTrue(start.isOn())
        registry.putString(key, name, StartWithWindows.command(launcher).uppercase(Locale.ROOT))
        assertTrue(start.isOn())
        registry.putString(key, name, StartWithWindows.command(File(launcher.parentFile, "Other.exe")))
        assertFalse(start.isOn())
        registry.putString(key, name, "\"${launcher.absolutePath}x\" --background")
        assertFalse(start.isOn())
        registry.putString(key, name, "")
        assertFalse(start.isOn())
        assertFalse(StartWithWindows(registry) { null }.isOn())
        registry.failing = true
        assertFalse(start.isOn())
    }

    @Test
    fun `off removes our value and no other`() {
        registry.putString(key, name, StartWithWindows.command(launcher))
        registry.putString(key, "OneDrive", "\"C:\\OneDrive.exe\" /background")
        registry.putString(key, "HeyMikeOld", "x")
        assertTrue(StartWithWindows(registry) { launcher }.set(false))
        assertNull(registry.raw(key, name))
        assertEquals(listOf("OneDrive", "HeyMikeOld"), registry.names(key))
        assertEquals(listOf("delete $key $name"), registry.writes)
    }

    @Test
    fun `no launcher - set gives false and writes nothing`() {
        val start = StartWithWindows(registry) { null }
        assertFalse(start.set(true))
        assertFalse(start.set(false))
        assertEquals(emptyList<String>(), registry.writes)
    }

    @Test
    fun `a launcher path with Hebrew and spaces is quoted once`() {
        val command = StartWithWindows.command(launcher)
        assertEquals("\"" + launcher.absolutePath + "\" --background", command)
        assertEquals(2, command.count { it == '"' })
    }

    @Test
    fun `a write that fails gives false`() {
        registry.failing = true
        assertFalse(StartWithWindows(registry) { launcher }.set(true))
        assertFalse(StartWithWindows(registry) { launcher }.set(false))
    }

    @Test
    fun `a launcher path holding a double quote is refused`() {
        val bad = File(launcher.parentFile, "a\" --evil \"b.exe")
        assertFalse(StartWithWindows(registry) { bad }.set(true))
        assertEquals(emptyList<String>(), registry.writes)
        assertTrue(runCatching { StartWithWindows.command(bad) }.exceptionOrNull() is IllegalArgumentException)
    }
}
