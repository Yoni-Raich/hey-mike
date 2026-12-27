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

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.EngineKind
import dev.androidagent.core.PendingPick
import dev.androidagent.core.QueuedTurn
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import com.sun.nio.file.ExtendedOpenOption
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.sql.Connection
import java.sql.DriverManager
import java.sql.SQLException

class JvmSessionStoreTest {
    @Test fun editsSurviveRestartAndStaleReplay() = runBlocking {
        val source = store()
        val chat = source.createSession()
        val id = java.util.UUID.randomUUID().toString()
        source.append(ChatMessage(id, chat.id, "user", "first", 123))
        val initial = source.page(0)
        source.updateMessage(id, "second")
        val edit = source.page(initial.cursor)
        assertEquals("second", edit.messages.single().text)
        source.updateMessage(id, "third")
        val latest = source.page(edit.cursor)
        val target = JvmSessionStore(outside).also { opened += it }
        target.merge(initial)
        target.merge(latest)
        target.close()
        JvmSessionStore(outside).use { resumed ->
            val received = resumed.page(0)
            resumed.merge(edit)
            resumed.merge(initial)
            resumed.merge(latest)
            assertEquals("third", resumed.page(0).messages.single().text)
            assertTrue(resumed.page(received.cursor).messages.isEmpty())
            resumed.updateMessage(id, "fourth")
            source.merge(resumed.page(received.cursor))
            assertEquals("fourth", source.page(latest.cursor).messages.single().text)
        }
    }

    private lateinit var root: File
    private lateinit var outside: File
    private val opened = mutableListOf<JvmSessionStore>()

    @Before fun makeFolders() {
        root = Files.createTempDirectory("jvm-session-store").toFile()
        outside = Files.createTempDirectory("jvm-session-project").toFile()
    }

    @After fun removeFolders() {
        opened.forEach { it.close() }
        root.deleteRecursively()
        outside.deleteRecursively()
    }

    private fun store(): JvmSessionStore = JvmSessionStore(root).also { opened += it }

    private fun reopen(store: JvmSessionStore): JvmSessionStore { store.close(); return store() }

    private fun <T> sql(block: (Connection) -> T): T =
        DriverManager.getConnection("jdbc:sqlite:" + File(root, "mike.db").path).use(block)

    private data class Column(val name: String, val type: String, val notNull: Boolean, val default: String?, val pk: Int)

    private fun columns(table: String): List<Column> = sql { db ->
        db.createStatement().use { it.executeQuery("PRAGMA table_info($table)").use { rows ->
            buildList { while (rows.next()) add(Column(rows.getString("name"), rows.getString("type"), rows.getInt("notnull") == 1, rows.getString("dflt_value"), rows.getInt("pk"))) }
        } }
    }

    private data class ForeignKey(val table: String, val from: String, val to: String, val onDelete: String)

    private fun foreignKeys(table: String): List<ForeignKey> = sql { db ->
        db.createStatement().use { it.executeQuery("PRAGMA foreign_key_list($table)").use { rows ->
            buildList { while (rows.next()) add(ForeignKey(rows.getString("table"), rows.getString("from"), rows.getString("to"), rows.getString("on_delete"))) }
        } }
    }

    private fun payloadOf(sessionId: String): String? = sql { db ->
        db.prepareStatement("SELECT payload FROM chat_meta WHERE session=?").use { statement ->
            statement.setString(1, sessionId)
            statement.executeQuery().use { if (it.next()) it.getString(1) else null }
        }
    }

    private fun writePayload(sessionId: String, payload: String) = sql { db ->
        db.prepareStatement("INSERT OR REPLACE INTO chat_meta(session,payload) VALUES(?,?)").use {
            it.setString(1, sessionId); it.setString(2, payload); assertEquals(1, it.executeUpdate())
        }
    }

