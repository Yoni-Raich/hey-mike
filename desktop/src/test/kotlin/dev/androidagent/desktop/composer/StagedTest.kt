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
import java.io.File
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
