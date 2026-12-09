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

package dev.androidagent.node.local

import java.io.File
import java.io.IOException
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** What [checkProjectFolder] found: the folder's path as the node keeps it, or why it cannot be a project folder. */
internal sealed interface FolderCheck {
    data class Taken(val path: String) : FolderCheck
    data class Refused(val message: String) : FolderCheck
}

/**
 * Whether [path] may be a chat's project folder (task 9): an absolute path of a folder that
 * exists, that lies in none of Mike's own folders ([own]: the store's folder and the node's data
 * folder) and holds none of them. Both the folder's canonical path and its real path (links
 * followed) are compared, so a link cannot lead into Mike's folders.
 *
 * The path kept is the canonical one, so the same folder typed twice is one recent folder.
 * Every refusal is a short sentence that names no path.
 */
internal fun checkProjectFolder(path: String, own: List<File>): FolderCheck {
    if (path.isBlank()) return FolderCheck.Refused(FolderSentences.RELATIVE)
    val given: Path = try {
        File(path).toPath()
    } catch (_: InvalidPathException) {
        return FolderCheck.Refused(FolderSentences.NOT_A_PATH)
    }
    if (!given.isAbsolute) return FolderCheck.Refused(FolderSentences.RELATIVE)
    val folder = given.toFile()
    if (!folder.exists()) return FolderCheck.Refused(FolderSentences.MISSING)
    if (!folder.isDirectory) return FolderCheck.Refused(FolderSentences.NOT_A_FOLDER)
    val canonical = try {
        folder.canonicalFile
    } catch (_: IOException) {
        return FolderCheck.Refused(FolderSentences.NOT_A_PATH)
    }
    val candidates = formsOf(canonical)
    val mine = own.flatMap(::formsOf)
    // Path.startsWith compares whole names, and on Windows without regard to case.
    if (candidates.any { candidate -> mine.any { candidate.startsWith(it) } }) return FolderCheck.Refused(FolderSentences.INSIDE_MIKE)
    if (mine.any { owned -> candidates.any { owned.startsWith(it) } }) return FolderCheck.Refused(FolderSentences.HOLDS_MIKE)
    return FolderCheck.Taken(canonical.path)
}

/** [file] as its canonical and, when it exists, its real path. */
private fun formsOf(file: File): List<Path> {
    val canonical = runCatching { file.canonicalFile.toPath() }.getOrElse { file.absoluteFile.toPath().normalize() }
    val real = runCatching { file.toPath().toRealPath() }.getOrNull()
    return listOfNotNull(canonical, real).distinct()
}

/** Whether the project folder [path] is not on the node now. */
internal fun folderIsMissing(path: String): Boolean = runCatching { !File(path).isDirectory }.getOrDefault(true)

/** The sentences [checkProjectFolder] answers with. */
internal object FolderSentences {
    const val RELATIVE = "Choose the folder by its full path."
    const val NOT_A_PATH = "This is not a valid folder path."
    const val MISSING = "This folder does not exist."
    const val NOT_A_FOLDER = "This is a file, not a folder."
    const val INSIDE_MIKE = "This folder is inside Mike's own data. Choose another folder."
    const val HOLDS_MIKE = "This folder holds Mike's own data. Choose a folder inside it, or another one."
}
