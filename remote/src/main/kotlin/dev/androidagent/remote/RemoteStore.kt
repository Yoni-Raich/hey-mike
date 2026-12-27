package dev.androidagent.remote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import dev.androidagent.core.EngineKind

/**
 * How much Codex on a computer may do without asking.
 *
 * The user picks this per computer. [ASK] is Codex's own default preset:
 * writes inside the project folder run, extra access asks on the phone.
 * [FULL] gives Codex access to all files, while keeping its approval path for
 * risky commands. Never disables that path and makes Codex reject those
 * commands instead. Keep the persisted FULL name for existing computers.
 */
enum class RemoteAccess(val sandbox: String, val approvalPolicy: String) {
    ASK("workspace-write", "on-request"),
    FULL("danger-full-access", "on-request"),
}

/** A computer the user added. The password is kept apart, in [RemoteStore]. */
data class RemoteComputer(
    val id: String,
    val label: String,
    /** The address on the home network, tried first. Blank when only [vpnHost] is known. */
    val host: String,
    val port: Int = 22,
    val user: String,
    val access: RemoteAccess = RemoteAccess.ASK,
    /** The SSH host key trusted on first connect, base64 of the key blob. */
    val hostKey: String? = null,
    /** `SHA256:...` of [hostKey], as `ssh-keygen -l` prints it. */
    val fingerprint: String? = null,
    /** The folder a chat was last opened in, where the folder picker starts. */
    val lastFolder: String? = null,
    /**
     * A second address for the same computer, such as its Tailscale address,
     * tried when [host] does not answer. The pinned [hostKey] holds for both.
     */
    val vpnHost: String? = null,
    /** Windows or Linux, learned on the first connection; null until then. */
    val os: HostOs? = null,
) {
    /** Every address to try, home network first. */
    val hosts: List<String> get() = listOf(host, vpnHost.orEmpty()).filter { it.isNotBlank() }.distinct()

    val address: String get() = hosts.first().let { if (port == 22) "$user@$it" else "$user@$it:$port" }
}

/** A folder on a computer the user works in: chats are started under it. */
data class RemoteProject(val computerId: String, val path: String)

/** One chat that runs on a computer instead of on the phone. */
data class RemoteBinding(
    val computerId: String,
    /** The working folder, as the computer spells it (`C:\Users\...`). */
    val cwd: String,
    /** The [engine] thread on that computer, once there is one. */
    val threadId: String? = null,
    /** Null only for bindings saved by older app versions, before origin was recorded. */
    val importedFromPc: Boolean? = false,
    /** The native engine owning [threadId]; old bindings are Codex. */
    val engine: EngineKind = EngineKind.CODEX,
    /** The other engine's thread on the same computer, kept while the chat runs on [engine]. */
    val parked: ParkedBinding? = null,
    /**
     * Earlier threads of Mike's own that the chat no longer uses, because the
     * user changed a message in them. They stay on the computer and are not
     * chats to list beside this one.
     */
    val left: Set<EngineThread> = emptySet(),
) {
    /** The thread [kind] has on the computer for this chat, current or parked. */
    fun thread(kind: EngineKind): String? = when {
        engine == kind -> threadId
        parked?.engine == kind -> parked.threadId
        else -> null
    }

    /** Where [id] of [kind] came from: true the computer, false Mike, null unknown (older bindings). */
    fun imported(kind: EngineKind, id: String): Boolean? = when {
        engine == kind && threadId == id -> importedFromPc
        parked?.engine == kind && parked.threadId == id -> parked.importedFromPc
        else -> false
    }

    /**
     * This binding once [kind] runs [id]. The other engine's thread is parked,
     * not dropped: switching back resumes it on the computer instead of
     * starting an empty one.
     */
    fun opened(kind: EngineKind, id: String): RemoteBinding {
        if (engine == kind) {
            if (threadId == id) return this
            // A thread Mike made in place of an earlier one is Mike's.
            return copy(threadId = id, importedFromPc = if (threadId == null) importedFromPc else false,
                left = left.with(engine, threadId, importedFromPc) - EngineThread(kind, id))
        }
        val returning = parked?.takeIf { it.engine == kind && it.threadId == id }
        return copy(
            engine = kind,
            threadId = id,
            importedFromPc = returning?.importedFromPc ?: false,
            parked = threadId?.let { ParkedBinding(engine, it, importedFromPc) } ?: parked?.takeIf { it.engine != kind },
            left = (parked?.takeIf { returning == null && it.engine == kind }
                ?.let { left.with(it.engine, it.threadId, it.importedFromPc) } ?: left) - EngineThread(kind, id),
        )
    }

    /** A conversation of the computer's own stays one to open; what is not known to be Mike's counts as such. */
    private fun Set<EngineThread>.with(engine: EngineKind, id: String?, imported: Boolean?): Set<EngineThread> =
        if (id == null || imported != false) this else this + EngineThread(engine, id)
}

