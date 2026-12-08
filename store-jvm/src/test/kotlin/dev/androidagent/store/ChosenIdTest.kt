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

package dev.androidagent.store

import dev.androidagent.core.EngineKind
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.AclEntry
import java.nio.file.attribute.AclEntryPermission
import java.nio.file.attribute.AclEntryType
import java.nio.file.attribute.AclFileAttributeView
import java.nio.file.attribute.PosixFilePermissions

/** `createSession(engine, id)`: the node chooses the chat's id. */
class ChosenIdTest {
    private lateinit var parent: File
    private lateinit var root: File
    private lateinit var store: JvmSessionStore

    @Before fun open() {
        parent = Files.createTempDirectory("chosen-id").toFile()
        // A path with a space and Hebrew letters, as this user's folders have.
        root = File(parent, "שולחן העבודה").apply { mkdirs() }
        store = JvmSessionStore(root)
    }

    @After fun close() {
        store.close()
        parent.deleteRecursively()
    }

    @Test fun `a chosen id is used`() = runBlocking {
        val chat = store.createSession(EngineKind.CLAUDE, "chat-1_A")
        assertEquals("chat-1_A", chat.id)
        assertEquals(EngineKind.CLAUDE, chat.engine)
        assertFalse(chat.hasMessages)
        assertEquals(chat, store.getSession("chat-1_A"))
        assertEquals(chat, store.sessions.value.single())
        assertTrue(store.privateFolder(chat.id).isDirectory)
    }

