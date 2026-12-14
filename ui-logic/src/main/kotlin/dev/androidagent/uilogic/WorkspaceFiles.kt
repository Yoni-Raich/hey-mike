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

package dev.androidagent.uilogic

enum class FileKind { IMAGE, PDF, TEXT, AUDIO, VIDEO, ARCHIVE, OTHER }

// What WorkspaceSeeder writes into every chat folder.
private val AGENT_ROOTS = setOf("AGENTS.md", "preferences.json")

// Attachments are stored as "<uuid>-name" so two files with one name can coexist.
private val STORED_PREFIX = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}-")

private val TEXT_TYPES = setOf("md", "markdown", "txt", "log", "json", "jsonl", "yaml", "yml", "csv", "xml", "kt", "py", "js", "ts", "sh")

fun isAgentFile(path: String): Boolean {
    val top = path.replace('\\', '/').substringBefore('/')
    return top.startsWith(".") || top in AGENT_ROOTS
}

fun displayName(fileName: String): String = fileName.replaceFirst(STORED_PREFIX, "").ifBlank { fileName }

fun kindOf(fileName: String): FileKind = when (fileName.substringAfterLast('.', "").lowercase()) {
    "png", "jpg", "jpeg", "gif", "webp", "heic", "bmp" -> FileKind.IMAGE
    "pdf" -> FileKind.PDF
    in TEXT_TYPES -> FileKind.TEXT
    "mp3", "m4a", "wav", "ogg", "opus", "aac", "flac" -> FileKind.AUDIO
    "mp4", "mov", "mkv", "webm", "3gp" -> FileKind.VIDEO
    "zip", "tar", "gz", "7z", "rar" -> FileKind.ARCHIVE
    else -> FileKind.OTHER
}

/**
 * The type another app is offered. Notes and JSON go out as plain text,
 * which nearly every viewer claims; the system's own guess would be
 * missing or so specific that no app takes it.
 */
fun mimeTypeFor(fileName: String, system: (String) -> String?): String {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    if (extension in TEXT_TYPES) return "text/plain"
    return extension.takeIf { it.isNotEmpty() }?.let(system) ?: "*/*"
}
