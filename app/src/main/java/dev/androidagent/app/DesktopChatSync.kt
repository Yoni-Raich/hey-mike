package dev.androidagent.app

import android.content.Context
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.PhoneLibrary
import dev.androidagent.core.LibraryHint
import dev.androidagent.core.SessionStore
import dev.androidagent.remote.RemoteBinding
import dev.androidagent.problems.SyncFailure
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import dev.androidagent.uilogic.PcChats
import java.util.UUID
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.RemoteComputer
import dev.androidagent.remote.RemoteHub
import dev.androidagent.remote.SealedLinkFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
private data class DesktopPeer(
    val name: String, val host: String, val pin: String, val key: String,
    val sent: Long = 0, val received: Long = 0,
    // Older pairings have no SSH computer. Only the user can attach one.
    val computerId: String? = null, val sshKey: String? = null, val viaSsh: Boolean = false,
    val background: Boolean = true,
    val shareLibrary: Boolean = false,
    val edits: Boolean = false,
    /** The computer was told of every message taken out of a chat so far; an older Mike there never was. */
    val removals: Boolean = false,
    /** When a sync last succeeded, to about ten minutes: it is written with the cursors and rarely alone. */
    val syncedAt: Long = 0,
)

data class DesktopLinkRow(
    val name: String, val pin: String, val status: String,
    val host: String = "", val computerId: String? = null, val viaSsh: Boolean = false,
    val background: Boolean = true,
    val shareLibrary: Boolean = false,
    val health: SyncHealth = SyncHealth(),
)

/**
 * How to reach one paired computer, for live control only: [key] is the chat-sync key that proves the pairing
 * during live-control setup, never a control credential. SSH targets go through the computer's pinned forward.
 */
internal data class DesktopLinkTarget(
    val name: String, val host: String, val pin: String, val key: String,
    val viaSsh: Boolean, val computerId: String?, val sshKey: String?,
)

internal class DesktopInvite private constructor(val host: String, val pin: String, val ticket: String) {
    companion object {
        fun parse(code: String): DesktopInvite {
            require(code.length <= 128)
            val parts = code.split(':')
            require(parts.size == 5 && parts[0] == "mike-sync" && parts[1] == "1")
            val octets = parts[2].split('.')
            require(octets.size == 4 && octets.all { it.toIntOrNull() in 0..255 && it.toInt().toString() == it })
            require(ChatLink.validToken(parts[3]) && ChatLink.validToken(parts[4]))
            return DesktopInvite(parts[2], parts[3], parts[4])
        }
    }
}

