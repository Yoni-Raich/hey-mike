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
package dev.androidagent.desktopapp.update

import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.local.NodeUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Mike's own update from GitHub releases (plan ruling 17, facts §11). Nothing here runs by itself: [check] is called
 * by [UpdateSchedule] or the user, [download] and [install] only by the user's click.
 *
 * - Every request is a GET with no redirect followed by the client: each hop (at most [MAX_REDIRECTS]) is checked with
 *   [trusted] before it is asked, the first one too.
 * - The `.sha256` is fetched first and read whole (at most [MAX_CHECKSUM_BYTES]). The installer is written to
 *   `<folder>\<msiName>.part` while its SHA-256 is computed over exactly the bytes written; it may not grow past the
 *   size the release states, and must end at that size. Only when the digest matches is the `.part` moved to its final
 *   name in one step; on any failure the `.part` is deleted, so no file under the final name was ever unchecked.
 * - [install] hashes the file again right before it hands it to the install callback, so a file changed on disk since
 *   the download is deleted, not installed. The callback gets the digest the release's `.sha256` named (the one the
 *   file was checked against), for the install script's own last check.
 *
 * One operation at a time: [check], [download] and [install] each try to take [busy] and do nothing when they cannot
 * (a check during a download is ignored). The work runs in [scope] and releases [busy] when it ends there, so a caller
 * that gives up (a cancelled intent) neither stops a download half-way nor lets a second one start beside it.
 */
