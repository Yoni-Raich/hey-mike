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

package dev.androidagent.node.testkit

import dev.androidagent.node.FileChange
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRoot
import dev.androidagent.node.MessageRole
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.MessageDigest
import javax.imageio.ImageIO

class SampleFilesTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val hebrew = Regex("[\\u0590-\\u05FF]")

    private fun installed(): ScriptedNode = SampleNodes.edgeCases().also { SampleFiles.install(it, temp.newFolder("sample files")) }

    /** Every entry of chat-working's project folder, the sub-folders' included. */
    private suspend fun ScriptedNode.allEntries(): List<FileEntry> {
        val out = mutableListOf<FileEntry>()
        suspend fun list(folder: String) {
            val result = ask(Query.Files(SampleIds.WORKING, FileRoot.PROJECT, folder)) as QueryResult.Files
            for (entry in result.entries) {
                out += entry
                if (entry.isDirectory) list(entry.ref.path)
            }
        }
        list("")
        return out
    }

    @Test
    fun `Files for chat-working lists the entries, each with its change`() = runTest {
        val node = installed()
        val entries = node.allEntries()
        val files = entries.filterNot { it.isDirectory }
        val folders = entries.filter { it.isDirectory }
        assertTrue("at least eight entries", entries.size >= 8)
        assertEquals(2, folders.size)
        for (folder in folders) assertTrue(folder.ref.path, files.any { it.ref.path.startsWith(folder.ref.path + "/") })
        assertEquals(FileChange.entries.toSet(), files.mapNotNull { it.change }.toSet())
        for (entry in entries) {
            assertEquals(SampleIds.WORKING, entry.ref.chatId)
            assertEquals(FileRoot.PROJECT, entry.ref.root)
            assertTrue(entry.modifiedAt <= SampleNodes.NOW)
        }
        assertTrue(files.any { hebrew.containsMatchIn(it.ref.name) })
        assertTrue(files.any { ' ' in it.ref.name })
        assertTrue(files.any { it.ref.mimeType == "image/png" })
        assertTrue(files.any { it.ref.mimeType == "text/plain" && it.ref.sizeBytes == 40L * 1024 })
        // Every folder lists its folders first, then its files, each by name.
        val top = (node.ask(Query.Files(SampleIds.WORKING, FileRoot.PROJECT, "")) as QueryResult.Files).entries
        assertEquals(top.sortedWith(compareBy({ !it.isDirectory }, { it.ref.name })), top)
    }

    @Test
    fun `localFile gives the real file for each`() = runTest {
        val node = installed()
        for (entry in node.allEntries()) {
            val file = node.localFile(entry.ref)
            if (entry.change == FileChange.DELETED) {
                assertNull(entry.ref.path, file)
                continue
            }
            assertNotNull(entry.ref.path, file)
            assertTrue(entry.ref.path, file!!.exists())
            assertTrue(file.canonicalPath.startsWith(temp.root.canonicalPath))
            assertEquals(entry.ref.name, file.name)
            assertEquals(entry.isDirectory, file.isDirectory)
            if (!entry.isDirectory) assertEquals(entry.ref.path, entry.ref.sizeBytes, file.length())
        }
        // The image of the edge chat is a real file too, with the hash its message gives.
        val image = node.c(SampleIds.EDGE_IMAGE).messages.single { it.role == MessageRole.USER }.attachments.single()
        val file = node.localFile(image)
        assertNotNull(file)
        val bytes = file!!.readBytes()
        assertEquals(image.sizeBytes, bytes.size.toLong())
        assertEquals(image.sha256, MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) })
        // So is the guest list attached to a queued turn.
        val guests = node.c(SampleIds.EDGE_QUEUE_THREE).queued.flatMap { it.attachments }.single()
        val guestBytes = node.localFile(guests)!!.readBytes()
        assertEquals(guests.sizeBytes, guestBytes.size.toLong())
        assertEquals(guests.sha256, MessageDigest.getInstance("SHA-256").digest(guestBytes).joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `the PNG decodes`() = runTest {
        val node = installed()
        val pngs = node.allEntries().filter { it.ref.mimeType == "image/png" }.mapNotNull { node.localFile(it.ref) } +
            listOfNotNull(node.localFile(node.c(SampleIds.EDGE_IMAGE).messages.flatMap { it.attachments }.single()))
        assertTrue(pngs.size >= 2)
        for (png in pngs) {
            val image = ImageIO.read(png)
            assertNotNull(png.name, image)
            assertEquals(64, image.width)
            assertEquals(64, image.height)
        }
    }
}
