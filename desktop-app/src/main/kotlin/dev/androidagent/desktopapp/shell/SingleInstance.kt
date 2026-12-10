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

package dev.androidagent.desktopapp.shell

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.FileSystemException
import java.nio.file.Path
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.logging.Level

/**
 * One Mike per folder. The first process holds `<folder>/instance.lock` for its whole life and listens on
 * `127.0.0.1`; `<folder>/instance.json` names its pid, port and a random token. A second process does not claim,
 * it [askToShow]s: the first brings its window to the front.
 *
 * The port and the token are sign-in-like material for this machine: they are never logged.
 *
 * All state is guarded by `this`. The listener thread reads only [server] and [token], fixed before it starts,
 * and calls `onShow` without holding the lock.
 */
class SingleInstance(
    private val folder: File,                                   // AppFolders.desktop
    private val allowForeground: (pid: Long) -> Unit = {},      // E11 passes user32!AllowSetForegroundWindow
) : AutoCloseable {
    private var channel: FileChannel? = null
    private var lock: FileLock? = null
    private var server: ServerSocket? = null
    private var claimed = false
    private var closed = false

    private val lockFile get() = File(folder, LOCK_NAME)
    private val infoFile get() = File(folder, INFO_NAME)

    /** Takes <folder>\instance.lock; true when this process is the first. Then listens on 127.0.0.1 and calls [onShow] (on its own thread) for each valid "show" request. */
    fun claim(onShow: () -> Unit): Boolean = synchronized(this) {
        check(!closed) { "This instance guard is closed" }
        if (claimed) return true
        if (!folder.isDirectory && !folder.mkdirs() && !folder.isDirectory) throw IOException("Could not make the app folder")
        val ch = FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        val held = try {
            ch.tryLock()
        } catch (_: OverlappingFileLockException) {
            null
        } catch (e: IOException) {
            ch.close()
            throw e
        }
        if (held == null) {
            ch.close()
            log.info("Another Mike holds this folder")
            return false
        }
        var socket: ServerSocket? = null
        try {
            socket = ServerSocket(0, BACKLOG, InetAddress.getLoopbackAddress())
            val token = newToken()
            val info = InstanceInfo(pid = ProcessHandle.current().pid(), port = socket.localPort, token = token)
            writeFileAtomically(infoFile, json.encodeToString(InstanceInfo.serializer(), info))
            channel = ch
            lock = held
            server = socket
            claimed = true
            Thread({ listen(socket, token.toByteArray(Charsets.US_ASCII), onShow) }, "mike-single-instance").apply {
                isDaemon = true
                start()
            }
        } catch (e: Throwable) {
            runCatching { socket?.close() }
            runCatching { held.release() }
            runCatching { ch.close() }
            throw e
        }
        log.info("This Mike is the first for its folder")
        true
    }

    /** For a second process: asks the first to show its window. True when it answered "ok" within [timeoutMillis]. */
    fun askToShow(timeoutMillis: Long = 5_000): Boolean {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        fun left(): Long = (deadline - System.nanoTime()) / 1_000_000
        while (true) {
            if (tryShow(::left)) return true
            val pause = minOf(RETRY_MILLIS, left())
            if (pause <= 0) break
            Thread.sleep(pause)
        }
        log.info("The first Mike did not answer")
        return false
    }

    private fun tryShow(left: () -> Long): Boolean {
        val info = readInfo() ?: return false
        if (left() <= 0) return false
        try {
            allowForeground(info.pid)
        } catch (e: Exception) {
            log.log(Level.WARNING, "Could not pass the right to come to the front: ${e.javaClass.simpleName}")
        }
        return try {
            Socket().use { socket ->
                val connectWithin = minOf(CONNECT_MILLIS, left())
                if (connectWithin <= 0) return false
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), info.port), connectWithin.toInt())
                val out = socket.getOutputStream()
                out.write("show ${info.token}\n".toByteArray(Charsets.US_ASCII))
                out.flush()
                val readWithin = maxOf(1L, left())
                readLine(socket, readWithin, ANSWER_LIMIT) == "ok"
            }
        } catch (_: IOException) {
            false
        }
    }

    private fun readInfo(): InstanceInfo? = try {
        val file = infoFile
        if (!file.isFile || file.length() > INFO_LIMIT) null
        else json.decodeFromString(InstanceInfo.serializer(), file.readText(Charsets.UTF_8))
            .takeIf { it.port in 1..65535 && TOKEN_PATTERN.matches(it.token) }
    } catch (_: Exception) {
        null
    }

    private fun listen(socket: ServerSocket, token: ByteArray, onShow: () -> Unit) {
        while (!socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (_: IOException) {
                break
            }
            var show = false
            try {
                client.use {
                    val line = readLine(it, REQUEST_MILLIS, REQUEST_LIMIT)
                    if (line != null && line.startsWith(PREFIX) &&
                        MessageDigest.isEqual(line.substring(PREFIX.length).toByteArray(Charsets.US_ASCII), token)
                    ) {
                        it.getOutputStream().apply { write("ok\n".toByteArray(Charsets.US_ASCII)); flush() }
                        show = true
                    } else {
                        log.info("A show request was refused")
                    }
                }
            } catch (_: IOException) {
                log.info("A show request broke off")
            }
            if (show) {
                try {
                    onShow()
                } catch (e: Exception) {
                    log.log(Level.WARNING, "Showing the window failed", e)
                }
            }
        }
    }

    /** Stops listening, deletes instance.json, frees the lock; twice is harmless. */
    override fun close(): Unit = synchronized(this) {
        if (closed) return
        closed = true
        if (!claimed) return
        runCatching { server?.close() }
        runCatching { Files.deleteIfExists(infoFile.toPath()) }
        runCatching { lock?.release() }
        runCatching { channel?.close() }
        server = null
        lock = null
        channel = null
    }

    @Serializable
    private data class InstanceInfo(val pid: Long, val port: Int, val token: String)

    private companion object {
        const val LOCK_NAME = "instance.lock"
        const val INFO_NAME = "instance.json"
        const val PREFIX = "show "
        const val BACKLOG = 8
        const val REQUEST_LIMIT = 200
        const val REQUEST_MILLIS = 2_000L
        const val ANSWER_LIMIT = 16
        const val CONNECT_MILLIS = 1_000L
        const val RETRY_MILLIS = 100L
        const val INFO_LIMIT = 4_096L
        val TOKEN_PATTERN = Regex("[0-9a-f]{64}")
        val json = Json { ignoreUnknownKeys = true }
        val random = SecureRandom()
        val log = MikeLog.logger("dev.androidagent.desktopapp.shell.SingleInstance")

        fun newToken(): String {
            val bytes = ByteArray(32)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        /**
         * One line, without its `\n`, read within [millis] in all and at most [limit] bytes including the `\n`;
         * null when the line does not end in time, runs over, holds a byte outside printable ASCII, or the peer
         * closes first.
         */
        fun readLine(socket: Socket, millis: Long, limit: Int): String? {
            val deadline = System.nanoTime() + millis * 1_000_000
            val input = socket.getInputStream()
            val bytes = ByteArrayOutputStream()
            while (bytes.size() < limit) {
                val left = (deadline - System.nanoTime()) / 1_000_000
                if (left <= 0) return null
                socket.soTimeout = left.toInt().coerceAtLeast(1)
                val b = try {
                    input.read()
                } catch (_: SocketTimeoutException) {
                    return null
                }
                when {
                    b < 0 -> return null
                    b == '\n'.code -> return bytes.toString(Charsets.US_ASCII)
                    b < 0x20 || b > 0x7e -> return null
                    else -> bytes.write(b)
                }
            }
            return null
        }
    }
}

