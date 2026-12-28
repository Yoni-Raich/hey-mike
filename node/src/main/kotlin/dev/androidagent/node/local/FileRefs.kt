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

import dev.androidagent.core.SessionStore
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import java.io.File
import java.net.URLConnection
import java.nio.file.Path
import java.util.Locale

/**
 * A chat's two roots, and the only way a FileRef becomes a File.
 *
 * The `CHAT` root is the chat's private folder (`SessionStore.privateFolder`); the `PROJECT` root
 * is its working folder (`SessionStore.workspace`), only while [folderOf] gives the chat a project
 * folder. A chat the store does not know has no root.
 *
 * A path is checked the same way on every system, so a ref that is safe on a phone is safe on
 * Windows: see [segmentsOf]. Then the file, with every link and junction on its way followed, must
 * be inside the root, also followed; on Windows the two are compared without letter case.
 */
class FileRefs(private val sessions: SessionStore, private val folderOf: (chatId: String) -> String?) {
    /** The file [ref] names, which exists; null: refuse. */
    fun resolve(ref: FileRef): File? {
        val segments = segmentsOf(ref.path) ?: return null
        val root = root(ref.chatId, ref.root) ?: return null
        val file = File(root, segments.joinToString(File.separator))
        return file.takeIf { it.exists() && inside(root, it) }?.let { runCatching { it.canonicalFile }.getOrNull() }
    }

    /** [file] as a ref of [chatId]; null: the file is in neither root, or is a root itself, or has a name [resolve] refuses. */
    fun refOf(chatId: String, file: File): FileRef? {
        for (kind in listOf(FileRoot.CHAT, FileRoot.PROJECT)) {
            val root = root(chatId, kind) ?: continue
            val path = relative(root, file) ?: continue
            if (path.isEmpty()) continue
            val ref = runCatching {
                FileRef(chatId, kind, path, file.name, if (file.isFile) file.length() else 0, mimeTypeOf(file.name))
            }.getOrNull() ?: continue
            // Only a ref that comes back to this very file is given out.
            val back = resolve(ref) ?: continue
            if (runCatching { back.toPath().toRealPath() == file.toPath().toRealPath() }.getOrDefault(false)) return ref
        }
        return null
    }

    /**
     * [file] as an attachment of a message or a queued turn of [chatId]: [refOf] with its sha256,
     * which the contract asks of every file attached to a message (task 16). The hash is read once
     * per file, size and time of change, and kept in a small cache, since a chat's state is built
     * again and again. A file that cannot be read keeps no hash.
     */
    fun attachmentOf(chatId: String, file: File): FileRef? {
        val ref = refOf(chatId, file) ?: return null
        return ref.copy(sha256 = hashOf(file))
    }

    private class Hashed(val size: Long, val changed: Long, val sha256: String)

