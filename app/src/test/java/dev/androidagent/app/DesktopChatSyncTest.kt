package dev.androidagent.app

import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.SyncPage
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.HostOs
import dev.androidagent.remote.RemoteBinding
import dev.androidagent.remote.RemoteComputer
import dev.androidagent.remote.RemoteHub
import dev.androidagent.remote.RemoteStore
import dev.androidagent.remote.SshLink
import dev.androidagent.remote.SshTarget
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.apache.sshd.common.session.Session
import org.apache.sshd.common.util.net.SshdSocketAddress
import org.apache.sshd.server.SshServer
import org.apache.sshd.server.auth.password.PasswordAuthenticator
import org.apache.sshd.server.forward.AcceptAllForwardingFilter
import org.apache.sshd.server.forward.TcpForwardingFilter
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DesktopChatSyncTest {
    @Test fun phoneListSharesLabelsAndLocalChatPinsOnly() {
        val ids = List(4) { UUID.randomUUID().toString() }
        val first = RemoteBinding("pc", "C:\\Private\\Work")
        val bindings = mapOf(ids[0] to first, ids[1] to first, ids[2] to first.copy(computerId = "server"))
        val pins = setOf("pc:chat-" + ids[0], "this-phone:chat-" + ids[3], "pc:thread-" + ids[2])
        val library = phoneLibrary(ids, bindings, pins, "peer")
        library.validate()
        val rows = ids.map { library.chats.getValue(it) }
        assertEquals(listOf(true, false, false, true), rows.map { it.pinned })
        assertEquals("Work", rows[0].name)
        assertEquals(rows[0].group, rows[1].group)
        assertNotEquals(rows[0].group, rows[2].group)
        assertFalse(library.toString().contains("Private"))
        assertTrue(phoneLibrary(ids, emptyMap(), emptySet(), "peer").chats.isEmpty())
    }

    @Test fun catalogKeepsEmptyProjectsPinsAndUnfollowedThreadsOnTheirOwnComputer() {
        val chat = UUID.randomUUID().toString()
        val other = UUID.randomUUID().toString()
        val pc = RemoteComputer("pc", "PC", "localhost", user = "test")
        val state = dev.androidagent.remote.RemoteState(
            computers = listOf(pc, pc.copy(id = "server")),
            bindings = mapOf(chat to RemoteBinding("pc", "C:\\Private\\Work", "already"),
                other to RemoteBinding("server", "/private/Work")),
            projects = listOf(dev.androidagent.remote.RemoteProject("pc", "C:\\Private\\Empty")),
        )
        val threads = listOf(
            dev.androidagent.remote.ComputerConversation("already", "Duplicate", "C:\\Private\\Work", 7),
            dev.androidagent.remote.ComputerConversation("native-id", "Open me", "c:/private/work/", 8, engine = dev.androidagent.core.EngineKind.CLAUDE),
        )
        val sessions = listOf(chat, other).map { dev.androidagent.core.ChatSession(it, "Test", 1, 1) }
        val pins = setOf("project-pc-c:\\private\\empty", "pc:thread-CLAUDE:native-id", "pc:chat-$chat")
        val view = phoneCatalog(sessions, state, pins, "salt", "pc", mapOf("pc" to threads, "server" to threads))
        view.validate()
        assertEquals(3, view.projects.size)
        assertTrue(view.projects.values.single { it.name == "Empty" }.pinned)
        assertTrue(view.projects.getValue(view.chats.getValue(chat).group).onThisPc)
        assertFalse(view.projects.getValue(view.chats.getValue(other).group).onThisPc)
        assertTrue(view.chats.getValue(chat).pinned)
        assertTrue(view.threads.values.single().pinned)
        assertEquals("Open me", view.threads.values.single().title)
        assertFalse(view.toString().contains("Private", ignoreCase = true))
        assertFalse(view.toString().contains("native-id"))
        val cold = phoneCatalog(sessions, state, pins, "salt", "pc", emptyMap())
        cold.validate()
        assertTrue(cold.pending)
        assertEquals(view.source, cold.source)
        assertEquals(view.chats, cold.chats)
        assertFalse(phoneCatalog(sessions, state, pins, "salt", "pc", mapOf("pc" to emptyList())).pending)
        val disabled = phoneCatalog(sessions, state, emptySet(), "salt", "pc", null)
        assertTrue(disabled.threads.isEmpty())
        assertFalse(disabled.pending)
        assertNull(disabled.source)
    }

    @get:Rule val tmp = TemporaryFolder()

    private val box = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    @Test fun savedPairingRestoresAndExchangesFinishedText() = runBlocking { exchange(null, null) }

    /** A cut made while the computer ran an older Mike was acknowledged there without being applied. */
    @Test(timeout = 30000) fun aComputerThatLearnsOfRemovalsIsToldOfAllOfThemOnce() = runBlocking {
        val identity = HeldCertificate.Builder().commonName("test").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(identity).build().sslContext()
        val host = "127.0.0.5"
        val sealed = SealedLinkFile(File(tmp.root, "removals"), box)
        sealed.write("""[{"name":"Pc","host":"$host","pin":"${ChatLink.pin(identity.certificate)}","key":"${ChatLink.token()}","sent":8,"received":12,"edits":true}]""".toByteArray())
        val gone = UUID.randomUUID().toString()
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long) = if (after == 0L) SyncPage(8, emptyList(), removed = listOf(gone)) else SyncPage(after, emptyList())
            override suspend fun merge(page: SyncPage) = Unit
        }
        val calls = java.util.Collections.synchronizedList(mutableListOf<Pair<Long, List<String>>>())
        val executor = Executors.newSingleThreadExecutor()
        try {
            tls.serverSocketFactory.createServerSocket(ChatLink.port, 2, InetAddress.getByName(host)).use { server ->
                val ssl = server as javax.net.ssl.SSLServerSocket
                ssl.sslParameters = ssl.sslParameters.apply { applicationProtocols = arrayOf(ChatLink.removalsProtocol) }
                server.soTimeout = 10000
                val computer = executor.submit {
                    repeat(3) {
                        server.accept().use { peer ->
                            peer.soTimeout = 10000
                            val input = DataInputStream(peer.getInputStream())
                            input.readUTF(); input.readUTF(); input.readUTF()
                            val since = input.readLong()
                            calls += since to ChatLink.receive(input).removed
                            ChatLink.send(DataOutputStream(peer.getOutputStream()), SyncPage(12, emptyList()))
                        }
                    }
                }
                assertFalse(DesktopChatSync(sealed, store).background())
                computer.get(10, TimeUnit.SECONDS)
            }
        } finally { executor.shutdownNow() }
        assertEquals(listOf(12L to emptyList(), 0L to listOf(gone), 12L to emptyList()), calls.toList())
        assertTrue(sealed.read()!!.decodeToString().contains("\"removals\":true"))
    }

    @Test(timeout = 30000) fun backgroundDrainsDirectLinkThenStopsAtIdle() = runBlocking {
        exchange(null, null, background = true)
    }

    @Test(timeout = 30000) fun upgradedPairReplaysLegacyCursorsOnceThenStops() = runBlocking {
        exchange(null, null, background = true, upgrade = true)
    }

    @Test(timeout = 30000) fun pairedOverExistingSshThenSwitchesToDirectWithoutLosingProjectsOrChats() = runBlocking {
        val forwards = AtomicInteger()
        val ssh = SshServer.setUpDefaultServer().apply {
            host = "127.0.0.1"
            port = 0
            keyPairProvider = SimpleGeneratorHostKeyProvider(File(tmp.root, "ssh.key").toPath())
            passwordAuthenticator = PasswordAuthenticator { user, password, _ -> user == "tester" && password == "test" }
            forwardingFilter = object : AcceptAllForwardingFilter() {
                override fun canConnect(type: TcpForwardingFilter.Type, address: SshdSocketAddress, session: Session): Boolean {
                    if (address.hostName != "127.0.0.2" || address.port != ChatLink.port) return false
                    forwards.incrementAndGet()
                    return true
                }
            }
            start()
        }
        val saved = RemoteStore(File(tmp.root, "computers"), box)
        val hub = RemoteHub(saved)
        try {
            val key = SshLink(SshTarget("127.0.0.1", ssh.port, "tester", "test", null)).use { it.connect().key }
            val computer = saved.save(RemoteComputer("pc", "Pc", "127.0.0.1", ssh.port, "tester",
                hostKey = key, vpnHost = "127.0.0.2", os = HostOs.WINDOWS), "test")
            saved.addProject("pc", "C:/work")
            saved.bind("chat", RemoteBinding("pc", "C:/work", "thread"))
            val before = saved.state.value
            exchange(hub, computer, background = true)
            assertEquals(4, forwards.get()) // Pair, dropped reply, retry, idle check. Then direct TLS.
            assertEquals(before, saved.state.value)
            assertEquals("test", saved.password("pc"))
        } finally {
            hub.closeAll()
            ssh.stop(true)
        }
    }

    private suspend fun exchange(hub: RemoteHub?, computer: RemoteComputer?, background: Boolean = false,
                                 upgrade: Boolean = false) {
        val identity = HeldCertificate.Builder().commonName("test").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(identity).build().sslContext()
        val host = "127.0.0.2"
        val invite = ChatLink.token()
        val sealed = SealedLinkFile(File(tmp.root, "peers"), box)
        val edits = background
        val outgoing = SharedMessage(UUID.randomUUID().toString(), "Chat", "CODEX", 1,
            UUID.randomUUID().toString(), "user", "מה נשמע?", 2, textRevision = 3)
        val incoming = outgoing.copy(id = UUID.randomUUID().toString(), role = "assistant", text = "All good", time = 3)
        var received: SyncPage? = null
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long) = if (after == 0L) SyncPage(1, listOf(outgoing)) else SyncPage(1, emptyList())
            override suspend fun merge(page: SyncPage) { if (page.messages.isNotEmpty()) received = page }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            tls.serverSocketFactory.createServerSocket(ChatLink.port, 2, InetAddress.getByName(host)).use { server ->
                if (edits) {
                    val ssl = server as javax.net.ssl.SSLServerSocket
                    ssl.sslParameters = ssl.sslParameters.apply { applicationProtocols = arrayOf(ChatLink.editsProtocol) }
                }
                server.soTimeout = 10000
                val exchange = executor.submit {
                    val key = server.accept().use { peer ->
                        peer.soTimeout = 10000
                        val input = DataInputStream(peer.getInputStream())
                        assertEquals(ChatLink.protocol, input.readUTF()); assertEquals("pair", input.readUTF())
                        assertEquals(invite, input.readUTF())
                        input.readUTF().also { DataOutputStream(peer.getOutputStream()).writeUTF("Test PC") }
                    }
                    if (upgrade) server.accept().use { peer ->
                        peer.soTimeout = 10000
                        val input = DataInputStream(peer.getInputStream())
                        assertEquals(ChatLink.protocol, input.readUTF())
                        assertEquals("sync", input.readUTF())
                        assertEquals(key, input.readUTF())
                        assertEquals(2L, input.readLong())
                        assertEquals(SyncPage(1, emptyList()), ChatLink.receive(input))
                        ChatLink.send(DataOutputStream(peer.getOutputStream()), SyncPage(2, emptyList()))
                    }
                    // SSH drops after the upload. A fresh forward must replay the unconfirmed page.
                    val dropFirst = computer != null && background
                    repeat(if (dropFirst) 2 else 1) { attempt ->
                        server.accept().use { peer ->
                            peer.soTimeout = 10000
                            val input = DataInputStream(peer.getInputStream())
                            assertEquals(ChatLink.protocol, input.readUTF()); assertEquals("sync", input.readUTF())
                            assertEquals(key, input.readUTF()); assertEquals(0L, input.readLong())
                            val expected = if (edits) outgoing else outgoing.copy(textRevision = 0)
                            assertEquals(listOf(expected), ChatLink.receive(input).messages)
                            if (!dropFirst || attempt > 0) {
                                ChatLink.send(DataOutputStream(peer.getOutputStream()), SyncPage(2, listOf(incoming)), edits)
                            }
                        }
                    }
                    repeat((if (background) 1 else 0) + (if (computer != null) 1 else 0)) {
                        server.accept().use { peer ->
                            peer.soTimeout = 10000
                            val input = DataInputStream(peer.getInputStream())
                            assertEquals(ChatLink.protocol, input.readUTF())
                            assertEquals("sync", input.readUTF())
                            assertEquals(key, input.readUTF())
                            assertEquals(2L, input.readLong())
                            assertEquals(SyncPage(1, emptyList()), ChatLink.receive(input))
                            ChatLink.send(DataOutputStream(peer.getOutputStream()), SyncPage(2, emptyList()))
                        }
                    }
                }
                val pin = ChatLink.pin(identity.certificate)
                DesktopChatSync(sealed, store, hub).pair("mike-sync:1:$host:$pin:$invite", computer, viaSsh = computer != null)
                if (upgrade) {
                    val legacy = sealed.read()!!.decodeToString().replaceFirst("{", """{"sent":1,"received":2,""")
                    sealed.write(legacy.encodeToByteArray())
                }
                val reports = mutableListOf<Throwable>()
                val restored = DesktopChatSync(sealed, store, hub, report = { reports += it })
                try {
                    if (background) {
                        assertFalse(withTimeout(10000) { restored.background() })
                        assertTrue("unexpected sync errors: $reports", reports.isEmpty())
                        assertTrue(sealed.read()!!.decodeToString().contains("\"sent\":1,\"received\":2"))
                        assertTrue(sealed.read()!!.decodeToString().contains("\"edits\":true"))
                    } else restored.foreground(true)
                    withTimeout(10000) { restored.computers.first { it.singleOrNull()?.status == "Connected" } }
                    assertEquals(listOf(if (edits) incoming else incoming.copy(textRevision = 0)), received?.messages)
                    if (computer != null) {
                        assertTrue(restored.computers.value.single().viaSsh)
                        restored.configure(pin, computer, viaSsh = false)
                        if (background) restored.foreground(true)
                        withTimeout(10000) { restored.computers.first { it.single().status == "Connected" && !it.single().viaSsh } }
                        assertEquals(computer.id, restored.computers.value.single().computerId)
                        restored.forgetComputer(computer.id)
                        assertTrue(restored.computers.value.isEmpty())
                    }
                    exchange.get(10, TimeUnit.SECONDS)
                } finally { restored.foreground(false) }
            }
        } finally { executor.shutdownNow() }
    }

    /** One computer that goes from off, through each refusal, back to working. */
    @Test(timeout = 60000) fun healthNamesEachFailureKeepsWhatWaitsAndClearsAfterRecovery() = runBlocking {
        val identity = HeldCertificate.Builder().commonName("test").build()
        val host = "127.0.0.4"
        val file = SealedLinkFile(File(tmp.root, "health"), box)
        file.write("""[{"name":"Pc","host":"$host","pin":"${ChatLink.pin(identity.certificate)}","key":"${ChatLink.token()}","sent":8,"received":12}]""".toByteArray())
        var broken = false
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long) = if (broken) error("disk") else SyncPage(after, emptyList())
            override suspend fun merge(page: SyncPage) = Unit
            override suspend fun waiting(after: Long) = if (after == 8L) 3 else 0
        }
        val reported = mutableListOf<Throwable>()
        val time = 1_000_000_000_000L
        val client = DesktopChatSync(file, store, report = { reported += it }, clock = { time })
        suspend fun health(): SyncHealth { client.background(); return client.computers.value.single().health }
        /** A null [reply] closes without an answer on both the first call and the retry. */
        suspend fun answered(certificate: HeldCertificate = identity, reply: ((DataOutputStream) -> Unit)?): SyncHealth {
            val tls = HandshakeCertificates.Builder().heldCertificate(certificate).build().sslContext()
            val executor = Executors.newSingleThreadExecutor()
            try {
                return tls.serverSocketFactory.createServerSocket(ChatLink.port, 2, InetAddress.getByName(host)).use { server ->
                    server.soTimeout = 10000
                    val call = executor.submit {
                        repeat(if (reply == null) 2 else 1) {
                            server.accept().use { peer ->
                                peer.soTimeout = 10000
                                val input = DataInputStream(peer.getInputStream())
                                try {
                                    repeat(3) { input.readUTF() }
                                    assertEquals(12L, input.readLong())
                                    assertEquals(8L, ChatLink.receive(input).cursor)
                                    reply?.invoke(DataOutputStream(peer.getOutputStream()))
                                } catch (e: java.io.IOException) {
                                    if (certificate === identity) throw e
                                }
                            }
                        }
                    }
                    health().also { call.get(10, TimeUnit.SECONDS) }
                }
            } finally { executor.shutdownNow() }
        }

        assertEquals(SyncHealth(0, 3, SyncProblem.OFFLINE), health())
        assertTrue("a computer that is off is not an error", reported.isEmpty())
        assertEquals(SyncProblem.REFUSED, answered { ChatLink.refuse(it, SyncProblem.REFUSED) }.problem)
        assertEquals(SyncProblem.REFUSED, answered { ChatLink.refuse(it, SyncProblem.REFUSED) }.problem)
        assertEquals("one report for one outage", 1, reported.size)
        assertEquals(SyncProblem.VERSION, answered { ChatLink.refuse(it, SyncProblem.VERSION) }.problem)
        assertEquals(SyncProblem.VERSION, answered { it.writeInt(7); it.write("{\"a\":1}".toByteArray()); it.flush() }.problem)
        assertEquals(SyncProblem.SAVE_THERE, answered { ChatLink.refuse(it, SyncProblem.SAVE_THERE) }.problem)
        val beforeDrop = reported.size
        assertEquals("an older Mike gives no reason", SyncHealth(0, 3, SyncProblem.OTHER), answered(reply = null))
        assertEquals(beforeDrop + 1, reported.size)
        assertTrue(reported.last() is java.io.EOFException)
        assertEquals(SyncProblem.IDENTITY, answered(HeldCertificate.Builder().commonName("other").build()) { }.problem)
        broken = true
        assertEquals(SyncProblem.SAVE_HERE, health().problem)
        broken = false
        val before = file.read()!!.decodeToString()
        assertTrue("a failure moves no cursor", before.contains("\"sent\":8,\"received\":12"))

        val good = answered { ChatLink.send(it, SyncPage(12, emptyList())) }
        assertEquals(SyncHealth(time, 0, null), good)
        assertEquals("the time survives a restart", time, DesktopChatSync(file, store).let { it.background(); it.computers.value.single().health.lastSuccess })
    }

    @Test(timeout = 10000) fun leavingTheAppSchedulesWorkAfterTheForegroundTransferStops() = runBlocking {
        val file = SealedLinkFile(File(tmp.root, "handoff"), box)
        file.write("""[{"name":"PC","host":"127.0.0.2","pin":"${ChatLink.token()}","key":"${ChatLink.token()}"}]""".toByteArray())
        val started = CompletableDeferred<Unit>()
        val stopped = CompletableDeferred<Unit>()
        val scheduled = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long): SyncPage {
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    try { awaitCancellation() } finally { stopped.complete(Unit) }
                }
                assertTrue(stopped.isCompleted)
                throw java.io.IOException("offline")
            }
            override suspend fun merge(page: SyncPage) = error("no reply")
        }
        val client = DesktopChatSync(file, store, schedule = { enabled, leaving ->
            if (enabled && leaving) scheduled.complete(Unit)
        })
        client.foreground(true)
        try {
            started.await()
            assertFalse(client.background())
            assertEquals(1, calls.get())
        } finally { client.foreground(false) }
        scheduled.await()
        assertFalse(client.background())
        assertEquals(2, calls.get())
    }

    @Test(timeout = 10000) fun cancelledOrTimedOutWorkPreservesProgressAndRespectsOptOut() = runBlocking {
        val pin = ChatLink.token()
        val file = SealedLinkFile(File(tmp.root, "history"), box)
        val initial = """[{"name":"PC","host":"127.0.0.2","pin":"$pin","key":"${ChatLink.token()}","sent":8,"received":12}]""".toByteArray()
        file.write(initial)
        val calls = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long): SyncPage {
                assertEquals(8L, after)
                calls.incrementAndGet()
                started.complete(Unit)
                awaitCancellation()
            }
            override suspend fun merge(page: SyncPage) = error("cancelled work cannot merge")
        }
        val plans = mutableListOf<Pair<Boolean, Boolean>>()
        val client = DesktopChatSync(file, store, schedule = { on, leaving -> plans += on to leaving })
        val first = async { client.background() }
        started.await()
        val other = async { client.background(100) }
        assertTrue(other.await())
        assertEquals(1, calls.get())
        first.cancelAndJoin()
        assertArrayEquals(initial, file.read())
        assertTrue(client.background(150))
        assertEquals(2, calls.get())
        client.setBackground(pin, false)
        assertFalse(DesktopChatSync(file, store).background())
        assertEquals(2, calls.get())
        assertFalse(client.computers.value.single().background)
        assertFalse(plans.last().first)
        client.setBackground(pin, true)
        assertTrue(plans.last().first)
        assertArrayEquals(initial, file.read())
        client.forget(pin)
        assertFalse(plans.last().first)
    }

    @Test fun attachesOldSyncWithoutResettingCursorsAndRejectsUntrustedRoutes() = runBlocking {
        val pin = ChatLink.token()
        val file = SealedLinkFile(File(tmp.root, "legacy"), box)
        file.write("""[{"name":"PC","host":"10.1.2.3","pin":"$pin","key":"${ChatLink.token()}","sent":8,"received":12}]""".toByteArray())
        val saved = RemoteStore(File(tmp.root, "computers"), box)
        val pc = saved.save(RemoteComputer("pc", "Pc", "10.1.2.3", user = "tester", hostKey = "known"), "test")
        val client = DesktopChatSync(file, object : ChatSyncStore {
            override suspend fun page(after: Long): SyncPage = error("unexpected sync")
            override suspend fun merge(page: SyncPage) = error("unexpected sync")
        }, RemoteHub(saved))
        client.configure(pin, pc, true)
        assertEquals("pc", client.computers.value.single().computerId)
        val linked = file.read()!!
        assertTrue(linked.decodeToString().contains("\"sent\":8,\"received\":12"))
        val other = saved.save(pc.copy(id = "other", host = "10.1.2.4"), "test")
        assertTrue(runCatching { client.configure(pin, other, true) }.isFailure)
        assertTrue(runCatching { client.pair("mike-sync:1:10.1.2.3:${ChatLink.token()}:${ChatLink.token()}", pc) }.isFailure)
        saved.update("pc") { it.copy(hostKey = "changed") }
        assertTrue(runCatching { client.configure(pin, pc, true) }.isFailure)
        assertArrayEquals(linked, file.read())
        client.forget(pin)
        assertTrue(client.computers.value.isEmpty())
    }
}