    @Test fun `a taken id fails`() = runBlocking {
        val first = store.createSession(EngineKind.CODEX, "taken")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CLAUDE, "taken") } }
        // Another case is the same folder on Windows: taken too.
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CLAUDE, "TAKEN") } }
        assertEquals(listOf(first), store.sessions.value)
        assertEquals(EngineKind.CODEX, store.getSession("taken")!!.engine)
    }

    @Test fun `an id that is not plain fails`() {
        val before = root.walkTopDown().toSet()
        val bad = listOf("../x", "", "a b", "a".repeat(65), "-a", "_a", "a.b", "a/b", "a\\b", "C:x", "CON", "nul", "Com1", "lpt9", "שלום")
        bad.forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CODEX, id) } }
        }
        assertTrue(store.sessions.value.isEmpty())
        assertEquals(before, root.walkTopDown().toSet())
    }

    @Test fun `a 64-character id is plain`() = runBlocking {
        val id = "a".repeat(64)
        assertEquals(id, store.createSession(EngineKind.CODEX, id).id)
    }

    @Test fun `the chat's folders are under the store's root`() = runBlocking {
        val chat = store.createSession(EngineKind.CODEX, "inside")
        val chats = File(root, "chats").canonicalFile
        val private = store.privateFolder(chat.id).canonicalFile
        assertEquals(File(chats, "inside/workspace"), private)
        assertEquals(private, store.workspace(chat.id).canonicalFile)
    }

    // Ids are compared, not file systems: these hold on every system, and on
    // Windows they keep "AB" out of the folder of "ab".

    @Test fun `deleting an id that differs only in case leaves the chat and its folder`() = runBlocking {
        val chat = store.createSession(EngineKind.CODEX, "ab")
        val note = File(store.privateFolder(chat.id), "note.txt").apply { writeText("keep") }
        store.appendTrace(chat.id, kotlinx.serialization.json.buildJsonObject { put("event", kotlinx.serialization.json.JsonPrimitive("start")) })
        store.deleteSession("AB")
        assertEquals(chat, store.getSession("ab"))
        assertEquals("keep", note.readText())
        assertTrue(File(store.privateFolder("ab"), "session-trace.jsonl").isFile)
    }

    @Test fun `an id that differs only in case reaches no folder`() = runBlocking {
        val chat = store.createSession(EngineKind.CODEX, "ab")
        val before = root.walkTopDown().toSet()
        assertThrows(IllegalArgumentException::class.java) { store.privateFolder("AB") }
        assertThrows(IllegalArgumentException::class.java) { store.workspace("AB") }
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { store.appendTrace("AB", kotlinx.serialization.json.buildJsonObject {}) }
        }
        assertEquals(before, root.walkTopDown().toSet())
        assertEquals(chat, store.getSession("ab"))
    }

    @Test fun `an id of no chat reaches no folder`() = runBlocking {
        val before = root.walkTopDown().toSet()
        assertThrows(IllegalArgumentException::class.java) { store.privateFolder("nobody") }
        assertThrows(IllegalArgumentException::class.java) { store.workspace("nobody") }
        store.deleteSession("nobody")
        assertEquals(before, root.walkTopDown().toSet())
    }

    @Test fun `an id whose folder still holds files of a deleted chat is taken`() = runBlocking {
        // As a delete that could not remove a file leaves it.
        val left = File(root, "chats/reused/workspace").apply { mkdirs() }
        File(left, "held.txt").writeText("old")
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CODEX, "reused") } }
        assertTrue(store.sessions.value.isEmpty())
        assertEquals("old", File(left, "held.txt").readText())
        // An empty folder adopts nothing: the id can be used.
        File(left, "held.txt").delete()
        assertEquals("reused", store.createSession(EngineKind.CODEX, "reused").id)
    }

    @Test fun `deleting an id of no chat leaves files planted in its folder`() = runBlocking {
        // A folder of that exact id, with no chat: only a delete of a chat removes a folder.
        val planted = File(root, "chats/ghost/workspace/x").apply { parentFile!!.mkdirs(); writeText("planted") }
        store.deleteSession("ghost")
        assertEquals("planted", planted.readText())
    }

    @Test fun `a leftover folder that cannot be looked into refuses the id`() = runBlocking {
        val locked = File(root, "chats/locked/workspace/inner").apply { mkdirs() }
        val undo = lockAgainstListing(locked)
        try {
            assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CODEX, "locked") } }
            assertTrue(store.sessions.value.isEmpty())
        } finally {
            undo()
        }
    }

    @Test fun `a junction in a leftover folder refuses the id and is not entered`() = runBlocking {
        assumeTrue("Junctions are made on Windows only.", System.getProperty("os.name").startsWith("Windows"))
        val target = File(parent, "outside").apply { mkdirs() }
        // An empty target: entering the junction would find nothing and let the id through.
        val junction = File(root, "chats/joined/workspace/link")
        junction.parentFile!!.mkdirs()
        val made = ProcessBuilder("cmd", "/c", "mklink", "/J", junction.path, target.path)
            .redirectErrorStream(true).start().let { it.inputStream.readBytes(); it.waitFor() == 0 }
        assumeTrue("This system did not make the junction.", made)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CODEX, "joined") } }
        assertTrue(store.sessions.value.isEmpty())
        assertTrue(target.isDirectory)
    }

    @Test fun `a link in a leftover folder refuses the id`() = runBlocking {
        val target = File(parent, "outside").apply { mkdirs() }
        val link = File(root, "chats/linked/workspace/link")
        link.parentFile!!.mkdirs()
        assumeTrue("This account may not make links.", runCatching { Files.createSymbolicLink(link.toPath(), target.toPath()) }.isSuccess)
        assertThrows(IllegalArgumentException::class.java) { runBlocking { store.createSession(EngineKind.CODEX, "linked") } }
        assertTrue(store.sessions.value.isEmpty())
        assertTrue(Files.exists(link.toPath(), LinkOption.NOFOLLOW_LINKS))
    }

    /**
     * Make [folder] impossible to list for this account, and return what undoes
     * it. Skips the test where that cannot be done (a superuser reads anyway).
     */
    private fun lockAgainstListing(folder: File): () -> Unit {
        val path = folder.toPath()
        val acl = Files.getFileAttributeView(path, AclFileAttributeView::class.java)
        val undo: () -> Unit = if (acl != null) {
            val before = acl.acl
            val deny = AclEntry.newBuilder()
                .setType(AclEntryType.DENY)
                .setPrincipal(Files.getOwner(path))
                .setPermissions(AclEntryPermission.LIST_DIRECTORY, AclEntryPermission.READ_DATA)
                .build()
            acl.acl = listOf(deny) + before
            val restore: () -> Unit = { acl.acl = before }
            restore
        } else {
            val before = Files.getPosixFilePermissions(path)
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("---------"))
            val restore: () -> Unit = { Files.setPosixFilePermissions(path, before) }
            restore
        }
        val listable = runCatching { Files.newDirectoryStream(path).use { it.toList() } }.isSuccess
        if (listable) undo()
        assumeTrue("This account can list any folder.", !listable)
        return undo
    }

    @Test fun `a chosen id survives a restart and is deleted like any chat`() = runBlocking {
        store.createSession(EngineKind.CODEX, "kept")
        store.close()
        store = JvmSessionStore(root)
        assertEquals("kept", store.getSession("kept")!!.id)
        val folder = store.privateFolder("kept").parentFile!!
        store.deleteSession("kept")
        assertTrue(store.sessions.value.isEmpty())
        assertFalse(folder.exists())
    }
}
