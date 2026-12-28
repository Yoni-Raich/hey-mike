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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.VoiceNote
import dev.androidagent.core.VoiceNotes

/** [messages] with the open chat's voice messages that are not stored yet under them. */
fun withVoiceNotes(messages: List<ChatMessage>, notes: List<VoiceNote>, sessionId: String?): List<ChatMessage> {
    val here = notes.filter { it.sessionId == sessionId }
    if (here.isEmpty()) return messages
    val stored = messages.mapNotNullTo(HashSet()) { message -> VoiceNotes.of(message)?.let(VoiceNotes::idOf) }
    return messages + here.filter { it.id !in stored }.map { note ->
        ChatMessage(id = note.id, sessionId = note.sessionId, role = "user", text = note.transcript.orEmpty(), createdAt = note.createdAt, attachmentPaths = listOf(note.path))
    }
}

/** Stored message id to the row key its bubble has had since the recording was sent. */
fun voiceNoteKeys(messages: List<ChatMessage>): Map<String, String> =
    // A copied chat can hold a recording twice; a row key must not repeat.
    messages.mapNotNull { message -> VoiceNotes.of(message)?.let(VoiceNotes::idOf)?.let { it to message.id } }.toMap().entries.associate { (note, message) -> message to note }
