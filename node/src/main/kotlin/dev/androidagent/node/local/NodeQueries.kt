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

import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.MemoryBackup
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLConnection
import java.util.Locale

/**
 * The node's answers to `MikeNode.ask`. A query changes nothing and does not go through the gate.
 *
 * - `Files` lists one folder of one root of a chat (see [files]).
 * - `MemoryProfile` is the profile's text and its backups, newest first.
 * - `SearchChats` is [ChatSearch].
 *
 * The three read files or the store, so they run on the platform's context (without its job:
 * cancelling the caller still cancels the read), never on the caller's thread.
 */
internal class NodeQueries(private val core: NodeCore) {
    private val search = ChatSearch(core.platform.sessions)
    private val reads = core.platform.context.minusKey(Job)

    suspend fun answer(query: Query): QueryResult = when (query) {
        is Query.Outcome -> QueryResult.Outcome(core.outcomeOf(query.intentId))
        is Query.Files -> withContext(reads) { files(query) }
        Query.MemoryProfile -> withContext(reads) { memoryProfile() }
        is Query.SearchChats -> withContext(reads) { QueryResult.Chats(search.find(query.text, query.limit)) }
    }

    /**
     * The entries of [query]'s folder: at most [MAX_ENTRIES], `truncated` when there are more;
     * names that start with a dot are left out; folders first, then by name without letter case.
     * `change` is null (ruling 24).
     *
     * The folder goes through [FileRefs]: a name it refuses is `INVALID`, and a folder it cannot
     * find inside the root (missing, or a link that leads out) lists nothing. Each entry is given
     * only when its ref resolves back to that very entry, so a link or junction inside the root
     * that leads out is not listed. A `PROJECT` root of a chat with no project folder is empty.
     */
    private fun files(query: Query.Files): QueryResult {
        if (!core.chatExists(query.chatId)) return QueryResult.Failed(RefusalCode.NOT_FOUND, CHAT_GONE)
        if (query.root == FileRoot.UNKNOWN) return QueryResult.Failed(RefusalCode.INVALID, UNKNOWN_ROOT)
        val root = core.refs.root(query.chatId, query.root) ?: return QueryResult.Files(emptyList())
        val segments = if (query.folder.isEmpty()) emptyList() else FileRefs.segmentsOf(query.folder)
            ?: return QueryResult.Failed(RefusalCode.INVALID, BAD_FOLDER)
        val folder = if (segments.isEmpty()) {
            root
        } else {
            core.refs.resolve(FileRef(query.chatId, query.root, segments.joinToString("/"), segments.last(), 0))
                ?: return QueryResult.Files(emptyList())
        }
        if (!folder.isDirectory) return QueryResult.Files(emptyList())
        val children = folder.listFiles().orEmpty()
            .filterNot { it.name.startsWith('.') }
            .map { it to it.isDirectory }
            .sortedWith(compareBy<Pair<File, Boolean>>({ !it.second }, { it.first.name.lowercase(Locale.ROOT) }, { it.first.name }))
        val entries = ArrayList<FileEntry>()
        for ((child, isDirectory) in children) {
            val entry = entryOf(query, segments, child, isDirectory) ?: continue
            if (entries.size == MAX_ENTRIES) return QueryResult.Files(entries, truncated = true)
            entries += entry
        }
        return QueryResult.Files(entries)
    }

    private fun entryOf(query: Query.Files, folder: List<String>, child: File, isDirectory: Boolean): FileEntry? {
        val path = (folder + child.name).joinToString("/")
        val ref = runCatching {
            FileRef(
                chatId = query.chatId,
                root = query.root,
                path = path,
                name = child.name,
                sizeBytes = if (isDirectory) 0 else child.length(),
                mimeType = if (isDirectory) null else mimeTypeOf(child.name),
            )
        }.getOrNull() ?: return null
        val back = core.refs.resolve(ref) ?: return null
        val same = runCatching { back.toPath().toRealPath() == child.toPath().toRealPath() }.getOrDefault(false)
        return if (same) FileEntry(ref, isDirectory, child.lastModified()) else null
    }

    private fun memoryProfile(): QueryResult {
        val store = core.platform.memory
        val backups = store.listBackups().map { it.toView() }
            .sortedWith(compareByDescending<MemoryBackup> { it.savedAt }.thenByDescending { it.id })
        return QueryResult.MemoryProfile(store.read(), backups)
    }

    internal companion object {
        const val MAX_ENTRIES = 500
        const val CHAT_GONE = "This chat is gone."
        const val UNKNOWN_ROOT = "Mike does not know this place."
        const val BAD_FOLDER = "Mike cannot open a folder with this name."

        private fun mimeTypeOf(name: String): String? = runCatching { URLConnection.guessContentTypeFromName(name) }.getOrNull()
    }
}
