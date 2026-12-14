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


package dev.androidagent.node.local

import dev.androidagent.core.EngineKind
import dev.androidagent.node.Delivery
import dev.androidagent.node.FileRoot
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** StageFiles, StageChatFile and UnstageFile, and how staged files reach the engine (task 10). */
@OptIn(ExperimentalCoroutinesApi::class)
class StagedFilesTest : SubmitNodeTest() {
    private val sources: File by lazy { temp.newFolder("קבצים לצרף") }

    private fun source(name: String, text: String = "Buy milk and bread"): File = File(sources, name).apply { writeText(text) }

    private fun sha256(file: File): String = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test
    fun `a staged file is copied under the private folder, never under the project folder`() = runTest {
        val h = harness()
        val project = temp.newFolder("הפרויקט שלי")
        File(project, "README.md").writeText("Mine")
        val chatId = h.chatOn(EngineKind.CODEX, "project-chat")
        h.store.update(chatId) { it.copy(folder = project.absolutePath) }
        h.quiet()

        h.accepted(StageFiles(id(), chatId, listOf(source("notes one.txt").absolutePath)))
        val ref = h.chat(chatId).staged.single()
        assertEquals(FileRoot.CHAT, ref.root)
        assertEquals("notes one.txt", ref.name)
        val copy = h.node.localFile(ref)!!
        assertTrue(copy.canonicalPath.startsWith(h.store.privateFolder(chatId).canonicalPath + File.separator))
        assertEquals(listOf(File(project, "README.md").canonicalFile), filesUnder(project).map { it.canonicalFile })
    }