/**
 * Writes [text] in UTF-8 to a temporary file next to [file], then moves it over [file]; a reader sees the old
 * text or the new, never a part. The temporary file is removed when anything fails. Windows refuses the move for a
 * few milliseconds while another process has the old file open, so a refused move is tried again up to [MOVE_TRIES]
 * times, [MOVE_PAUSE_MILLIS] apart ([move] and [pause] are parameters for tests).
 */
internal fun writeFileAtomically(
    file: File,
    text: String,
    move: (Path, Path) -> Unit = ::moveOver,
    pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    val dir = file.absoluteFile.parentFile
    if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) throw IOException("Could not make the folder")
    val temp = File.createTempFile("${file.name}.", ".tmp", dir)
    try {
        temp.writeText(text, Charsets.UTF_8)
        var tries = 0
        while (true) {
            try {
                move(temp.toPath(), file.toPath())
                break
            } catch (e: FileSystemException) {
                if (++tries >= MOVE_TRIES) throw e
                pause(MOVE_PAUSE_MILLIS)
            }
        }
    } finally {
        if (temp.exists()) temp.delete()
    }
}

private const val MOVE_TRIES = 5
private const val MOVE_PAUSE_MILLIS = 20L

private fun moveOver(from: Path, to: Path) {
    try {
        Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
    }
}
