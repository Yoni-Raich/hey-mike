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
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.VoiceNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class VoiceNoteRowsTest {
    private val id = "0a1b2c3d-0000-4000-8000-000000000001"
    private val note = VoiceNote(id, "chat", "/files/voice-$id.m4a", 2_000, 50, QueuedTurn(sessionId = "chat", prompt = ""))
    private fun stored(message: String, path: String) = ChatMessage(id = message, sessionId = "chat", role = "user", text = "hello", createdAt = 60, attachmentPaths = listOf(path))

    @Test fun `a recording is in its own chat at once`() {
        val shown = withVoiceNotes(emptyList(), listOf(note, note.copy(id = "0a1b2c3d-0000-4000-8000-000000000002", sessionId = "other")), "chat")
        assertEquals(listOf(id), shown.map { it.id })
        assertEquals(listOf(note.path), shown.single().attachmentPaths)
    }

    @Test fun `the stored message takes the place of the recording`() {
        // The path can be another one: a computer's copy of the chat, for one.
        val messages = listOf(stored("m1", "/elsewhere/voice-$id.m4a"))
        assertEquals(messages, withVoiceNotes(messages, listOf(note), "chat"))
        assertEquals(mapOf("m1" to id), voiceNoteKeys(messages))
    }

    @Test fun `a recording that is there twice does not give one key to two rows`() {
        assertEquals(mapOf("m2" to id), voiceNoteKeys(listOf(stored("m1", note.path), stored("m2", note.path))))
    }

    @Test fun `without recordings the list is the same one`() {
        val messages = listOf(stored("m1", "/files/photo.jpg"))
        assertSame(messages, withVoiceNotes(messages, emptyList(), "chat"))
        assertEquals(emptyMap<String, String>(), voiceNoteKeys(messages))
    }
}
