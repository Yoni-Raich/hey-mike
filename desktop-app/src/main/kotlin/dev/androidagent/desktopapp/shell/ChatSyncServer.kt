package dev.androidagent.desktopapp.shell

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.NodeProtocol
import dev.androidagent.core.PhoneLibrary
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.NodeEnrollmentServer
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import okhttp3.tls.HeldCertificate
import java.awt.image.BufferedImage
import java.io.*
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.InetAddress
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Properties

import java.util.concurrent.TimeUnit
import javax.net.ssl.*
import javax.swing.*

/** The listener exists only after the user offers or pairs a link. One paired phone per computer. */
class ChatSyncServer(
    folder: File,
    box: SecretBox,
    private val store: ChatSyncStore,
    private val port: Int = ChatLink.port,
    private val liveNodeServer: NodeLinkServer? = null,
    private val onDisconnectPhone: () -> Unit = {},
    private val showLibrary: (PhoneLibrary) -> Unit = {},
    /** Built with this server's [syncKeyMatches]; null keeps live-control setup off. */
    enrollment: ((syncKeyMatches: (String) -> Boolean) -> NodeEnrollmentServer)? = null,
    /** Chats that could not be saved or read here, once until sync works again. */
    private val onProblem: (Throwable) -> Unit = {},
) : AutoCloseable {
    private val enrollmentServer = enrollment?.invoke(::syncKeyMatches)
    private val state = SealedLinkFile(File(folder, "chat-link.bin"), box)
    private val props = Properties().apply { state.read()?.inputStream()?.use(::load) }
    private var library = runCatching {
        props.getProperty("library")?.let { Json.decodeFromString<PhoneLibrary>(it).also { value -> value.validate() } }
    }.getOrNull() ?: PhoneLibrary()

    private var requested: Pair<String, Long>? = null

    @Synchronized fun requestOpen(key: String): Boolean {
        if (!paired.value || key !in library.threads) return false
        requested = key to (System.nanoTime() + TimeUnit.SECONDS.toNanos(60))
        return true
    }

    private fun updateLibrary(snapshot: PhoneLibrary) {
        // Do not blank the last list during a cold start. Pins and Mike chats can still change.
        val next = if (snapshot.pending && snapshot.source == library.source) {
            val projects = snapshot.projects.toMutableMap()
            val kept = library.threads.filterValues { row ->
                if (row.group !in projects && projects.size < 10_000) projects[row.group] = library.projects.getValue(row.group)
                row.group in projects
            }
            snapshot.copy(projects = projects, threads = kept, pending = false)
        } else snapshot.copy(pending = false)
        if (library == next) return
        requested = requested?.takeIf { it.first in next.threads }
        if (next == PhoneLibrary()) props.remove("library")
        else props.setProperty("library", Json.encodeToString(next))
        save()
        library = next
        showLibrary(next)
    }

    private val identity by lazy {
        props.getProperty("identity")?.let(HeldCertificate.Companion::decode) ?: HeldCertificate.Builder()
            // Valid from yesterday: a phone whose clock is a little behind would otherwise refuse its first pairing.
            .commonName("Mike Desktop").validityInterval(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(1), System.currentTimeMillis() + TimeUnit.DAYS.toMillis(3650)).build().also {
                props.setProperty("identity", it.certificatePem() + it.privateKeyPkcs8Pem())
                save()
            }
    }
    val certificatePin: String get() = ChatLink.pin(identity.certificate)
    val boundPort: Int get() = listener?.localPort ?: port
    private fun save() = state.write(ByteArrayOutputStream().also { props.store(it, null) }.toByteArray())
    private var ticket = ""
    private var expires = 0L
    @Volatile private var listener: SSLServerSocket? = null
    private val workers = java.util.concurrent.ThreadPoolExecutor(0, 8, 10L, TimeUnit.SECONDS,
        java.util.concurrent.SynchronousQueue<Runnable>(), java.util.concurrent.ThreadFactory { r -> Thread(r, "Mike chat sync").apply { isDaemon = true } })
    val paired = kotlinx.coroutines.flow.MutableStateFlow(props.containsKey("key"))
    /** How sync with the paired phone is doing, for the Devices page. */
    val health = kotlinx.coroutines.flow.MutableStateFlow(SyncHealth(props.getProperty("syncedAt")?.toLongOrNull() ?: 0L))
    /** The last place in this computer's chats that the phone confirmed; null until it calls. */
    @Volatile private var confirmed: Long? = null
    private val reconnect = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { task ->
        Thread(task, "Mike chat reconnect").apply { isDaemon = true }
    }
    init {
        if (paired.value) showLibrary(library)
        if (paired.value) runCatching { listen(props.getProperty("host")) }
        reconnect.scheduleWithFixedDelay({
            synchronized(this) {
                if (paired.value && listener?.isClosed != false) runCatching { listen(props.getProperty("host")) }
            }
            runCatching { countWaiting() }
        }, 5, 10, TimeUnit.SECONDS)
    }

    @Synchronized private fun listen(host: String) {
        if (listener?.isClosed == false && listener?.inetAddress?.hostAddress == host) return
        listener?.close()
        val keys = KeyStore.getInstance("PKCS12").apply {
            load(null, null)
            setKeyEntry("desktop", identity.keyPair.private, charArrayOf(), arrayOf(identity.certificate))
        }
        val km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, charArrayOf()) }
        val tls = SSLContext.getInstance("TLSv1.3").apply { init(km.keyManagers, null, null) }
        val socket = tls.serverSocketFactory.createServerSocket(port, 8, InetAddress.getByName(host)) as SSLServerSocket
        socket.enabledProtocols = arrayOf("TLSv1.3")
        socket.sslParameters = socket.sslParameters.apply { applicationProtocols = arrayOf(ChatLink.catalogProtocol, ChatLink.removalsProtocol, ChatLink.libraryProtocol, ChatLink.editsProtocol) }
        listener = socket
        kotlin.concurrent.thread(isDaemon = true, name = "Mike chat listener") {
            while (!socket.isClosed) {
                val peer = try { socket.accept() as SSLSocket } catch (_: IOException) { break }
                try { workers.execute { peer.use { runCatching { serve(it) } } } }
                catch (_: java.util.concurrent.RejectedExecutionException) { peer.close() }
            }
        }
    }
    private fun countWaiting() {
        val after = confirmed ?: return
        val waiting = runBlocking { store.waiting(after) }
        health.update { it.copy(waiting = waiting) }
    }

    private fun synced() {
        val now = System.currentTimeMillis()
        health.update { it.succeeded(now, it.waiting) }
        synchronized(this) {
            if (now - (props.getProperty("syncedAt")?.toLongOrNull() ?: 0L) !in 0 until 600_000L) {
                props.setProperty("syncedAt", now.toString())
                save()
            }
        }
    }

    /** Answers with the reason, then reads what the phone still sends: closing on unread bytes can drop the answer. */
    private fun refuse(peer: SSLSocket, input: DataInputStream, output: DataOutputStream, problem: SyncProblem) {
        ChatLink.refuse(output, problem)
        peer.soTimeout = 2000
        val rest = ByteArray(8192)
        var read = 0
        while (read < 4 * 1024 * 1024) read += input.read(rest).also { if (it < 0) return }
    }

    private fun serve(peer: SSLSocket) {
        peer.soTimeout = 10000
        val input = DataInputStream(peer.inputStream)
        val output = DataOutputStream(peer.outputStream)
        val protocol = input.readUTF()
        if (protocol == NodeProtocol.PROTOCOL) {
            liveNodeServer?.handleConnection(peer, input, output)
            return
        }
        if (protocol == NodeProtocol.ENROLL_PROTOCOL) {
            enrollmentServer?.handleConnection(peer, input, output)
            return
        }
        if (protocol != ChatLink.protocol) return refuse(peer, input, output, SyncProblem.VERSION)
        when (input.readUTF()) {
            "pair" -> {
                val code = input.readUTF()
                val key = input.readUTF()
                synchronized(this) {
                    require(ticket.isNotEmpty() && System.nanoTime() < expires && matches(code, ticket) && ChatLink.validToken(key))
                    updateLibrary(PhoneLibrary())
                    props.setProperty("key", key)
                    props.setProperty("host", peer.localAddress.hostAddress)
                    save()
                    paired.value = true
                    health.value = SyncHealth()
                    props.remove("syncedAt")
                    confirmed = null
                    ticket = ""
                }
                output.writeUTF(System.getenv("COMPUTERNAME") ?: "Mike Desktop")
            }
            "sync" -> {
                val key = input.readUTF()
                fun authorized() = synchronized(this) { props.getProperty("key")?.let { matches(it, key) } == true }
                if (!authorized()) return refuse(peer, input, output, SyncProblem.REFUSED)
                val since = input.readLong().also { require(it >= 0) }
                val uploaded = try { ChatLink.receive(input) } catch (e: IllegalArgumentException) {
                    health.update { it.copy(problem = SyncProblem.VERSION) }
                    return refuse(peer, input, output, SyncProblem.VERSION)
                }
                val knows = ChatLink.Knows.of(peer.applicationProtocol)
                require(knows.library || uploaded.library == null)
                require(uploaded.openListed == null)
                require(knows.catalog || (!uploaded.canOpen && uploaded.library?.let { it == PhoneLibrary(it.chats) } != false))
                require(knows.removals || uploaded.removed.isEmpty())
                if (!authorized()) return refuse(peer, input, output, SyncProblem.REFUSED)
                val page = try { runBlocking { store.merge(uploaded); store.page(since) } } catch (e: Exception) {
                    if (health.value.problem != SyncProblem.SAVE_HERE) onProblem(e)
                    health.update { it.copy(problem = SyncProblem.SAVE_HERE) }
                    return refuse(peer, input, output, SyncProblem.SAVE_THERE)
                }
                require(authorized())
                uploaded.library?.let { next ->
                    synchronized(this) {
                        require(authorized())
                        updateLibrary(next)
                    }
                }
                // Old phones upload their own TaskDesk rows but reject non-UUIDs on receipt.
                // Keep the original IDs in the store and advance even past an all-brief page.
                val open = synchronized(this) {
                    val ask = requested
                    if (ask != null && System.nanoTime() < ask.second && !uploaded.canOpen) return@synchronized null
                    requested = null
                    ask?.first?.takeIf { authorized() && uploaded.canOpen && System.nanoTime() < ask.second && it in library.threads }
                }
                ChatLink.send(output, page.copy(messages = page.messages.filterNot { it.isLegacyBrief() }, openListed = open),
                    edits = knows.edits, removals = knows.removals, catalog = knows.catalog)
                confirmed = since
                synced()
            }
        }
    }
    private fun matches(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    /** Drops the phone's sync key and stops listening. Chat history stays. */
    fun forgetPhone() {
        synchronized(this) { props.remove("key"); updateLibrary(PhoneLibrary()); save(); this.paired.value = false; ticket = ""; listener?.close(); listener = null }
    }

    /** True only for the sync key of the phone paired with this computer now. */
    fun syncKeyMatches(key: String): Boolean = synchronized(this) { props.getProperty("key")?.let { matches(it, key) } == true }

    @Synchronized internal fun invite(host: String): String {
        listen(host)
        ticket = ChatLink.token()
        expires = System.nanoTime() + TimeUnit.MINUTES.toNanos(3)
        return "mike-sync:1:" + host + ":" + ChatLink.pin(identity.certificate) + ":" + ticket
    }

    fun manage() {
        try {
            val hosts = NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>().map { it.hostAddress }
            val paired = synchronized(this) { props.containsKey("key") }
            val choices = if (paired) arrayOf("Pair again", "Disconnect phone", "Close") else arrayOf("Pair phone", "Close")
            val choice = JOptionPane.showOptionDialog(null, "Sync chat text with your phone over Wi-Fi or VPN.", "Chat sync",
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, choices, choices.last())
            if (paired && choice == 1) {
                forgetPhone()
                runCatching { onDisconnectPhone() }
                return
            }
            if (choice != 0) return
            val host = JOptionPane.showInputDialog(null, "Choose the address reachable from your phone.", "Pair phone",
                JOptionPane.PLAIN_MESSAGE, null, hosts.toTypedArray(), hosts.firstOrNull()) as? String ?: return
            val code = invite(host)
            try {
                val qr = QRCodeWriter().encode(code, BarcodeFormat.QR_CODE, 320, 320)
                val image = BufferedImage(qr.width, qr.height, BufferedImage.TYPE_INT_RGB)
                for (y in 0 until qr.height) for (x in 0 until qr.width) image.setRGB(x, y, if (qr[x,y]) 0 else 0xffffff)
                JOptionPane.showMessageDialog(null, arrayOf("On your phone, open Computers and choose Scan desktop QR.", ImageIcon(image)),
                    "Pair phone • expires in 3 minutes", JOptionPane.PLAIN_MESSAGE)
            } finally { synchronized(this) { ticket = ""; if (!props.containsKey("key")) { listener?.close(); listener = null } } }
        } catch (failure: Exception) { JOptionPane.showMessageDialog(null, failure.message ?: "Could not open the link.") }
    }
    @Synchronized override fun close() { reconnect.shutdownNow(); paired.value = false; ticket = ""; listener?.close(); listener = null; workers.shutdownNow() }
}
