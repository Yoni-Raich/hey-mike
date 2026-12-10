package dev.androidagent.app

import android.content.Context
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.KeystoreSecretBox
import dev.androidagent.remote.SealedLinkFile
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class DesktopPeer(val name: String, val host: String, val pin: String, val key: String,
                               val sent: Long = 0, val received: Long = 0)
data class DesktopLinkRow(val name: String, val pin: String, val status: String)

class DesktopChatSync internal constructor(private val file: SealedLinkFile, private val store: ChatSyncStore) {
    constructor(context: Context, store: ChatSyncStore) : this(
        SealedLinkFile(File(context.noBackupFilesDir, "desktop-links.bin"), KeystoreSecretBox("mike_desktop_links")), store
    )
    private val lock = Mutex()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val statuses = mutableMapOf<String, String>()
    private val rows = MutableStateFlow(listOf<DesktopLinkRow>())
    val computers = rows.asStateFlow()
    private fun peers(): List<DesktopPeer> = file.read()?.let { Json.decodeFromString(it.toString(Charsets.UTF_8)) } ?: emptyList()
    private fun publish(peers: List<DesktopPeer>) {
        rows.value = peers.map { DesktopLinkRow(it.name, it.pin, statuses[it.pin] ?: "Connecting…") }
    }
    private fun save(peers: List<DesktopPeer>) {
        file.write(Json.encodeToString(peers).toByteArray())
        publish(peers)
    }
    suspend fun pair(code: String) = withContext(Dispatchers.IO) {
        val parts = code.split(':')
        require(parts.size == 5 && parts[0] == "mike-sync" && parts[1] == "1") { "This is not a Mike desktop QR." }
        val host = parts[2]
        require(host.matches(Regex("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) && ChatLink.validToken(parts[3]) && ChatLink.validToken(parts[4]))
        lock.withLock {
            val existing = peers()
            val key = ChatLink.token()
            val name = ChatLink.connect(host, parts[3]) { input, output ->
                output.writeUTF("pair"); output.writeUTF(parts[4]); output.writeUTF(key); output.flush()
                input.readUTF().take(80)
            }
            save(existing.filterNot { it.pin == parts[3] } + DesktopPeer(name, host, parts[3], key))
        }
    }
    suspend fun forget(pin: String) = withContext(Dispatchers.IO) { lock.withLock { save(peers().filterNot { it.pin == pin }) } }

    fun foreground(active: Boolean) {
        job?.cancel()
        job = if (!active) null else io.launch {
            while (isActive) {
                var catchingUp = false
                val saved = try { lock.withLock { peers().also(::publish) } }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) {
                    rows.value = listOf(DesktopLinkRow("Chat sync", "", "Saved pairing could not be read"))
                    return@launch
                }
                for (peer in saved) {
                    try {
                        val outgoing = store.page(peer.sent)
                        val incoming = ChatLink.connect(peer.host, peer.pin) { input, output ->
                            output.writeUTF("sync"); output.writeUTF(peer.key); output.writeLong(peer.received)
                            ChatLink.send(output, outgoing)
                            ChatLink.receive(input)
                        }
                        ensureActive()
                        lock.withLock {
                            val current = peers()
                            if (peer !in current) return@withLock
                            store.merge(incoming)
                            statuses[peer.pin] = "Connected"
                            if (outgoing.cursor != peer.sent || incoming.cursor != peer.received) {
                                save(current.map { if (it == peer) it.copy(sent = outgoing.cursor, received = incoming.cursor) else it })
                                catchingUp = true
                            } else publish(current)
                        }
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { lock.withLock { statuses[peer.pin] = "Disconnected · retrying"; publish(peers()) } }
                }
                delay(if (catchingUp) 40 else 3000)
            }
        }
    }
}