    @Test
    fun `its FileRef has the size and sha256 of the source`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "hash")
        val file = source("רשימה.txt", "Eggs, flour, sugar")
        h.accepted(StageFiles(id(), chatId, listOf(file.absolutePath)))
        val ref = h.chat(chatId).staged.single()
        assertEquals(file.length(), ref.sizeBytes)
        assertEquals(sha256(file), ref.sha256)
        assertEquals("text/plain", ref.mimeType)
        assertEquals(file.readText(), h.node.localFile(ref)!!.readText())
    }

    @Test
    fun `51 MB is INVALID and nothing is left on disk`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "too-big")
        val small = source("small.txt")
        val big = File(sources, "big file.bin").apply { RandomAccessFile(this, "rw").use { it.setLength(51L * 1024 * 1024) } }
        val refused = h.refused(StageFiles(id(), chatId, listOf(small.absolutePath, big.absolutePath)))
        assertEquals(RefusalCode.INVALID, refused.code)
        assertEquals("A file must be under 50 MB.", refused.message)
        assertTrue(h.chat(chatId).staged.isEmpty())
        assertTrue(filesUnder(File(h.store.privateFolder(chatId), "attachments")).isEmpty())
    }

    /** I1 of the review: one StageFiles takes at most 20 files and 200 MB together; nothing is copied past that. */
    @Test
    fun `21 files, or 200 MB together, are INVALID and nothing is copied`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "many")
        val many = (1..21).map { source("קובץ $it.txt").absolutePath }
        val tooMany = h.refused(StageFiles(id(), chatId, many))
        assertEquals(RefusalCode.INVALID, tooMany.code)
        assertEquals(StagedFiles.TOO_MANY, tooMany.message)
        h.accepted(StageFiles(id(), chatId, many.take(20)))
        assertEquals(20, h.chat(chatId).staged.size)

        val other = h.chatOn(EngineKind.CODEX, "heavy")
        val heavy = (1..5).map { n -> File(sources, "heavy $n.bin").apply { RandomAccessFile(this, "rw").use { it.setLength(45L * 1024 * 1024) } }.absolutePath }
        val tooMuch = h.refused(StageFiles(id(), other, heavy))
        assertEquals(RefusalCode.INVALID, tooMuch.code)
        assertEquals(StagedFiles.TOO_MUCH, tooMuch.message)
        assertTrue(h.chat(other).staged.isEmpty())
        assertTrue(filesUnder(File(h.store.privateFolder(other), "attachments")).isEmpty())
    }

    /** I1: a copy that takes too long ends with a refusal that says so, and leaves no copy. */
    @Test
    fun `a copy past its time is FAILED with the sentence and leaves nothing`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "slow")
        val files = h.node.core.submitIntents.files
        files.copyWaitMillis = 50
        files.beforeCopy = { Thread.sleep(200) }
        val refused = h.refused(StageFiles(id(), chatId, listOf(source("a.txt").absolutePath, source("b.txt").absolutePath)))
        assertEquals(RefusalCode.FAILED, refused.code)
        assertEquals(StagedFiles.TOO_SLOW, refused.message)
        assertTrue(h.chat(chatId).staged.isEmpty())
        assertTrue(filesUnder(File(h.store.privateFolder(chatId), "attachments")).isEmpty())
    }

    /** M4 of the review: a copy is never named as a Windows device, with a space before the dot or a superscript digit. */
    @Test
    fun `a copy's name is never a Windows device name`() {
        assertEquals("_CON .txt", StagedFiles.safeName("CON .txt"))
        assertEquals("_COM¹.log", StagedFiles.safeName("COM¹.log"))
        assertEquals("_lpt³", StagedFiles.safeName("lpt³"))
        assertEquals("_nul", StagedFiles.safeName("nul"))
        assertEquals("console.txt", StagedFiles.safeName("console.txt"))
    }

    @Test
    fun `a missing path is NOT_FOUND`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "missing")
        val gone = File(sources, "not here.txt")
        val refused = h.refused(StageFiles(id(), chatId, listOf(gone.absolutePath)))
        assertEquals(RefusalCode.NOT_FOUND, refused.code)
        assertFalse("The refusal names no path", refused.message.contains(sources.name))
        assertTrue(h.chat(chatId).staged.isEmpty())
    }

    @Test
    fun `StageFiles from a remote origin is LOCAL_ONLY`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "remote")
        assertEquals(RefusalCode.LOCAL_ONLY, h.refusal(StageFiles(id(), chatId, listOf(source("a.txt").absolutePath)), Origin.Remote("tablet")))
        assertTrue(h.chat(chatId).staged.isEmpty())
        assertTrue(filesUnder(File(h.store.privateFolder(chatId), "attachments")).isEmpty())
    }

    @Test
    fun `a ref of another chat is INVALID`() = runTest {
        val h = harness()
        val mine = h.chatOn(EngineKind.CODEX, "mine")
        val other = h.chatOn(EngineKind.CODEX, "other")
        val file = File(h.store.privateFolder(other), "notes/plan.md").apply { parentFile.mkdirs(); writeText("Plan") }
        val ref = h.node.core.refs.refOf(other, file)!!
        assertEquals(RefusalCode.INVALID, h.refusal(StageChatFile(id(), mine, ref)))
        assertTrue(h.chat(mine).staged.isEmpty())
        // The same ref named as this chat's is a file this chat does not have.
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(StageChatFile(id(), mine, ref.copy(chatId = mine))))
    }

    @Test
    fun `unstaging deletes the copy - unstaging a chat file deletes nothing`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "unstage")
        h.accepted(StageFiles(id(), chatId, listOf(source("copied.txt").absolutePath)))
        val copied = h.chat(chatId).staged.single()
        val copy = h.node.localFile(copied)!!
        h.accepted(UnstageFile(id(), chatId, copied))
        assertFalse(copy.exists())
        assertTrue(h.chat(chatId).staged.isEmpty())

        val own = File(h.store.privateFolder(chatId), "notes/plan.md").apply { parentFile.mkdirs(); writeText("Plan") }
        h.accepted(StageChatFile(id(), chatId, h.node.core.refs.refOf(chatId, own)!!))
        val staged = h.chat(chatId).staged.single()
        assertEquals(sha256(own), staged.sha256)
        h.accepted(UnstageFile(id(), chatId, staged))
        assertTrue(own.exists())
        assertTrue(h.chat(chatId).staged.isEmpty())
        assertTrue(source("copied.txt").exists())
    }

    @Test
    fun `a text file reaches the engine as a path in the prompt and an image as an image`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "files-to-engine")
        val text = source("notes one.txt")
        val image = File(sources, "photo.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)) }
        h.accepted(StageFiles(id(), chatId, listOf(text.absolutePath, image.absolutePath)))
        val staged = h.chat(chatId).staged
        val textCopy = h.node.localFile(staged[0])!!
        val imageCopy = h.node.localFile(staged[1])!!

        h.accepted(Submit(id(), chatId, "Look at these", Delivery.SEND))
        h.quiet()
        val turn = h.codex.turns.single()
        // The runner's temp folder can use a Windows short name. localFile resolves it.
        val header = "Look at these\n\nAttached files in this session:\n"
        assertTrue(turn.prompt, turn.prompt.startsWith(header))
        val paths = turn.prompt.removePrefix(header).lines().map { File(it) }
        assertTrue(paths.all { it.isAbsolute })
        assertEquals(listOf(textCopy.canonicalFile), paths.map { it.canonicalFile })
        assertEquals(listOf(imageCopy.canonicalFile), turn.images.map { it.canonicalFile })
        val chat = h.chat(chatId)
        val message = chat.user("Look at these")
        assertNotNull(message)
        assertEquals(listOf("notes one.txt", "photo.png"), message!!.attachments.map { it.name })
        assertTrue(chat.staged.isEmpty())
    }

    @Test
    fun `copies left from a closed node are gone after start-up`() = runTest {
        val h = harness()
        val chatId = h.chatOn(EngineKind.CODEX, "left")
        // One file is sent with a message; it stays, as the message holds it.
        h.accepted(StageFiles(id(), chatId, listOf(source("sent.txt").absolutePath)))
        val sent = h.node.localFile(h.chat(chatId).staged.single())!!
        h.accepted(Submit(id(), chatId, "Here it is"))
        h.quiet()
        // The other is still staged when Mike closes.
        h.accepted(StageFiles(id(), chatId, listOf(source("left.txt").absolutePath)))
        val left = h.node.localFile(h.chat(chatId).staged.single())!!

        h.restart()
        h.quiet()
        assertFalse(left.exists())
        assertFalse("Its own folder is gone too", left.parentFile.exists())
        assertTrue(sent.exists())
        assertTrue(h.chat(chatId).staged.isEmpty())
    }
}
