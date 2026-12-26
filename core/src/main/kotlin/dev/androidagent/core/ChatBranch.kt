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
package dev.androidagent.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

/**
 * Where an engine's own thread stood when a turn ended, kept with the last
 * message of that turn. An engine can start a new thread from such a point,
 * which is how a chat goes on from an earlier message with everything the
 * engine knew then, and nothing it learned later.
 *
 * [point] is the engine's own name for the place: Codex's turn id, or the
 * uuid of Claude's last message of the turn.
 */
data class TurnPoint(val messageId: String, val engine: EngineKind, val threadId: String, val point: String)

/**
 * The chat's next turn starts a new thread from [point] instead of going on in
 * the one it had. [threads] are the threads that may hold the point, best
 * first: the one it was made in, and the one the chat used last, because an
 * engine may have deleted the older one.
 */
@Serializable
data class ForkPoint(val point: String, val threads: List<String>)

/** What a chat looks like to its engine after it was cut, or copied, up to a message. */
object ChatBranch {
    /** Roles an engine is told about; the rest are the app's own notes. */
    private val SAID = setOf("user", "assistant", "tool")

    fun said(message: ChatMessage): Boolean = message.role.lowercase() in SAID

    /**
     * [session] when only [kept] is left of it. Its engine goes on from the
     * latest of [points] that lies in what is kept, and is given what was said
     * after that as text. Without such a point it starts a new thread and gets
     * all of [kept] as text.
     *
     * @param firstRemoved time of the first message that is gone: a parked
     *   thread that saw it knows too much, and is let go.
     */
    fun continueAt(session: ChatSession, kept: List<ChatMessage>, points: List<TurnPoint>, firstRemoved: Long?): ChatSession {
        val at = points.filter { it.engine == session.engine }.associateBy { it.messageId }
        val anchor = kept.lastOrNull { it.id in at }
        val point = anchor?.let { at.getValue(it.id) }
        // Words another device added earlier than the point, which this engine still has to be told.
        val owed = session.catchUpFrom?.takeIf { session.engineThreadId != null || session.fork != null }
        val from = if (anchor == null) 0L else minOf(anchor.createdAt, owed ?: Long.MAX_VALUE)
        return session.copy(
            engineThreadId = null,
            fork = point?.let { ForkPoint(it.point, listOfNotNull(it.threadId, session.engineThreadId).distinct() +
                session.fork?.threads.orEmpty().filter { old -> old != it.threadId && old != session.engineThreadId }) },
            parked = session.parked.filterValues { firstRemoved == null || it.seenUntil < firstRemoved },
            // With a point it is always kept: should the next turn fail to start, its words are owed too.
            catchUpFrom = from.takeIf { point != null || kept.any { m -> said(m) && m.createdAt > from } },
            hasMessages = kept.isNotEmpty(),
        )
    }
}

/**
 * The tables and the cuts behind [ChatBranch], once for both stores. It works
 * on the stores' own `sessions` and `messages` tables.
 */
class ChatBranchStore(private val db: SyncDatabase) {
    suspend fun save(point: TurnPoint) = db.atomic {
        // The message can be gone: its chat was deleted or cut while the turn ended.
        if (rows("SELECT 1 FROM messages WHERE id=?", point.messageId).isNotEmpty()) savePoint(point)
    }

    /** The last message an engine is told about, which is where a finished turn ends. */
    suspend fun lastSaid(sessionId: String): String? = db.atomic {
        rows("SELECT id FROM messages WHERE session=? AND lower(role) IN ('user','assistant','tool') ORDER BY created DESC,rowid DESC LIMIT 1", sessionId)
            .firstOrNull()?.get(0) as String?
    }

    suspend fun points(sessionId: String): List<TurnPoint> = db.atomic { pointsOf(sessionId) }

