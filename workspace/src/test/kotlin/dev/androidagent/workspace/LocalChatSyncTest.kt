package dev.androidagent.workspace

import dev.androidagent.core.*
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalChatSyncTest {
    @Test fun concurrentEditsConvergeAndReplaysDoNotAdvanceCursor() = runBlocking {
        val store = LocalSessionStore(RuntimeEnvironment.getApplication())
        val chat = store.createSession()
        val id = UUID.randomUUID().toString()
        store.append(ChatMessage(id, chat.id, "assistant", "original", 123))
        val initial = store.page(0)
        store.updateMessage(id, "local")
        val local = store.page(initial.cursor)
        val row = local.messages.single()
        assertEquals(1L, row.textRevision)
        val other = SyncPage(9, listOf(row.copy(text = "remote")))
        store.merge(other)
        val result = store.page(local.cursor)
        assertEquals(other.messages, result.messages)
        store.merge(initial)
        store.merge(local)
        store.merge(other)
        store.merge(SyncPage(10, listOf(row.copy(role = "user", text = "wrong", textRevision = 3))))
        assertTrue(store.page(result.cursor).messages.isEmpty())
        assertEquals("remote", store.messages(chat.id).first().single().text)
        store.deleteSession(chat.id)
        store.merge(other)
        assertNull(store.getSession(chat.id))
    }

    @Test fun completesStreamingBeforeSharingAndMergesRemoteHistoryOnce() = runBlocking {
        val store = LocalSessionStore(RuntimeEnvironment.getApplication())
        val chat = store.createSession()
        val id = UUID.randomUUID().toString()
        store.append(ChatMessage(id, chat.id, "assistant", "draft", 123, "streaming"))
        assertTrue(store.page(0).messages.isEmpty())
        store.updateMessage(id, "finished")
        val first = store.page(0)
        assertEquals("finished", first.messages.single().text)
        store.rename(chat.id, "New name")
        val renamed = store.page(first.cursor)
        assertEquals("New name", renamed.messages.single().title)
        val remote = renamed.messages.single().copy(id = UUID.randomUUID().toString(), role = "user", text = "continued", time = 124)
        val page = SyncPage(3, listOf(remote))
        store.merge(page)
        store.merge(page)
        assertEquals(listOf("finished", "continued"), store.messages(chat.id).first().map { it.text })
        assertNotNull(store.getSession(chat.id)?.catchUpFrom)
        store.deleteSession(chat.id)
        store.merge(page)
        assertNull(store.getSession(chat.id))
    }
}