data class EngineThread(val engine: EngineKind, val id: String)

/** A chat's thread on a computer for the engine it is not running on right now. */
data class ParkedBinding(val engine: EngineKind, val threadId: String, val importedFromPc: Boolean?)

data class RemoteState(
    val computers: List<RemoteComputer> = emptyList(),
    val bindings: Map<String, RemoteBinding> = emptyMap(),
    /** The computer used when the user does not pick one. Always set while there are computers. */
    val defaultComputerId: String? = null,
    /** Folders the user picked, in the order they were added. */
    val projects: List<RemoteProject> = emptyList(),
    /**
     * The saved state could not be opened. It is sealed with a Keystore key,
     * so this means it was changed by something other than this app, or the
     * key is gone. Nothing from it is trusted.
     */
    val unreadable: Boolean = false,
    /** Direct runs, sealed together with their destination and retry key. */
    val tasks: Map<String, ComputerTask> = emptyMap(),
) {
    val defaultComputer: RemoteComputer? get() = computers.firstOrNull { it.id == defaultComputerId }
}

/**
 * Seals and opens bytes with a key that never leaves this app.
 *
 * The phone agent's shell runs as this app's own Linux user and can rewrite
 * any file the app owns. A computer's host, its password and which chat runs
 * where are therefore stored only through this box: authenticated encryption
 * means an edited file does not open, instead of pointing a saved password at
 * another host.
 */
interface SecretBox {
    fun seal(plain: ByteArray): ByteArray
    fun open(sealed: ByteArray): ByteArray
}

/**
 * Computers, their passwords and chat bindings, in one sealed file.
 *
 * One file keeps the three consistent: a binding can never outlive its
 * computer, and a password cannot be moved to another host by editing a
 * separate list.
 */
class RemoteStore(private val file: File, private val box: SecretBox) {

    private data class Stored(val state: RemoteState, val passwords: Map<String, String>)

    private var stored: Stored = load()
    private val mutableState = MutableStateFlow(stored.state)
    val state: StateFlow<RemoteState> = mutableState.asStateFlow()

    @Synchronized fun computer(id: String): RemoteComputer? = stored.state.computers.firstOrNull { it.id == id }

    @Synchronized fun password(id: String): String? = stored.passwords[id]

    @Synchronized fun binding(sessionId: String): RemoteBinding? = stored.state.bindings[sessionId]

    /** The chat and binding that own [threadId], if a computer runs it. */
    @Synchronized fun bindingForThread(threadId: String): Pair<String, RemoteBinding>? =
        stored.state.bindings.entries.firstOrNull { it.value.threadId == threadId || it.value.parked?.threadId == threadId }?.toPair()

    /**
     * Add a computer, or change one. A null [password] keeps the saved one.
     * The first computer, or one saved with [makeDefault], becomes the default.
     */
    @Synchronized fun save(computer: RemoteComputer, password: String?, makeDefault: Boolean = false): RemoteComputer {
        val existing = computer(computer.id)
        // A changed home address is a different machine: its old key proves
        // nothing. A changed VPN address keeps the pin, so that address must
        // present the same key or the connection is refused.
        val moved = existing != null && (existing.host != computer.host || existing.port != computer.port)
        val next = if (moved) computer.copy(hostKey = null, fingerprint = null) else computer
        val computers = stored.state.computers.filterNot { it.id == computer.id } + next
        val passwords = if (password == null) stored.passwords else stored.passwords + (computer.id to password)
        val default = if (makeDefault || stored.state.defaultComputer == null) computer.id else stored.state.defaultComputerId
        write(Stored(stored.state.copy(computers = computers, defaultComputerId = default), passwords))
        return next
    }

    /** Remember [path] as a project on the computer. Adding it again changes nothing. */
    @Synchronized fun addProject(computerId: String, path: String) {
        require(computer(computerId) != null) { "Unknown computer" }
        val project = RemoteProject(computerId, path)
        if (project in stored.state.projects) return
        write(Stored(stored.state.copy(projects = stored.state.projects + project), stored.passwords))
    }

