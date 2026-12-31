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

package dev.androidagent.app

import dev.androidagent.app.ui.*
import dev.androidagent.core.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.io.InputStream
import java.io.OutputStream

class AttachmentImportTest {
    @Test fun unreadableItemDoesNotBlockTheNextVideo() = runBlocking {
        val received = mutableListOf<String>()
        var done = 0
        val failed = importEach(listOf("a.jpg", "bad", "b.mp4"), copy = {
            if (it == "bad") throw SecurityException()
            it
        }, receive = { received.add(it) }, finished = { done++ })
        assertEquals(listOf(2), failed)
        assertEquals(listOf("a.jpg", "b.mp4"), received)
        assertEquals(3, done)
    }

    @Test fun cancellationStopsTheBatch() {
        assertThrows(CancellationException::class.java) {
            runBlocking {
                importEach(listOf(1, 2), copy = { throw CancellationException() }, receive = {}, finished = { fail() })
            }
        }
    }

    @Test fun missingMetadataDoesNotPreventReading() {
        assertNull(optionalMetadata { throw UnsupportedOperationException() })
        assertNull(optionalMetadata { " " })
        assertEquals("clip.mp4", optionalMetadata { "clip.mp4" })
    }

    @Test fun importLargeVideoInSmallChunks() = runBlocking {
        val total = 216 * 1024 * 1024 + 5
        var left = total
        var copied = 0
        streamAttachment(object : InputStream() {
            override fun read(): Int = error("must be buffered")
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (left == 0) return -1
                assertTrue(len <= 65536)
                return minOf(left, len).also { left -= it }
            }
        }, object : OutputStream() {
            override fun write(b: Int) = error("must be buffered")
            override fun write(b: ByteArray, off: Int, len: Int) { copied += len }
        })
        assertEquals(total, copied)
    }

    @Test fun shareFinishesAfterChangingChatsWithoutMixingDrafts() {
        val old = listOf(PendingAttachment("1", "movie.mp4"))
        val batch = (2..31).map { PendingAttachment(it.toString(), "same.jpg") }
        val before = AgentUiState(activeSessionId = "a", attachments = old)
        val next = before.copy(activeSessionId = "b", attachments = batch, parkedFiles = before.keepFilesFor("b"))
            .receiveFiles("a", batch)
        assertEquals(batch, next.attachments)
        assertEquals(old + batch, next.parkedFiles["a"])
        assertEquals(mapOf("b" to batch), next.keepFilesFor("a"))
    }

    @Test fun imagesOverInlineBudgetFallBackToFiles() {
        val mb = 1024L * 1024L
        val inline = InlineImages(EngineKind.CLAUDE)
        assertFalse(inline.accept(6 * mb, "jpg"))
        repeat(4) { assertTrue(inline.accept(4 * mb, "jpg")) }
        assertFalse(inline.accept(1, "jpg"))
        assertFalse(InlineImages(EngineKind.ANTIGRAVITY).accept(100, "gif"))
    }
}
