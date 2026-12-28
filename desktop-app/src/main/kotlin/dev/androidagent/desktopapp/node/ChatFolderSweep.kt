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

package dev.androidagent.desktopapp.node

import dev.androidagent.runtime.desktop.DesktopPaths
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

/**
 * Removes the chat folders a chat no longer owns: what a delete left behind when Mike ended in the middle of it.
 *
 * Only the entries directly under `<node>\chats` and `<node>\claude-chats` are ever looked at. Nothing is followed
 * through a link or a Windows junction: such an entry is removed as itself, and a container that is itself a link
 * is not swept at all. A root that is empty, relative or a drive root is not swept.
 */
object ChatFolderSweep {
    /** A folder changed this close to the start may belong to a chat being made right now. */
    private const val YOUNG_MILLIS = 60_000L

    /** Removes <node>\chats\<id> and <node>\claude-chats\<id> folders whose id is a plain chat id, has no chat, is a real folder (never a link or junction; one is removed as itself) and was last changed before startedAt - 60 s. Returns how many. */
    fun sweep(paths: DesktopPaths, liveChatIds: Set<String>, startedAt: Long, forgetClaude: (String) -> Unit): Int {
        val node = nodeFolder(paths) ?: return 0
        val before = startedAt - YOUNG_MILLIS
        val live = liveChatIds.mapTo(HashSet()) { it.lowercase() }
        var removed = 0
        for ((container, claude) in listOf(node.resolve(CHATS) to false, node.resolve(CLAUDE_CHATS) to true)) {
            if (!isRealFolder(container)) continue
            val entries = runCatching { Files.newDirectoryStream(container).use { it.toList() } }.getOrDefault(emptyList())
            for (entry in entries) {
                if (sweepOne(container, entry, live, before, claude, forgetClaude)) removed++
            }
        }
        return removed
    }

    /** True when [entry] was removed. Never throws for one entry: the next is still looked at. */
    private fun sweepOne(
        container: Path,
        entry: Path,
        live: Set<String>,
        before: Long,
        claude: Boolean,
        forgetClaude: (String) -> Unit,
    ): Boolean = runCatching {
        val name = entry.fileName?.toString() ?: return false
        // Only a direct child, named as the stores name a chat.
        if (entry.parent != container || !isChatId(name) || name.lowercase() in live) return false
        val attributes = Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        if (attributes.lastModifiedTime().toMillis() >= before) return false
        val link = attributes.isSymbolicLink || attributes.isOther
        when {
            // A link or junction: removed as itself, its target is never entered.
            link -> Files.deleteIfExists(entry)
            attributes.isDirectory -> {
                // The Claude host first, so it forgets what it keeps for the chat; then what is left goes.
                if (claude) forgetClaude(name)
                deleteTree(entry)
            }
            // A plain file is not a chat folder.
            else -> return false
        }
        !Files.exists(entry, LinkOption.NOFOLLOW_LINKS)
    }.getOrDefault(false)

    /** `<root>\node` when [paths] names a root that is safe to sweep under; else null. */
    private fun nodeFolder(paths: DesktopPaths): Path? {
        val root = paths.root
        if (root.path.isBlank() || !root.isAbsolute) return null
        val rootPath = runCatching { root.toPath().toAbsolutePath().normalize() }.getOrNull() ?: return null
        // A drive root (or "/") is never Mike's root.
        if (rootPath.nameCount == 0 || rootPath.parent == null) return null
        val node = runCatching { paths.node.toPath().toAbsolutePath().normalize() }.getOrNull() ?: return null
        return node.takeIf { it == rootPath.resolve(NODE) }
    }

    private fun isChatId(name: String): Boolean = runCatching { DesktopPaths.requireChatId(name) }.isSuccess

    private fun isRealFolder(path: Path): Boolean {
        val attributes = try {
            Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: NoSuchFileException) {
            return false
        }
        return attributes.isDirectory && !attributes.isSymbolicLink && !attributes.isOther
    }

    /** Deletes [path] and, when it is a real folder, what is in it; a link or junction inside is deleted as itself. */
    private fun deleteTree(path: Path) {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
        if (isRealFolder(path)) Files.newDirectoryStream(path).use { entries -> entries.forEach(::deleteTree) }
        try {
            Files.deleteIfExists(path)
        } catch (refused: AccessDeniedException) {
            val readOnly = runCatching { Files.getAttribute(path, "dos:readonly", LinkOption.NOFOLLOW_LINKS) == true }.getOrDefault(false)
            if (!readOnly) throw refused
            Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS)
            Files.deleteIfExists(path)
        }
    }

    private const val NODE = "node"
    private const val CHATS = "chats"
    // The folder names of `JvmSessionStore` (`<node>\chats`) and of `DesktopPaths.claudeChat` (`<node>\claude-chats`).
    private const val CLAUDE_CHATS = "claude-chats"
}
