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
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

class FileRefsTest {
    @get:Rule val temp = TemporaryFolder()

    private lateinit var base: File
    private lateinit var store: JvmSessionStore
    private lateinit var refs: FileRefs
    /** A general chat: its only root is its private folder. */
    private lateinit var general: String
    /** A chat with a project folder. */
    private lateinit var project: String
    private lateinit var projectFolder: File

    private val windows = File.separatorChar == '\\'

    @Before
    fun setUp() = runBlocking {
        base = File(temp.root, "פרויקט עם רווח")
        store = JvmSessionStore(File(base, "mike data"))
        projectFolder = File(base, "האתר שלי").apply { mkdirs() }
        general = store.createSession(EngineKind.CODEX).id
        project = store.createSession(EngineKind.CLAUDE).id
        store.update(project) { it.copy(folder = projectFolder.path) }
        refs = FileRefs(store) { id -> store.meta.value[id]?.folder }
    }

    @After
    fun tearDown() = store.close()

    private fun ref(chatId: String, path: String, root: FileRoot = FileRoot.CHAT) =
        FileRef(chatId, root, path, path.substringAfterLast('/'), 0)

    private fun write(folder: File, path: String, text: String = "x"): File =
        File(folder, path).apply { parentFile.mkdirs(); writeText(text) }

    @Test
    fun `a file in the chat root and one in the project root resolve`() {
        val chatFile = write(store.privateFolder(general), "תמונות/צילום מסך.png")
        val projectFile = write(projectFolder, "src/main file.kt")
        val privateOfProject = write(store.privateFolder(project), "attachments/note.txt")

        assertEquals(chatFile.canonicalFile, refs.resolve(ref(general, "תמונות/צילום מסך.png")))
        assertEquals(projectFile.canonicalFile, refs.resolve(ref(project, "src/main file.kt", FileRoot.PROJECT)))
        assertEquals(privateOfProject.canonicalFile, refs.resolve(ref(project, "attachments/note.txt", FileRoot.CHAT)))
        // A backslash splits a path as a slash does.
        assertEquals(projectFile.canonicalFile, refs.resolve(ref(project, "src\\main file.kt", FileRoot.PROJECT)))
    }

    @Test
    fun `refOf then resolve gives the same file`() {
        val chatFile = write(store.privateFolder(general), "תמונות/צילום מסך.png", "12345")
        val projectFile = write(projectFolder, "docs/read me.md")
        val chatRef = refs.refOf(general, chatFile)!!
        assertEquals(FileRoot.CHAT, chatRef.root)
        assertEquals("תמונות/צילום מסך.png", chatRef.path)
        assertEquals("צילום מסך.png", chatRef.name)
        assertEquals(5, chatRef.sizeBytes)
        assertEquals(chatFile.canonicalFile, refs.resolve(chatRef))

        val projectRef = refs.refOf(project, projectFile)!!
        assertEquals(FileRoot.PROJECT, projectRef.root)
        assertEquals("docs/read me.md", projectRef.path)
        assertEquals(projectFile.canonicalFile, refs.resolve(projectRef))
    }

    @Test
    fun `refOf is null for a file in neither root, for a root itself, and for a file of another chat`() {
        val outside = write(base, "outside.txt")
        assertNull(refs.refOf(general, outside))
        assertNull(refs.refOf(project, outside))
        assertNull(refs.refOf(general, store.privateFolder(general)))
        assertNull(refs.refOf(general, write(projectFolder, "a.txt")))
        assertNull(refs.refOf(general, write(store.privateFolder(project), "b.txt")))
        assertNull(refs.refOf("no-such-chat", outside))
        // A file whose name the resolver would refuse is not given a ref.
        if (!windows) assertNull(refs.refOf(general, write(store.privateFolder(general), "a:b")))
    }

    @Test
    fun `a file that is gone does not resolve`() {
        assertNull(refs.resolve(ref(general, "never-written.txt")))
    }

