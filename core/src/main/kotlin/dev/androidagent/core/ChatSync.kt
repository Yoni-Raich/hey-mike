package dev.androidagent.core

import kotlinx.serialization.Serializable
import java.util.UUID

// TaskDesk used the first 12 SHA-256 bytes as a stable briefing key before its removal.
private val managerBrief = Regex("manager-brief:[0-9a-f]{24}")

/** A completed text turn. Engine thread ids, paths and permissions always belong to the local device. */
@Serializable
data class SharedMessage(val chat: String, val title: String, val engine: String, val opened: Long,
                         val id: String, val role: String, val text: String, val time: Long,
                         val titleRevision: Long = 0, val textRevision: Long = 0) {
    fun isLegacyBrief() = role == "assistant" && managerBrief.matches(id)

    fun validate() {
        require(textRevision in 0 until Long.MAX_VALUE)
        require(UUID.fromString(chat).toString() == chat)
        require(isLegacyBrief() || UUID.fromString(id).toString() == id)
        require(role == "user" || role == "assistant")
        require(opened >= 0 && time >= 0 && title.length <= 1024 && titleRevision in 0 until Long.MAX_VALUE)
    }
}

/** Display hints only. A group is never a path or a working directory. */
@Serializable
data class LibraryHint(val pinned: Boolean = false, val group: String = "", val name: String = "")

@Serializable
data class LibraryProject(val name: String, val pinned: Boolean = false, val onThisPc: Boolean = false)

@Serializable
data class LibraryThread(
    val group: String, val title: String, val engine: String, val updatedAt: Long, val pinned: Boolean = false,
)

@Serializable
data class PhoneLibrary(
    val chats: Map<String, LibraryHint> = emptyMap(),
    val projects: Map<String, LibraryProject> = emptyMap(),
    val threads: Map<String, LibraryThread> = emptyMap(),
    /** Opaque source for retaining this PC’s last list while SSH is starting. */
    val source: String? = null,
    val pending: Boolean = false,
) {
    fun validate() {
        source?.let { require(UUID.fromString(it).toString() == it) }
        require(!pending || (source != null && threads.isEmpty()))
        require(chats.size <= 50_000 && projects.size <= 10_000 && threads.size <= 10_000)
        for ((id, project) in projects) {
            require(UUID.fromString(id).toString() == id)
            require(project.name.isNotBlank() && project.name.length <= 120 && project.name.none { it.isISOControl() || it == '/' || it == '\\' })
        }
        for ((id, thread) in threads) {
            require(UUID.fromString(id).toString() == id && thread.group in projects)
            require(thread.title.length <= 200 && thread.title.none { it.isISOControl() })
            require(thread.engine in setOf("CODEX", "CLAUDE") && thread.updatedAt >= 0)
        }
        for ((id, hint) in chats) {
            require(id.length == 36 && UUID.fromString(id).toString() == id)
            require(hint.group.isEmpty() == hint.name.isEmpty())
            require(hint.group.isEmpty() || UUID.fromString(hint.group).toString() == hint.group)
            require(hint.name.length <= 120 && hint.name.none { it.isISOControl() || it == '/' || it == '\\' })
        }
    }
}

@Serializable
data class SyncPage(val cursor: Long, val messages: List<SharedMessage>, val library: PhoneLibrary? = null,
                    /** Messages the user took out of a chat by going back to an earlier one. Never a whole chat. */
                    val removed: List<String> = emptyList(),
                    /** Desktop asks the phone to offer opening one listed conversation. Never an engine ID. */
                    val openListed: String? = null,
                    /** A foreground phone can show a confirmation prompt now. */
                    val canOpen: Boolean = false) {
    /** There may be more after this page. */
    val full: Boolean get() = messages.size + removed.size >= ChatSyncStore.PAGE_SIZE

    fun validate() {
        require(cursor >= 0 && messages.size + removed.size <= ChatSyncStore.PAGE_SIZE)
        messages.forEach { it.validate() }
        require(removed.all { it.length in 1..64 })
        library?.validate()
        openListed?.let { require(UUID.fromString(it).toString() == it) }
    }
}

interface ChatSyncStore {
    suspend fun page(after: Long): SyncPage
    suspend fun merge(page: SyncPage)

