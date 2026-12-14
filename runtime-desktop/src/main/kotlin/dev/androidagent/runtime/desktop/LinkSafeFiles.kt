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

import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * Folder checks and deletes that never follow a link. A Windows junction is not a symbolic link to the JDK (it
 * reads as "other"), so both count as links here.
 */
internal object LinkSafeFiles {
    /** True when [path] is a folder and not a link or junction to one. */
    fun isRealFolder(path: Path): Boolean {
        val attributes = try {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            return false
        }
        return attributes.isDirectory && !attributes.isSymbolicLink && !attributes.isOther
    }

    /**
     * Deletes [path] and, when it is a real folder, everything in it. Never follows a link or a junction: a link
     * is deleted itself. A read-only file is made writable first.
     */
    fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (isRealFolder(path)) Files.newDirectoryStream(path).use { entries -> entries.forEach(::deleteTree) }
        try {
            Files.deleteIfExists(path)
        } catch (refused: AccessDeniedException) {
            val readOnly = runCatching {
                Files.getAttribute(path, "dos:readonly", LinkOption.NOFOLLOW_LINKS) == true
            }.getOrDefault(false)
            if (!readOnly) throw refused
            Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS)
            Files.deleteIfExists(path)
        }
    }
}
