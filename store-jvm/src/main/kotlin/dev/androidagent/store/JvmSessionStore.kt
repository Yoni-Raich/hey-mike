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

import dev.androidagent.core.ChatBranchStore
import dev.androidagent.core.ChatCopy
import dev.androidagent.core.ChatFolderCopy
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.SyncDatabase
import dev.androidagent.core.SyncJoinStore
import dev.androidagent.core.SyncPage
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatMeta
import dev.androidagent.core.ChatMetaStore
import dev.androidagent.core.ChatSession
import dev.androidagent.core.ChatTitles
import dev.androidagent.core.EngineKind
import dev.androidagent.core.EngineSwitch
import dev.androidagent.core.ParkedThread
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.core.SessionStore
import dev.androidagent.core.TurnPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.sql.Connection
import java.sql.DriverManager
import java.sql.ResultSet
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The desktop node's chats, in one SQLite file. It keeps the phone's
 * `LocalSessionStore` tables (schema version 9) and its behaviour, so the
 * same tests run against both, and adds `chat_meta` for [ChatMeta].
 *
 * Under [root]: the database `mike.db`, its lock `mike.lock`, and one
 * private folder per chat, `chats/<id>/workspace`. A chat with a project
 * folder works there, but the store never writes into or deletes anything
 * in a project folder.
 *
 * Only one store may use a [root] at a time: a second one, in this process
 * or another, is refused until the first is closed.
 */
class JvmSessionStore(root: File) : SessionStore, ChatMetaStore, AutoCloseable, ChatSyncStore {
    private val base = File(root, "chats")
    private val lockChannel: FileChannel
    private val fileLock: FileLock
    private val db: Connection
    /** [root] as its canonical and its real path: no project folder may be either one or under it. */
    private val rootPaths: List<Path>
    private val lock = Mutex()
    @Volatile private var closed = false
    private val streams = ConcurrentHashMap<String, MutableStateFlow<List<ChatMessage>>>()
    private val sessionStream: MutableStateFlow<List<ChatSession>>
    private val metaStream: MutableStateFlow<Map<String, ChatMeta>>
    override val sessions: StateFlow<List<ChatSession>>
    override val meta: StateFlow<Map<String, ChatMeta>>

