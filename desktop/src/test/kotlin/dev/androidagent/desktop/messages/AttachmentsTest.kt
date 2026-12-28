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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.IntSize
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Surface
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
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
        // A click shows it here, never through another program; its folder is one step further.
        compose.onNodeWithTag(MessagesTags.attachment(path)).performClick()
        advance(0)
        compose.waitUntil(timeoutMillis = 10_000) { exists(MessagesTags.pictureImage) }
        assertTrue(platform.shown.isEmpty())
        compose.onNodeWithTag(MessagesTags.pictureFolder).performClick()
        advance(0)
        assertTrue(platform.shown.single().endsWith("balcony.png"))
        compose.onNodeWithTag(MessagesTags.pictureClose).performClick()
        advance(0)
        assertNull(ui.surface)
    }

    @Test
    fun `a picture that cannot be read says so and Esc closes it`() = appTest({ SampleNodes.busy() }) {
        val gone = FileRef(SampleIds.IDLE, FileRoot.CHAT, "attachments/gone.png", "gone.png", 13, "image/png")
        ui.openChat(SampleIds.IDLE)
        ui.open(Surface.Dialog(PictureDialog(SampleIds.IDLE, gone)))
        advance(0)
        compose.waitUntil(timeoutMillis = 10_000) { compose.onAllNodes(hasText("Mike could not show this picture.")).fetchSemanticsNodes().isNotEmpty() }
        assertFalse(exists(MessagesTags.pictureImage))
        compose.onNodeWithTag(MessagesTags.pictureClose).performKeyInput { pressKey(Key.Escape) }
        advance(0)
        assertNull(ui.surface)
    }

    @Test
    fun `a thumbnail keeps few pixels of a large photo, the picture keeps them all`() {
        val photo = File(folder, "photo.png").apply { writeBytes(largePng(1200, 800)) }
        val ref = FileRef("c", FileRoot.CHAT, "photo.png", "photo.png", photo.length(), "image/png")
        val small = Thumbnails.decode(ref, photo)!!
        assertEquals(Thumbnails.SIDE to Thumbnails.SIDE * 3 / 2, small.height to small.width)
        val client = NodeClient(SampleNodes.busy().apply { putLocalFile(ref, photo) }, CoroutineScope(Dispatchers.Default), testEnvironment())
        val large = runBlocking { Thumbnails.picture(client, ref) }!!
        assertEquals(1200 to 800, large.width to large.height)
        assertNull("not an image type", runBlocking { Thumbnails.picture(client, ref.copy(mimeType = "text/html")) })
    }

    @Test
    fun `a node that is not local shows the chip`() = uiTest {
        val local = SampleNodes.edgeCases().also { SampleFiles.install(it, folder) }
        val remote = object : MikeNode by local {}
        val image = image(local)
        val platform = FakePlatform()
        val env = testEnvironment(platform = platform)
        val client = NodeClient(remote, scope, env)
        var opened = false
        Thumbnails.clear()
        assertNull(runBlocking { Thumbnails.load(client, image) })
        setShell { AttachmentChips(listOf(image), client, env) { opened = true } }
        compose.onNodeWithTag(MessagesTags.attachment(image.path)).assertIsDisplayed()
        assertFalse(exists(MessagesTags.thumbnail(image.path)))
        // A click on a chip of a node elsewhere opens nothing on this machine.
        compose.onNodeWithTag(MessagesTags.attachment(image.path)).performClick()
        advance(0)
        assertTrue(platform.shown.isEmpty())
        assertFalse(opened)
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

    @Test
    fun `a picture is made smaller to fit, in its own shape, and never larger`() {
        assertEquals(IntSize(300, 200), fitted(300, 200, 1000, 800))
        assertEquals(IntSize(1000, 500), fitted(4000, 2000, 1000, 800))
        assertEquals(IntSize(400, 800), fitted(1000, 2000, 1000, 800))
    }

    private fun largePng(width: Int, height: Int): ByteArray = ByteArrayOutputStream().also { ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", it) }.toByteArray()

    private fun UiTest.exists(tag: String) = compose.onAllNodes(hasTestTag(tag), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
}
