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

package dev.androidagent.core

import java.io.File
import java.nio.file.Files

/**
 * Keeps a state file that can no longer be read. A store then starts over and
 * its next write replaces the file, but nothing it held is deleted for good.
 */
object DamagedFiles {
    private const val MARK = ".damaged-"
    private const val KEPT = 3

    /**
     * Copy [file] beside itself, unless its newest copy already holds the same
     * bytes. The newest three copies stay. Throws when the copy cannot be
     * made: the caller must then not write over [file].
     */
    @Synchronized
    fun keep(file: File) {
        val bytes = file.readBytes()
        val newest = copiesOf(file).lastOrNull()
        if (newest != null && newest.readBytes().contentEquals(bytes)) return
        val next = (newest?.let(::numberOf) ?: 0) + 1
        val temp = File.createTempFile(".${file.name}.", ".tmp", file.absoluteFile.parentFile)
        try {
            temp.setReadable(false, false); temp.setReadable(true, true)
            temp.writeBytes(bytes)
            AtomicFiles.replace(temp, File(file.absoluteFile.parentFile, file.name + MARK + next))
        } finally {
            temp.delete()
        }
        copiesOf(file).dropLast(KEPT).forEach { Files.deleteIfExists(it.toPath()) }
    }

    /** The copies kept of [file], oldest first. */
    fun copiesOf(file: File): List<File> = file.absoluteFile.parentFile?.listFiles().orEmpty()
        .filter { it.name.startsWith(file.name + MARK) && numberOf(it) != null }
        .sortedBy { numberOf(it) }

    private fun numberOf(copy: File): Int? = copy.name.substringAfterLast(MARK).toIntOrNull()
}
