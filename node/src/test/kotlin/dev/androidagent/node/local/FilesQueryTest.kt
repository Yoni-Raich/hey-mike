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
import dev.androidagent.node.FileEntry
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class FilesQueryTest {
    @get:Rule val temp = TemporaryFolder()

    private var opened: LocalNodeHarness? = null

    private fun TestScope.harness(): LocalNodeHarness = LocalNodeHarness(this, temp.root).also { opened = it }

    @After
    fun close() {
        opened?.close()
    }

    /** A chat [id]; with [project] it works in that folder. */
    private suspend fun LocalNodeHarness.chat(id: String, project: File? = null): String {
        // The node removes blank chats when it starts: let it start before the chat is made.
        quiet()
        store.createSession(EngineKind.CODEX, id)
        if (project != null) store.update(id) { it.copy(folder = project.absolutePath) }
        quiet()
        return id
    }

    private suspend fun LocalNodeHarness.list(chatId: String, root: FileRoot, folder: String = ""): QueryResult = node.ask(Query.Files(chatId, root, folder))

    private fun QueryResult.entries(): List<FileEntry> = (this as QueryResult.Files).entries

    private fun QueryResult.names(): List<String> = entries().map { it.ref.name }

    @Test
    fun `the chat root lists the private folder, the project root the project folder`() = runTest {
        val h = harness()
        val project = File(temp.root, "פרויקט שלי").apply { mkdirs() }
        File(project, "main.kt").writeText("fun main() {}")
        val id = h.chat("c1", project)
        File(h.store.privateFolder(id), "note.txt").writeText("mine")

        val chat = h.list(id, FileRoot.CHAT)
        assertEquals(listOf("note.txt"), chat.names())
        assertEquals(FileRef(id, FileRoot.CHAT, "note.txt", "note.txt", 4, "text/plain"), chat.entries().single().ref)
        assertNull(chat.entries().single().change)
        assertFalse((chat as QueryResult.Files).truncated)

        val inProject = h.list(id, FileRoot.PROJECT)
        assertEquals(listOf("main.kt"), inProject.names())
        assertEquals(FileRoot.PROJECT, inProject.entries().single().ref.root)

        // A chat with no project folder has an empty project root, and no error.
        val general = h.chat("c2")
        assertEquals(QueryResult.Files(emptyList()), h.list(general, FileRoot.PROJECT))
        // A chat that is not there is NOT_FOUND.
        assertEquals(RefusalCode.NOT_FOUND, (h.list("nobody", FileRoot.CHAT) as QueryResult.Failed).code)
    }

    @Test
    fun `folders come first, then names without letter case, and a subfolder lists its own entries`() = runTest {
        val h = harness()
        val id = h.chat("c1")
        val private = h.store.privateFolder(id)
        File(private, "b.txt").writeText("b")
        File(private, "A.txt").writeText("a")
        File(private, "zeta").mkdirs()
        File(private, "Alpha").mkdirs()
        File(private, "Alpha/inner.txt").writeText("i")
        val top = h.list(id, FileRoot.CHAT)
        assertEquals(listOf("Alpha", "zeta", "A.txt", "b.txt"), top.names())
        assertEquals(listOf(true, true, false, false), top.entries().map { it.isDirectory })
        val inner = h.list(id, FileRoot.CHAT, "Alpha").entries().single()
        assertEquals("Alpha/inner.txt", inner.ref.path)
        assertEquals(File(private, "Alpha/inner.txt").lastModified(), inner.modifiedAt)
        // A folder that is not there lists nothing.
        assertEquals(QueryResult.Files(emptyList()), h.list(id, FileRoot.CHAT, "missing"))
    }

    @Test
    fun `501 files give 500 and truncated`() = runTest {
        val h = harness()
        val id = h.chat("c1")
        val private = h.store.privateFolder(id)
        for (n in 0 until 501) File(private, "f%03d.txt".format(n)).writeText("x")
        val result = h.list(id, FileRoot.CHAT) as QueryResult.Files
        assertEquals(500, result.entries.size)
        assertTrue(result.truncated)
        assertEquals("f000.txt", result.entries.first().ref.name)
        assertEquals("f499.txt", result.entries.last().ref.name)
    }

    @Test
    fun `git is not listed`() = runTest {
        val h = harness()
        val project = File(temp.root, "repo").apply { mkdirs() }
        File(project, ".git").mkdirs()
        File(project, ".env").writeText("hidden")
        File(project, "README.md").writeText("read me")
        val id = h.chat("c1", project)
        assertEquals(listOf("README.md"), h.list(id, FileRoot.PROJECT).names())
    }

    @Test
    fun `a folder argument that leaves the root gives Refused or empty as FileRefs decides, never a listing outside`() = runTest {
        val h = harness()
        val outside = File(temp.root, "outside").apply { mkdirs() }
        File(outside, "secret.txt").writeText("secret")
        val id = h.chat("c1")
        val private = h.store.privateFolder(id)
        File(private, "a").mkdirs()

        // Names FileRefs refuses: the shape check of the contract lets `\` and `:` through.
        for (folder in listOf("a\\..\\..", "a\\..", "C:", "CON", "a.")) {
            val result = h.list(id, FileRoot.CHAT, folder)
            assertEquals(folder, RefusalCode.INVALID, (result as QueryResult.Failed).code)
        }
        // An absolute path in the folder is refused the same way.
        val absolute = outside.absolutePath.replace('\\', '/').trimStart('/')
        val asked = h.list(id, FileRoot.CHAT, absolute)
        assertTrue(asked !is QueryResult.Files || (asked as QueryResult.Files).entries.isEmpty())

        // A link inside the root to a folder outside: not listed, and listing through it gives nothing.
        val link = File(private, "link")
        val made = runCatching { Files.createSymbolicLink(link.toPath(), outside.toPath()) }.isSuccess || junction(link, outside)
        assumeTrue("No link or junction could be made here", made)
        assertEquals(listOf("a"), h.list(id, FileRoot.CHAT).names())
        val through = h.list(id, FileRoot.CHAT, "link")
        assertEquals(QueryResult.Files(emptyList()), through)
    }

    @Test
    fun `localFile of a listed entry is that file, of a made-up ref is null`() = runTest {
        val h = harness()
        val id = h.chat("c1")
        val file = File(h.store.privateFolder(id), "report.txt").apply { writeText("report") }
        val listed = h.list(id, FileRoot.CHAT).entries().single().ref
        assertEquals(file.canonicalFile, h.node.localFile(listed))
        assertNull(h.node.localFile(FileRef(id, FileRoot.CHAT, "made-up.txt", "made-up.txt", 1)))
        assertNull(h.node.localFile(FileRef("nobody", FileRoot.CHAT, "report.txt", "report.txt", 6)))
        // A folder is not a file.
        File(h.store.privateFolder(id), "sub").mkdirs()
        val folder = h.list(id, FileRoot.CHAT).entries().first { it.isDirectory }.ref
        assertNull(h.node.localFile(folder))
    }

    @Test
    fun `names with spaces and Hebrew letters round-trip`() = runTest {
        val h = harness()
        val project = File(temp.root, "שולחן העבודה/my project").apply { mkdirs() }
        val folder = File(project, "תיקייה עם רווח").apply { mkdirs() }
        val file = File(folder, "קובץ חדש.txt").apply { writeText("שלום") }
        val id = h.chat("c1", project)
        val top = h.list(id, FileRoot.PROJECT).entries().single()
        assertEquals("תיקייה עם רווח", top.ref.path)
        assertTrue(top.isDirectory)
        val inner = h.list(id, FileRoot.PROJECT, top.ref.path).entries().single()
        assertEquals("תיקייה עם רווח/קובץ חדש.txt", inner.ref.path)
        assertEquals(file.length(), inner.ref.sizeBytes)
        assertEquals(file.canonicalFile, h.node.localFile(inner.ref))
    }

    private fun junction(link: File, target: File): Boolean {
        if (File.separatorChar != '\\') return false
        val process = ProcessBuilder("cmd", "/c", "mklink", "/J", link.path, target.path).redirectErrorStream(true).start()
        return process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0 && link.isDirectory
    }
}