    @Test
    fun `dot-dot that climbs out is refused`() {
        write(base, "x", "secret")
        write(store.privateFolder(general), "a/inside.txt")
        assertRefused("a/../../x")
        assertRefused("a\\..\\..\\x")
        assertRefused("a\\..\\inside.txt")
        assertRefused("a\\.\\inside.txt")
        assertRefused("a\\\\inside.txt")
        assertRefused("a//inside.txt")
        assertRefused("..")
        assertRefused(".")
        assertRefused("")
    }

    @Test
    fun `a drive with a separator is refused`() = assertRefused("C:\\x")

    @Test
    fun `a drive with no separator is refused`() = assertRefused("C:x")

    @Test
    fun `a UNC path is refused`() = assertRefused("\\\\server\\share\\x")

    @Test
    fun `a path that starts with a slash is refused`() {
        assertRefused("/etc/passwd")
        assertRefused("\\Windows\\win.ini")
    }

    @Test
    fun `a device name is refused in any case and with an extension`() {
        for (name in listOf("con", "CON", "NUL.txt", "nul.tar.gz", "Aux", "prn.log", "COM1", "com9.txt", "LPT1", "lpt9.md", "COM¹", "CONIN\$", "a/NUL", "con .txt")) {
            assertRefused(name)
        }
        // Not device names: they resolve.
        for (name in listOf("console.txt", "COM10", "nullable.kt", "LPT0x")) {
            write(store.privateFolder(general), name)
            assertNotNull(name, refs.resolve(ref(general, name)))
        }
    }

    @Test
    fun `a segment ending in a dot is refused`() {
        assertRefused("a./b")
        assertRefused("...")
        assertRefused("b.")
    }

    @Test
    fun `a segment ending in a space is refused`() {
        assertRefused("a /b")
        assertRefused("b ")
    }

    @Test
    fun `a reserved character is refused`() {
        for (name in listOf("a:b", "a<b", "a>b", "a\"b", "a|b", "a?b", "a*b", "file.txt:stream")) assertRefused(name)
    }

    @Test
    fun `a control character is refused`() {
        assertRefused("a\u0001b")
        assertRefused("a\tb")
        assertRefused("a\u007Fb")
    }

    /**
     * The resolver's own check refuses [path], and in either root of either chat it gives null,
     * also when the system let the test make such a file. Where the contract's shape check
     * already refuses [path], no `FileRef` with it can exist.
     */
    private fun assertRefused(path: String) {
        assertNull("segments of <$path>", FileRefs.segmentsOf(path))
        if (!windows) runCatching { write(store.privateFolder(general), path) }
        for (chat in listOf(general, project)) {
            for (root in listOf(FileRoot.CHAT, FileRoot.PROJECT)) {
                val ref = runCatching { ref(chat, path, root) }.getOrNull() ?: continue
                assertNull("<$path> in $root of $chat", refs.resolve(ref))
            }
        }
    }

    @Test
    fun `a link that points outside the root is refused`() {
        val outside = File(base, "outside").apply { mkdirs() }
        write(outside, "secret.txt")
        val link = File(store.privateFolder(general), "link")
        val made = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess
        assumeTrue("This system did not let the test make a symbolic link", made)
        assertNull(refs.resolve(ref(general, "link/secret.txt")))
        assertNull(refs.resolve(ref(general, "link")))
        assertNull(refs.refOf(general, File(link, "secret.txt")))
        val fileLink = File(store.privateFolder(general), "file-link.txt")
        if (runCatching { Files.createSymbolicLink(fileLink.toPath(), File(outside, "secret.txt").toPath()) }.isSuccess) {
            assertNull(refs.resolve(ref(general, "file-link.txt")))
        }
    }

