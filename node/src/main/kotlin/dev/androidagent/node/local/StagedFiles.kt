/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */


package dev.androidagent.node.local

import dev.androidagent.node.FileRef
import dev.androidagent.node.RefusalCode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URLConnection
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/** Whether [file] is sent to an engine as an image: by its name, as `FileRefs` gives a ref its type. */
internal fun isImageFile(file: File): Boolean =
    runCatching { URLConnection.guessContentTypeFromName(file.name) }.getOrNull()?.startsWith("image/") == true

/** Only the images of [files]: what an engine is given as images. Other files are named in the prompt. */
internal fun List<File>.onlyImages(): List<File> = filter(::isImageFile)

/**
 * [this] prompt with the files of [attached] that are not images named by absolute path at its
 * end, as the phone names them; unchanged when every file is an image. The router adds it when
 * the turn starts, so a queued turn holds only the user's words and an edit keeps the files.
 */
internal fun String.withFiles(attached: List<File>): String {
    val others = attached.filterNot(::isImageFile)
    if (others.isEmpty()) return this
    return this + "\n\nAttached files in this session:\n" + others.joinToString("\n") { it.absolutePath }
}

/**
 * The files that wait to go with each chat's next message (rows 12–14 of facts §1).
 *
 * - `StageFiles` copies each file to `privateFolder/attachments/<uuid>/<name>`, never into the
 *   project folder (ruling 23). The copy pass counts the bytes (no more than [MAX_BYTES]) and
 *   computes the sha256, kept in the staged ref. All or nothing: a refused path leaves no copy.
 * - `StageChatFile` stages a file the chat already has; nothing is copied, its sha256 is computed
 *   once, now.
 * - `UnstageFile` takes a file off and deletes a copy the node made.
 * - The staged list lives in memory, in [flow]. The copies not yet sent are listed in
 *   `<dataRoot>/staged-files.json`; at start-up those a closed node left are deleted ([start]).
 *   A copy that went with a message or a queued turn leaves that list ([taken]) and stays.
 *
 * State: [entries] and the list file are guarded by [lock]. Nothing under it suspends; the copy
 * and the file writes are blocking IO, done by the one intent coroutine at a time.
 */
internal class StagedFiles(private val core: NodeCore, private val flow: MutableStateFlow<Map<String, List<FileRef>>>) {
    /** One staged file: its ref, the file on this machine, and whether the node made it (a copy). */
    class Entry(val ref: FileRef, val file: File, val copied: Boolean)

    /** A refusal of a staging intent. */
    class Refusal(val code: RefusalCode, val message: String)

    private val lock = Any()
    private val entries = LinkedHashMap<String, List<Entry>>()
    private val listFile = File(core.platform.dataRoot, "staged-files.json")

    /** How long [stage] and [stageChatFile] may read, real milliseconds. A test makes it short. */
    @Volatile var copyWaitMillis: Long = COPY_WAIT_MILLIS

    /** For tests: runs on the copy's thread before the first file is copied, as a slow disk. */
    @Volatile var beforeCopy: (() -> Unit)? = null

    /** Delete the copies a closed node left staged, and start with an empty list. */
    fun start() {
        synchronized(lock) {
            val left = readList()
            val folders = core.platform.sessions.sessions.value.mapNotNull { chat ->
                runCatching { File(core.platform.sessions.privateFolder(chat.id), ATTACHMENTS).canonicalFile }.getOrNull()
            }.toSet()
            for (path in left) {
                val file = runCatching { File(path).canonicalFile }.getOrNull() ?: continue
                val own = file.parentFile ?: continue
                // Only a file in a folder of its own, right under a chat's attachments: never anything else.
                if (own.parentFile !in folders) continue
                file.delete()
                own.delete()
            }
            if (left.isNotEmpty() || listFile.exists()) writeList(emptyList())
        }
    }

    /** What waits to go with [chatId]'s next message, in the order staged. */
    fun of(chatId: String): List<Entry> = synchronized(lock) { entries[chatId].orEmpty() }

