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
 * folder) and holds none of them, and that neither is, lies in nor holds a folder where an
 * engine keeps its own settings ([engineSettings], `NodePlatform.engineSettings`): an agent of an
 * ASK chat may write in its project folder without asking, and an engine runs what its settings
 * name (a hook, an MCP server) with the user's full rights. Both the folder's canonical path and
 * its real path (links followed) are compared, so a link cannot lead into those folders. Only
 * paths are compared: nothing in the engines' folders is read.
 *
 * The path kept is the canonical one, so the same folder typed twice is one recent folder.
 * Every refusal is a short sentence that names no path.
 */
internal fun checkProjectFolder(path: String, own: List<File>, engineSettings: List<File> = emptyList()): FolderCheck {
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
    engineSettingsRefusal(candidates, engineSettings)?.let { return FolderCheck.Refused(it) }
    return FolderCheck.Taken(canonical.path)
}

/** Why the saved project folder [path] may not be used any more because of the engines' settings; null when it may. */
internal fun engineSettingsRefusal(path: String, engineSettings: List<File>): String? {
    val folder = runCatching { File(path) }.getOrNull() ?: return null
    return engineSettingsRefusal(formsOf(folder), engineSettings)
}

private fun engineSettingsRefusal(candidates: List<Path>, engineSettings: List<File>): String? {
    val settings = engineSettings.flatMap(::formsOf)
    if (candidates.any { candidate -> settings.any { candidate.startsWith(it) } }) return FolderSentences.IN_ENGINE_SETTINGS
    if (settings.any { setting -> candidates.any { setting.startsWith(it) } }) return FolderSentences.HOLDS_ENGINE_SETTINGS
    return null
}

/**
 * Where Codex and Claude Code keep their own settings on a computer: `CODEX_HOME` and
 * `CLAUDE_CONFIG_DIR` when set, and the standard places under the user's home (`.codex`,
 * `.claude`, and Claude's `.claude.json` beside them). A place that does not exist counts too:
 * an agent could make it. The node reads neither the environment nor the home itself: the
 * platform calls this with its own and passes the result as `NodePlatform.engineSettings`.
 */
object EngineSettingsFolders {
    fun standard(env: Map<String, String>, home: File?): List<File> = buildList {
        for (name in listOf("CODEX_HOME", "CLAUDE_CONFIG_DIR")) {
            env[name]?.takeIf { it.isNotBlank() }?.let { value -> runCatching { File(value) }.getOrNull()?.takeIf { it.isAbsolute }?.let(::add) }
        }
        if (home != null) {
            add(File(home, ".codex"))
            add(File(home, ".claude"))
            add(File(home, ".claude.json"))
        }
    }.distinct()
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
    const val IN_ENGINE_SETTINGS = "This folder is part of Codex's or Claude's own settings. Choose a folder outside them."
    const val HOLDS_ENGINE_SETTINGS =
        "This folder holds Codex's or Claude's own settings. Choose a folder that does not, for example a folder inside it."
    const val FOLDER_GONE = "This chat's folder is not on this computer any more: choose it again, or another one."
    const val CHAT_IN_ENGINE_SETTINGS =
        "This chat's folder holds Codex's or Claude's own settings, so Mike runs nothing there. Start a new chat in another folder."
}
