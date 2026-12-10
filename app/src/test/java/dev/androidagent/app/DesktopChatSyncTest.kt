package dev.androidagent.app

import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.SyncPage
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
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

class DesktopChatSyncTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun savedPairingRestoresAndExchangesFinishedText() = runBlocking {
        val identity = HeldCertificate.Builder().commonName("test").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(identity).build().sslContext()
        val host = "127.0.0.2"
        val invite = ChatLink.token()
        val sealed = SealedLinkFile(File(tmp.root, "peers"), object : SecretBox {
            override fun seal(plain: ByteArray) = plain
            override fun open(sealed: ByteArray) = sealed
        })
        val outgoing = SharedMessage(UUID.randomUUID().toString(), "Chat", "CODEX", 1,
            UUID.randomUUID().toString(), "user", "מה נשמע?", 2)
        val incoming = outgoing.copy(id = UUID.randomUUID().toString(), role = "assistant", text = "All good", time = 3)
        var received: SyncPage? = null
        val store = object : ChatSyncStore {
            override suspend fun page(after: Long) = if (after == 0L) SyncPage(1, listOf(outgoing)) else SyncPage(1, emptyList())
            override suspend fun merge(page: SyncPage) { received = page }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            tls.serverSocketFactory.createServerSocket(ChatLink.port, 2, InetAddress.getByName(host)).use { server ->
                server.soTimeout = 10000
                val exchange = executor.submit {
                    val key = server.accept().use { peer ->
                        peer.soTimeout = 10000
                        val input = DataInputStream(peer.getInputStream())
                        assertEquals(ChatLink.protocol, input.readUTF()); assertEquals("pair", input.readUTF())
                        assertEquals(invite, input.readUTF())
                        input.readUTF().also { DataOutputStream(peer.getOutputStream()).writeUTF("Test PC") }
                    }
                    server.accept().use { peer ->
                        peer.soTimeout = 10000
                        val input = DataInputStream(peer.getInputStream())
                        assertEquals(ChatLink.protocol, input.readUTF()); assertEquals("sync", input.readUTF())
                        assertEquals(key, input.readUTF()); assertEquals(0L, input.readLong())
                        assertEquals(listOf(outgoing), ChatLink.receive(input).messages)
                        ChatLink.send(DataOutputStream(peer.getOutputStream()), SyncPage(2, listOf(incoming)))
                    }
                }
                DesktopChatSync(sealed, store).pair("mike-sync:1:$host:" + ChatLink.pin(identity.certificate) + ":" + invite)
                val restored = DesktopChatSync(sealed, store)
                try {
                    restored.foreground(true)
                    withTimeout(10000) { restored.computers.first { it.singleOrNull()?.status == "Connected" } }
                    exchange.get(10, TimeUnit.SECONDS)
                    assertEquals(listOf(incoming), received?.messages)
                } finally { restored.foreground(false) }
            }
        } finally { executor.shutdownNow() }
        Unit
    }
}