    /**
     * Copy [paths] for [chatId]; null when every one was staged. At most [MAX_FILES] files and
     * [MAX_TOTAL_BYTES] together, and the copy (with its hashing) is given [copyWaitMillis] of
     * real time, checked as it reads: past it every copy made is deleted and the answer is
     * [TOO_SLOW]. A read the system itself never returns from is not bounded here; a stop does not
     * wait for it (stops have their own lane in the gate).
     */
    fun stage(chatId: String, paths: List<String>): Refusal? {
        if (paths.size > MAX_FILES) return Refusal(RefusalCode.INVALID, TOO_MANY)
        val sources = paths.map { File(it) }
        var total = 0L
        for (source in sources) {
            if (!source.isAbsolute) return Refusal(RefusalCode.INVALID, "Give each file by its full path.")
            if (!source.exists()) return Refusal(RefusalCode.NOT_FOUND, "One of the files is not there any more.")
            if (!source.isFile) return Refusal(RefusalCode.INVALID, "One of the paths is a folder, not a file.")
            if (source.length() > MAX_BYTES) return Refusal(RefusalCode.INVALID, TOO_BIG)
            total += source.length()
        }
        if (total > MAX_TOTAL_BYTES) return Refusal(RefusalCode.INVALID, TOO_MUCH)
        val made = ArrayList<Entry>()
        val deadline = System.nanoTime() + copyWaitMillis * 1_000_000
        try {
            beforeCopy?.invoke()
            for (source in sources) {
                val entry = copy(chatId, source, deadline)
                if (entry == null) {
                    made.forEach(::deleteCopy)
                    return Refusal(RefusalCode.INVALID, TOO_BIG)
                }
                made += entry
            }
        } catch (_: TooSlow) {
            made.forEach(::deleteCopy)
            return Refusal(RefusalCode.FAILED, TOO_SLOW)
        } catch (e: Exception) {
            made.forEach(::deleteCopy)
            return Refusal(RefusalCode.FAILED, "Mike could not copy one of the files.")
        }
        synchronized(lock) {
            entries[chatId] = entries[chatId].orEmpty() + made
            writeList(copiesLocked())
            publishLocked()
        }
        return null
    }

    /** Stage [ref], a file [chatId] already has; null when it was staged. */
    fun stageChatFile(chatId: String, ref: FileRef): Refusal? {
        if (ref.chatId != chatId) return Refusal(RefusalCode.INVALID, "That file belongs to another chat.")
        val file = core.refs.resolve(ref) ?: return Refusal(RefusalCode.NOT_FOUND, "This chat has no such file.")
        if (!file.isFile) return Refusal(RefusalCode.INVALID, "That is a folder, not a file.")
        val deadline = System.nanoTime() + copyWaitMillis * 1_000_000
        val hash = try {
            file.inputStream().use { input -> hashOf(input, null, deadline) }
        } catch (_: TooSlow) {
            return Refusal(RefusalCode.FAILED, TOO_SLOW_TO_READ)
        } catch (e: Exception) {
            return Refusal(RefusalCode.FAILED, "Mike could not read that file.")
        }
        val staged = ref.copy(sizeBytes = file.length(), sha256 = hash, name = file.name, mimeType = ref.mimeType ?: mimeTypeOf(file.name))
        synchronized(lock) {
            entries[chatId] = entries[chatId].orEmpty().filterNot { it.ref.sameFile(ref) } + Entry(staged, file, copied = false)
            publishLocked()
        }
        return null
    }

    /** Take [ref] off [chatId]'s next message; a copy the node made is deleted. A file not staged changes nothing. */
    fun unstage(chatId: String, ref: FileRef) {
        val gone = synchronized(lock) {
            val list = entries[chatId].orEmpty()
            val (out, kept) = list.partition { it.ref.sameFile(ref) }
            if (out.isEmpty()) return
            if (kept.isEmpty()) entries.remove(chatId) else entries[chatId] = kept
            writeList(copiesLocked())
            publishLocked()
            out
        }
        gone.filter { it.copied }.forEach(::deleteCopy)
    }

    /** [used] went with a message or a queued turn: off the staged list, and its copies are the message's now. */
    fun taken(chatId: String, used: List<Entry>) {
        if (used.isEmpty()) return
        synchronized(lock) {
            val kept = entries[chatId].orEmpty().filterNot { entry -> used.any { it === entry } }
            if (kept.isEmpty()) entries.remove(chatId) else entries[chatId] = kept
            writeList(copiesLocked())
            publishLocked()
        }
    }

    // ---- Copies ----

