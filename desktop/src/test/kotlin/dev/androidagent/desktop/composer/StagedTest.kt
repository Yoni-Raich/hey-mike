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

package dev.androidagent.desktop.composer

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import androidx.compose.ui.input.key.Key
import dev.androidagent.desktop.app.clipboardKindOf
import dev.androidagent.desktop.app.pngOf
import dev.androidagent.desktop.env.ClipboardKind
import java.awt.Image
import java.awt.datatransfer.DataFlavor
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StagedTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    @Test
    fun `picked files send one StageFiles with their paths`() = appTest(busy) {
        platform.files = listOf("C:\\Users\\me\\notes.txt", "C:\\Users\\me\\plan.md")
        open(SampleIds.IDLE)
        attachFiles()
        val stage = sent().filterIsInstance<StageFiles>().single()
        assertEquals(SampleIds.IDLE, stage.chatId)
        assertEquals(platform.files, stage.paths)
        assertEquals(1, platform.filePicks)
    }

    @Test
    fun `a closed picker sends nothing`() = appTest(busy) {
        platform.files = emptyList()
        open(SampleIds.IDLE)
        attachFiles()
        assertEquals(1, platform.filePicks)
        assertTrue(sent().none { it is StageFiles })
    }

    @Test
    fun `remove sends UnstageFile for that file`() = appTest(busy) {
        val log = FileRef(SampleIds.IDLE, FileRoot.CHAT, "uploads/test-run-20x.log", "test-run-20x.log", 48 * 1024)
        val shot = FileRef(SampleIds.IDLE, FileRoot.CHAT, "uploads/shot.png", "shot.png", 1_200)
        node.setChat(SampleIds.IDLE) { it.copy(staged = listOf(log, shot)) }
        open(SampleIds.IDLE)
        compose.onNodeWithTag(ComposerTags.staged(0, log.path)).assertExists()
        compose.onNodeWithTag(ComposerTags.unstage(0, shot.path)).performClick()
        advance(0)
        assertEquals(shot, lastSent<UnstageFile>().file)
        assertEquals(SampleIds.IDLE, lastSent<UnstageFile>().chatId)
    }

    @Test
    fun `a paste of 40,000 characters stages one dot-txt in the temp folder and leaves the field as it was, and a paste of 100 characters goes into the field`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("Before ")
        val big = "x".repeat(40_000)
        field().performTextInput(big)
        advance(0)
        assertEquals("the field is as it was", "Before ", text())
        val stage = sent().filterIsInstance<StageFiles>().single()
        val file = File(stage.paths.single())
        assertTrue("in the temp folder", file.canonicalPath.startsWith(env.tempDir.canonicalPath))
        assertTrue(file.name.endsWith(".txt"))
        assertEquals(big, file.readText(Charsets.UTF_8))
        val small = "y".repeat(100)
        field().performTextInput(small)
        advance(0)
        assertEquals("Before $small", text())
        assertEquals("still one file", 1, sent().count { it is StageFiles })
        assertTrue(sent().none { it is Submit })
    }

    @Test
    fun `Ctrl+V attaches a copied picture as a png and leaves the text as it was`() = appTest(busy) {
        val png = byteArrayOf(1, 2, 3)
        platform.copiedPicture = png
        open(SampleIds.IDLE)
        type("Look: ")
        press(Key.V, ctrl = true)
        waitForStage(1)
        val file = File(sent().filterIsInstance<StageFiles>().single().paths.single())
        assertEquals("pasted-image.png", file.name)
        assertTrue(file.canonicalPath.startsWith(env.tempDir.canonicalPath))
        assertTrue(png.contentEquals(file.readBytes()))
        assertEquals("Look: ", text())
        press(Key.Insert, shift = true)
        waitForStage(2)
        assertEquals("two pictures are two files", 2, sent().filterIsInstance<StageFiles>().flatMap { it.paths }.distinct().size)
    }

    @Test
    fun `Ctrl+V attaches copied files as they are, and text beside a picture is pasted as text`() = appTest(busy) {
        platform.copiedFiles = listOf("C:\\pictures\\תמונה 1.png")
        open(SampleIds.IDLE)
        focusField()
        press(Key.V, ctrl = true)
        waitForStage(1)
        assertEquals(platform.copiedFiles, lastSent<StageFiles>().paths)
        // Word and Excel: the text is the field's own paste, nothing is attached.
        platform.copiedFiles = emptyList()
        platform.clipboard = "from Word"
        platform.copiedPicture = byteArrayOf(1)
        press(Key.V, ctrl = true)
        advance(0)
        assertEquals(1, sent().count { it is StageFiles })
    }

    @Test
    fun `the clipboard's kinds are taken in order, and a picture becomes a real png`() {
        fun kind(vararg has: DataFlavor) = clipboardKindOf { it in has }
        assertEquals(ClipboardKind.FILES, kind(DataFlavor.javaFileListFlavor, DataFlavor.stringFlavor, DataFlavor.imageFlavor))
        assertEquals(ClipboardKind.TEXT, kind(DataFlavor.stringFlavor, DataFlavor.imageFlavor))
        assertEquals(ClipboardKind.PICTURE, kind(DataFlavor.imageFlavor))
        assertEquals(ClipboardKind.NONE, kind())
        val drawn = BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB).also { it.setRGB(1, 1, 0xFF8800) }
        // What Windows gives is not always a BufferedImage.
        for (image in listOf(drawn, drawn.getScaledInstance(3, 2, Image.SCALE_REPLICATE))) {
            val read = ImageIO.read(pngOf(image)!!.inputStream())
            assertEquals(3 to 2, read.width to read.height)
            assertEquals(0xFF8800, read.getRGB(1, 1) and 0xFFFFFF)
        }
    }

    /** The picture is written off the UI thread. */
    private fun AppTest.waitForStage(count: Int) {
        val end = System.currentTimeMillis() + 5_000
        while (sent().count { it is StageFiles } < count && System.currentTimeMillis() < end) {
            Thread.sleep(10)
            advance(0)
        }
        assertEquals(count, sent().count { it is StageFiles })
    }

    @Test
    fun `dropped sends StageFiles for the chat under the pointer`() = appTest(busy) {
        open(SampleIds.IDLE)
        FileDrop(client, env).dropped(listOf("C:\\work\\report.pdf"), SampleIds.WORKING)
        advance(0)
        val stage = lastSent<StageFiles>()
        assertEquals(SampleIds.WORKING, stage.chatId)
        assertEquals(listOf("C:\\work\\report.pdf"), stage.paths)
        FileDrop(client, env).dropped(emptyList(), SampleIds.WORKING)
        advance(0)
        assertEquals("nothing for no files", 1, sent().count { it is StageFiles })
    }

    @Test
    fun `paths with spaces and Hebrew letters arrive unchanged`() = appTest(busy) {
        val paths = listOf("C:\\Users\\me\\OneDrive\\שולחן העבודה\\דוח שנתי.pdf", "D:\\My Files\\a b.txt")
        platform.files = paths
        open(SampleIds.IDLE)
        attachFiles()
        assertEquals(paths, lastSent<StageFiles>().paths)
        FileDrop(client, env).dropped(paths, SampleIds.IDLE)
        advance(0)
        assertEquals(paths, lastSent<StageFiles>().paths)
        // The AWT file list of a drop gives the same paths back.
        val dropped = droppedPaths(FileList(paths.map(::File)))
        assertEquals(paths.map { File(it).absolutePath }, dropped)
    }

    /** A system file list, as a drop of files from Explorer carries it. */
    private class FileList(private val files: List<File>) : java.awt.datatransfer.Transferable {
        override fun getTransferDataFlavors() = arrayOf(java.awt.datatransfer.DataFlavor.javaFileListFlavor)
        override fun isDataFlavorSupported(flavor: java.awt.datatransfer.DataFlavor) = flavor == java.awt.datatransfer.DataFlavor.javaFileListFlavor
        override fun getTransferData(flavor: java.awt.datatransfer.DataFlavor): Any = files
    }

    /** `+`, then Attach files… in its menu (task W, B1). */
    private fun AppTest.attachFiles() {
        compose.onNodeWithTag(ComposerTags.attach(0)).performClick()
        advance(0)
        compose.onNodeWithTag(ComponentTags.menuItem(0, ComposerTags.attachMenu(0))).performClick()
        advance(MikeMotion.menuOut.toLong())
    }
}