class DesktopUpdater internal constructor(
    private val current: AppVersion,
    private val folder: File,
    private val scope: CoroutineScope,
    /** Called with the checked installer and the digest the release's `.sha256` named, which the file matched. */
    private val install: (msi: File, sha256: String) -> Unit,
    private val latestUrl: String,
    private val trusted: (java.net.URI) -> Boolean,
    private val http: java.net.http.HttpClient,
) : NodeUpdater {
    constructor(current: AppVersion, folder: File /* <root>\updates */, scope: CoroutineScope, install: (msi: File, sha256: String) -> Unit) :
        this(current, folder, scope, install, GitHubReleases.LATEST, GitHubReleases::isTrusted, httpClient())

    init {
        require(http.followRedirects() == HttpClient.Redirect.NEVER) { "The updater follows redirects itself." }
    }

    /** The longest wait with no bytes arriving, while a body is read. Tests make it short. */
    internal var stallMillis: Long = STALL_MILLIS

    private val mutableState = MutableStateFlow(AppUpdate())
    override val state: StateFlow<AppUpdate> = mutableState.asStateFlow()

    /** Held by the one operation under way, from its start in the caller until its work ends in [scope]. */
    private val busy = Mutex()

    // Written and read only by the holder of [busy].
    private var release: ReleaseInfo? = null
    private var ready: Ready? = null

    private class Ready(val version: String, val file: File, val sha256: String)

    override suspend fun check() {
        if (!busy.tryLock()) return
        val previous = mutableState.value
        if (previous.phase == UpdatePhase.DOWNLOADING) {
            busy.unlock()
            return
        }
        release = null
        ready = null
        mutableState.value = AppUpdate(UpdatePhase.CHECKING)
        inScope {
            mutableState.value = try {
                runInterruptible { clearFolder() }
                val found = runInterruptible { latest() }
                if (found != null && GitHubReleases.isNewer(found.version, current.name)) {
                    release = found
                    AppUpdate(UpdatePhase.AVAILABLE, version = found.version, notesUrl = found.notesUrl)
                } else {
                    AppUpdate(UpdatePhase.IDLE)
                }
            } catch (e: CancellationException) {
                mutableState.value = AppUpdate(UpdatePhase.IDLE)
                throw e
            } catch (e: Exception) {
                AppUpdate(UpdatePhase.FAILED, message = CHECK_FAILED)
            }
        }
    }

    override suspend fun download() {
        if (!busy.tryLock()) return
        val offered = release
        val before = mutableState.value
        if (before.phase != UpdatePhase.AVAILABLE || offered == null) {
            busy.unlock()
            return
        }
        mutableState.value = AppUpdate(UpdatePhase.DOWNLOADING, version = offered.version, progress = 0f)
        inScope {
            val target = safeFile(folder, offered.msiName)
            val part = safeFile(folder, offered.msiName + PART)
            mutableState.value = try {
                if (target == null || part == null) throw IOException("unsafe file name")
                val expected = runInterruptible { checksum(offered) }
                val actual = runInterruptible { fetchInstaller(offered, part) }
                if (actual != expected) {
                    Files.deleteIfExists(part.toPath())
                    AppUpdate(UpdatePhase.FAILED, message = MISMATCH)
                } else {
                    Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                    ready = Ready(offered.version, target, expected)
                    release = null
                    AppUpdate(UpdatePhase.READY, version = offered.version)
                }
            } catch (e: CancellationException) {
                deleteQuietly(part)
                mutableState.value = before
                throw e
            } catch (e: Exception) {
                deleteQuietly(part)
                release = null
                AppUpdate(UpdatePhase.FAILED, message = DOWNLOAD_FAILED)
            }
        }
    }

    override suspend fun install() {
        if (!busy.tryLock()) return
        val file = ready
        if (mutableState.value.phase != UpdatePhase.READY || file == null) {
            busy.unlock()
            return
        }
        // The callback's own failure goes back to the caller after the work ends; thrown inside [scope], it would
        // cancel the scope. The state stays READY, so the user can try again.
        var failure: Exception? = null
        inScope {
            val actual = try {
                runInterruptible { sha256Of(file.file) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            when (actual) {
                file.sha256 -> try {
                    // The digest of the release's `.sha256`, checked at download and again just now; never one
                    // computed from the file alone.
                    install(file.file, file.sha256)
                } catch (e: Exception) {
                    failure = e
                }
                null -> {
                    ready = null
                    deleteQuietly(file.file)
                    mutableState.value = AppUpdate(UpdatePhase.FAILED, message = DOWNLOAD_FAILED)
                }
                else -> {
                    ready = null
                    deleteQuietly(file.file)
                    mutableState.value = AppUpdate(UpdatePhase.FAILED, message = MISMATCH)
                }
            }
        }
        failure?.let { throw it }
    }

    /**
     * Runs [work] in [scope] on the IO threads and waits for it. [busy], taken by the caller, is released when the
     * work ends there, whether the caller still waits or not; also when [scope] is already cancelled and [work]
     * never starts.
     */
    private suspend fun inScope(work: suspend () -> Unit) {
        val job = try {
            scope.async(Dispatchers.IO) { work() }
        } catch (e: Throwable) {
            busy.unlock()
            throw e
        }
        job.invokeOnCompletion { busy.unlock() }
        job.await()
    }

    /** The latest release, or null when it carries no desktop installer. Throws on any failure. */
    private fun latest(): ReleaseInfo? {
        val text = get(URI(latestUrl), MAX_RELEASE_JSON_BYTES, api = true) { it.readAllBytesCapped(MAX_RELEASE_JSON_BYTES) }
        return GitHubReleases.parse(String(text, Charsets.UTF_8))
    }

    /** The lower-case hex digest the `.sha256` names for [offered]'s installer. Throws when it names anything else. */
    private fun checksum(offered: ReleaseInfo): String {
        val bytes = get(URI(offered.checksumUrl), MAX_CHECKSUM_BYTES.toLong()) { it.readAllBytesCapped(MAX_CHECKSUM_BYTES.toLong()) }
        val match = CHECKSUM_LINE.matchEntire(String(bytes, Charsets.US_ASCII))
            ?: throw IOException("the checksum file is not one line of 64 hex digits")
        val named = match.groupValues[2]
        if (named.isNotEmpty() && named != offered.msiName) throw IOException("the checksum file names another file")
        return match.groupValues[1].lowercase(Locale.ROOT)
    }

    /** Downloads the installer to [part]; returns the SHA-256 of exactly the bytes written there. */
    private fun fetchInstaller(offered: ReleaseInfo, part: File): String {
        Files.createDirectories(folder.toPath())
        Files.deleteIfExists(part.toPath())
        return get(URI(offered.msiUrl), offered.msiSize) { body ->
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            var shown = 0f
            Files.newOutputStream(part.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { output ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val read = body.read(buffer)
                    if (read < 0) break
                    if (total + read > offered.msiSize) throw IOException("the download is larger than the release says")
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    total += read
                    val progress = (total.toFloat() / offered.msiSize).coerceIn(0f, 1f)
                    if (progress - shown >= 0.01f || total == offered.msiSize) {
                        shown = progress
                        mutableState.value = AppUpdate(UpdatePhase.DOWNLOADING, version = offered.version, progress = progress)
                    }
                }
            }
            if (total != offered.msiSize) throw IOException("the download ended early")
            HexFormat.of().formatHex(digest.digest())
        }
    }

    /**
     * GET [start], following at most [MAX_REDIRECTS] redirects by hand, each target checked with [trusted] before it
     * is asked. A Content-Length over [limit] is refused before the body is read. [read] gets the body of the final
     * 200 answer; a wait of [stallMillis] with no bytes arriving closes it, so a stalled server ends in IOException.
     */
    private fun <T> get(start: URI, limit: Long, api: Boolean = false, read: (InputStream) -> T): T {
        var uri = start
        for (hop in 0..MAX_REDIRECTS) {
            if (!trusted(uri)) throw IOException("untrusted address")
            val request = HttpRequest.newBuilder(uri)
                .GET()
                .timeout(Duration.ofMillis(if (api) API_TIMEOUT_MILLIS else DOWNLOAD_TIMEOUT_MILLIS))
                .header("User-Agent", "HeyMike-Desktop/${current.name}")
                .apply { if (api) header("Accept", "application/vnd.github.v3+json") }
                .build()
            val response = http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            val body = response.body()
            val code = response.statusCode()
            if (code in REDIRECTS) {
                body.close()
                val location = response.headers().firstValue("Location").orElse(null) ?: throw IOException("redirect without a target")
                uri = uri.resolve(URI(location))
                continue
            }
            body.use { stream ->
                if (code != 200) throw IOException("HTTP $code")
                val length = response.headers().firstValueAsLong("Content-Length").orElse(-1L)
                if (length > limit) throw IOException("the answer is larger than allowed")
                return watched(stream) { read(it) }
            }
        }
        throw IOException("too many redirects")
    }

    /** Runs [read] over [stream], closing the stream when no byte arrives for [stallMillis]. */
    private fun <T> watched(stream: InputStream, read: (InputStream) -> T): T {
        val last = AtomicLong(System.nanoTime())
        val stalled = AtomicBoolean(false)
        val limit = TimeUnit.MILLISECONDS.toNanos(stallMillis)
        val check = WATCHDOG.scheduleWithFixedDelay(
            {
                if (System.nanoTime() - last.get() > limit && stalled.compareAndSet(false, true)) {
                    // Closing the body ends a read that blocks on it with IOException.
                    runCatching { stream.close() }
                }
            },
            (stallMillis / 4).coerceIn(10, 1_000), (stallMillis / 4).coerceIn(10, 1_000), TimeUnit.MILLISECONDS,
        )
        val counting = object : InputStream() {
            override fun read(): Int = stream.read().also { last.set(System.nanoTime()) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = stream.read(b, off, len).also { last.set(System.nanoTime()) }
            override fun close() = stream.close()
        }
        try {
            return read(counting)
        } catch (e: IOException) {
            if (stalled.get()) throw IOException("no data for ${stallMillis} ms", e)
            throw e
        } finally {
            check.cancel(false)
        }
    }

    /** Every `hey-mike-desktop-*` installer or part in [folder]; links are removed, never followed. */
    private fun clearFolder() {
        val names = folder.list() ?: return
        for (name in names) {
            if (!name.startsWith(PREFIX) || !(name.endsWith(".msi") || name.endsWith(".msi$PART"))) continue
            val path = File(folder, name).toPath()
            if (Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) continue
            runCatching { Files.deleteIfExists(path) }
        }
    }

    private fun deleteQuietly(file: File?) {
        if (file != null) runCatching { Files.deleteIfExists(file.toPath()) }
    }

    internal companion object {
        const val CHECK_FAILED = "Could not check for updates."
        const val DOWNLOAD_FAILED = "Could not download the update."
        const val MISMATCH = "The update did not match its checksum."

        const val MAX_REDIRECTS = 5
        const val MAX_CHECKSUM_BYTES = 1024
        const val MAX_RELEASE_JSON_BYTES = 1L shl 20
        const val CONNECT_TIMEOUT_MILLIS = 10_000L
        const val API_TIMEOUT_MILLIS = 15_000L
        const val DOWNLOAD_TIMEOUT_MILLIS = 30_000L
        const val STALL_MILLIS = 15_000L
        private const val BUFFER = 1 shl 16
        private const val PREFIX = "hey-mike-desktop-"
        private const val PART = ".part"
        private val REDIRECTS = setOf(301, 302, 303, 307, 308)

        /** 64 hex digits, then optionally white space, an optional `*` (binary mode) and the file name, one line. */
        private val CHECKSUM_LINE = Regex("""^([0-9a-fA-F]{64})(?:[ \t]+\*?([^\r\n]*?))?[ \t]*(?:\r?\n)?$""")

        private val RESERVED = Regex("""^(CON|PRN|AUX|NUL|COM[0-9¹²³]|LPT[0-9¹²³]|CONIN\$|CONOUT\$)$""", RegexOption.IGNORE_CASE)

        /** One daemon thread that closes stalled bodies. */
        private val WATCHDOG: ScheduledExecutorService by lazy {
            Executors.newSingleThreadScheduledExecutor { runnable ->
                Thread(runnable, "mike-update-watchdog").apply { isDaemon = true }
            }
        }

        /**
         * [name] in [folder], or null when the name could leave it or mean something else to Windows: empty, `.` or
         * `..`, a path separator, a drive or stream colon, a wildcard or control character, a trailing dot or space
         * (Windows drops them), or a device name (`CON`, `NUL.txt`, `COM1`…). The canonical parent must be [folder].
         */
        fun safeFile(folder: File, name: String): File? {
            if (name.isEmpty() || name.length > 200 || name == "." || name == "..") return null
            if (name.any { it.code < 0x20 || it.code == 0x7F || it in "<>:\"/\\|?*" }) return null
            if (name.endsWith('.') || name.endsWith(' ')) return null
            if (RESERVED.matches(name.substringBefore('.').trimEnd())) return null
            val file = File(folder, name)
            return try {
                if (file.canonicalFile.parentFile == folder.canonicalFile) file else null
            } catch (e: IOException) {
                null
            }
        }

        /** The client of every request: no redirect followed by itself, a 10 s connect timeout. */
        fun httpClient(): HttpClient = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(Duration.ofMillis(CONNECT_TIMEOUT_MILLIS))
            .build()

        fun sha256Of(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS).use { input ->
                val buffer = ByteArray(BUFFER)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    digest.update(buffer, 0, read)
                }
            }
            return HexFormat.of().formatHex(digest.digest())
        }

        private fun InputStream.readAllBytesCapped(limit: Long): ByteArray {
            val bytes = readNBytes((limit + 1).toInt())
            if (bytes.size > limit) throw IOException("the answer is larger than allowed")
            return bytes
        }
    }
}
