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
