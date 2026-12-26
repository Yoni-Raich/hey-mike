/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.core

import dev.androidagent.core.SyncDatabase.Sql

/**
 * Keeps chats of a shared library off the old links (`mike-chat-sync/1`). An old link sends
 * every finished message in the store and cannot tell a private chat from a shared one. Once
 * a chat is in here it neither leaves nor changes over an old link, whoever writes to it, and
 * messages that still waited for such a link are taken out of its queue.
 *
 * The guard is a trigger made with the first chat, so a store without a library is unchanged.
 * A link that still runs must say that it is limited: its peer no longer gets these chats.
 */
object SyncLegacyLinks {
    private val guard = listOf(
        "CREATE TABLE IF NOT EXISTS sync_library_chats(id TEXT PRIMARY KEY NOT NULL)",
        """CREATE TRIGGER IF NOT EXISTS sync_library_guard AFTER INSERT ON sync_messages
            WHEN EXISTS(SELECT 1 FROM messages m JOIN sync_library_chats c ON c.id=m.session WHERE m.id=NEW.id) BEGIN
            DELETE FROM sync_messages WHERE seq=NEW.seq;
        END""",
    )

    /** Call this in the transaction that shares [chats], before it writes any of their rows. */
    fun isolate(sql: Sql, chats: Collection<String>) {
        guard.forEach { sql.change(it) }
        for (chat in chats) {
            sql.change("INSERT OR IGNORE INTO sync_library_chats(id) VALUES(?)", chat)
            // Old links skip what is in this table when they merge.
            sql.change("INSERT OR IGNORE INTO sync_hidden(id) VALUES(?)", chat)
            sql.change("DELETE FROM sync_messages WHERE id IN (SELECT id FROM messages WHERE session=?)", chat)
        }
    }

    /** The chats that must also stay out of the pins and projects an old link sends. */
    fun isolated(sql: Sql): Set<String> {
        guard.forEach { sql.change(it) }
        return sql.column("SELECT id FROM sync_library_chats").toSet()
    }
}
