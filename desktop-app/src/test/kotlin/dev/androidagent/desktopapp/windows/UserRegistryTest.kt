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

import com.sun.jna.platform.win32.Advapi32Util
import com.sun.jna.platform.win32.WinReg
import dev.androidagent.runtime.desktop.EngineProcesses
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.UUID

/** The real registry, only under a scratch key `HKCU\Software\HeyMike-test-<uuid>` deleted in `finally`. */
class UserRegistryTest {
    private val registry = WindowsUserRegistry()

    @Before
    fun windowsOnly() = assumeTrue(EngineProcesses.isWindows)

    /** Runs [block] with a new scratch key name; the key and all its values are deleted afterwards. */
    private fun scratch(block: (key: String) -> Unit) {
        val key = "Software\\HeyMike-test-" + UUID.randomUUID()
        try {
            block(key)
        } finally {
            if (Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key)) {
                Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, key)
            }
        }
        assertFalse(Advapi32Util.registryKeyExists(WinReg.HKEY_CURRENT_USER, key))
    }

    @Test
    fun `a string written reads back, Hebrew included`() = scratch { key ->
        val name = "שם ' \" & %APPDATA% \$x `y ;z"
        val value = "\"C:\\Program Files\\מייק & %APPDATA%\\Mike.exe\" --background ’'\$x`y;z"
        registry.writeString(key, name, value)
        assertEquals(value, registry.readString(key, name))
        assertEquals(value, Advapi32Util.registryGetStringValue(WinReg.HKEY_CURRENT_USER, key, name))
    }

    @Test
    fun `an int value reads back`() = scratch { key ->
        Advapi32Util.registryCreateKey(WinReg.HKEY_CURRENT_USER, key)
        Advapi32Util.registrySetIntValue(WinReg.HKEY_CURRENT_USER, key, "TextScaleFactor", 150)
        assertEquals(150, registry.readInt(key, "TextScaleFactor"))
        assertEquals(150, registry.readInt(key, "textscalefactor"))
    }

    @Test
    fun `delete removes it and a second delete is harmless`() = scratch { key ->
        registry.writeString(key, "HeyMike", "one")
        registry.writeString(key, "Other", "two")
        registry.delete(key, "HeyMike")
        assertNull(registry.readString(key, "HeyMike"))
        registry.delete(key, "HeyMike")
        assertEquals("two", registry.readString(key, "Other"))
    }

    @Test
    fun `a missing key reads null`() = scratch { key ->
        assertNull(registry.readInt(key, "AppsUseLightTheme"))
        assertNull(registry.readString(key, "HeyMike"))
        registry.delete(key, "HeyMike")
        registry.writeString(key, "Other", "x")
        assertNull(registry.readInt(key, "AppsUseLightTheme"))
        assertNull(registry.readString(key, "HeyMike"))
    }
}
