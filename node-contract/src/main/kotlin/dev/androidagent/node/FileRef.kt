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

package dev.androidagent.node

import kotlinx.serialization.Serializable

/** Where a [FileRef]'s path starts: the chat's own files, or its project folder. */
@Serializable(with = FileRootSerializer::class)
enum class FileRoot {
    CHAT,
    PROJECT,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object FileRootSerializer : LenientEnumSerializer<FileRoot>("dev.androidagent.node.FileRoot", FileRoot.entries, FileRoot.UNKNOWN)

/**
 * Checks the shape of a path relative to a chat's root, as [FileRef.path] and
 * [Query.Files.folder] hold it: segments split by `/`, no leading `/`, no NUL, and no segment
 * that is empty, `.` or `..`. The empty string is allowed and means the root itself. `\` and
 * `:` are legal in file names on a phone, macOS and Linux, so they are allowed.
 *
 * This is a shape check, not a security check: the node resolves the path on its own file
 * system and refuses anything outside the chat's root.
 *
 * @throws IllegalArgumentException when [path] breaks the rule.
 */
fun requireRelativePath(path: String) {
    if (path.isEmpty()) return
    require(!path.startsWith("/")) { "A relative path must not start with /" }
    require('\u0000' !in path) { "A relative path must not hold a NUL character" }
    require(path.split('/').none { it.isEmpty() || it == "." || it == ".." }) {
        "A relative path must not hold an empty, . or .. segment"
    }
}

/** A file of a chat. [path] is relative to the root and follows [requireRelativePath]; it is never empty. */
@Serializable
data class FileRef(
    val chatId: String,
    val root: FileRoot,
    val path: String,
    val name: String,
    val sizeBytes: Long,
    val mimeType: String? = null,
    /** Lower-case hex. Always set for a file attached to a message; may be null in a folder listing. */
    val sha256: String? = null,
) {
    init {
        require(path.isNotEmpty()) { "A FileRef path must not be empty" }
        requireRelativePath(path)
    }
}

/** How this chat changed a file. */
@Serializable(with = FileChangeSerializer::class)
enum class FileChange {
    ADDED,
    MODIFIED,
    DELETED,

    /** A value this reader does not know. A UI never sends it; the node refuses an intent that holds it with `INVALID`. A UI draws it as the neutral case of its `when`. */
    UNKNOWN,
}

internal object FileChangeSerializer : LenientEnumSerializer<FileChange>("dev.androidagent.node.FileChange", FileChange.entries, FileChange.UNKNOWN)

/** One entry of a folder listing. [modifiedAt] is epoch milliseconds. */
@Serializable
data class FileEntry(
    val ref: FileRef,
    val isDirectory: Boolean,
    val modifiedAt: Long,
    /** How this chat changed the file; null when the node does not know. */
    val change: FileChange? = null,
)
