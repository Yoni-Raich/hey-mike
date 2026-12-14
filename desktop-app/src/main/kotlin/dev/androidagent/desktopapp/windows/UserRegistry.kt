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
import com.sun.jna.platform.win32.Win32Exception
import com.sun.jna.platform.win32.WinError
import com.sun.jna.platform.win32.WinReg

/**
 * HKEY_CURRENT_USER only. Keys and names are passed to Windows as data, never through a command line. A missing
 * key or value reads null; any other failure throws.
 */
interface UserRegistry {
    fun readInt(key: String, name: String): Int?
    fun readString(key: String, name: String): String?

    /** Creates [key] when it is missing, then sets the REG_SZ value [name]. */
    fun writeString(key: String, name: String, value: String)

    /** Removes the value [name]; nothing when it is missing. */
    fun delete(key: String, name: String)
}

/** [UserRegistry] on the real registry, through jna-platform's [Advapi32Util]. */
class WindowsUserRegistry : UserRegistry {
    private val root = WinReg.HKEY_CURRENT_USER

    override fun readInt(key: String, name: String): Int? = missingIsNull { Advapi32Util.registryGetIntValue(root, key, name) }

    override fun readString(key: String, name: String): String? =
        missingIsNull { Advapi32Util.registryGetStringValue(root, key, name) }

    override fun writeString(key: String, name: String, value: String) {
        if (!Advapi32Util.registryKeyExists(root, key)) Advapi32Util.registryCreateKey(root, key)
        Advapi32Util.registrySetStringValue(root, key, name, value)
    }

    override fun delete(key: String, name: String) {
        missingIsNull { Advapi32Util.registryDeleteValue(root, key, name) }
    }

    /** [read], or null when Windows says the key or the value does not exist. */
    private inline fun <T> missingIsNull(read: () -> T): T? = try {
        read()
    } catch (e: Win32Exception) {
        if (e.errorCode == WinError.ERROR_FILE_NOT_FOUND || e.errorCode == WinError.ERROR_PATH_NOT_FOUND) null else throw e
    }
}