    /** [source] copied into [chatId]'s private folder, its sha256 taken on the way; null when it grew past [MAX_BYTES]. */
    private fun copy(chatId: String, source: File, deadline: Long): Entry? {
        val folder = File(File(core.platform.sessions.privateFolder(chatId), ATTACHMENTS), UUID.randomUUID().toString())
        folder.mkdirs()
        val target = File(folder, safeName(source.name))
        val hash = try {
            source.inputStream().use { input -> target.outputStream().use { output -> hashOf(input, output, deadline) } }
        } catch (e: Exception) {
            target.delete()
            folder.delete()
            throw e
        }
        if (hash == null) {
            target.delete()
            folder.delete()
            return null
        }
        val ref = core.refs.refOf(chatId, target)
        if (ref == null) {
            target.delete()
            folder.delete()
            throw IllegalStateException("The copy is outside the chat's folder.")
        }
        return Entry(ref.copy(sizeBytes = target.length(), sha256 = hash), target, copied = true)
    }

    private fun deleteCopy(entry: Entry) {
        if (!entry.copied) return
        entry.file.delete()
        entry.file.parentFile?.delete()
    }

    private fun copiesLocked(): List<String> = entries.values.flatten().filter { it.copied }.map { it.file.absolutePath }

    private fun publishLocked() {
        flow.value = entries.mapValues { (_, list) -> list.map { it.ref } }
    }

    // ---- The list of copies not yet sent ----

    private fun readList(): List<String> = runCatching {
        if (!listFile.exists()) emptyList() else json.decodeFromString(LIST, listFile.readText(Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun writeList(paths: List<String>) {
        runCatching {
            val folder = listFile.absoluteFile.parentFile
            folder.mkdirs()
            val temporary = File.createTempFile("${listFile.name}.", ".tmp", folder)
            try {
                temporary.writeText(json.encodeToString(LIST, paths), Charsets.UTF_8)
                try {
                    Files.move(temporary.toPath(), listFile.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary.toPath(), listFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                temporary.delete()
            }
        }
    }

    internal companion object {
        /** The largest file that can be staged: 50 MB, as on the phone. */
        const val MAX_BYTES = 50L * 1024 * 1024
        const val TOO_BIG = "A file must be under 50 MB."
        /** The most files one `StageFiles` takes, and the most bytes they hold together. */
        const val MAX_FILES = 20
        const val MAX_TOTAL_BYTES = 200L * 1024 * 1024
        const val TOO_MANY = "Attach up to 20 files at a time."
        const val TOO_MUCH = "The files together must be under 200 MB."
        const val COPY_WAIT_MILLIS = 60_000L
        const val TOO_SLOW = "Copying the files took too long, so Mike stopped and attached none. Copy them to this computer first, then attach them."
        const val TOO_SLOW_TO_READ = "Reading that file took too long, so Mike did not attach it."
        const val ATTACHMENTS = "attachments"
        private val LIST = ListSerializer(String.serializer())
        private val json = Json { ignoreUnknownKeys = true }

        /**
         * The bytes of [input], written to [output] when given, as lower-case hex sha256; null
         * when more than [MAX_BYTES] came.
         */
        fun hashOf(input: java.io.InputStream, output: java.io.OutputStream?, deadline: Long = Long.MAX_VALUE): String? {
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                if (deadline != Long.MAX_VALUE && System.nanoTime() - deadline > 0) throw TooSlow()
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (output != null && total > MAX_BYTES) return null
                digest.update(buffer, 0, count)
                output?.write(buffer, 0, count)
            }
            return digest.digest().joinToString("") { "%02x".format(it) }
        }

        /** A name `FileRefs` takes on every system: letters, digits, `. _ -` and spaces; no trailing dot or space. */
        fun safeName(name: String): String {
            val cleaned = name.replace(Regex("[^\\p{L}\\p{N}._ -]"), "_").take(100).trimEnd('.', ' ').trimStart(' ')
            val device = cleaned.substringBefore('.').uppercase(Locale.ROOT)
            return when {
                cleaned.isEmpty() || cleaned == "." || cleaned == ".." -> "attachment"
                device in DEVICES -> "_$cleaned"
                else -> cleaned
            }
        }

        private val DEVICES: Set<String> = buildSet {
            addAll(listOf("CON", "PRN", "AUX", "NUL"))
            for (name in listOf("COM", "LPT")) for (digit in 1..9) add("$name$digit")
        }

        private fun mimeTypeOf(name: String): String? = runCatching { URLConnection.guessContentTypeFromName(name) }.getOrNull()
    }
}

/** A copy or a read went past its time. */
private class TooSlow : Exception()

/** The same file of the same chat. */
internal fun FileRef.sameFile(other: FileRef): Boolean = chatId == other.chatId && root == other.root && path == other.path