    /** How many messages a peer that confirmed up to [after] still has to get. */
    suspend fun waiting(after: Long): Int = 0
    companion object {
        const val PAGE_SIZE = 8
        private const val eligible = "role IN ('assistant','user') AND state='complete'"
        val schema = listOf(
            "CREATE TABLE IF NOT EXISTS sync_messages(seq INTEGER PRIMARY KEY AUTOINCREMENT, id TEXT UNIQUE NOT NULL)",
            "CREATE TABLE IF NOT EXISTS sync_hidden(id TEXT PRIMARY KEY)",
            "CREATE TABLE IF NOT EXISTS sync_titles(chat TEXT PRIMARY KEY, rev INTEGER NOT NULL)",
            "CREATE TABLE IF NOT EXISTS sync_edits(id TEXT PRIMARY KEY, rev INTEGER NOT NULL)",
            """CREATE TRIGGER IF NOT EXISTS sync_edited AFTER UPDATE OF text,state ON messages
                WHEN NEW.role IN ('user','assistant') AND NEW.state='complete'
                AND OLD.text != NEW.text AND OLD.state='complete' BEGIN
                INSERT OR IGNORE INTO sync_edits(id,rev) VALUES(NEW.id,0);
                UPDATE sync_edits SET rev=rev+1 WHERE id=NEW.id;
                INSERT OR REPLACE INTO sync_messages(id) VALUES(NEW.id);
            END""",
            "CREATE TRIGGER IF NOT EXISTS sync_drop_edit AFTER DELETE ON messages BEGIN DELETE FROM sync_edits WHERE id=OLD.id; END",
            """CREATE TRIGGER IF NOT EXISTS sync_rename AFTER UPDATE OF title ON sessions WHEN OLD.title != NEW.title BEGIN
                INSERT OR IGNORE INTO sync_titles(chat,rev) VALUES(NEW.id,0);
                UPDATE sync_titles SET rev=rev+1 WHERE chat=NEW.id;
                INSERT OR REPLACE INTO sync_messages(id) SELECT id FROM messages WHERE session=NEW.id AND $eligible ORDER BY created,id LIMIT 1;
            END""",
            "CREATE TRIGGER IF NOT EXISTS sync_added AFTER INSERT ON messages WHEN NEW.role IN ('user','assistant') AND NEW.state='complete' BEGIN INSERT OR IGNORE INTO sync_messages(id) VALUES(NEW.id); END",
            "CREATE TRIGGER IF NOT EXISTS sync_finished AFTER UPDATE OF state ON messages WHEN NEW.role IN ('user','assistant') AND NEW.state='complete' BEGIN INSERT OR IGNORE INTO sync_messages(id) VALUES(NEW.id); END",
            "CREATE TRIGGER IF NOT EXISTS sync_removed AFTER DELETE ON sessions BEGIN INSERT OR IGNORE INTO sync_hidden VALUES(OLD.id); END",
        )
        const val backfill = "INSERT OR IGNORE INTO sync_messages(id) SELECT id FROM messages WHERE ${eligible} ORDER BY created,rowid"

        // A message that is hidden here and was once shared: it was taken out of its chat.
        // The messages of a deleted chat are not hidden, only the chat is, so they never count.
        private const val due = "(m.state='complete' OR (m.id IS NULL AND EXISTS(SELECT 1 FROM sync_hidden h WHERE h.id=l.id)))"

        /** One page. The chat (second column) is null for a message that was removed. */
        const val read = """SELECT l.seq,s.id,s.title,s.engine,s.created,l.id,m.role,m.text,m.created,
            COALESCE(t.rev,0),COALESCE(e.rev,0) FROM sync_messages l LEFT JOIN messages m ON m.id=l.id
            LEFT JOIN sessions s ON s.id=m.session LEFT JOIN sync_titles t ON t.chat=s.id
            LEFT JOIN sync_edits e ON e.id=m.id WHERE l.seq>? AND $due ORDER BY l.seq LIMIT 8"""
        const val waiting = "SELECT COUNT(*) FROM sync_messages l LEFT JOIN messages m ON m.id=l.id WHERE l.seq>? AND $due"

        /** Tell the other devices again about a message they were told of before; nothing for one that was never shared. */
        const val again = "INSERT OR REPLACE INTO sync_messages(id) SELECT id FROM sync_messages WHERE id=?"
        // Equal positive revisions converge by SQLite binary text order. Never rewrite a legacy row at revision zero.
        const val edit = """UPDATE messages SET text=? WHERE id=? AND session=? AND role=? AND created=? AND state='complete'
            AND (? > COALESCE((SELECT rev FROM sync_edits WHERE id=messages.id),0)
            OR (? = (SELECT rev FROM sync_edits WHERE id=messages.id) AND text < ?))"""
        const val rememberEdit = "INSERT OR REPLACE INTO sync_edits(id,rev) VALUES(?,?)"
        const val requeue = "INSERT OR REPLACE INTO sync_messages(id) VALUES(?)"
        const val rename = """UPDATE sessions SET title=?,title_pending=0 WHERE id=? AND
            (? > COALESCE((SELECT rev FROM sync_titles WHERE chat=sessions.id),0) OR
            (? = COALESCE((SELECT rev FROM sync_titles WHERE chat=sessions.id),0) AND title < ?))"""
        const val rememberRevision = "INSERT OR REPLACE INTO sync_titles(chat,rev) VALUES(?,?)"
        const val newChat = "INSERT OR IGNORE INTO sessions(id,title,engine,created,updated,title_pending,catch_up) VALUES(?,?,?,?,?,0,0)"
        const val newMessage = "INSERT OR IGNORE INTO messages(id,session,role,text,created,state,attachments) VALUES(?,?,?,?,?,'complete','[]')"
        const val touch = "UPDATE sessions SET updated=MAX(updated,?),catch_up=MIN(COALESCE(catch_up,?),?) WHERE id=?"
    }
}