    init {
        base.mkdirs()
        lockChannel = FileChannel.open(File(root, "mike.lock").toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val held = try { lockChannel.tryLock() } catch (_: OverlappingFileLockException) { null }
        if (held == null) {
            lockChannel.close()
            throw IllegalStateException("The database in $root is in use by another store.")
        }
        fileLock = held
        // From here on a failure must give back the database and the lock, or
        // the folder stays "in use" until this process ends.
        var connection: Connection? = null
        try {
            connection = openDatabase(File(root, "mike.db"))
            db = connection
            transaction {
                val first = query("SELECT 1 FROM sqlite_master WHERE name='sync_messages'") { !it.next() }
                ChatSyncStore.schema.forEach { exec(it) }
                SyncJoinStore.schema.forEach { exec(it) }
                ChatBranchStore.schema.forEach { exec(it) }
                if (first) exec(ChatSyncStore.backfill)
            }
            rootPaths = listOf(root.canonicalFile.toPath(), root.toPath().toRealPath()).distinct()
            sessionStream = MutableStateFlow(loadSessions())
            sessions = sessionStream.asStateFlow()
            metaStream = MutableStateFlow(loadMeta())
            meta = metaStream.asStateFlow()
        } catch (t: Throwable) {
            runCatching { connection?.close() }
            runCatching { fileLock.release() }
            runCatching { lockChannel.close() }
            throw t
        }
    }

    /** The tables of full sync, for the shared rules in `:core`. */
    val sync: SyncDatabase = object : SyncDatabase {
        private val sql = object : SyncDatabase.Sql {
            override fun rows(sql: String, vararg args: String) = query(sql, *args) { rows ->
                val width = rows.metaData.columnCount
                buildList {
                    while (rows.next()) add(List(width) { i ->
                        rows.getObject(i + 1).let { if (it is Number) it.toLong() else it }
                    })
                }
            }

            override fun change(sql: String, vararg args: Any?) = exec(sql, *args)
        }

        override suspend fun <T> atomic(block: SyncDatabase.Sql.() -> T): T = mutate {
            transaction { block(sql) }
        }
    }

    val joins = SyncJoinStore(sync)
    private val branches = ChatBranchStore(sync)

    override suspend fun saveTurnPoint(point: TurnPoint) = branches.save(point)
    override suspend fun lastSaid(sessionId: String) = branches.lastSaid(sessionId)
    override suspend fun turnPoints(sessionId: String): List<TurnPoint> = branches.points(sessionId)
    override suspend fun replaceFrom(messageId: String, replacement: ChatMessage) {
        branches.replaceFrom(messageId, replacement)
        mutate { refresh(replacement.sessionId) }
    }
    /** The new chat works in the same project folder; only the private folder is copied. */
    override suspend fun copySession(sessionId: String, messageId: String, inclusive: Boolean, title: String): ChatCopy {
        checkOpen()
        val from = chatDirectory(sessionId)
        val id = UUID.randomUUID().toString()
        val to = privateDirectory(id)
        val source = meta.value[sessionId] ?: ChatMeta()
        // Its permission level is signed for the first chat, so the new one starts at the default.
        val own = ChatMeta(folder = source.folder, planMode = source.planMode)
        var made = false
        try {
            val shown = mutate { loadMessages(sessionId) }.flatMapTo(mutableSetOf()) { it.attachmentPaths }
            val leftOut = withContext(Dispatchers.IO) { ChatFolderCopy().copy(from, to, shown).also { to.mkdirs() } }
            branches.copy(sessionId, messageId, inclusive, id, title, System.currentTimeMillis(), {
                change("INSERT INTO chat_meta(session,payload) VALUES(?,?)", id, mergeChatMeta(null, ChatMeta(), own))
                made = true
            }) { ChatFolderCopy.moved(it, from, to) }
            return ChatCopy(mutate { refresh(); metaStream.value = loadMeta(); sessionStream.value.first { it.id == id } }, leftOut)
        } catch (failed: Throwable) {
            if (!made) withContext(NonCancellable + Dispatchers.IO) { runCatching { removeTree(to.parentFile!!.toPath(), base.toPath().toRealPath()) } }
            throw failed
        }
    }

    private fun openDatabase(file: File): Connection {
        val connection = DriverManager.getConnection("jdbc:sqlite:" + file.path)
        try {
            connection.createStatement().use { s ->
                s.execute("PRAGMA foreign_keys=ON")
                s.execute("PRAGMA journal_mode=WAL")
                // With WAL, NORMAL syncs at checkpoints, not on every streaming
                // flush: a power cut may lose the last moments of a reply, never the database.
                s.execute("PRAGMA synchronous=NORMAL")
                s.execute("PRAGMA busy_timeout=5000")
                val version = s.executeQuery("PRAGMA user_version").use { it.next(); it.getInt(1) }
                // A version above 9 was written by a newer build. Its extra
                // columns are harmless here, so the file is left as it is.
                if (version == 0) {
                    connection.autoCommit = false
                    try {
                        // The tables of LocalSessionStore.Database.onCreate, version 9.
                        s.execute("CREATE TABLE sessions(id TEXT PRIMARY KEY,title TEXT NOT NULL,created INTEGER NOT NULL,updated INTEGER NOT NULL,thread TEXT,engine TEXT NOT NULL DEFAULT 'CODEX',parked TEXT,catch_up INTEGER,title_pending INTEGER NOT NULL DEFAULT 0,parent_session TEXT REFERENCES sessions(id) ON DELETE SET NULL,model TEXT,reasoning_effort TEXT)")
                        s.execute("CREATE TABLE messages(id TEXT PRIMARY KEY,session TEXT NOT NULL REFERENCES sessions(id) ON DELETE CASCADE,role TEXT NOT NULL,text TEXT NOT NULL,created INTEGER NOT NULL,state TEXT NOT NULL,attachments TEXT NOT NULL)")
                        s.execute("CREATE INDEX message_session ON messages(session,created)")
                        s.execute("CREATE TABLE run_queue(position INTEGER PRIMARY KEY,payload TEXT NOT NULL)")
                        s.execute("CREATE TABLE composer_drafts(session TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,text TEXT NOT NULL)")
                        s.execute("CREATE TABLE agent_tasks(id TEXT PRIMARY KEY,payload TEXT NOT NULL)")
                        s.execute("PRAGMA user_version=$SCHEMA_VERSION")
                        connection.commit()
                    } catch (t: Throwable) {
                        connection.rollback(); throw t
                    } finally {
                        connection.autoCommit = true
                    }
                }
                s.execute("CREATE TABLE IF NOT EXISTS chat_meta(session TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,payload TEXT NOT NULL)")
                s.executeUpdate("UPDATE messages SET state='interrupted' WHERE state='streaming'")
            }
        } catch (t: Throwable) {
            connection.close(); throw t
        }
        return connection
    }

    override suspend fun page(after: Long): SyncPage = mutate {
        var cursor = after
        val removed = mutableListOf<String>()
        val rows = query(ChatSyncStore.read, after) { r -> buildList {
            while (r.next()) {
                cursor = r.getLong(1)
                if (r.getString(2) == null) { removed += r.getString(6); continue }
                add(SharedMessage(r.getString(2), r.getString(3), r.getString(4), r.getLong(5),
                    r.getString(6), r.getString(7), r.getString(8), r.getLong(9), r.getLong(10), r.getLong(11)))
            }
        } }
        SyncPage(cursor, rows, removed = removed)
    }

    override suspend fun waiting(after: Long): Int = mutate {
        query(ChatSyncStore.waiting, after) { r -> if (r.next()) r.getInt(1) else 0 }
    }

    override suspend fun merge(page: SyncPage) {
        page.validate()
        val cut = branches.removeShared(page.removed)
        mutate { add(page, cut) }
    }

    private fun add(page: SyncPage, cut: Set<String>) {
        val changed = cut.toMutableSet()
        transaction {
            for (m in page.messages) {
                if (query("SELECT 1 FROM sync_hidden WHERE id IN (?,?)", m.chat, m.id) { it.next() }) continue
                exec(ChatSyncStore.newChat, m.chat, m.title, m.engine, m.opened, m.time)
                if (exec(ChatSyncStore.rename, m.title, m.chat, m.titleRevision, m.titleRevision, m.title) > 0) {
                    exec(ChatSyncStore.rememberRevision, m.chat, m.titleRevision)
                    changed += m.chat
                }
                val inserted = exec(ChatSyncStore.newMessage, m.id, m.chat, m.role, m.text, m.time) > 0
                if (!inserted) {
                    if (m.textRevision == 0L || exec(ChatSyncStore.edit, m.text, m.id, m.chat, m.role, m.time,
                            m.textRevision, m.textRevision, m.text) == 0) continue
                    exec(ChatSyncStore.requeue, m.id)
                }
                if (m.textRevision > 0) exec(ChatSyncStore.rememberEdit, m.id, m.textRevision)
                exec(ChatSyncStore.touch, m.time, m.time - 1, m.time - 1, m.chat)
                changed += m.chat
            }
        }
        changed.forEach { refresh(it) }
    }

    override suspend fun createSession(engine: EngineKind): ChatSession = mutate { create(engine) }
    /**
     * A new chat with the id the node chose. The id must be a plain id (see
     * [isPlainId]); one taken already, also in another case (the folders of
     * "Ab" and "ab" are one folder on Windows), fails, and so does an id
     * whose folder is still there with files in it (left by a delete that
     * could not remove everything): the new chat would adopt them. All fail
     * with [IllegalArgumentException] and change nothing.
     */
    override suspend fun createSession(engine: EngineKind, id: String): ChatSession {
        require(isPlainId(id)) { "A chat id must be 1 to 64 letters, digits, '-' or '_', starting with a letter or digit." }
        return mutate {
            require(!query("SELECT 1 FROM sessions WHERE lower(id)=lower(?)", id) { it.next() }) { "A chat with this id exists." }
            require(!holdsFiles(File(base, id).toPath())) { "A chat with this id was deleted and its files are still there." }
            create(engine, id = id)
        }
    }
    override suspend fun createChildSession(parentSessionId: String, engine: EngineKind, title: String): ChatSession = mutate {
        check(loadSessions().any { it.id == parentSessionId }) { "Parent chat no longer exists." }
        create(engine, parentSessionId, title)
    }
    /**
     * [folder] has anything in it but empty folders: a file, or a link or a
     * junction, which counts as a leftover and is never entered. Any failure
     * to look is a refusal: [IllegalArgumentException].
     */
    private fun holdsFiles(folder: Path): Boolean {
        fun holds(path: Path, parentReal: Path): Boolean {
            val real = realFolder(path, parentReal) ?: return true
            return Files.newDirectoryStream(path).use { entries -> entries.any { holds(it, real) } }
        }
        return try {
            Files.exists(folder, LinkOption.NOFOLLOW_LINKS) && holds(folder, folder.parent.toRealPath())
        } catch (failed: Exception) {
            throw IllegalArgumentException("The folder of this id could not be checked.", failed)
        }
    }

    private fun create(engine: EngineKind, parent: String? = null, title: String = "New chat", id: String = UUID.randomUUID().toString()): ChatSession {
        val now = System.currentTimeMillis()
        val session = ChatSession(id, title, now, now, hasMessages = false, engine = engine, titlePending = parent == null, parentSessionId = parent)
        exec("INSERT INTO sessions(id,title,created,updated,engine,title_pending,parent_session) VALUES(?,?,?,?,?,?,?)",
            session.id, session.title, now, now, engine.name, if (session.titlePending) 1 else 0, parent)
        privateDirectory(session.id).mkdirs()
        refresh()
        return session
    }
    override suspend fun setParent(sessionId: String, parentSessionId: String) = mutate {
        val chats = loadSessions().associateBy { it.id }
        val child = chats[sessionId] ?: error("Child chat no longer exists.")
        require(parentSessionId in chats && sessionId != parentSessionId)
        require(child.parentSessionId == null || child.parentSessionId == parentSessionId) { "Child already belongs to another chat." }
        var ancestor: String? = parentSessionId
        val seen = mutableSetOf<String>()
        while (ancestor != null) {
            require(ancestor != sessionId && seen.add(ancestor)) { "Child link would form a cycle." }
            ancestor = chats[ancestor]?.parentSessionId
        }
        exec("UPDATE sessions SET parent_session=? WHERE id=?", parentSessionId, sessionId)
        refresh()
    }
    override suspend fun loadAgentTasks(): List<SessionAgentTask> = mutate {
        query("SELECT payload FROM agent_tasks ORDER BY rowid") { rows ->
            buildList { while (rows.next()) add(receipts.decodeFromString<SessionAgentTask>(rows.getString(1))) }
        }
    }
    override suspend fun setModelChoice(sessionId: String, model: String?, reasoningEffort: String?) = mutate {
        exec("UPDATE sessions SET model=?,reasoning_effort=? WHERE id=?", model, reasoningEffort, sessionId)
        refresh()
    }
    override suspend fun saveAgentTask(task: SessionAgentTask) = mutate {
        exec("INSERT OR REPLACE INTO agent_tasks(id,payload) VALUES(?,?)", task.id, Json.encodeToString(task))
        Unit
    }
    override suspend fun getSession(id: String): ChatSession? = mutate { loadSessions().firstOrNull { it.id == id } }
    // The lookup and the first load are one step under the writers' monitor: a
    // write between the load and the put would leave a stale flow.
    override fun messages(sessionId: String): Flow<List<ChatMessage>> =
        synchronized(db) { streams.getOrPut(sessionId) { MutableStateFlow(loadMessages(sessionId)) } }.asStateFlow()
    override suspend fun append(message: ChatMessage) = mutate {
        exec("INSERT INTO messages(id,session,role,text,created,state,attachments) VALUES(?,?,?,?,?,?,?)",
            message.id, message.sessionId, message.role, message.text, message.createdAt, message.state, Json.encodeToString(message.attachmentPaths))
        exec("UPDATE sessions SET updated=? WHERE id=?", message.createdAt, message.sessionId)
        refresh(message.sessionId)
    }
    override suspend fun updateMessage(id: String, text: String, state: String) = mutate {
        val session = query("SELECT session FROM messages WHERE id=?", id) { if (it.next()) it.getString(1) else null }
        exec("UPDATE messages SET text=?,state=? WHERE id=?", text, state, id)
        // Streaming does not reorder sessions. Avoid reloading every chat and
        // the whole message history on each text flush.
        session?.let { sessionId -> streams[sessionId]?.let { stream ->
            stream.value = stream.value.map { if (it.id == id) it.copy(text = text, state = state) else it }
        } }
        Unit
    }
    override suspend fun setThread(sessionId: String, threadId: String) = mutate { exec("UPDATE sessions SET thread=? WHERE id=?", threadId, sessionId); refresh() }
    override suspend fun setEngine(sessionId: String, engine: EngineKind) = mutate {
        val session = loadSessions().firstOrNull { it.id == sessionId } ?: return@mutate
        val next = EngineSwitch.switch(session, engine, System.currentTimeMillis())
        if (next == session) return@mutate
        exec(ChatBranchStore.dropFork, sessionId)
        exec("UPDATE sessions SET engine=?,model=NULL,reasoning_effort=NULL,thread=?,parked=?,catch_up=? WHERE id=?",
            next.engine.name, next.engineThreadId, Json.encodeToString(next.parked), next.catchUpFrom, sessionId)
        refresh()
    }
    override suspend fun markCaughtUp(sessionId: String) = mutate {
        exec(ChatBranchStore.dropFork, sessionId)
        exec("UPDATE sessions SET catch_up=NULL WHERE id=?", sessionId)
        refresh()
    }
    override suspend fun oweFrom(sessionId: String, since: Long) = mutate {
        exec("UPDATE sessions SET catch_up=? WHERE id=? AND (catch_up IS NULL OR catch_up>?)", since, sessionId, since)
        refresh()
    }
    override suspend fun loadQueuedTurns(): List<QueuedTurn> = mutate {
        query("SELECT payload FROM run_queue ORDER BY position") { rows ->
            buildList { while (rows.next()) add(Json.decodeFromString<QueuedTurn>(rows.getString(1))) }
        }
    }
    override suspend fun saveQueuedTurns(turns: List<QueuedTurn>) = mutate {
        transaction {
            exec("DELETE FROM run_queue")
            turns.forEachIndexed { index, turn -> exec("INSERT INTO run_queue(position,payload) VALUES(?,?)", index, Json.encodeToString(turn)) }
        }
    }
    override suspend fun rename(sessionId: String, title: String) = mutate {
        exec("UPDATE sessions SET title=?,title_pending=0 WHERE id=?", ChatTitles.normalize(title).take(ChatTitles.MAX_LENGTH).ifBlank { "New chat" }, sessionId)
        refresh()
    }
    override suspend fun setAutomaticTitle(sessionId: String, title: String, complete: Boolean): Boolean = mutate {
        val normalized = ChatTitles.normalize(title).take(ChatTitles.MAX_LENGTH)
        val changed = if (complete) {
            exec("UPDATE sessions SET title=?,title_pending=0 WHERE id=? AND title_pending=1", normalized, sessionId)
        } else {
            exec("UPDATE sessions SET title=? WHERE id=? AND title_pending=1", normalized, sessionId)
        } > 0
        if (changed) refresh()
        changed
    }
    override suspend fun deleteSession(sessionId: String) {
        checkOpen()
        val folder = privateDirectory(sessionId).parentFile!!
        require(folder.canonicalFile.parentFile == base.canonicalFile)
        var rowsGone = false
        try {
            mutate {
                // Only a chat whose id is exactly this one: "AB" must never
                // reach the folder of "ab", which is one folder on Windows.
                rowsGone = transaction {
                    exec("DELETE FROM messages WHERE session=?", sessionId)
                    exec("DELETE FROM sessions WHERE id=?", sessionId) > 0
                }
                streams.remove(sessionId)?.value = emptyList()
                refresh()
                metaStream.value = loadMeta()
            }
        } finally {
            // Only the chat's own folder, never its project folder. Outside the
            // lock: a large folder must not keep readers from the database.
            // Once the rows are gone a cancelled caller must not skip this, or
            // the files of a deleted chat stay on disk for ever.
            if (rowsGone) withContext(NonCancellable + Dispatchers.IO) {
                runCatching { base.toPath().toRealPath() }.getOrNull()?.let { removeTree(folder.toPath(), it) }
            }
        }
    }

    /**
     * Delete [path], whose parent's real path is [parentReal]. A link is
     * removed, never followed, so what it points to stays. That includes a
     * Windows junction, which Java reports as a plain folder: a folder whose
     * real path is not where it sits is treated as a link. An entry that
     * cannot be deleted is left, and the rest is still deleted.
     */
    private fun removeTree(path: Path, parentReal: Path) {
        // The check is made once per entry, before its folder is listed. It is
        // not atomic: a link swapped in after the check can still be listed,
        // one level deep, and the files directly in its target deleted. No
        // folder in it is entered, because each entry is checked again.
        val real = realFolder(path, parentReal)
        if (real != null) runCatching {
            Files.newDirectoryStream(path).use { entries -> entries.forEach { removeTree(it, real) } }
        }
        runCatching { Files.deleteIfExists(path) }
    }

    /**
     * The real path of [path] when it is a folder that sits where it is, in
     * the folder whose real path is [parentReal]; null for a file, a link, and
     * a Windows junction (which Java reports as a plain folder, but whose real
     * path is elsewhere).
     */
    private fun realFolder(path: Path, parentReal: Path): Path? {
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return null
        val real = runCatching { path.toRealPath() }.getOrNull() ?: return null
        return real.takeIf { it == parentReal.resolve(path.fileName.toString()) }
    }

    /**
     * The folder the engine works in: the chat's project folder when it has
     * one, its private folder otherwise. Only for an existing chat: any other
     * id, also one that differs only in case, is refused with
     * [IllegalArgumentException] and no folder is touched.
     */
    override fun workspace(sessionId: String): File {
        checkOpen()
        val private = chatDirectory(sessionId)
        // A project folder is used as it is: the store creates nothing there,
        // even when it has gone, so the node can tell the user.
        metaStream.value[sessionId]?.folder?.let { return File(it) }
        return private.apply { mkdirs() }
    }

    /**
     * The chat's own folder, which Mike owns: attachments, the trace, files of
     * a general chat. Never the project folder. Only for an existing chat, as
     * [workspace].
     */
    override fun privateFolder(sessionId: String): File {
        checkOpen()
        return chatDirectory(sessionId).apply { mkdirs() }
    }

    /** The private folder of the chat whose id is exactly [sessionId]. */
    private fun chatDirectory(sessionId: String): File {
        val folder = privateDirectory(sessionId)
        require(sessionStream.value.any { it.id == sessionId }) { "No chat has this id." }
        return folder
    }

    private fun privateDirectory(sessionId: String): File {
        require(isPlainId(sessionId)) { "Invalid session ID" }
        return File(base, "$sessionId/workspace")
    }
    override suspend fun appendTrace(sessionId: String, entry: JsonObject) = mutate {
        // Always the private folder, also for a chat that works in a project:
        // the trace is Mike's record, not a file of the user's project.
        File(privateFolder(sessionId), "session-trace.jsonl").appendText(entry.toString() + "\n", Charsets.UTF_8)
    }
    override suspend fun saveComposerDraft(sessionId: String, text: String) = mutate {
        if (text.isEmpty()) {
            exec("DELETE FROM composer_drafts WHERE session=?", sessionId)
        } else {
            exec("INSERT OR REPLACE INTO composer_drafts(session,text) VALUES(?,?)", sessionId, text)
        }
        Unit
    }
    override suspend fun composerDraft(sessionId: String): String? = mutate {
        query("SELECT text FROM composer_drafts WHERE session=?", sessionId) { if (it.next()) it.getString(1) else null }
    }

    /**
     * [change] runs while the store is locked, so it must not call the store.
     * A new [ChatMeta.folder] that is not absolute, that the system rejects as
     * a path, or that is the store's folder or inside it, is refused with
     * [IllegalArgumentException] and nothing changes. The folder is checked
     * only when [change] changes it.
     */
    override suspend fun update(sessionId: String, change: (ChatMeta) -> ChatMeta): ChatMeta = mutate {
        check(query("SELECT 1 FROM sessions WHERE id=?", sessionId) { it.next() }) { "Chat no longer exists." }
        val current = metaStream.value[sessionId] ?: ChatMeta()
        val next = change(current)
        // A folder already stored is not checked again: a chat whose stored
        // folder is bad can still be pinned or marked seen.
        if (next.folder != current.folder) next.folder?.let(::requireProjectFolder)
        // Laid over what is saved, so a key this build does not know, or a
        // value it could not read, written by a newer build, is kept.
        val saved = query("SELECT payload FROM chat_meta WHERE session=?", sessionId) { if (it.next()) it.getString(1) else null }
        exec("INSERT OR REPLACE INTO chat_meta(session,payload) VALUES(?,?)", sessionId, mergeChatMeta(saved, current, next))
        metaStream.value = metaStream.value + (sessionId to next)
        next
    }

    // A project folder in the store's own folder would let a chat work on, and
    // a project delete reach, Mike's database and other chats.
    private fun requireProjectFolder(path: String) {
        val folder = File(path)
        require(folder.isAbsolute) { "A project folder must be an absolute path: $path" }
        val seen = try {
            listOfNotNull(folder.canonicalFile.toPath(), runCatching { folder.toPath().toRealPath() }.getOrNull())
        } catch (e: IOException) {
            throw IllegalArgumentException("A project folder must be a valid path: $path", e)
        } catch (e: InvalidPathException) {
            throw IllegalArgumentException("A project folder must be a valid path: $path", e)
        }
        require(seen.none { candidate -> rootPaths.any { candidate.startsWith(it) } }) { "A project folder may not be in the store's folder: $path" }
    }

    /**
     * Close the database and release [root]. Calling it again does nothing.
     * After it every write, [workspace], [privateFolder] and [appendTrace]
     * throw [IllegalStateException]; the flows keep their last value.
     */
    override fun close() = synchronized(db) {
        if (closed) return
        closed = true
        try { db.close() } finally { runCatching { fileLock.release() }; lockChannel.close() }
    }

    /** A setting of the store's own connection, for tests. */
    internal fun pragma(name: String): String? {
        require(name.matches(Regex("[a-z_]+")))
        return synchronized(db) { query("PRAGMA $name") { if (it.next()) it.getString(1) else null } }
    }

    // One connection, used by one caller at a time: the mutex orders the
    // store's operations and the monitor covers the first read of a chat's
    // messages, which is not a suspend call.
    private suspend fun <T> mutate(block: () -> T): T = withContext(Dispatchers.IO) { lock.withLock { synchronized(db) { checkOpen(); block() } } }

    private fun checkOpen() = check(!closed) { "The store is closed." }

    private fun exec(sql: String, vararg args: Any?): Int = db.prepareStatement(sql).use { statement ->
        args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeUpdate()
    }

    private fun <T> query(sql: String, vararg args: Any?, read: (ResultSet) -> T): T = db.prepareStatement(sql).use { statement ->
        args.forEachIndexed { index, value -> statement.setObject(index + 1, value) }
        statement.executeQuery().use(read)
    }

    private fun <T> transaction(block: () -> T): T {
        db.autoCommit = false
        try {
            return block().also { db.commit() }
        } catch (t: Throwable) {
            db.rollback(); throw t
        } finally {
            db.autoCommit = true
        }
    }

    private fun refresh(sessionId: String? = null) { sessionStream.value = loadSessions(); sessionId?.let { streams[it]?.value = loadMessages(it) } }
    private fun loadSessions(): List<ChatSession> = query("SELECT id,title,created,updated,thread,EXISTS(SELECT 1 FROM messages WHERE session=sessions.id),engine,parked,catch_up,title_pending,parent_session,model,reasoning_effort,${ChatBranchStore.forkColumn} FROM sessions ORDER BY updated DESC") { c ->
        buildList { while (c.next()) add(ChatSession(c.getString(1), c.getString(2), c.getLong(3), c.getLong(4), c.getString(5), c.getInt(6) == 1, engineOf(c.getString(7)), parkedOf(c.getString(8)), c.getLong(9).takeUnless { c.wasNull() }, c.getInt(10) == 1, c.getString(11), c.getString(12), c.getString(13), ChatBranchStore.readFork(c.getString(14)))) }
    }
    // An unreadable value only loses the thread waiting on the other engine;
    // the chat still opens and that engine is given its text again.
    private fun parkedOf(stored: String?): Map<EngineKind, ParkedThread> =
        stored?.let { runCatching { Json.decodeFromString<Map<EngineKind, ParkedThread>>(it) }.getOrNull() }.orEmpty()
    // A value this release does not know (a newer app, a bad write) must not
    // lose the chat, so it reads as the engine every chat had before.
    private fun engineOf(stored: String?): EngineKind = EngineKind.entries.firstOrNull { it.name == stored } ?: EngineKind.CODEX
    private fun loadMessages(sessionId: String): List<ChatMessage> = query("SELECT id,role,text,created,state,attachments FROM messages WHERE session=? ORDER BY created,rowid", sessionId) { c ->
        buildList { while (c.next()) add(ChatMessage(c.getString(1), sessionId, c.getString(2), c.getString(3), c.getLong(4), c.getString(5), runCatching { Json.decodeFromString<List<String>>(c.getString(6)) }.getOrDefault(emptyList()))) }
    }
    // An unreadable field loses only that field, never the chat or its other data.
    private fun loadMeta(): Map<String, ChatMeta> = query("SELECT session,payload FROM chat_meta") { c ->
        buildMap { while (c.next()) put(c.getString(1), readChatMeta(c.getString(2))) }
    }

    private companion object {
        const val SCHEMA_VERSION = 9
        private val PLAIN_ID = Regex("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")
        // Names Windows gives to devices, with or without an extension: a
        // folder "CON" is the console, not a folder.
        private val DEVICE_NAME = Regex("(?i)(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])")

        /** A chat id that is one folder name inside the store on every system: no separator, dot, space or device name. */
        fun isPlainId(id: String): Boolean = PLAIN_ID.matches(id) && !DEVICE_NAME.matches(id)
    }
}

/** A field a later version wrote must not hide every child chat from this one. */
private val receipts = Json { ignoreUnknownKeys = true }