    /** Forget a project. Its chats stay; the folder on the computer is not touched. */
    @Synchronized fun removeProject(computerId: String, path: String) {
        val project = RemoteProject(computerId, path)
        if (project !in stored.state.projects) return
        write(Stored(stored.state.copy(projects = stored.state.projects - project), stored.passwords))
    }

    @Synchronized fun setDefault(id: String) {
        if (computer(id) == null) return
        write(Stored(stored.state.copy(defaultComputerId = id), stored.passwords))
    }

    @Synchronized fun remove(id: String) {
        val computers = stored.state.computers.filterNot { it.id == id }
        val default = stored.state.defaultComputerId.takeIf { it != id } ?: computers.firstOrNull()?.id
        write(
            Stored(
                stored.state.copy(
                    computers = computers,
                    defaultComputerId = default,
                    bindings = stored.state.bindings.filterValues { it.computerId != id },
                    projects = stored.state.projects.filterNot { it.computerId == id },
                    tasks = stored.state.tasks.mapValues { (_, task) ->
                        if (task.computerId == id && !task.terminal) task.at(dev.androidagent.core.AgentTaskStatus.UNKNOWN, "Computer removed; remote outcome is unknown.") else task
                    },
                ),
                stored.passwords - id,
            ),
        )
    }

    @Synchronized fun update(id: String, change: (RemoteComputer) -> RemoteComputer) {
        val current = computer(id) ?: return
        write(Stored(stored.state.copy(computers = stored.state.computers.map { if (it.id == id) change(current) else it }), stored.passwords))
    }

    @Synchronized fun bind(sessionId: String, binding: RemoteBinding) {
        require(computer(binding.computerId) != null) { "Unknown computer" }
        write(Stored(stored.state.copy(bindings = stored.state.bindings + (sessionId to binding)), stored.passwords))
    }

    @Synchronized fun unbind(sessionId: String) {
        if (sessionId !in stored.state.bindings) return
        write(Stored(stored.state.copy(bindings = stored.state.bindings - sessionId), stored.passwords))
    }

    @Synchronized fun saveTask(task: ComputerTask): ComputerTask {
        require(computer(task.computerId) != null || task.id in stored.state.tasks) { "Unknown computer" }
        val existing = stored.state.tasks[task.id]
        if (existing != null) {
            require(existing.requestId == task.requestId && existing.originSessionId == task.originSessionId &&
                existing.computerId == task.computerId && existing.project == task.project &&
                existing.message == task.message && existing.model == task.model) { "A computer task receipt cannot change destination or request." }
            // Removal or recovery can race the last progress emission. A
            // terminal receipt must never become live again. Only an outcome that
            // is still being checked may be replaced, by the one that was found.
            if (existing.terminal && existing.status != task.status && !(existing.checking && task.terminal && !task.checking)) return existing
        } else require(stored.state.tasks.values.none { it.originSessionId == task.originSessionId && it.requestId == task.requestId }) {
            "This source chat already reserved that requestId."
        }
        write(Stored(stored.state.copy(tasks = stored.state.tasks + (task.id to task)), stored.passwords))
        return task
    }

    private fun write(next: Stored) {
        val body = encode(next).toByteArray(Charsets.UTF_8)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        FileOutputStream(temp).use {
            it.write(box.seal(body))
            it.fd.sync()
        }
        // Never delete the previous sealed state to make room: a crash in
        // that gap would lose the retry receipt and permit duplicate work.
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        stored = next
        mutableState.value = next.state
    }