    @Test fun theSchemaMatchesThePhonesVersionNine() {
        val store = store()
        // Written from LocalSessionStore.Database.onCreate, schema version 9.
        val expected = mapOf(
            "sessions" to listOf(
                Column("id", "TEXT", false, null, 1),
                Column("title", "TEXT", true, null, 0),
                Column("created", "INTEGER", true, null, 0),
                Column("updated", "INTEGER", true, null, 0),
                Column("thread", "TEXT", false, null, 0),
                Column("engine", "TEXT", true, "'CODEX'", 0),
                Column("parked", "TEXT", false, null, 0),
                Column("catch_up", "INTEGER", false, null, 0),
                Column("title_pending", "INTEGER", true, "0", 0),
                Column("parent_session", "TEXT", false, null, 0),
                Column("model", "TEXT", false, null, 0),
                Column("reasoning_effort", "TEXT", false, null, 0),
            ),
            "messages" to listOf(
                Column("id", "TEXT", false, null, 1),
                Column("session", "TEXT", true, null, 0),
                Column("role", "TEXT", true, null, 0),
                Column("text", "TEXT", true, null, 0),
                Column("created", "INTEGER", true, null, 0),
                Column("state", "TEXT", true, null, 0),
                Column("attachments", "TEXT", true, null, 0),
            ),
            "run_queue" to listOf(
                Column("position", "INTEGER", false, null, 1),
                Column("payload", "TEXT", true, null, 0),
            ),
            "composer_drafts" to listOf(
                Column("session", "TEXT", false, null, 1),
                Column("text", "TEXT", true, null, 0),
            ),
            "agent_tasks" to listOf(
                Column("id", "TEXT", false, null, 1),
                Column("payload", "TEXT", true, null, 0),
            ),
        )
        expected.forEach { (table, columns) -> assertEquals(table, columns, columns(table)) }
        // Written from the CREATE statements: the phone's tables and chat_meta.
        val keys = mapOf(
            "sessions" to listOf(ForeignKey("sessions", "parent_session", "id", "SET NULL")),
            "messages" to listOf(ForeignKey("sessions", "session", "id", "CASCADE")),
            "composer_drafts" to listOf(ForeignKey("sessions", "session", "id", "CASCADE")),
            "chat_meta" to listOf(ForeignKey("sessions", "session", "id", "CASCADE")),
        )
        keys.forEach { (table, list) -> assertEquals(table, list, foreignKeys(table)) }
        sql { db ->
            db.createStatement().use { statement ->
                statement.executeQuery("SELECT tbl_name FROM sqlite_master WHERE type='index' AND name='message_session'").use {
                    assertTrue(it.next()); assertEquals("messages", it.getString(1))
                }
                statement.executeQuery("PRAGMA index_info(message_session)").use {
                    assertEquals(listOf("session", "created"), buildList { while (it.next()) add(it.getString("name")) })
                }
                statement.executeQuery("PRAGMA user_version").use { it.next(); assertEquals(9, it.getInt(1)) }
            }
        }
        // Both are settings of the store's own connection.
        assertEquals("1", store.pragma("foreign_keys"))
        assertEquals("wal", store.pragma("journal_mode"))
    }