    /**
     * Delete [messageId] and everything after it, and put [replacement] there.
     * All of it or nothing. Only a message the user wrote can be replaced.
     */
    suspend fun replaceFrom(messageId: String, replacement: ChatMessage) = db.atomic {
        val session = session(replacement.sessionId)
        val messages = messagesOf(session.id)
        val index = messages.indexOfFirst { it.id == messageId }
        require(index >= 0) { "This message is no longer in the chat." }
        require(messages[index].role == "user") { "Only your own messages can be changed." }
        val kept = messages.subList(0, index)
        val removed = messages.subList(index, messages.size)
        val next = ChatBranch.continueAt(session, kept, pointsOf(session.id), removed.minOf { it.createdAt })
        removed.forEach {
            // While it is still there, so that a chat kept off the old links stays off them.
            change(ChatSyncStore.again, it.id)
            execute("DELETE FROM messages WHERE id=?", it.id)
            // Another device may still have it; it must not come back from there.
            change("INSERT OR IGNORE INTO sync_hidden(id) VALUES(?)", it.id)
        }
        // After what is kept, also when the clock was set back in between.
        val at = maxOf(replacement.createdAt, kept.maxOfOrNull { it.createdAt } ?: 0L)
        insert(replacement.copy(createdAt = at))
        execute("UPDATE sessions SET thread=NULL,parked=?,catch_up=?,updated=? WHERE id=?",
            Json.encodeToString(next.parked), next.catchUpFrom, at, session.id)
        setFork(session.id, next.fork)
    }

    /**
     * Another device went back in a chat and took [ids] out of it. They go here too, with the
     * steps this device shows for them, and what was said here since stays. The engine goes on
     * from before the first of them, so it does not remember what the chat no longer holds.
     * Returns the chats that changed.
     */
    suspend fun removeShared(ids: List<String>): Set<String> = if (ids.isEmpty()) emptySet() else db.atomic {
        val news = ids.filter { rows("SELECT 1 FROM sync_hidden WHERE id=?", it).isEmpty() }
        val here = news.mapNotNull { id ->
            rows("SELECT session,lower(role) IN ('user','assistant'),session IN (SELECT id FROM sync_hidden) FROM messages WHERE id=?", id)
                .firstOrNull()?.let { id to it }
        }.toMap()
        // Only what a link may touch: words, in a chat that is not kept off it.
        val allowed = news.filter { id -> here[id]?.let { it[1] == 1L && it[2] == 0L } ?: true }
        val gone = allowed.toSet()
        val chats = allowed.mapNotNull { here[it]?.get(0) as String? }.toSet()
        for (chat in chats) {
            val messages = messagesOf(chat)
            val first = messages.indexOfFirst { it.id in gone }
            var dropping = false
            val (dropped, kept) = messages.partition {
                if (it.role.lowercase() in setOf("user", "assistant")) dropping = it.id in gone
                dropping
            }
            val before = messages.subList(0, first).mapTo(mutableSetOf()) { it.id }
            val next = ChatBranch.continueAt(session(chat), kept, pointsOf(chat).filter { it.messageId in before }, messages[first].createdAt)
            dropped.forEach {
                change(ChatSyncStore.again, it.id)
                execute("DELETE FROM messages WHERE id=?", it.id)
            }
            execute("UPDATE sessions SET thread=NULL,parked=?,catch_up=? WHERE id=?", Json.encodeToString(next.parked), next.catchUpFrom, chat)
            setFork(chat, next.fork)
        }
        allowed.forEach { change("INSERT OR IGNORE INTO sync_hidden(id) VALUES(?)", it) }
        chats
    }

    /**
     * A new chat [newId] with what [sessionId] held up to [messageId], which is
     * in it when [inclusive]. The first chat is not touched, and neither is any
     * of its threads: the new one starts its own.
     *
     * @param more what the store keeps beside the chat, in the same transaction.
     * @param attachment the new chat's path for a file of the first one.
     */
    suspend fun copy(sessionId: String, messageId: String, inclusive: Boolean, newId: String, title: String, now: Long,
                     more: SyncDatabase.Sql.() -> Unit = {}, attachment: (String) -> String) = db.atomic {
        val session = session(sessionId)
        val messages = messagesOf(sessionId)
        val index = messages.indexOfFirst { it.id == messageId }
        require(index >= 0) { "This message is no longer in the chat." }
        val kept = messages.subList(0, if (inclusive) index + 1 else index)
        val points = pointsOf(sessionId)
        val next = ChatBranch.continueAt(session, kept, points, null)
        // A parked thread stays the first chat's own: two chats must not write in one.
        execute("INSERT INTO sessions(id,title,created,updated,engine,catch_up,title_pending,model,reasoning_effort) VALUES(?,?,?,?,?,?,0,?,?)",
            newId, title, now, now, next.engine.name, next.catchUpFrom, next.model, next.reasoningEffort)
        val ids = kept.associate { it.id to UUID.randomUUID().toString() }
        kept.forEach {
            insert(it.copy(id = ids.getValue(it.id), sessionId = newId, attachmentPaths = it.attachmentPaths.map(attachment),
                state = if (it.state == "streaming") "interrupted" else it.state))
        }
        points.forEach { point -> ids[point.messageId]?.let { savePoint(point.copy(messageId = it)) } }
        setFork(newId, next.fork)
        more()
    }