    private fun load(): Stored {
        if (!file.isFile) return Stored(RemoteState(), emptyMap())
        return runCatching { decode(String(box.open(file.readBytes()), Charsets.UTF_8)) }
            .getOrElse { Stored(RemoteState(unreadable = true), emptyMap()) }
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        private fun encode(stored: Stored): String = buildJsonObject {
            put("version", 1)
            put("tasks", buildJsonArray { stored.state.tasks.values.forEach { add(it.toJson()) } })
            stored.state.defaultComputerId?.let { put("default", it) }
            put("computers", buildJsonArray {
                stored.state.computers.forEach { c ->
                    add(buildJsonObject {
                        put("id", c.id); put("label", c.label); put("host", c.host); put("port", c.port)
                        put("user", c.user); put("access", c.access.name)
                        c.hostKey?.let { put("hostKey", it) }
                        c.fingerprint?.let { put("fingerprint", it) }
                        c.lastFolder?.let { put("lastFolder", it) }
                        c.vpnHost?.let { put("vpnHost", it) }
                        c.os?.let { put("os", it.name) }
                        stored.passwords[c.id]?.let { put("password", it) }
                    })
                }
            })
            put("projects", buildJsonArray {
                stored.state.projects.forEach { p -> add(buildJsonObject { put("computer", p.computerId); put("path", p.path) }) }
            })
            put("bindings", buildJsonObject {
                stored.state.bindings.forEach { (session, b) ->
                    put(session, buildJsonObject {
                        put("computer", b.computerId); put("cwd", b.cwd)
                        b.threadId?.let { put("thread", it) }
                        b.importedFromPc?.let { put("importedFromPc", it) }
                        put("engine", b.engine.name)
                        if (b.left.isNotEmpty()) put("left", buildJsonArray {
                            b.left.forEach { add(buildJsonObject { put("engine", it.engine.name); put("thread", it.id) }) }
                        })
                        b.parked?.let { parked ->
                            put("parked", buildJsonObject {
                                put("engine", parked.engine.name); put("thread", parked.threadId)
                                parked.importedFromPc?.let { put("importedFromPc", it) }
                            })
                        }
                    })
                }
            })
        }.toString()

        private fun decode(text: String): Stored {
            val root = Json.parseToJsonElement(text).jsonObject
            val passwords = mutableMapOf<String, String>()
            val computers = (root["computers"] as? JsonArray).orEmpty().map { element ->
                val c = element.jsonObject
                val id = c.text("id")!!
                c.text("password")?.let { passwords[id] = it }
                RemoteComputer(
                    id = id,
                    label = c.text("label") ?: c.text("host") ?: c.text("vpnHost")!!,
                    host = c.text("host").orEmpty(),
                    port = (c["port"] as? JsonPrimitive)?.intOrNull ?: 22,
                    user = c.text("user")!!,
                    access = runCatching { RemoteAccess.valueOf(c.text("access")!!) }.getOrDefault(RemoteAccess.ASK),
                    hostKey = c.text("hostKey"),
                    fingerprint = c.text("fingerprint"),
                    lastFolder = c.text("lastFolder"),
                    vpnHost = c.text("vpnHost"),
                    os = c.text("os")?.let { name -> HostOs.entries.firstOrNull { it.name == name } },
                )
            }
            val ids = computers.map { it.id }.toSet()
            val bindings = (root["bindings"] as? JsonObject).orEmpty().mapNotNull { (session, value) ->
                val b = value.jsonObject
                val computer = b.text("computer") ?: return@mapNotNull null
                if (computer !in ids) return@mapNotNull null
                session to RemoteBinding(
                    computer,
                    b.text("cwd") ?: return@mapNotNull null,
                    b.text("thread"),
                    (b["importedFromPc"] as? JsonPrimitive)?.booleanOrNull,
                    b.text("engine")?.let { value -> runCatching { EngineKind.valueOf(value) }.getOrNull() } ?: EngineKind.CODEX,
                    (b["parked"] as? JsonObject)?.let { parked ->
                        val engine = parked.text("engine")?.let { value -> runCatching { EngineKind.valueOf(value) }.getOrNull() }
                        val thread = parked.text("thread")
                        if (engine == null || thread == null) null
                        else ParkedBinding(engine, thread, (parked["importedFromPc"] as? JsonPrimitive)?.booleanOrNull)
                    },
                    (b["left"] as? JsonArray).orEmpty().mapNotNull { element ->
                        val one = element as? JsonObject ?: return@mapNotNull null
                        val engine = EngineKind.entries.firstOrNull { it.name == one.text("engine") } ?: return@mapNotNull null
                        one.text("thread")?.let { EngineThread(engine, it) }
                    }.toSet(),
                )
            }.toMap()
            val default = root.text("default")?.takeIf { it in ids } ?: computers.firstOrNull()?.id
            val projects = (root["projects"] as? JsonArray).orEmpty().mapNotNull { element ->
                val p = element as? JsonObject ?: return@mapNotNull null
                val computer = p.text("computer")?.takeIf { it in ids } ?: return@mapNotNull null
                RemoteProject(computer, p.text("path") ?: return@mapNotNull null)
            }.distinct()
            val tasks = (root["tasks"] as? JsonArray).orEmpty().map { ComputerTask.fromJson(it.jsonObject) }
                .associateBy { it.id }
            return Stored(RemoteState(computers, bindings, default, projects, tasks = tasks), passwords)
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
