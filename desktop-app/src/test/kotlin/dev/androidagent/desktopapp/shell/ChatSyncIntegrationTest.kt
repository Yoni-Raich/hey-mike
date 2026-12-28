package dev.androidagent.desktopapp.shell

import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.SyncPage
import dev.androidagent.core.PhoneLibrary
import dev.androidagent.core.LibraryHint
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

class ChatSyncIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun olderLibraryPeersOnlyGetChatHints() {
        val id = UUID.randomUUID().toString()
        val group = UUID.randomUUID().toString()
        val hints = mapOf(id to LibraryHint(true, group, "Work"))
        val snapshot = PhoneLibrary(hints, mapOf(group to dev.androidagent.core.LibraryProject("Work", true, true)),
            source = UUID.randomUUID().toString(), pending = true)
        val page = SyncPage(0, emptyList(), snapshot, openListed = id, canOpen = true)
        val bytes = java.io.ByteArrayOutputStream()
        val old = ChatLink.Knows.of(ChatLink.removalsProtocol)
        ChatLink.send(java.io.DataOutputStream(bytes), page, old.edits, old.library, old.removals, old.catalog)
        val received = ChatLink.receive(java.io.DataInputStream(bytes.toByteArray().inputStream()))
        assertEquals(SyncPage(0, emptyList(), PhoneLibrary(hints)), received)
    }

    @Test fun aRefusedPhoneLearnsWhyAndTheComputerRemembersItsOwnFailure() = runBlocking {
        val credentials = tmp.newFolder()
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val key = ChatLink.token()
        JvmSessionStore(tmp.newFolder()).use { desktop ->
            var full = false
            val store = object : ChatSyncStore by desktop {
                override suspend fun merge(page: SyncPage) = if (full) throw java.io.IOException("disk full") else desktop.merge(page)
            }
            val chat = desktop.createSession()
            repeat(3) { desktop.append(ChatMessage(UUID.randomUUID().toString(), chat.id, "user", "text $it", 100L + it)) }
            val reported = java.util.concurrent.CopyOnWriteArrayList<Throwable>()
            ChatSyncServer(credentials, box, store, onProblem = { reported += it }).use { server ->
                val invite = server.invite("127.0.0.1").split(':')
                val pin = invite[3]
                ChatLink.connect("127.0.0.1", pin) { input, output, _ ->
                    output.writeUTF("pair"); output.writeUTF(invite[4]); output.writeUTF(key); output.flush(); input.readUTF()
                }
                fun sync(token: String = key, body: (java.io.DataOutputStream) -> Unit = { ChatLink.send(it, SyncPage(0, emptyList())) }) =
                    ChatLink.connect("127.0.0.1", pin) { input, output, _ ->
                        output.writeUTF("sync"); output.writeUTF(token); output.writeLong(0)
                        body(output)
                        ChatLink.receive(input)
                    }
                fun refusal(call: () -> Unit) = ChatLink.problemOf(assertThrows(Exception::class.java) { call() })
                assertEquals(SyncHealth(), server.health.value)
                assertEquals(SyncProblem.REFUSED, refusal { sync(ChatLink.token()) })
                assertEquals("a stranger's key says nothing about the paired phone", SyncHealth(), server.health.value)
                assertEquals(SyncProblem.VERSION, refusal { sync { it.writeInt(7); it.write("{\"a\":1}".toByteArray()); it.flush() } })
                assertEquals(SyncProblem.VERSION, server.health.value.problem)
                full = true
                repeat(2) { assertEquals(SyncProblem.SAVE_THERE, refusal { sync() }) }
                assertEquals(SyncProblem.SAVE_HERE, server.health.value.problem)
                assertEquals(listOf("disk full"), reported.map { it.message })
                full = false
                assertEquals(3, sync().messages.size)
                kotlinx.coroutines.withTimeout(5000) { server.health.first { it.problem == null && it.lastSuccess > 0 } }
                kotlinx.coroutines.withTimeout(15000) { server.health.first { it.waiting == 3 } }
            }
            ChatSyncServer(credentials, box, store).use { assertTrue(it.health.value.lastSuccess > 0) }
        }
    }

    @Test fun aPhoneWhoseClockIsBehindCanPairWithANewComputer() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        JvmSessionStore(tmp.newFolder()).use { store ->
            ChatSyncServer(tmp.newFolder(), box, store).use { server ->
                val pin = server.invite("127.0.0.1").split(':')[3]
                ChatLink.openPinned("127.0.0.1", pin).use { link ->
                    val certificate = link.session.peerCertificates.first() as java.security.cert.X509Certificate
                    certificate.checkValidity(java.util.Date(System.currentTimeMillis() - 3_600_000L))
                    certificate.checkValidity(java.util.Date(System.currentTimeMillis() + 5L * 365 * 86_400_000L))
                }
            }
        }
    }

    @Test fun whatThePhoneTookOutOfAChatLeavesTheComputerToo() = runBlocking {
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val key = ChatLink.token()
        fun id() = UUID.randomUUID().toString()
        JvmSessionStore(tmp.newFolder()).use { desktop -> JvmSessionStore(tmp.newFolder()).use { phone ->
            val chat = phone.createSession()
            val said = listOf("one", "noted one", "two", "noted two").mapIndexed { i, text ->
                ChatMessage(id(), chat.id, if (i % 2 == 0) "user" else "assistant", text, 100L + i).also { phone.append(it) }
            }
            ChatSyncServer(tmp.newFolder(), box, desktop).use { server ->
                val invite = server.invite("127.0.0.1").split(':')
                val pin = invite[3]
                ChatLink.connect("127.0.0.1", pin) { input, output, _ ->
                    output.writeUTF("pair"); output.writeUTF(invite[4]); output.writeUTF(key); output.flush(); input.readUTF()
                }
                fun exchange(upload: SyncPage, since: Long, modern: Boolean = true): SyncPage {
                    fun talk(input: java.io.DataInputStream, output: java.io.DataOutputStream, knows: ChatLink.Knows): SyncPage {
                        output.writeUTF("sync"); output.writeUTF(key); output.writeLong(since)
                        ChatLink.send(output, upload, knows.edits, knows.library, knows.removals)
                        return ChatLink.receive(input)
                    }
                    return if (modern) ChatLink.connectLibrary("127.0.0.1", pin) { i, o, knows -> talk(i, o, knows) }
                    else ChatLink.connect("127.0.0.1", pin) { i, o, edits -> talk(i, o, ChatLink.Knows(edits, library = false, removals = false)) }
                }
                val first = phone.page(0)
                val seen = exchange(first, 0).cursor
                assertEquals(said, desktop.messages(chat.id).first())

                val changed = ChatMessage(id(), chat.id, "user", "three", 200)
                phone.replaceFrom(said[2].id, changed)
                val cut = phone.page(first.cursor)
                assertEquals(said.drop(2).map { it.id }, cut.removed)
                // An older link gets the new words only, and the next one that can, the rest.
                exchange(cut, seen, modern = false)
                assertEquals(said + changed, desktop.messages(chat.id).first())
                val back = exchange(cut, seen)
                assertEquals(said.take(2) + changed, desktop.messages(chat.id).first())
                // It comes back once, for other devices of the computer, and changes nothing.
                assertEquals(said.drop(2).map { it.id }, back.removed)
                phone.merge(back)
                exchange(first, seen)
                assertEquals(said.take(2) + changed, desktop.messages(chat.id).first())
                assertEquals(said.take(2) + changed, phone.messages(chat.id).first())
                assertTrue(phone.page(phone.page(cut.cursor).cursor).removed.isEmpty())
            }
        } }
    }

    @Test fun realTlsPairsOnceAndResumesWithoutDuplicatingMessages() = runBlocking {
        val credentials = tmp.newFolder()
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        }
        val host = "127.0.0.1"
        val key = ChatLink.token()
        JvmSessionStore(tmp.newFolder()).use { desktop -> JvmSessionStore(tmp.newFolder()).use { phone ->
            val chat = phone.createSession()
            val message = ChatMessage(UUID.randomUUID().toString(), chat.id, "user", "שלום", 100)
            phone.append(message)
            val sent = phone.page(0)
            var pin = ""
            fun exchange(pin: String, token: String, cursor: Long, upload: SyncPage, modern: Boolean = true): SyncPage =
                ChatLink.connect(host, pin, offerEdits = modern) { input, output, edits ->
                    assertEquals(modern, edits)
                    output.writeUTF("sync"); output.writeUTF(token); output.writeLong(cursor)
                    ChatLink.send(output, upload, edits)
                    ChatLink.receive(input)
                }
            val group = UUID.randomUUID().toString()
            val tokenId = UUID.randomUUID().toString()
            val layout = PhoneLibrary(
                mapOf(chat.id to LibraryHint(true, group, "Work")),
                mapOf(group to dev.androidagent.core.LibraryProject("Work", true, true)),
                mapOf(tokenId to dev.androidagent.core.LibraryThread(group, "Native", "CODEX", 200)),
                source = UUID.randomUUID().toString(),
            )
            var shown = PhoneLibrary()
            fun share(value: PhoneLibrary, foreground: Boolean = true) = ChatLink.connectLibrary(host, pin) { input, output, knows ->
                assertEquals(ChatLink.Knows(edits = true, library = true, removals = true, catalog = true), knows)
                output.writeUTF("sync"); output.writeUTF(key); output.writeLong(0)
                ChatLink.send(output, SyncPage(sent.cursor, emptyList(), value, canOpen = foreground), knows.edits, knows.library, catalog = knows.catalog)
                ChatLink.receive(input).also { assertNull(it.library) }.openListed
            }
            ChatSyncServer(credentials, box, desktop, showLibrary = { shown = it }).use { server ->
                val invite = server.invite(host).split(':')
                pin = invite[3]
                fun pair() = ChatLink.connect(host, pin) { input, output, _ ->
                    output.writeUTF("pair"); output.writeUTF(invite[4]); output.writeUTF(key); output.flush()
                    input.readUTF()
                }
                assertTrue(pair().isNotEmpty())
                assertThrows(Exception::class.java) { pair() }
                assertThrows(Exception::class.java) { exchange(ChatLink.token(), key, 0, sent) }
                assertThrows(Exception::class.java) { exchange(pin, ChatLink.token(), 0, sent) }
                assertTrue(desktop.sessions.value.isEmpty())
                exchange(pin, key, 0, sent) // Simulate a reply lost before the phone saves its cursor.
                phone.merge(exchange(pin, key, 0, sent))
                assertEquals(listOf(message), desktop.messages(chat.id).first())
                exchange(pin, key, 0, sent.copy(library = layout))
                assertTrue(shown.chats.isEmpty())
                assertNull(share(layout))
                assertEquals(layout, shown)
                assertTrue(!server.requestOpen("missing"))
                assertTrue(server.requestOpen(tokenId))
                assertNull(share(PhoneLibrary(source = layout.source, pending = true), foreground = false))
                assertEquals(layout.threads, shown.threads)
                assertTrue(shown.chats.isEmpty())
                assertEquals(tokenId, share(layout))
                assertNull(share(layout))
            }
            shown = PhoneLibrary()
            ChatSyncServer(credentials, box, desktop, showLibrary = { shown = it }).use {
                assertEquals(layout, shown)
                share(PhoneLibrary(source = UUID.randomUUID().toString(), pending = true))
                assertTrue(shown.threads.isEmpty())
                share(PhoneLibrary())
                assertEquals(PhoneLibrary(), shown)
                assertTrue(shown.chats.isEmpty())
                val reply = message.copy(id = UUID.randomUUID().toString(), role = "assistant", text = "Same chat", createdAt = 200)
                desktop.append(reply)
                val response = exchange(pin, key, 0, sent)
                phone.merge(response); phone.merge(response)
                assertEquals(listOf(message, reply), phone.messages(chat.id).first())
                val empty = exchange(pin, key, response.cursor, phone.page(sent.cursor))
                assertTrue(empty.messages.isEmpty())
                desktop.rename(chat.id, "Renamed on the PC")
                val renamed = exchange(pin, key, response.cursor, SyncPage(0, emptyList()))
                phone.merge(renamed)
                assertEquals("Renamed on the PC", phone.getSession(chat.id)?.title)
                phone.rename(chat.id, "Renamed on the phone")
                exchange(pin, key, renamed.cursor, phone.page(0))
                assertEquals("Renamed on the phone", desktop.getSession(chat.id)?.title)
                phone.deleteSession(chat.id)
                phone.merge(response)
                assertNull(phone.getSession(chat.id))

                // Android 1249 can send these old IDs, but its receiver requires UUIDs.
                val old = phone.createSession()
                val briefs = List(ChatSyncStore.PAGE_SIZE) { index ->
                    ChatMessage("manager-brief:" + "%024x".format(index), old.id, "assistant", "Brief", 300L + index)
                }
                briefs.forEach { phone.append(it) }
                val tail = message.copy(id = UUID.randomUUID().toString(), sessionId = old.id, createdAt = 400)
                phone.append(tail)
                val batch = phone.page(0)
                assertEquals(briefs.map { it.id }, batch.messages.map { it.id })
                val before = desktop.page(0).cursor
                val sample = batch.messages.first()
                for (bad in listOf(sample.copy(chat = sample.id), sample.copy(role = "user"),
                    sample.copy(id = sample.id + "0"), sample.copy(id = "manager-brief:../../bad"))) {
                    assertThrows(Exception::class.java) {
                        exchange(pin, key, before, batch.copy(messages = listOf(sample, bad)))
                    }
                    assertNull(desktop.getSession(old.id))
                }
                val ack = exchange(pin, key, before, batch)
                assertTrue(ack.messages.isEmpty())
                assertTrue(ack.cursor > before)
                assertEquals(ack, exchange(pin, key, before, batch))
                val mixed = batch.copy(messages = listOf(sample) + phone.page(batch.cursor).messages)
                val next = exchange(pin, key, ack.cursor, mixed)
                assertEquals(listOf(tail.id), next.messages.map { it.id })
                phone.merge(next)
                assertEquals(briefs + tail, desktop.messages(old.id).first())
                assertEquals(briefs + tail, phone.messages(old.id).first())
                val cursor = phone.page(batch.cursor).cursor
                phone.updateMessage(tail.id, "corrected")
                val correction = phone.page(cursor)
                val echoed = exchange(pin, key, next.cursor, correction)
                assertEquals(1L, echoed.messages.single().textRevision)
                assertEquals("corrected", desktop.messages(old.id).first().last().text)
                val legacy = exchange(pin, key, next.cursor, mixed, modern = false)
                assertEquals(0L, legacy.messages.single().textRevision)
                assertEquals("corrected", legacy.messages.single().text)
                assertTrue(exchange(pin, key, echoed.cursor, correction).messages.isEmpty())
            }
        } }
    }
}
