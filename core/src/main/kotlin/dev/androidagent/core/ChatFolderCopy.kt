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
import java.nio.file.LinkOption
import java.nio.file.Path

/** A chat made from an earlier point of another one, and the files too large to come along. */
data class ChatCopy(val session: ChatSession, val leftOut: List<String> = emptyList())

/**
 * Copies a chat's private folder for a chat that goes on from it. Links are
 * not followed and not copied. A large file, or one past [maxTotal], stays
 * behind and is named, unless a kept message shows it.
 */
class ChatFolderCopy(private val maxFile: Long = 48L shl 20, private val maxTotal: Long = 256L shl 20) {
    /** @param shown files the kept messages carry; they always come. */
    fun copy(from: File, to: File, shown: Set<String>): List<String> {
        val source = from.toPath()
        if (!Files.isDirectory(source, LinkOption.NOFOLLOW_LINKS)) return emptyList()
        val sourceReal = source.toRealPath()
        val needed = shown.mapNotNullTo(mutableSetOf()) { runCatching { File(it).toPath().toRealPath() }.getOrNull() }
        val leftOut = mutableListOf<String>()
        var total = 0L
        fun walk(folder: Path, target: Path) {
            // Where it sits and nowhere else: a Windows junction reads as a plain folder.
            if (folder.toRealPath() != sourceReal.resolve(source.relativize(folder).toString()).normalize()) return
            Files.createDirectories(target)
            val entries = Files.newDirectoryStream(folder).use { it.sortedBy(Path::toString) }
            for (entry in entries) {
                val name = entry.fileName.toString()
                val copy = target.resolve(name)
                when {
                    Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS) -> walk(entry, copy)
                    !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS) -> Unit
                    folder == source && name == TRACE -> Unit
                    else -> {
                        val size = Files.size(entry)
                        val must = needed.isNotEmpty() && entry.toRealPath() in needed
                        if (must || size <= maxFile && total + size <= maxTotal) {
                            Files.copy(entry, copy)
                            total += size
                        } else leftOut += source.relativize(entry).toString().replace('\\', '/')
                    }
                }
            }
        }
        walk(source, to.toPath())
        return leftOut
    }

    companion object {
        /** The record of the first chat's runs; the new chat writes its own. */
        const val TRACE = "session-trace.jsonl"

        /** [path] as it reads in the copy, when it is a file under [from]. */
        fun moved(path: String, from: File, to: File): String {
            val rest = listOf(from.absolutePath, from.canonicalPath).firstNotNullOfOrNull { root ->
                path.takeIf { it.startsWith(root + File.separator) }?.removePrefix(root)
            } ?: return path
            return File(to.absolutePath + rest).takeIf { it.exists() }?.path ?: path
        }
    }
}
