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

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A native library unpacked once and used again at every start. JNA and sqlite-jdbc unpack a new file each time, and
 * Windows can hold the first load of a new library for seconds (2 to 6 s measured on a second drive, 0.1 s after that).
 */
internal object KeptLibrary {
    /**
     * `<folder>\kept\<name>` with exactly the bytes of [resource], written only when it is missing or differs. Null
     * when there is no such resource or the file cannot be written: the library then unpacks itself as before.
     */
    fun of(resource: String, folder: File, name: String): File? {
        val bytes = KeptLibrary::class.java.getResourceAsStream(resource)?.use { it.readBytes() } ?: return null
        val file = File(File(folder, "kept"), name)
        return try {
            if (!file.isFile || file.length() != bytes.size.toLong() || !file.readBytes().contentEquals(bytes)) {
                file.parentFile.mkdirs()
                val fresh = File.createTempFile("new", ".tmp", file.parentFile)
                try {
                    fresh.writeBytes(bytes)
                    Files.move(fresh.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                } finally {
                    fresh.delete()
                }
            }
            file
        } catch (_: IOException) {
            null
        }
    }

    /** The folder both libraries name this processor by; null where Mike keeps no library (not 64-bit Windows). */
    val windowsArch: String? = System.getProperty("os.arch").orEmpty().lowercase()
        .takeIf { System.getProperty("os.name").orEmpty().startsWith("Windows") }
        ?.let { arch -> when (arch) { "amd64", "x86_64" -> "x86_64"; "aarch64" -> "aarch64"; else -> null } }
}
