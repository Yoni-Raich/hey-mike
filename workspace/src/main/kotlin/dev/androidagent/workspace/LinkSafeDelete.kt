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

package dev.androidagent.workspace

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

/**
 * Deletes files where the agent can write, without following directory links.
 * `File.deleteRecursively()` follows them and deletes what they point to.
 */
internal object LinkSafeDelete {

    /**
     * Delete [file], and everything under it when it is a real folder. A link
     * is removed, never followed. Nothing happens when [file] is not there.
     */
    fun delete(file: File) {
        val path = file.toPath()
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        val parentReal = runCatching { path.toAbsolutePath().parent.toRealPath() }.getOrNull() ?: return
        removeTree(path, parentReal)
    }

    /** True when the real path of [dir] is [root]'s real path or lies under it. False when either cannot be read. */
    fun isInside(dir: File, root: File): Boolean {
        val real = runCatching { dir.toPath().toRealPath() }.getOrNull() ?: return false
        val rootReal = runCatching { root.toPath().toRealPath() }.getOrNull() ?: return false
        return real.startsWith(rootReal)
    }

    /**
     * Delete [path], whose parent's real path is [parentReal]. A link is
     * removed, never followed, so what it points to stays. A folder whose real
     * path is not where it sits is treated as a link too (a Windows junction
     * looks like a plain folder to Java). An entry that cannot be deleted is
     * left, and the rest is still deleted.
     */
    fun removeTree(path: Path, parentReal: Path) {
        // The check is made once per entry, before its folder is listed. It is
        // not atomic: a link swapped in after the check can still be listed,
        // one level deep, and the files directly in its target deleted. No
        // folder in it is entered, because each entry is checked again.
        val real = if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) runCatching { path.toRealPath() }.getOrNull() else null
        if (real != null && real == parentReal.resolve(path.fileName.toString())) {
            // Listed and closed before going deeper: one open folder at a time,
            // and an error while listing does not stop the entries already read.
            val children = mutableListOf<Path>()
            runCatching { Files.newDirectoryStream(path).use { entries -> entries.forEach { children.add(it) } } }
            children.forEach { removeTree(it, real) }
        }
        runCatching { Files.deleteIfExists(path) }
    }
}
