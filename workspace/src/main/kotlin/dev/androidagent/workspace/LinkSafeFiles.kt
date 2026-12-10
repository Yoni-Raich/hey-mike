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
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/**
 * Deletes and writes files where the agent can write, without following links.
 * `File.deleteRecursively()` follows directory links and deletes what they
 * point to; `File.writeBytes()` writes into whatever a link points to.
 */
internal object LinkSafeFiles {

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
     * left, and the rest is still deleted. Never throws.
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
            // A failure deep in the tree must not reach the caller (a chat's
            // rows may already be gone) nor stop the other entries.
            children.forEach { child -> runCatching { removeTree(child, real) } }
        }
        runCatching { Files.deleteIfExists(path) }
    }

    /**
     * Make [dir] a real folder inside [within]. Each name on the way from
     * [within] to [dir] that is a link, or a folder whose real path is not
     * where it sits, or a file, is removed (never followed) and a real folder
     * made in its place. [within] itself is taken as it is.
     */
    fun ensureRealFolder(dir: File, within: File) {
        val root = within.toPath().toAbsolutePath().normalize()
        val target = dir.toPath().toAbsolutePath().normalize()
        require(target.startsWith(root)) { "$dir is not inside $within" }
        val rootReal = runCatching { root.toRealPath() }.getOrNull() ?: run { dir.mkdirs(); return }
        var current = root
        var currentReal = rootReal
        for (name in root.relativize(target)) {
            current = current.resolve(name)
            val expected = currentReal.resolve(name.toString())
            if (Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                val real = if (Files.isDirectory(current, LinkOption.NOFOLLOW_LINKS)) runCatching { current.toRealPath() }.getOrNull() else null
                if (real != expected) removeTree(current, currentReal)
            }
            if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) runCatching { Files.createDirectory(current) }
            currentReal = expected
        }
    }

    /**
     * Put [bytes] at [target] without writing through a link: the bytes go to
     * a new file beside it, which then replaces [target]. A link at [target]
     * is replaced itself; what it pointed to is not touched.
     */
    fun replaceFile(target: File, bytes: ByteArray) {
        val path = target.toPath().toAbsolutePath()
        val temporary = Files.createTempFile(path.parent, ".${target.name}.", ".tmp")
        try {
            Files.write(temporary, bytes)
            try {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            runCatching { Files.deleteIfExists(temporary) }
        }
    }
}