    private fun SyncDatabase.Sql.session(id: String): ChatSession {
        val row = rows("SELECT engine,thread,parked,catch_up,model,reasoning_effort,(SELECT payload FROM chat_forks WHERE session=sessions.id),title,created,updated FROM sessions WHERE id=?", id)
            .singleOrNull() ?: error("Chat no longer exists.")
        return ChatSession(id, row[7] as String, row[8] as Long, row[9] as Long, engineThreadId = row[1] as String?,
            engine = EngineKind.entries.firstOrNull { it.name == row[0] } ?: EngineKind.CODEX,
            parked = (row[2] as String?)?.let { runCatching { Json.decodeFromString<Map<EngineKind, ParkedThread>>(it) }.getOrNull() }.orEmpty(),
            catchUpFrom = row[3] as Long?, model = row[4] as String?, reasoningEffort = row[5] as String?, fork = readFork(row[6] as String?))
    }

    private fun SyncDatabase.Sql.messagesOf(sessionId: String): List<ChatMessage> =
        rows("SELECT id,role,text,created,state,attachments FROM messages WHERE session=? ORDER BY created,rowid", sessionId).map {
            ChatMessage(it[0] as String, sessionId, it[1] as String, it[2] as String, it[3] as Long, it[4] as String,
                runCatching { Json.decodeFromString<List<String>>(it[5] as String) }.getOrDefault(emptyList()))
        }

    private fun SyncDatabase.Sql.pointsOf(sessionId: String): List<TurnPoint> =
        rows("SELECT p.message,p.engine,p.thread,p.point FROM turn_points p JOIN messages m ON m.id=p.message WHERE m.session=? ORDER BY m.created,m.rowid", sessionId)
            .mapNotNull { row -> EngineKind.entries.firstOrNull { it.name == row[1] }?.let { TurnPoint(row[0] as String, it, row[2] as String, row[3] as String) } }

    private fun SyncDatabase.Sql.savePoint(point: TurnPoint) =
        execute("INSERT OR REPLACE INTO turn_points(message,engine,thread,point) VALUES(?,?,?,?)", point.messageId, point.engine.name, point.threadId, point.point)

    private fun SyncDatabase.Sql.insert(message: ChatMessage) =
        execute("INSERT INTO messages(id,session,role,text,created,state,attachments) VALUES(?,?,?,?,?,?,?)", message.id, message.sessionId,
            message.role, message.text, message.createdAt, message.state, Json.encodeToString(message.attachmentPaths))

    private fun SyncDatabase.Sql.setFork(sessionId: String, fork: ForkPoint?) {
        if (fork == null) change(dropFork, sessionId)
        else change("INSERT OR REPLACE INTO chat_forks(session,payload) VALUES(?,?)", sessionId, Json.encodeToString(fork))
    }

    companion object {
        /** Added beside the versioned schema, so an older build still opens the file. */
        val schema = listOf(
            "CREATE TABLE IF NOT EXISTS turn_points(message TEXT PRIMARY KEY REFERENCES messages(id) ON DELETE CASCADE,engine TEXT NOT NULL,thread TEXT NOT NULL,point TEXT NOT NULL)",
            "CREATE TABLE IF NOT EXISTS chat_forks(session TEXT PRIMARY KEY REFERENCES sessions(id) ON DELETE CASCADE,payload TEXT NOT NULL)",
        )

        /** The chat's [ChatSession.fork], as a column of a query on `sessions`; read it with [readFork]. */
        const val forkColumn = "(SELECT payload FROM chat_forks WHERE session=sessions.id)"
        const val dropFork = "DELETE FROM chat_forks WHERE session=?"

        // An unreadable value loses only the engine's own memory of the kept
        // part: a fork from nowhere, whose words are then given as text.
        fun readFork(stored: String?): ForkPoint? =
            stored?.let { runCatching { Json.decodeFromString<ForkPoint>(it) }.getOrElse { ForkPoint("", emptyList()) } }
    }
}
