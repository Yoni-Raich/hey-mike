/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.store.testkit

import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.SyncDatabase.Sql
import dev.androidagent.core.SyncLegacyLinks
import dev.androidagent.core.SyncPage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** The old link must not send or change a chat of a shared library. */
abstract class SyncLegacyLinksContract : SyncStoreContract() {
    /** The same store as [openDatabase] gives, as an old link sees it. */
    protected abstract fun link(name: String): ChatSyncStore

    private val shared = id()
    private val private = id()
    private fun message(chat: String, text: String, message: String = id(), title: String = "Title", titleRevision: Long = 0, textRevision: Long = 0) =
        SharedMessage(chat, title, "CODEX", 1, message, "user", text, 2, titleRevision, textRevision)
    private suspend fun sent(name: String, after: Long = 0) = link(name).page(after).messages.map { it.text }
    private fun Sql.write(chat: String, text: String, state: String = "complete", message: String = id()) =
        execute("INSERT INTO messages(id,session,role,text,created,state,attachments) VALUES(?,?,'assistant',?,3,?,'[]')", message, chat, text, state)

    @Test fun aSharedChatStopsLeaving() = runBlocking {
        val db = open("a")
        val old = message(shared, "old shared")
        link("a").merge(SyncPage(1, listOf(old, message(private, "old private"))))
        assertEquals(listOf("old shared", "old private"), sent("a"))
        val streaming = id()
        db.atomic { write(shared, "streams", "running", streaming) }

        db.atomic { SyncLegacyLinks.isolate(this, listOf(shared)) }
        assertEquals(listOf("old private"), sent("a"))
        assertEquals(1, link("a").waiting(0))
        db.atomic {
            // Every way a row gets into the queue: new, finished, edited, renamed.
            write(shared, "new shared")
            write(private, "new private")
            execute("UPDATE messages SET state='complete' WHERE id=?", streaming)
            execute("UPDATE messages SET text='edited' WHERE id=?", old.id)
            execute("UPDATE sessions SET title='Renamed' WHERE id=?", shared)
        }
        assertEquals(listOf("old private", "new private"), sent("a"))
        assertEquals(2, link("a").waiting(0))

        close("a")
        open("a").atomic { write(shared, "after a restart"); write(private, "private after a restart") }
        assertEquals(listOf("old private", "new private", "private after a restart"), sent("a"))
        assertEquals(setOf(shared), open("a").atomic { SyncLegacyLinks.isolated(this) })
    }

    /** The row of the chat itself may arrive after the decision to share it. */
    @Test fun aChatThatOnlyTheLibraryKnowsNeverLeaves() = runBlocking {
        val db = open("a")
        db.atomic {
            SyncLegacyLinks.isolate(this, listOf(shared))
            execute("INSERT INTO sessions(id,title,engine,created,updated) VALUES(?,'From the library','CODEX',1,1)", shared)
            write(shared, "from another PC")
        }
        assertEquals(emptyList<String>(), sent("a"))
        assertEquals(0, link("a").waiting(0))
    }

    @Test fun anOldLinkCannotChangeASharedChat() = runBlocking {
        val db = open("a")
        val old = message(shared, "text")
        link("a").merge(SyncPage(1, listOf(old)))
        db.atomic { SyncLegacyLinks.isolate(this, listOf(shared)) }
        link("a").merge(SyncPage(4, listOf(message(shared, "changed", old.id, "Other", 5, 5), message(shared, "another"), message(private, "private"))))
        assertEquals(listOf(listOf<Any?>("text")), db.atomic { rows("SELECT text FROM messages WHERE session=?", shared) })
        assertEquals(listOf(listOf<Any?>("Title")), db.atomic { rows("SELECT title FROM sessions WHERE id=?", shared) })
        // The rest of the page still arrives.
        assertEquals(listOf("private"), sent("a"))
    }

    @Test fun aCrashSharesNothing() = runBlocking {
        val db = open("a")
        link("a").merge(SyncPage(1, listOf(message(shared, "text"))))
        assertThrows(Crash::class.java) { runBlocking { crashing(db).atomic { SyncLegacyLinks.isolate(this, listOf(shared)) } } }
        assertEquals(listOf("text"), sent("a"))
    }
}
