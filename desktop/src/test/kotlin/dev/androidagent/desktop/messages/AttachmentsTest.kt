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


package dev.androidagent.desktop.messages

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.setShell
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.testEnvironment
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.MikeNode
import dev.androidagent.node.testkit.SampleFiles
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AttachmentsTest {
    private val folder: File = Files.createTempDirectory("mike-attachments").toFile().also { it.deleteOnExit() }

    @Test
    fun `an image attachment on a local node shows a thumbnail`() = appTest({ SampleNodes.edgeCases().also { SampleFiles.install(it, folder) } }) {
        Thumbnails.clear()
        ui.openChat(SampleIds.EDGE_IMAGE)
        advance(0)
        advance(0)
        val path = "attachments/balcony.png"
        compose.onNodeWithTag(MessagesTags.attachment(path)).assertIsDisplayed()
        compose.waitUntil(timeoutMillis = 10_000) { exists(MessagesTags.thumbnail(path)) }
        compose.onNodeWithTag(MessagesTags.attachment(path)).performClick()
        advance(0)
        assertTrue(platform.shown.single().endsWith("balcony.png"))
    }

    @Test
    fun `a node that is not local shows the chip`() = uiTest {
        val local = SampleNodes.edgeCases().also { SampleFiles.install(it, folder) }
        val remote = object : MikeNode by local {}
        val image = image(local)
        val platform = FakePlatform()
        val env = testEnvironment(platform = platform)
        val client = NodeClient(remote, scope, env)
        Thumbnails.clear()
        assertNull(runBlocking { Thumbnails.load(client, image) })
        setShell { AttachmentChips(listOf(image), client, env) }
        compose.onNodeWithTag(MessagesTags.attachment(image.path)).assertIsDisplayed()
        assertFalse(exists(MessagesTags.thumbnail(image.path)))
        // A click on a chip of a node elsewhere opens nothing on this machine.
        compose.onNodeWithTag(MessagesTags.attachment(image.path)).performClick()
        advance(0)
        assertTrue(platform.shown.isEmpty())
    }

    @Test
    fun `a file that does not decode shows the chip and logs nothing to the user`() {
        val chatId = SampleIds.IDLE
        val ref = FileRef(chatId, FileRoot.CHAT, "attachments/broken.png", "broken.png", 13, "image/png")
        val broken = File(folder, "broken.png").apply { writeBytes("not a picture".toByteArray()) }
        appTest({
            SampleNodes.busy().apply {
                putLocalFile(ref, broken)
                setChat(chatId) { chat -> chat.copy(messages = chat.messages.mapIndexed { i, m -> if (i == 0) m.copy(attachments = listOf(ref)) else m }) }
            }
        }) {
            Thumbnails.clear()
            ui.openChat(chatId)
            advance(0)
            advance(0)
            // The decode on the reading thread fails quietly; the chip stays.
            assertNull(runBlocking { Thumbnails.load(client, ref) })
            advance(0)
            compose.onNodeWithTag(MessagesTags.attachment(ref.path)).assertIsDisplayed()
            assertFalse(exists(MessagesTags.thumbnail(ref.path)))
            assertTrue(ui.toasts.isEmpty())
            assertTrue(notifier.shown.isEmpty())
        }
    }

    @Test
    fun `a 21 MB image is not read`() {
        val png = File(folder, "big.png").apply { writeBytes(pngBytes()) }
        var reads = 0
        val counting = { file: File -> reads++; file.readBytes() }
        // The node says 21 MB: the file is never opened, though it would decode.
        val declared = FileRef("c", FileRoot.CHAT, "big.png", "big.png", 21L * 1024 * 1024, "image/png")
        assertNull(Thumbnails.decode(declared, png, counting))
        // The node says it is small but the file on disk is 21 MB: not read either.
        val huge = File(folder, "huge.png").apply { RandomAccessFile(this, "rw").use { it.setLength(21L * 1024 * 1024) } }
        val small = declared.copy(path = "huge.png", sizeBytes = 100)
        assertNull(Thumbnails.decode(small, huge, counting))
        assertEquals(0, reads)
        // A small PNG is read once and decodes.
        assertNotNull(Thumbnails.decode(declared.copy(sizeBytes = png.length()), png, counting))
        assertEquals(1, reads)
        // Not an image type: never read.
        assertNull(Thumbnails.decode(declared.copy(sizeBytes = png.length(), mimeType = "text/plain"), png, counting))
        assertEquals(1, reads)
    }

    private fun image(node: ScriptedNode): FileRef = runBlocking {
        node.chat(SampleIds.EDGE_IMAGE).first().messages.first().attachments.single()
    }

    private fun pngBytes(): ByteArray = File(folder, "edge-image/attachments/balcony.png").let { file ->
        if (!file.isFile) SampleFiles.install(SampleNodes.edgeCases(), folder)
        file.readBytes()
    }

    private fun UiTest.exists(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
}
