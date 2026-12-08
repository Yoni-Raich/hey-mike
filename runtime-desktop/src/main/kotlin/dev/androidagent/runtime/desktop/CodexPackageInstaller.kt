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
package dev.androidagent.runtime.desktop

import dev.androidagent.remote.WindowsHost
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpConnectTimeoutException
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One pinned version of the official Codex app-server package: its sha256 per architecture and its address. */
class CodexPackagePin(val version: String, val sha256ByArch: Map<String, String>, val url: (arch: String) -> String) {
    companion object {
        /** [WindowsHost.CODEX_VERSION] and [WindowsHost.PACKAGE_SHA256], from the official release of that version. */
        val WINDOWS: CodexPackagePin = CodexPackagePin(WindowsHost.CODEX_VERSION, WindowsHost.PACKAGE_SHA256) { arch ->
            "https://github.com/openai/codex/releases/download/rust-v${WindowsHost.CODEX_VERSION}" +
                "/codex-app-server-package-$arch-pc-windows-msvc.tar.gz"
        }

        /** "aarch64" when [osArch] is aarch64 or arm64, else "x86_64". */
        fun hostArch(osArch: String = System.getProperty("os.arch")): String =
            when (osArch.lowercase(Locale.ROOT)) {
                "aarch64", "arm64" -> "aarch64"
                else -> "x86_64"
            }
    }
}

/** Mike's Codex runtime could not be installed. The message is short English a user may see. */
class CodexInstallException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Mike's own copy of one pinned Codex app-server, in `<runtimeRoot>\<version>\`. Apart from any Codex the user
 * installed: nothing here reads or writes the user's Codex folders.
 *
 * A version folder only ever appears whole: the package is downloaded to a `.part` file, checked against its
 * sha256, unpacked into a `<version>.part` folder, started once with `--version`, and only then moved to its
 * name in one step. Whatever fails or is cancelled on the way leaves nothing behind, and leftovers of a crash are
 * cleared by the next install.
 */