    @Test fun aChatWithAProjectFolderWorksThere() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val project = File(outside, "project").apply { mkdirs() }
        assertEquals(store.privateFolder(chat.id), store.workspace(chat.id))
        store.update(chat.id) { it.copy(folder = project.path) }
        assertEquals(project, store.workspace(chat.id))
        val chatFolder = File(root, "chats/${chat.id}").canonicalFile
        assertTrue(store.privateFolder(chat.id).canonicalPath.startsWith(chatFolder.path + File.separator))
        assertEquals(File(chatFolder, "workspace"), store.privateFolder(chat.id).canonicalFile)
    }

    @Test fun deletingAProjectChatLeavesTheProjectFolderAlone() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val project = File(outside, "project").apply { mkdirs() }
        val file = File(project, "src/main.kt").apply { parentFile.mkdirs(); writeText("fun main() {}") }
        store.update(chat.id) { it.copy(folder = project.path) }
        val private = store.privateFolder(chat.id)
        store.appendTrace(chat.id, buildJsonObject { put("event", JsonPrimitive("x")) })

        store.deleteSession(chat.id)

        assertTrue(project.isDirectory)
        assertEquals("fun main() {}", file.readText())
        assertEquals(setOf("src"), project.list()!!.toSet())
        assertFalse(private.exists())
        assertFalse(File(root, "chats/${chat.id}").exists())
        assertNull(store.meta.value[chat.id])
    }

    @Test fun aCancelledDeleteStillRemovesTheFolder() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val folder = File(root, "chats/${chat.id}")
        File(store.privateFolder(chat.id), "note.txt").writeText("chat file")
        val deleting = launch(Dispatchers.IO, start = CoroutineStart.LAZY) { store.deleteSession(chat.id) }
        // Unconfined: the collector runs inside the write that drops the chat
        // from the list, so the cancel lands after the rows are gone and before
        // the folder is removed, every time.
        launch(Dispatchers.Unconfined) {
            store.sessions.first { list -> list.none { it.id == chat.id } }
            deleting.cancel()
        }
        deleting.start()
        deleting.join()
        assertTrue(deleting.isCancelled)
        assertNull(store.getSession(chat.id))
        assertFalse(folder.exists())
    }

    @Test fun theTraceOfAProjectChatIsNotWrittenIntoTheProject() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val project = File(outside, "project").apply { mkdirs() }
        store.update(chat.id) { it.copy(folder = project.path) }
        store.appendTrace(chat.id, buildJsonObject { put("event", JsonPrimitive("start")) })
        assertEquals(emptyList<String>(), project.list()!!.toList())
        assertEquals(listOf("""{"event":"start"}"""), File(store.privateFolder(chat.id), "session-trace.jsonl").readLines())
    }

    @Test fun aProjectFolderThatNoLongerExistsDoesNotBreakTheChat() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val gone = File(outside, "gone")
        store.update(chat.id) { it.copy(folder = gone.path) }
        store.append(ChatMessage("m", chat.id, "user", "hello", 5))
        assertEquals(gone, store.workspace(chat.id))
        assertFalse(gone.exists())
        val reopened = reopen(store)
        assertEquals(gone, reopened.workspace(chat.id))
        assertFalse(gone.exists())
        assertEquals("hello", reopened.messages(chat.id).first().single().text)
        assertEquals(chat.id, reopened.getSession(chat.id)!!.id)
    }

    @Test fun metaSurvivesAReopenAndIsRemovedWithItsChat() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val other = store.createSession()
        val meta = ChatMeta(pinned = true, pinOrder = 3, planMode = true, folder = outside.path,
            pendingPick = PendingPick(EngineKind.CLAUDE, "model-b", "low"), seenUntil = 42, permission = "full:sig")
        assertEquals(meta, store.update(chat.id) { meta })
        assertEquals(ChatMeta(pinned = true), store.update(other.id) { it.copy(pinned = true) })
        var reopened = reopen(store)
        assertEquals(mapOf(chat.id to meta, other.id to ChatMeta(pinned = true)), reopened.meta.value)
        assertEquals(meta.copy(seenUntil = 50), reopened.update(chat.id) { it.copy(seenUntil = 50) })
        reopened.deleteSession(chat.id)
        assertEquals(setOf(other.id), reopened.meta.value.keys)
        reopened = reopen(reopened)
        assertEquals(setOf(other.id), reopened.meta.value.keys)
        assertEquals(0, sql { db -> db.createStatement().use { it.executeQuery("SELECT COUNT(*) FROM chat_meta WHERE session='${chat.id}'").use { r -> r.next(); r.getInt(1) } } })
    }

    @Test fun metaOfAChatWithNoneIsAbsent() = runBlocking {
        val store = store()
        val chat = store.createSession()
        assertNull(store.meta.value[chat.id])
        assertEquals(emptyMap<String, ChatMeta>(), reopen(store).meta.value)
    }

    @Test fun updateOnAnUnknownChatFails() {
        val store = store()
        assertThrows(IllegalStateException::class.java) {
            runBlocking { store.update("0f8c3a52-6f7e-4d8a-9b1c-2d3e4f5a6b7c") { it.copy(pinned = true) } }
        }
        assertEquals(emptyMap<String, ChatMeta>(), store.meta.value)
    }

    @Test fun anUnreadableMetaPayloadReadsAsDefaults() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.update(chat.id) { it.copy(pinned = true) }
        store.close()
        sql { db -> db.prepareStatement("UPDATE chat_meta SET payload='not json' WHERE session=?").use { it.setString(1, chat.id); assertEquals(1, it.executeUpdate()) } }
        val reopened = store()
        assertEquals(chat.id, reopened.getSession(chat.id)!!.id)
        assertEquals(ChatMeta(), reopened.meta.value[chat.id] ?: ChatMeta())
        assertEquals(ChatMeta(planMode = true), reopened.update(chat.id) { it.copy(planMode = true) })
    }

    @Test fun anUnknownEngineInAPendingPickKeepsTheFolder() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.close()
        val project = File(outside, "project").apply { mkdirs() }
        writePayload(chat.id, """{"folder":${JsonPrimitive(project.path)},"pinned":true,"pendingPick":{"engine":"GEMINI"}}""")
        val reopened = store()
        val meta = reopened.meta.value.getValue(chat.id)
        assertEquals(project.path, meta.folder)
        assertTrue(meta.pinned)
        assertNull(meta.pendingPick)
        assertEquals(project, reopened.workspace(chat.id))
    }

    @Test fun aFieldOfTheWrongTypeFallsBackAlone() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.close()
        writePayload(chat.id, """{"pinned":"yes","planMode":true}""")
        assertEquals(ChatMeta(pinned = false, planMode = true), store().meta.value[chat.id])
    }

    @Test fun aProjectFolderInsideTheStoreIsRefused() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val other = store.createSession()
        val project = File(outside, "project").apply { mkdirs() }
        val good = store.update(chat.id) { it.copy(folder = project.path, pinned = true) }
        val before = store.meta.value
        val stored = payloadOf(chat.id)
        val inOtherChat = File(root, "chats/${other.id}/workspace/proj")
        val bad = listOf(root.path, File(root, "chats/..").path, inOtherChat.path, "proj")
        bad.forEach { folder ->
            assertThrows(folder, IllegalArgumentException::class.java) {
                runBlocking { store.update(chat.id) { it.copy(folder = folder, planMode = true) } }
            }
            assertEquals(folder, before, store.meta.value)
            assertEquals(folder, stored, payloadOf(chat.id))
        }
        assertFalse(inOtherChat.exists())
        assertEquals(project, store.workspace(chat.id))
        assertEquals(mapOf(chat.id to good), reopen(store).meta.value)
    }

    @Test fun aChatWithABadStoredFolderCanStillBeUpdated() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.close()
        // Only a write made behind the store's back can store such a folder.
        val inside = File(root, "chats/elsewhere").path
        writePayload(chat.id, """{"folder":${JsonPrimitive(inside)}}""")
        val reopened = store()
        assertEquals(ChatMeta(pinned = true, folder = inside), reopened.update(chat.id) { it.copy(pinned = true) })
        assertEquals(ChatMeta(pinned = true, folder = inside, seenUntil = 9), reopened.update(chat.id) { it.copy(seenUntil = 9) })
        val stored = payloadOf(chat.id)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { reopened.update(chat.id) { it.copy(folder = root.path) } }
        }
        assertEquals(stored, payloadOf(chat.id))
        assertEquals(inside, reopened.meta.value.getValue(chat.id).folder)
    }

    @Test fun aFolderPathTheSystemRejectsIsRefused() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val store = store()
        val chat = store.createSession()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { store.update(chat.id) { it.copy(folder = "C:\\a<b") } }
        }
        assertNull(store.meta.value[chat.id])
    }

    @Test fun aClosedStoreRefusesEverything() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val parent = store.createSession()
        store.append(ChatMessage("m", chat.id, "user", "hello", 5))
        store.update(chat.id) { it.copy(pinned = true) }
        val held = store.messages(chat.id)
        val sessions = store.sessions.value
        val meta = store.meta.value
        val messages = held.first()
        store.close()
        val before = root.walkTopDown().toSet()
        val fresh = java.util.UUID.randomUUID().toString()
        val trace = buildJsonObject { put("event", JsonPrimitive("x")) }
        val task = dev.androidagent.core.SessionAgentTask("t1", "request", parent.id, "Task", "do it", EngineKind.CODEX, createdAt = 1)
        val calls: List<Pair<String, suspend () -> Any?>> = listOf(
            "workspace" to { store.workspace(fresh) },
            "privateFolder" to { store.privateFolder(fresh) },
            "appendTrace" to { store.appendTrace(fresh, trace) },
            "createSession" to { store.createSession() },
            "createChildSession" to { store.createChildSession(parent.id, EngineKind.CODEX, "Child") },
            "setParent" to { store.setParent(chat.id, parent.id) },
            "setModelChoice" to { store.setModelChoice(chat.id, "model", "high") },
            "saveAgentTask" to { store.saveAgentTask(task) },
            "append" to { store.append(ChatMessage("n", chat.id, "user", "late", 6)) },
            "updateMessage" to { store.updateMessage("m", "late", "complete") },
            "setThread" to { store.setThread(chat.id, "thread") },
            "setEngine" to { store.setEngine(chat.id, EngineKind.CLAUDE) },
            "markCaughtUp" to { store.markCaughtUp(chat.id) },
            "oweFrom" to { store.oweFrom(chat.id, 1) },
            "saveQueuedTurns" to { store.saveQueuedTurns(emptyList()) },
            "rename" to { store.rename(chat.id, "name") },
            "setAutomaticTitle" to { store.setAutomaticTitle(chat.id, "title", true) },
            "deleteSession" to { store.deleteSession(chat.id) },
            "saveComposerDraft" to { store.saveComposerDraft(chat.id, "draft") },
            "update" to { store.update(chat.id) { it.copy(planMode = true) } },
        )
        calls.forEach { (name, call) ->
            val error = assertThrows(name, IllegalStateException::class.java) { runBlocking { call() } }
            assertTrue("$name: ${error.message}", error.message!!.contains("closed"))
        }
        assertEquals(before, root.walkTopDown().toSet())
        assertEquals(sessions, store.sessions.value)
        assertEquals(meta, store.meta.value)
        assertEquals(messages, held.first())
    }

    @Test fun theDatabaseSyncsOnlyAtCheckpoints() {
        // NORMAL: with WAL, a power cut may lose the last writes, never the database.
        assertEquals("1", store().pragma("synchronous"))
    }

    @Test fun aMetaPayloadWithUnknownFieldsKeepsTheKnownOnes() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.update(chat.id) { it.copy(pinned = true) }
        store.close()
        sql { db -> db.prepareStatement("UPDATE chat_meta SET payload=? WHERE session=?").use {
            it.setString(1, """{"pinned":true,"pinOrder":7,"future":{"x":1},"folder":"/work"}""")
            it.setString(2, chat.id)
            assertEquals(1, it.executeUpdate())
        } }
        assertEquals(ChatMeta(pinned = true, pinOrder = 7, folder = "/work"), store().meta.value[chat.id])
    }

    @Test fun anUnknownStoredEngineFallsBackToCodex() = runBlocking {
        val store = store()
        val chat = store.createSession(EngineKind.CLAUDE)
        store.close()
        sql { db -> db.prepareStatement("UPDATE sessions SET engine='GEMINI' WHERE id=?").use { it.setString(1, chat.id); it.executeUpdate() } }
        assertEquals(EngineKind.CODEX, store().getSession(chat.id)!!.engine)
    }

    @Test fun aDatabaseWithExtraColumnsFromANewerBuildOpens() = runBlocking {
        val store = store()
        val chat = store.createSession()
        store.append(ChatMessage("m", chat.id, "user", "hello", 5))
        store.close()
        sql { db -> db.createStatement().use {
            it.execute("ALTER TABLE sessions ADD COLUMN future TEXT")
            it.execute("PRAGMA user_version=12")
        } }
        val reopened = store()
        assertEquals(listOf(chat.id), reopened.sessions.value.map { it.id })
        val other = reopened.createSession()
        assertEquals(setOf(chat.id, other.id), reopened.sessions.value.map { it.id }.toSet())
        assertEquals("hello", reopened.messages(chat.id).first().single().text)
        assertEquals(12, sql { db -> db.createStatement().use { it.executeQuery("PRAGMA user_version").use { r -> r.next(); r.getInt(1) } } })
    }

    @Test fun writersAtTheSameTimeLoseNothing() = runBlocking {
        val store = store()
        val chat = store.createSession()
        val ids = (0 until 8).map { "m$it" }
        ids.forEach { store.append(ChatMessage(it, chat.id, "assistant", "", 1, state = "streaming")) }
        // Held from before the writers, so a write lost in memory shows here
        // even when the database has it.
        val live = store.messages(chat.id)
        coroutineScope {
            ids.forEach { id ->
                launch(Dispatchers.IO) { repeat(200) { n -> store.updateMessage(id, "$id-$n", if (n == 199) "complete" else "streaming") } }
            }
            launch(Dispatchers.IO) { repeat(200) { n -> store.saveComposerDraft(chat.id, "draft $n") } }
            launch(Dispatchers.IO) { repeat(200) { n -> store.saveQueuedTurns(List(n % 4) { QueuedTurn(id = "q$it", sessionId = chat.id, prompt = "turn $n") }) } }
        }
        val expected = ids.map { "$it-199" }
        assertEquals(expected, live.first().map { it.text })
        assertEquals(List(8) { "complete" }, live.first().map { it.state })
        assertEquals(expected, reopen(store).messages(chat.id).first().map { it.text })
        assertEquals("draft 199", opened.last().composerDraft(chat.id))
        assertEquals(List(3) { "turn 199" }, opened.last().loadQueuedTurns().map { it.prompt })
    }

    @Test fun aSecondStoreOnTheSameFolderIsRefused() {
        store()
        val error = assertThrows(IllegalStateException::class.java) { JvmSessionStore(root) }
        assertTrue(error.message, error.message!!.contains("in use"))
    }

    @Test fun closeReleasesTheFolder() = runBlocking {
        val store = store()
        store.append(ChatMessage("m", store.createSession().id, "user", "hello", 5))
        store.close()
        store.close()
        JvmSessionStore(root).close()
        assertTrue(root.deleteRecursively())
        assertFalse(root.exists())
    }

    @Test fun aStoreThatFailsToOpenReleasesTheFolder() {
        // A version 9 file whose sessions table lacks columns the load query
        // reads: the open fails after the lock is taken and the database opened.
        sql { db -> db.createStatement().use {
            it.execute("CREATE TABLE sessions(id TEXT PRIMARY KEY,title TEXT NOT NULL,created INTEGER NOT NULL,updated INTEGER NOT NULL)")
            it.execute("CREATE TABLE messages(id TEXT PRIMARY KEY,session TEXT NOT NULL,role TEXT NOT NULL,text TEXT NOT NULL,created INTEGER NOT NULL,state TEXT NOT NULL,attachments TEXT NOT NULL)")
            it.execute("PRAGMA user_version=9")
        } }
        val first = runCatching { JvmSessionStore(root).also { opened += it } }.exceptionOrNull()
        val second = runCatching { JvmSessionStore(root).also { opened += it } }.exceptionOrNull()
        assertTrue(first is SQLException)
        assertEquals(second.toString(), first!!.javaClass, second!!.javaClass)
        assertFalse(second.message!!, second.message!!.contains("in use"))
        assertTrue(root.deleteRecursively())
    }

    // NOSHARE_DELETE is a Windows option: other systems refuse it when the file is opened.
    private fun holdOpen(file: File): FileChannel = FileChannel.open(file.toPath(), StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE)

    @Test fun aFileThatCannotBeDeletedDoesNotStopTheRest() = runBlocking {
        // Windows refuses to delete a file held open without delete sharing;
        // other systems allow it, and there this test cannot be set up.
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val probe = File(outside, "probe").apply { writeText("x") }
        val deletable = holdOpen(probe).use { probe.delete() }
        assumeTrue(!deletable)

        val store = store()
        val chat = store.createSession()
        val folder = store.privateFolder(chat.id)
        // Listed in name order on NTFS: the held file comes first.
        val held = File(folder, "a-held.txt").apply { writeText("held") }
        val other = File(folder, "b-other.txt").apply { writeText("other") }
        holdOpen(held).use {
            store.deleteSession(chat.id)
            assertFalse(other.exists())
            assertTrue(held.exists())
        }
        assertNull(store.getSession(chat.id))
        assertFalse(store.sessions.value.any { it.id == chat.id })
        assertFalse(reopen(store).sessions.value.any { it.id == chat.id })
    }

    @Test fun aChatIdThatIsNotAUuidIsRefused() {
        val store = store()
        val before = root.walkTopDown().toSet()
        listOf("..", "", "a/b").forEach { id ->
            assertThrows(id, IllegalArgumentException::class.java) { store.workspace(id) }
            assertThrows(id, IllegalArgumentException::class.java) { store.privateFolder(id) }
            assertThrows(id, IllegalArgumentException::class.java) {
                runBlocking { store.appendTrace(id, buildJsonObject { put("event", JsonPrimitive("x")) }) }
            }
            assertThrows(id, IllegalArgumentException::class.java) { runBlocking { store.deleteSession(id) } }
        }
        assertEquals(before, root.walkTopDown().toSet())
    }
}