    @Test
    fun `a junction that points outside the root is refused`() {
        assumeTrue("Junctions are a Windows thing", windows)
        val outside = File(base, "outside").apply { mkdirs() }
        write(outside, "secret.txt")
        val junction = File(store.privateFolder(general), "junction")
        val process = ProcessBuilder("cmd", "/c", "mklink", "/J", junction.path, outside.path).redirectErrorStream(true).start()
        process.inputStream.readBytes()
        val made = process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0 && junction.isDirectory
        assumeTrue("mklink /J did not make a junction", made)
        assertNull(refs.resolve(ref(general, "junction/secret.txt")))
        assertNull(refs.refOf(general, File(junction, "secret.txt")))
        // The control: a junction to a folder inside the root still resolves, so the refusal above is the way out.
        val inner = File(store.privateFolder(general), "inner").apply { mkdirs() }
        write(inner, "kept.txt")
        val innerJunction = File(store.privateFolder(general), "inner-junction")
        val second = ProcessBuilder("cmd", "/c", "mklink", "/J", innerJunction.path, inner.path).redirectErrorStream(true).start()
        second.inputStream.readBytes()
        assumeTrue("mklink /J did not make the second junction", second.waitFor(30, TimeUnit.SECONDS) && second.exitValue() == 0)
        assertNotNull(refs.resolve(ref(general, "inner-junction/kept.txt")))
    }

    @Test
    fun `refOf of a file named with dot-dot that climbs out is null`() {
        write(base, "x.txt")
        assertNull(refs.refOf(general, File(store.privateFolder(general), "a/../../../../x.txt")))
        assertNull(refs.shown(general, File(store.privateFolder(general), "../../../../x.txt").path))
    }

    @Test
    fun `a path that differs only by letter case`() {
        val file = write(store.privateFolder(general), "Docs/Report.txt")
        if (windows) {
            // One file on Windows: it resolves, to the same file, and a root spelled in another case still holds it.
            assertEquals(file.canonicalFile, refs.resolve(ref(general, "docs/report.TXT"))?.canonicalFile)
            val upper = refs.refOf(general, File(file.path.uppercase()))
            assertNotNull(upper)
            assertEquals(file.canonicalFile, refs.resolve(upper!!)?.canonicalFile)
        } else {
            assertNull(refs.resolve(ref(general, "docs/report.TXT")))
        }
        // A sibling folder whose name starts like the root is not inside it.
        val root = store.privateFolder(general)
        val sibling = File(root.parentFile, root.name + "-other").apply { mkdirs() }
        assertNull(refs.refOf(general, write(sibling, "x.txt")))
    }

    @Test
    fun `a ref of another chat does not resolve in this chat's roots`() {
        write(store.privateFolder(project), "only-in-project-chat.txt")
        write(projectFolder, "only-in-project.txt")
        assertNull(refs.resolve(ref(general, "only-in-project-chat.txt")))
        assertNull(refs.resolve(ref(general, "only-in-project.txt", FileRoot.PROJECT)))
        assertNull(refs.resolve(ref("no-such-chat", "only-in-project-chat.txt")))
        assertNull(refs.resolve(ref("..", "x")))
        assertNotNull(refs.resolve(ref(project, "only-in-project-chat.txt")))
    }

    @Test
    fun `PROJECT on a chat with no folder is refused`() {
        write(store.privateFolder(general), "a.txt")
        assertNull(refs.resolve(ref(general, "a.txt", FileRoot.PROJECT)))
        assertNotNull(refs.resolve(ref(general, "a.txt", FileRoot.CHAT)))
        assertNull(refs.resolve(ref(general, "a.txt", FileRoot.UNKNOWN)))
    }

    @Test
    fun `shown gives a relative path for a file in either root and null outside both`() {
        val chatFile = File(store.privateFolder(project), "images/one.png")
        val projectFile = File(projectFolder, "src/app/main.kt")
        assertEquals("images/one.png", refs.shown(project, chatFile.path))
        assertEquals("src/app/main.kt", refs.shown(project, projectFile.path))
        assertEquals("", refs.shown(project, projectFolder.path))
        assertNull(refs.shown(project, "C:\\Windows\\x"))
        assertNull(refs.shown(project, File(base, "outside.txt").path))
        assertNull(refs.shown(project, File(projectFolder, "../outside.txt").path))
        assertNull(refs.shown(project, "relative/path.txt"))
        assertNull(refs.shown(general, projectFile.path))
        assertNull(refs.shown("no-such-chat", projectFile.path))
    }
}
