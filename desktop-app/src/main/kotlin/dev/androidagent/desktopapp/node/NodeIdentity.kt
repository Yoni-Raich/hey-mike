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

import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** The node's lasting id on this computer: a UUID in `<nodeFolder>\node-id`. */
object NodeIdentity {
    private const val FILE = "node-id"

    /**
     * The id saved in `<nodeFolder>\node-id`. When the file is missing, or does not hold a UUID in its usual
     * lower-case form, a new random UUID is written there (whole, through a file beside it and a move) and returned.
     */
    @Synchronized
    fun of(nodeFolder: File): String {
        val file = File(nodeFolder, FILE)
        val saved = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()
        if (saved != null && isUuid(saved)) return saved
        val id = UUID.randomUUID().toString()
        save(file, id)
        return id
    }

    private fun isUuid(text: String): Boolean =
        text.length == 36 && runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)

    private fun save(file: File, id: String) {
        val folder = file.absoluteFile.parentFile
        Files.createDirectories(folder.toPath())
        val temporary = File.createTempFile("node-id", ".tmp", folder)
        try {
            temporary.writeText(id, Charsets.UTF_8)
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