    /** Each hashed file by its canonical path, the latest [HASHES_KEPT]; guarded by itself. */
    private val hashes = object : LinkedHashMap<String, Hashed>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Hashed>?): Boolean = size > HASHES_KEPT
    }

    private fun hashOf(file: File): String? {
        val key = runCatching { file.canonicalPath }.getOrNull() ?: return null
        val size = file.length()
        val changed = file.lastModified()
        synchronized(hashes) { hashes[key] }?.let { if (it.size == size && it.changed == changed) return it.sha256 }
        val hash = runCatching { file.inputStream().use { StagedFiles.hashOf(it, null) } }.getOrNull() ?: return null
        synchronized(hashes) { hashes[key] = Hashed(size, changed, hash) }
        return hash
    }

    /** [path] as shown in an approval card: relative to a root of the chat, or null when it is outside both. */
    fun shown(chatId: String, path: String): String? {
        val file = runCatching { File(path) }.getOrNull()?.takeIf { it.isAbsolute } ?: return null
        for (kind in listOf(FileRoot.CHAT, FileRoot.PROJECT)) {
            val root = root(chatId, kind) ?: continue
            relative(root, file)?.let { return it }
        }
        return null
    }

    /** The folder of [kind] for [chatId]: null when the chat is unknown or has no such root (`PROJECT` with no project folder). */
    internal fun root(chatId: String, kind: FileRoot): File? = runCatching {
        // The store refuses an id it does not know; the check here keeps a store that does not
        // from making a root out of a hostile id.
        if (sessions.sessions.value.none { it.id == chatId }) return null
        when (kind) {
            FileRoot.CHAT -> sessions.privateFolder(chatId)
            FileRoot.PROJECT -> folderOf(chatId)?.let { sessions.workspace(chatId) }
            FileRoot.UNKNOWN -> null
        }
    }.getOrNull()

    /**
     * [file] relative to [root] with `/` between names, "" for the root itself; null when it is
     * not inside. Compared as written once made canonical (`..` gone, short names long), and again
     * with links and junctions followed when the file or a folder above it exists.
     */
    private fun relative(root: File, file: File): String? = runCatching {
        val canonicalRoot = root.canonicalFile
        val canonicalFile = file.canonicalFile
        val names = namesBelow(canonicalRoot.toPath(), canonicalFile.toPath()) ?: return null
        if (!inside(root, file)) return null
        names.joinToString("/")
    }.getOrNull()

    /** [file], with links followed as far as it exists, is [root] or under it, also with links followed. */
    private fun inside(root: File, file: File): Boolean = runCatching {
        val realRoot = root.toPath().toRealPath()
        if (namesBelow(root.canonicalFile.toPath(), file.canonicalFile.toPath()) == null) return false
        var existing: Path? = file.absoluteFile.toPath()
        while (existing != null && !existing.toFile().exists()) existing = existing.parent
        val real = existing?.toRealPath() ?: return false
        namesBelow(realRoot, real) != null
    }.getOrDefault(false)

    companion object {
        /** How many file hashes [attachmentOf] keeps. */
        private const val HASHES_KEPT = 1_000
        private val RESERVED = setOf('<', '>', ':', '"', '|', '?', '*')
        /** Windows device names, upper case: a file name whose part before the first dot (spaces trimmed) is one opens the device. */
        internal val DEVICES: Set<String> = buildSet {
            addAll(listOf("CON", "PRN", "AUX", "NUL", "CONIN$", "CONOUT$"))
            for (name in listOf("COM", "LPT")) {
                for (digit in 1..9) add("$name$digit")
                for (digit in listOf('¹', '²', '³')) add("$name$digit")
            }
        }
        private val windows = File.separatorChar == '\\'

        /**
         * The names of [path], split on `/` and `\`; null when one of them could name another
         * file than it seems on some system: an empty path or segment, `.`, `..`, a control
         * character, one of `< > : " | ? *`, a name that ends in a dot or a space, or a Windows
         * device name (`CON`, `PRN`, `AUX`, `NUL`, `COM1`–`COM9`, `LPT1`–`LPT9`, with or without
         * an extension, in any case). With those gone a path cannot start with a separator, a
         * drive or `\\` either.
         */
        fun segmentsOf(path: String): List<String>? {
            if (path.isEmpty() || path.startsWith('/') || path.startsWith('\\')) return null
            val segments = path.split('/', '\\')
            return segments.takeIf { it.all(::safeName) }
        }

        private fun safeName(name: String): Boolean {
            if (name.isEmpty() || name == "." || name == "..") return false
            if (name.any { it < ' ' || it == '\u007F' || it in RESERVED }) return false
            if (name.endsWith('.') || name.endsWith(' ')) return false
            val device = name.substringBefore('.').trimEnd(' ').uppercase(Locale.ROOT)
            return device !in DEVICES
        }

        /** The names that lead from [root] to [path], both canonical; null when [path] is not [root] or under it. */
        private fun namesBelow(root: Path, path: Path): List<String>? {
            val rootNames = root.map { it.toString() }
            val names = path.map { it.toString() }
            if (names.size < rootNames.size) return null
            if (!same(root.root?.toString(), path.root?.toString())) return null
            for (index in rootNames.indices) if (!same(rootNames[index], names[index])) return null
            return names.drop(rootNames.size)
        }

        private fun same(a: String?, b: String?): Boolean =
            if (windows) a?.lowercase(Locale.ROOT) == b?.lowercase(Locale.ROOT) else a == b

        private fun mimeTypeOf(name: String): String? = runCatching { URLConnection.guessContentTypeFromName(name) }.getOrNull()
    }
}
