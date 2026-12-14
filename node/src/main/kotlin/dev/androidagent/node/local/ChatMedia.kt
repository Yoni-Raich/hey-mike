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

import dev.androidagent.core.CopyFileGateway
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import java.io.File

/**
 * The fetcher of `show_media` on this node: what a message holds to show an address.
 *
 * An address names a file of the chat's own folder, `chat:<path>` or a bare `<path>`. This node
 * has no phone storage and no computers, so nothing is ever copied from elsewhere; a file is shown
 * where it is. The path first passes the file-reference rules ([FileRefs]): a name with `..`, an
 * absolute path, a drive, a device name such as `CON`, any other place's `name:` and a link or
 * junction that leads out of the folder are refused before any file is touched. Then
 * [CopyFileGateway.chatMedia] gives the file, with the chat's private folder as its target, so
 * that whatever a later place copies goes there and never into a project folder (ruling 23).
 */
internal class ChatMedia(
    private val refs: FileRefs,
    /** The chat's project folder, or null; tells which root the run's folder is. */
    private val folderOf: (chatId: String) -> String?,
    scratch: File,
) {
    private val gateway = CopyFileGateway(phone = null, computers = { emptyList() }, home = { null }, meter = null, scratch = scratch)

    /** The file to show for [address], read in [source] (the run's folder); a copy would go to [target]. Throws [IllegalArgumentException] to refuse. */
    suspend fun fetch(chatId: String, address: String, source: File, target: File): String {
        val text = address.trim()
        val path = if (text.startsWith(CHAT, ignoreCase = true)) text.substring(CHAT.length).trimStart('/', '\\') else text
        val segments = FileRefs.segmentsOf(path) ?: throw IllegalArgumentException(NOT_HERE)
        val kind = if (folderOf(chatId) != null) FileRoot.PROJECT else FileRoot.CHAT
        val root = refs.root(chatId, kind) ?: throw IllegalArgumentException(NOT_HERE)
        // The run reads in the chat's own folder; anything else is not a folder these rules know.
        if (!samePath(root, source)) throw IllegalArgumentException(NOT_HERE)
        val relative = segments.joinToString("/")
        val ref = runCatching { FileRef(chatId, kind, relative, segments.last(), 0) }.getOrNull() ?: throw IllegalArgumentException(NOT_HERE)
        val file = refs.resolve(ref)?.takeIf { it.isFile } ?: throw IllegalArgumentException(NOT_HERE)
        val shown = gateway.chatMedia(CHAT + relative, source, target)
        // The gateway reads the same folder: it must give the very file the rules allowed.
        check(samePath(File(shown), file)) { NOT_HERE }
        return shown
    }

    private fun samePath(a: File, b: File): Boolean = runCatching { a.toPath().toRealPath() == b.toPath().toRealPath() }.getOrDefault(false)

    private companion object {
        const val CHAT = "chat:"
        const val NOT_HERE = "not a file in this chat's folder"
    }
}