class CodexPackageInstaller internal constructor(
    private val runtimeRoot: File,
    private val pin: CodexPackagePin,
    private val arch: String,
    private val unpack: (archive: File, into: File) -> Unit = { archive, into -> tarUnpack(archive, into, System.getenv()) },
    /** Starts the unpacked executable once; returns its version text, or null when it does not start. */
    private val check: (executable: File) -> String? = { executable -> versionOf(executable, System.getenv()) },
    private val attempts: Int = ATTEMPTS,
    /** The connect timeout, the wait for an answer, and the longest wait with no bytes arriving. */
    private val timeoutMillis: Long = TIMEOUT_MILLIS,
    private val retryDelayMillis: Long = RETRY_DELAY_MILLIS,
    private val isWindows: Boolean = EngineProcesses.isWindows,
) {
    constructor(
        runtimeRoot: File,
        pin: CodexPackagePin = CodexPackagePin.WINDOWS,
        arch: String = CodexPackagePin.hostArch(),
    ) : this(runtimeRoot, pin, arch, attempts = ATTEMPTS)

    init {
        require(VERSION.matches(pin.version)) { "Unexpected Codex version: ${pin.version}" }
        require(attempts >= 1) { "At least one attempt" }
    }

    val version: String = pin.version

    /** `<runtimeRoot>\<version>\bin\codex-app-server.exe`. */
    val executable: File = File(File(File(runtimeRoot, version), "bin"), EXECUTABLE)

    private val root: Path = runtimeRoot.toPath()
    private val versionFolder: Path = root.resolve(version)
    private val partFolder: Path = root.resolve("$version.part")
    private val archive: Path = root.resolve("codex-$version-$arch.tar.gz.part")

    fun isInstalled(): Boolean = executable.isFile

    /**
     * Returns [executable], installing first when needed. One install at a time, also across hosts. [progress]: 0..1
     * of the download, null when the size is unknown or the step is not the download. Throws CodexInstallException.
     */
    suspend fun ensureInstalled(progress: (Float?) -> Unit = {}): File = lockFor(runtimeRoot).withLock {
        withContext(Dispatchers.IO) {
            if (isInstalled()) return@withContext executable
            if (pin === CodexPackagePin.WINDOWS && !isWindows) {
                throw CodexInstallException("Mike's Codex runtime is for Windows only in this release.")
            }
            val expected = pin.sha256ByArch[arch]?.lowercase(Locale.ROOT)
                ?: throw CodexInstallException("Mike has no Codex runtime for this computer ($arch).")
            install(expected) { value -> runCatching { progress(value) } }
            executable
        }
    }

    private suspend fun install(expected: String, progress: (Float?) -> Unit) {
        try {
            Files.createDirectories(root)
            clearLeftovers()
            download(expected, progress)
            progress(null)
            Files.createDirectories(partFolder)
            runInterruptible { unpack(archive.toFile(), partFolder.toFile()) }
            val unpacked = partFolder.resolve("bin").resolve(EXECUTABLE)
            if (!Files.isRegularFile(unpacked, LinkOption.NOFOLLOW_LINKS)) {
                throw CodexInstallException("The Codex package has an unexpected layout.")
            }
            runInterruptible { check(unpacked.toFile()) }
                ?: throw CodexInstallException("The downloaded Codex did not start.")
            moveIntoPlace()
        } catch (failure: Throwable) {
            withContext(NonCancellable) {
                runCatching { deleteTree(partFolder) }
                runCatching { Files.deleteIfExists(archive) }
            }
            currentCoroutineContext().ensureActive()
            throw when (failure) {
                is CodexInstallException, is CancellationException -> failure
                is Exception -> CodexInstallException("Could not install Codex: ${shortReason(failure)}", failure)
                else -> failure
            }
        }
        runCatching { Files.deleteIfExists(archive) }
        removeOtherVersions()
    }

    /** A leftover `<version>.part` folder and `*.part` files of earlier runs. */
    private fun clearLeftovers() {
        deleteTree(partFolder)
        Files.newDirectoryStream(root).use { entries ->
            for (entry in entries) {
                if (entry.fileName.toString().endsWith(".part") && !isRealFolder(entry)) Files.deleteIfExists(entry)
            }
        }
    }

    /** Downloads and checks the archive, up to [attempts] times. Leaves the checked archive at [archive]. */
    private suspend fun download(expected: String, progress: (Float?) -> Unit) {
        var reason = ""
        var mismatch = false
        for (attempt in 1..attempts) {
            if (attempt > 1) delay(retryDelayMillis)
            try {
                val sha256 = downloadOnce(progress)
                if (sha256 == expected) return
                Files.deleteIfExists(archive)
                mismatch = true
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                runCatching { Files.deleteIfExists(archive) }
                mismatch = false
                reason = shortReason(failure)
            }
        }
        if (mismatch) throw CodexInstallException("The Codex download did not match its checksum.")
        throw CodexInstallException("Could not download Codex: $reason")
    }

    /**
     * One download of `pin.url(arch)` to [archive]; returns the sha256 of what was written. A wait of [timeoutMillis]
     * with no bytes arriving ends it: the request's own timeout covers only the wait for the answer's head.
     */
    private suspend fun downloadOnce(progress: (Float?) -> Unit): String = coroutineScope {
        val lastBytes = AtomicLong(System.nanoTime())
        val body = AtomicReference<InputStream?>()
        val stalled = AtomicBoolean(false)
        val limit = TimeUnit.MILLISECONDS.toNanos(timeoutMillis)
        val watchdog = launch {
            while (isActive) {
                delay((timeoutMillis / 4).coerceIn(10, 1_000))
                val stream = body.get() ?: continue
                if (System.nanoTime() - lastBytes.get() > limit) {
                    stalled.set(true)
                    // Closing the body ends a read that blocks on it (checked on JDK 21: IOException "closed").
                    runCatching { stream.close() }
                    break
                }
            }
        }
        try {
            runInterruptible(Dispatchers.IO) { fetch(lastBytes, body, progress) }
        } catch (failure: IOException) {
            if (stalled.get()) throw IOException("no data for ${seconds()} s", failure)
            throw failure
        } finally {
            watchdog.cancel()
        }
    }

    private fun fetch(lastBytes: AtomicLong, body: AtomicReference<InputStream?>, progress: (Float?) -> Unit): String {
        val request = HttpRequest.newBuilder(URI.create(pin.url(arch)))
            .timeout(Duration.ofMillis(timeoutMillis))
            .GET()
            .build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        response.body().use { input ->
            lastBytes.set(System.nanoTime())
            body.set(input)
            if (response.statusCode() != 200) throw IOException("HTTP ${response.statusCode()}")
            val length = response.headers().firstValueAsLong("Content-Length").orElse(-1L)
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0L
            progress(if (length > 0) 0f else null)
            Files.newOutputStream(archive, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
                .use { output ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        lastBytes.set(System.nanoTime())
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        total += read
                        if (length > 0) progress((total.toFloat() / length).coerceIn(0f, 1f))
                    }
                }
            // The JDK reports a body shorter than its Content-Length as IOException "closed"; this is a second guard.
            if (length >= 0 && total != length) throw IOException("the download ended early")
            return HexFormat.of().formatHex(digest.digest())
        }
    }

    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofMillis(timeoutMillis))
            .build()
    }

    /**
     * Moves the checked `<version>.part` to `<version>` in one step. A `<version>` folder without the executable
     * (someone deleted it) is retired first, or the move could never succeed. A virus scanner may hold a file of
     * the new folder for a moment, so a refused move is tried again a few times.
     */
    private suspend fun moveIntoPlace() {
        if (Files.exists(versionFolder, LinkOption.NOFOLLOW_LINKS)) retire(versionFolder)
        var tries = 0
        while (true) {
            try {
                Files.move(partFolder, versionFolder, StandardCopyOption.ATOMIC_MOVE)
                return
            } catch (refused: AccessDeniedException) {
                if (++tries >= MOVE_TRIES) throw refused
                delay(MOVE_DELAY_MILLIS)
            }
        }
    }

    /**
     * Best effort, never failing the install: every other folder whose name looks like a version is renamed to
     * `<name>.gone` (Windows refuses that while a program inside it runs) and then deleted; also leftover `*.gone`.
     */
    private fun removeOtherVersions() {
        val names = runCatching { runtimeRoot.list()?.toList().orEmpty() }.getOrDefault(emptyList())
        for (name in names) {
            val entry = root.resolve(name)
            runCatching {
                when {
                    name.endsWith(GONE) -> deleteTree(entry)
                    VERSION.matches(name) && !name.equals(version, ignoreCase = true) -> retire(entry)
                }
            }
        }
    }

    /** Renames [folder] to `<name>.gone` and deletes it. Throws when the rename is refused. */
    private fun retire(folder: Path) {
        val gone = folder.resolveSibling(folder.fileName.toString() + GONE)
        deleteTree(gone)
        Files.move(folder, gone, StandardCopyOption.ATOMIC_MOVE)
        deleteTree(gone)
    }

    private fun seconds(): String = (timeoutMillis / 1000.0).let { if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString() }

    private fun shortReason(failure: Throwable): String = when (failure) {
        is HttpConnectTimeoutException -> "the connection timed out"
        is HttpTimeoutException -> "no answer in ${seconds()} s"
        is ConnectException -> "could not connect"
        is UnknownHostException -> "the address was not found"
        else -> failure.message?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }?.take(120)
            ?: failure.javaClass.simpleName
    }

    internal companion object {
        const val EXECUTABLE = "codex-app-server.exe"
        const val ATTEMPTS = 3
        const val TIMEOUT_MILLIS = 60_000L
        const val RETRY_DELAY_MILLIS = 1_000L
        private const val UNPACK_LIMIT_MILLIS = 120_000L
        private const val CHECK_LIMIT_MILLIS = 10_000L
        private const val MOVE_TRIES = 5
        private const val MOVE_DELAY_MILLIS = 200L
        private const val BUFFER = 64 * 1024
        private const val GONE = ".gone"

        /** A folder name that looks like a version: `0.172.0`, `1.2.3-alpha.1`. */
        private val VERSION = Regex("[0-9]+(\\.[0-9]+)+([-+][0-9A-Za-z.]+)?")

        /** One install at a time per runtime folder, also across installers in this process. */
        private val locks = ConcurrentHashMap<String, Mutex>()

        private fun lockFor(folder: File): Mutex {
            val path = folder.absoluteFile.normalize().path
            val key = if (EngineProcesses.isWindows) path.lowercase(Locale.ROOT) else path
            return locks.computeIfAbsent(key) { Mutex() }
        }

        /**
         * Unpacks [archive] into [into] with `%SystemRoot%\System32\tar.exe` (that file, never a `tar` on `PATH`),
         * within 120 s. tar runs in the archive's folder and gets relative names when it can, so a path with letters
         * outside the ANSI code page never reaches its command line. Blocking.
         */
        internal fun tarUnpack(archive: File, into: File, environment: Map<String, String>) {
            val systemRoot = environment.entries.firstOrNull { it.key.equals("SystemRoot", ignoreCase = true) }?.value
                ?.takeIf { it.isNotBlank() }
                ?: throw CodexInstallException("Unpacking Codex failed (no SystemRoot).")
            val tar = File(File(systemRoot, "System32"), "tar.exe")
            val folder = archive.absoluteFile.parentFile
            val target = if (into.absoluteFile.parentFile == folder) into.name else into.absolutePath
            val process = EngineProcesses.start(listOf(tar.path, "-xzf", archive.name, "-C", target), folder, environment)
            val run = finish(process, UNPACK_LIMIT_MILLIS)
                ?: throw CodexInstallException("Unpacking Codex failed (tar did not finish).")
            if (run.exitCode != 0) throw CodexInstallException("Unpacking Codex failed (tar exit ${run.exitCode}).")
        }

        /**
         * Runs [executable] with `--version` within 10 s, in the folder above its package folder, with Codex's
         * environment for the user's own home (`--version` reads no home). Returns the version text on exit 0, else
         * throws CodexInstallException. Blocking.
         */
        internal fun versionOf(executable: File, inherited: Map<String, String>): String {
            val folder = executable.absoluteFile.parentFile.parentFile.parentFile
            val process = try {
                EngineProcesses.start(listOf(executable.path, "--version"), folder, DesktopEnvironment.codex(inherited, null))
            } catch (failure: IOException) {
                throw CodexInstallException("The downloaded Codex did not start.", failure)
            }
            val run = finish(process, CHECK_LIMIT_MILLIS)
                ?: throw CodexInstallException("The downloaded Codex did not start (no answer).")
            if (run.exitCode != 0) throw CodexInstallException("The downloaded Codex did not start (exit ${run.exitCode}).")
            return run.output.trim()
        }

        /**
         * Waits up to [limitMillis] for [process], reading its output; returns its exit code and stdout, or null when
         * it did not end in time. A process that has not ended, also when the wait is interrupted, is ended before
         * this returns, so the files it held can be deleted.
         */
        private fun finish(process: Process, limitMillis: Long): ToolRun? {
            val output = ByteArrayOutputStream() // Its methods are synchronized: written by the reader, read here.
            try {
                runCatching { process.outputStream.close() }
                val reader = thread(isDaemon = true, name = "codex-install-output") {
                    runCatching { process.inputStream.use { it.copyTo(output) } }
                }
                thread(isDaemon = true, name = "codex-install-errors") {
                    runCatching { process.errorStream.use { it.copyTo(ByteArrayOutputStream()) } }
                }
                if (!process.waitFor(limitMillis, TimeUnit.MILLISECONDS)) return null
                reader.join(2_000)
                return ToolRun(process.exitValue(), output.toString(Charsets.UTF_8))
            } finally {
                if (process.isAlive) {
                    EngineProcesses.stop(listOf(process), 0)
                    runCatching { process.waitFor(5, TimeUnit.SECONDS) }
                }
            }
        }

        /** True when [path] is a folder and not a link or junction to one. */
        private fun isRealFolder(path: Path): Boolean {
            val attributes = try {
                Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
            } catch (_: NoSuchFileException) {
                return false
            }
            return attributes.isDirectory && !attributes.isSymbolicLink && !attributes.isOther
        }

        /**
         * Deletes [path] and, when it is a real folder, everything in it. Never follows a link or a junction: a link
         * is deleted itself. A read-only file is made writable first.
         */
        internal fun deleteTree(path: Path) {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return
            if (isRealFolder(path)) Files.newDirectoryStream(path).use { entries -> entries.forEach(::deleteTree) }
            try {
                Files.deleteIfExists(path)
            } catch (refused: AccessDeniedException) {
                val readOnly = runCatching {
                    Files.getAttribute(path, "dos:readonly", LinkOption.NOFOLLOW_LINKS) == true
                }.getOrDefault(false)
                if (!readOnly) throw refused
                Files.setAttribute(path, "dos:readonly", false, LinkOption.NOFOLLOW_LINKS)
                Files.deleteIfExists(path)
            }
        }
    }
}
