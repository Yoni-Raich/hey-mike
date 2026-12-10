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
package dev.androidagent.runtime.desktop

import java.io.File
import java.util.Locale

/** Every folder Mike uses on a computer, derived from one root. Creates nothing by itself. */
class DesktopPaths(val root: File) {
    init {
        require(root.isAbsolute) { "Mike's folder must be an absolute path" }
    }

    /** `<root>\node`: the session store's root, `JvmSessionStore(node)`. */
    val node: File = File(root, "node")

    /** `<root>\node\scratch\codex`: working folder of Mike's Codex processes. */
    val codexScratch: File = File(File(node, "scratch"), "codex")

    /** `<root>\node\scratch\claude`: working folder of short `claude` commands. */
    val claudeScratch: File = File(File(node, "scratch"), "claude")

    /** `<root>\codex-home`: Mike's own Codex sign-in. */
    val codexHome: File = File(root, "codex-home")

    /** `<root>\codex-accounts`: saved copies of Mike's own sign-ins. */
    val codexAccounts: File = File(root, "codex-accounts")

    /** `<root>\runtime\codex`: Mike's pinned Codex runtime, one folder per version below it. */
    val codexRuntime: File = File(File(root, "runtime"), "codex")

    /** `<root>\logs`. */
    val logs: File = File(root, "logs")

    /** `<root>\node\claude-chats\<chatId>`: Mike's files for one Claude chat. [chatId] must pass [requireChatId]. */
    fun claudeChat(chatId: String): File = File(File(node, "claude-chats"), requireChatId(chatId))

    companion object {
        private val CHAT_ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")

        /**
         * `%LOCALAPPDATA%\HeyMike`. Throws IllegalStateException when LOCALAPPDATA is not set or the root is
         * inside [tempDir]: the Codex runtime refuses to place its helpers under a temporary folder, and a temporary
         * folder may be emptied at any time.
         */
        fun forUser(
            env: Map<String, String> = System.getenv(),
            tempDir: String = System.getProperty("java.io.tmpdir"),
        ): DesktopPaths {
            val local = env["LOCALAPPDATA"]?.takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("LOCALAPPDATA is not set")
            val root = File(local, "HeyMike")
            check(root.isAbsolute) { "LOCALAPPDATA is not an absolute path" }
            check(tempDir.isBlank() || !isInside(root, File(tempDir))) { "Mike's folder would be inside the temp folder" }
            return DesktopPaths(root)
        }

        /** Names Windows reserves for devices, in any letter case and with any extension: no folder can have them. */
        private val DEVICE_NAMES: Set<String> =
            setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") }

        /**
         * Returns [chatId] when it matches `[A-Za-z0-9][A-Za-z0-9_-]{0,63}` and is not a Windows device name
         * (`CON`, `PRN`, `AUX`, `NUL`, `COM1` to `COM9`, `LPT1` to `LPT9`, any letter case), else throws
         * IllegalArgumentException("Unexpected chat id").
         */
        fun requireChatId(chatId: String): String {
            require(CHAT_ID.matches(chatId) && isWindowsSafe(chatId)) { "Unexpected chat id" }
            return chatId
        }

        private val FILE_NAME = Regex("[A-Za-z0-9._-]{1,64}")

        /**
         * Returns [name] when it is a plain file name Windows keeps as it is: `[A-Za-z0-9._-]{1,64}`, not only dots,
         * not ending in a dot, and not a Windows device name with or without an extension (the rule of
         * [requireChatId]). Else throws IllegalArgumentException("Unexpected file name").
         */
        internal fun requireFileName(name: String): String {
            require(FILE_NAME.matches(name) && isWindowsSafe(name)) { "Unexpected file name" }
            return name
        }

        /**
         * False for a name Windows rewrites or treats as a device: one that ends in a dot or a space, is only dots,
         * or whose part before the first dot is a device name in any letter case (`NUL`, `nul.txt`, `COM1.json`).
         */
        private fun isWindowsSafe(name: String): Boolean =
            name.isNotEmpty() &&
                !name.endsWith('.') && !name.endsWith(' ') &&
                name.any { it != '.' } &&
                name.substringBefore('.').trimEnd(' ').uppercase(Locale.ROOT) !in DEVICE_NAMES

        /** True when [child] is [parent] or below it, ignoring letter case and trailing separators, as Windows does. */
        private fun isInside(child: File, parent: File): Boolean {
            val c = comparable(child)
            val p = comparable(parent)
            return c == p || c.startsWith(p + File.separator)
        }

        private fun comparable(file: File): String =
            file.absoluteFile.normalize().path.trimEnd('/', '\\').lowercase(Locale.ROOT)
    }
}
