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

import com.sun.jna.Memory
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.WinBase
import com.sun.jna.platform.win32.WinNT
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.nio.file.Files

/**
 * Folder links for tests: a symbolic link when the system allows one, else on Windows a junction, which needs no
 * privilege. The junction is made through JNA (`FSCTL_SET_REPARSE_POINT`), with no `cmd.exe` and no other program.
 */
internal object Junctions {
    /** Makes [link] point to the folder [target]; false when this system allows neither kind. */
    fun linkFolder(link: File, target: File): Boolean =
        runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess || junction(link, target)

    /** A Windows junction from [link] (which must not exist yet) to the folder [target]; false elsewhere or on failure. */
    fun junction(link: File, target: File): Boolean {
        if (!EngineProcesses.isWindows) return false
        if (!link.mkdir()) return false
        val made = runCatching { setMountPoint(link, target.absoluteFile) }.getOrDefault(false)
        if (!made) link.delete()
        return made
    }

    private fun setMountPoint(link: File, target: File): Boolean {
        val kernel = Kernel32.INSTANCE
        val handle = kernel.CreateFile(
            link.absolutePath,
            WinNT.GENERIC_WRITE,
            0,
            null,
            WinNT.OPEN_EXISTING,
            WinNT.FILE_FLAG_BACKUP_SEMANTICS or WinNT.FILE_FLAG_OPEN_REPARSE_POINT,
            null,
        )
        if (handle == null || handle == WinBase.INVALID_HANDLE_VALUE) return false
        try {
            // REPARSE_DATA_BUFFER for a mount point: tag, data length, reserved; then the substitute name's offset and
            // length, the print name's offset and length (empty), and the two names, each ending in a NUL.
            val substitute = ("\\??\\" + target.path).toByteArray(Charsets.UTF_16LE)
            val names = substitute.size + 2 + 2
            val dataLength = 8 + names
            val buffer = Memory((8 + dataLength).toLong())
            buffer.clear()
            buffer.setInt(0, IO_REPARSE_TAG_MOUNT_POINT)
            buffer.setShort(4, dataLength.toShort())
            buffer.setShort(8, 0)
            buffer.setShort(10, substitute.size.toShort())
            buffer.setShort(12, (substitute.size + 2).toShort())
            buffer.setShort(14, 0)
            buffer.write(16, substitute, 0, substitute.size)
            return kernel.DeviceIoControl(handle, FSCTL_SET_REPARSE_POINT, buffer, 8 + dataLength, null, 0, IntByReference(), null)
        } finally {
            kernel.CloseHandle(handle)
        }
    }

    private const val IO_REPARSE_TAG_MOUNT_POINT = 0xA0000003.toInt()
    private const val FSCTL_SET_REPARSE_POINT = 0x000900A4
}