class DesktopChatSync internal constructor(
    private val file: SealedLinkFile,
    private val store: ChatSyncStore,
    private val remote: RemoteHub? = null,
    private val schedule: ((Boolean, Boolean) -> Unit)? = null,
    /** A failure that is not just a computer that is off, once until sync works again. */
    private val report: (Throwable) -> Unit = {},
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(context: Context, store: ChatSyncStore, remote: RemoteHub) : this(
        SealedLinkFile(File(context.noBackupFilesDir, "desktop-links.bin"), KeystoreSecretBox("mike_desktop_links")),
        store, remote, DesktopSyncJobs(context)::reconcile,
        report = { (context.applicationContext as? AgentApplication)?.problems?.recordError(dev.androidagent.problems.ProblemKind.SYNC, "chat sync", it) },
    ) {
        val settings = ChatSettings(context.getSharedPreferences("ui", 0))
        readPins = { settings.pins }
    }
    private var readPins: () -> Set<String> = { emptySet() }
    private val lock = Mutex()
    // One owner for all transfers, including the interval while a cancelled socket unwinds.
    private val transfers = Mutex()
    @Volatile private var inFront = false
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val generation = MutableStateFlow(0L)
    private val statuses = mutableMapOf<String, String>()
    private val health = mutableMapOf<String, SyncHealth>()
    private val rows = MutableStateFlow(listOf<DesktopLinkRow>())
    val computers = rows.asStateFlow()

    private fun peers(): List<DesktopPeer> = file.read()?.let { Json.decodeFromString(it.toString(Charsets.UTF_8)) } ?: emptyList()

    private fun publish(peers: List<DesktopPeer>) {
        rows.value = peers.map {
            DesktopLinkRow(it.name, it.pin, statuses[it.pin] ?: "Connecting…", it.host, it.computerId, it.viaSsh, it.background, it.shareLibrary,
                health[it.pin] ?: SyncHealth(it.syncedAt))
        }
    }

    private fun plan(peers: List<DesktopPeer>, leaving: Boolean = false) {
        // System scheduling limits must never break pairing or an acknowledged transfer.
        try { schedule?.invoke(peers.any { it.background }, leaving) } catch (_: RuntimeException) { }
    }

    private fun save(peers: List<DesktopPeer>, restart: Boolean = true) {
        file.write(Json.encodeToString(peers).toByteArray())
        if (restart) {
            statuses.clear()
            generation.update { it + 1 }
            plan(peers, leaving = !inFront)
        }
        publish(peers)
    }

    private fun DesktopPeer.attach(computer: RemoteComputer?, tunnel: Boolean): DesktopPeer {
        require(!tunnel || (computer?.hostKey != null && host in computer.hosts))
        if (computer != null) {
            val saved = checkNotNull(remote?.store?.computer(computer.id))
            require(saved.hostKey == computer.hostKey && saved.hosts == computer.hosts && saved.user == computer.user)
        }
        return copy(computerId = computer?.id, sshKey = computer?.hostKey, viaSsh = tunnel)
    }

    private fun DesktopPeer.validComputer(): Boolean {
        val id = computerId ?: return !viaSsh
        val saved = remote?.store?.computer(id) ?: return false
        return (sshKey == null || sshKey == saved.hostKey) && (!viaSsh || host in saved.hosts)
    }

    private suspend fun <T> DesktopPeer.connect(action: (DataInputStream, DataOutputStream, ChatLink.Knows) -> T): T {
        check(validComputer())
        if (!viaSsh) return ChatLink.connectLibrary(host, pin, action = action)
        return checkNotNull(remote).withDesktopSync(checkNotNull(computerId), host, checkNotNull(sshKey)) { port ->
            ChatLink.connectLibrary("127.0.0.1", pin, port, action = action)
        }
    }

    suspend fun pair(code: String, computer: RemoteComputer? = null, viaSsh: Boolean = false, replacePin: String? = null) =
        withContext(Dispatchers.IO) {
            val invite = DesktopInvite.parse(code)
            lock.withLock {
                val saved = peers()
                val previous = saved.singleOrNull { it.pin == invite.pin }
                val target = computer ?: previous?.computerId?.let { checkNotNull(remote?.store?.computer(it)) }
                require(previous?.computerId == null || previous.computerId == target?.id)
                val old = target?.let { c -> saved.singleOrNull { it.computerId == c.id } }
                require(old == null || old.pin == invite.pin || old.pin == replacePin)
                val next = DesktopPeer("", invite.host, invite.pin, ChatLink.token()).attach(target, viaSsh)
                // Keep the working pairing until the replacement has authenticated.
                val name = next.connect { input, output, _ ->
                    output.writeUTF("pair")
                    output.writeUTF(invite.ticket)
                    output.writeUTF(next.key)
                    output.flush()
                    input.readUTF().take(80)
                }
                check(next.validComputer())
                save(saved.filterNot { it == previous || it == old } +
                    next.copy(name = name, background = (previous ?: old)?.background ?: true))
            }
        }

    /** Changing the route or attaching an existing pairing keeps both acknowledged cursors. */
    suspend fun configure(pin: String, computer: RemoteComputer?, viaSsh: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val saved = peers()
            val peer = saved.single { it.pin == pin }
            require(computer == null || saved.none { it.pin != pin && it.computerId == computer.id })
            val next = peer.attach(computer, viaSsh)
            save(saved.map { if (it == peer) next else it })
        }
    }

    suspend fun setShareLibrary(pin: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val saved = peers()
            val peer = saved.single { it.pin == pin }
            save(saved.map { if (it == peer) it.copy(shareLibrary = enabled) else it })
        }
    }

    suspend fun setBackground(pin: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val saved = peers()
            val peer = saved.single { it.pin == pin }
            if (peer.background != enabled) save(saved.map { if (it == peer) it.copy(background = enabled) else it })
        }
    }

    /** Paired computers that pass the same identity checks as a sync, for the live link. */
    internal suspend fun linkTargets(): List<DesktopLinkTarget> = withContext(Dispatchers.IO) {
        lock.withLock {
            peers().filter { it.validComputer() }.map {
                DesktopLinkTarget(it.name, it.host, it.pin, it.key, it.viaSsh, it.computerId, it.sshKey)
            }
        }
    }

    suspend fun forget(pin: String) = remove { it.pin == pin }
    suspend fun forgetComputer(id: String) = remove { it.computerId == id }

    private suspend fun remove(matches: (DesktopPeer) -> Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            val saved = peers()
            if (saved.any(matches)) save(saved.filterNot(matches))
        }
    }

    fun foreground(active: Boolean) {
        inFront = active
        job?.cancel()
        if (!active) {
            job = null
            io.launch {
                lock.withLock {
                    if (!inFront) runCatching { plan(peers(), leaving = true) }
                }
            }
            return
        }
        job = io.launch {
            generation.collectLatest { revision ->
                try {
                    transfers.withLock {
                        val saved = lock.withLock { peers().also { plan(it); publish(it) } }
                        coroutineScope {
                            for (peer in saved) launch { sync(peer, revision, background = false) }
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    rows.value = listOf(DesktopLinkRow("Chat sync", "", "Saved pairing could not be read"))
                }
            }
        }
    }

    /** True only when a long backlog needs another slice. Idle and offline peers stop polling. */
    internal suspend fun background(budgetMs: Long = 240_000L): Boolean = withContext(Dispatchers.IO) {
        if (inFront) return@withContext false
        withTimeoutOrNull(budgetMs) {
            transfers.withLock {
                if (inFront) return@withLock
                val revision = generation.value
                val saved = lock.withLock { peers().filter { it.background } }
                coroutineScope {
                    for (peer in saved) launch { sync(peer, revision, background = true) }
                }
            }
            false
        } ?: !inFront
    }

    /** A failure of this phone's own store, told apart from one of the link. */
    private inline fun <T> own(work: () -> T): T = try { work() } catch (e: CancellationException) { throw e } catch (e: Exception) {
        throw SyncFailure(SyncProblem.SAVE_HERE, e)
    }

    private suspend fun waiting(after: Long): Int = try { store.waiting(after) } catch (e: CancellationException) { throw e } catch (_: Exception) { 0 }

    private suspend fun sync(initial: DesktopPeer, revision: Long, background: Boolean) {
        var peer = initial
        var lastLibrary: PhoneLibrary? = null
        var lastScan = 0L
        val context = currentCoroutineContext()
        while (context.isActive && generation.value == revision && inFront != background) {
            var catchingUp = false
            try {
                val outgoing = own { store.page(peer.sent) }
                // Send a snapshot on first contact and on change, even with no new messages.
                // Avoid rebuilding the whole list for every eight messages during catch-up.
                val now = System.nanoTime()
                val cached = lastLibrary
                val layout = if (cached != null && now - lastScan < 2_000_000_000L) cached
                else if (peer.shareLibrary) phoneLibrary(
                    (store as? SessionStore)?.sessions?.value.orEmpty().map { it.id },
                    remote?.store?.state?.value?.bindings.orEmpty(), readPins(), peer.pin,
                ) else PhoneLibrary()
                if (layout !== cached) lastScan = now
                val (incoming, knows) = peer.connect { input, output, knows ->
                    context.ensureActive()
                    check(generation.value == revision && peer.validComputer())
                    output.writeUTF("sync")
                    output.writeUTF(peer.key)
                    output.writeLong(peer.received)
                    val update = layout.takeUnless { it == lastLibrary }
                    ChatLink.send(output, outgoing.copy(library = update), knows.edits, knows.library, knows.removals)
                    ChatLink.receive(input) to knows
                }
                context.ensureActive()
                lock.withLock {
                    val current = peers()
                    if (generation.value != revision || peer !in current || !peer.validComputer()) return
                    own { store.merge(incoming) }
                    lastLibrary = layout
                    // A legacy transfer could acknowledge a correction or a removal without applying it.
                    val replay = ((knows.edits && !peer.edits) || (knows.removals && !peer.removals)) && (peer.sent != 0L || peer.received != 0L)
                    catchingUp = replay || outgoing.cursor != peer.sent || incoming.cursor != peer.received
                    statuses[peer.pin] = if (outgoing.full || incoming.full) "Syncing…" else "Connected"
                    val at = clock()
                    val left = if (outgoing.full) waiting(outgoing.cursor) else 0
                    health[peer.pin] = (health[peer.pin] ?: SyncHealth(peer.syncedAt)).succeeded(at, left)
                    if (catchingUp || knows.edits != peer.edits || knows.removals != peer.removals || at - peer.syncedAt !in 0 until KEEP_TIME_MS) {
                        val next = if (replay) peer.copy(sent = 0, received = 0, edits = knows.edits, removals = knows.removals, syncedAt = at)
                            else peer.copy(sent = outgoing.cursor, received = incoming.cursor, edits = knows.edits, removals = knows.removals, syncedAt = at)
                        save(current.map { if (it == peer) next else it }, restart = false)
                        peer = next
                    } else publish(current)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lock.withLock {
                    if (generation.value != revision) return
                    val routed = peer.validComputer()
                    val problem = if (routed) ChatLink.problemOf(e) else SyncProblem.ROUTE
                    val before = health[peer.pin] ?: SyncHealth(peer.syncedAt)
                    if (problem != SyncProblem.OFFLINE && problem != before.problem) report(e)
                    health[peer.pin] = before.copy(waiting = waiting(peer.sent), problem = problem)
                    statuses[peer.pin] = if (!routed) "Check computer identity" else "Disconnected · retrying"
                    publish(peers())
                }
            }
            if (background && !catchingUp) return
            delay(if (catchingUp) 40 else 3000)
        }
    }
}

private const val KEEP_TIME_MS = 600_000L

internal fun phoneLibrary(
    ids: List<String>, bindings: Map<String, RemoteBinding>, pins: Set<String>, salt: String,
): PhoneLibrary {
    val pinned = pins.mapNotNull { it.substringAfter(":chat-", "").ifEmpty { null } }.toSet()
    val groups = mutableMapOf<Pair<String, String>, Pair<String, String>>()
    return PhoneLibrary(buildMap {
        for (id in ids) {
            if (runCatching { UUID.fromString(id).toString() }.getOrNull() != id) continue
            val binding = bindings[id]
            val pin = id in pinned
            if (binding == null && !pin) continue
            val project = binding?.let {
                val path = PcChats.pathKey(it.cwd)
                groups.getOrPut(it.computerId to path) {
                    val name = it.cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
                        .filterNot(Char::isISOControl).trim().take(120)
                    val group = UUID.nameUUIDFromBytes((salt + ":" + it.computerId + ":" + path).toByteArray()).toString()
                    group to name
                }
            }
            if (project != null && project.second.isNotEmpty()) put(id, LibraryHint(pin, project.first, project.second))
            else if (pin) put(id, LibraryHint(pinned = true))
            if (size >= 50_000) break
        }
    })
}
