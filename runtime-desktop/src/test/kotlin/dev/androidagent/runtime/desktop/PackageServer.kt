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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * A package server on `127.0.0.1`: [answer] gets the number of this request (1 for the first) and the exchange,
 * which is closed after it. Counts requests in [requests]. Shared by the installer's and the host's tests.
 */
internal class PackageServer(private val answer: (number: Int, exchange: HttpExchange) -> Unit) : AutoCloseable {
    val requests = AtomicInteger()
    private val threads: ExecutorService = Executors.newCachedThreadPool { runnable -> Thread(runnable).apply { isDaemon = true } }
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = threads
        createContext("/pkg") { exchange ->
            try {
                answer(requests.incrementAndGet(), exchange)
            } catch (_: Throwable) {
                // The client went away or the test let go: the exchange ends below.
            } finally {
                runCatching { exchange.close() }
            }
        }
        start()
    }

    val url: String = "http://127.0.0.1:${server.address.port}/pkg"

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }

    companion object {
        /** The installer's lock file, which may stay in the runtime folder. */
        const val LOCK_FILE = "install.lock"

        fun sendWhole(exchange: HttpExchange, bytes: ByteArray) {
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.write(bytes)
        }

        /** Promises all of [bytes], sends the first half; closing the exchange then breaks the connection. */
        fun sendHalf(exchange: HttpExchange, bytes: ByteArray) {
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.write(bytes, 0, bytes.size / 2)
            exchange.responseBody.flush()
        }

        fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

        /** An unpack step that writes a stand-in executable, as a real package would hold it. */
        val fakeUnpack: (File, File) -> Unit = { _, into ->
            File(into, "bin").mkdirs()
            File(into, "bin/codex-app-server.exe").writeText("not a program")
        }

        /** The names in [root] beside the lock file, sorted. */
        fun names(root: File): List<String> = root.list().orEmpty().filter { it != LOCK_FILE }.sorted()

        /** An installer of version 9.9.9 over the test seams. [inherited] is always a map the test made. */
        fun installer(
            root: File,
            url: String,
            bytes: ByteArray,
            arch: String = "x86_64",
            unpack: (File, File) -> Unit = fakeUnpack,
            check: (File, Map<String, String>) -> String? = { _, _ -> "9.9.9" },
            attempts: Int = 3,
            inherited: Map<String, String> = emptyMap(),
            maxBytes: Long = 1L shl 30,
            pin: CodexPackagePin = CodexPackagePin("9.9.9", mapOf("x86_64" to sha256(bytes))) { url },
            isWindows: Boolean = EngineProcesses.isWindows,
        ) = CodexPackageInstaller(
            root,
            pin,
            arch,
            inherited = { inherited },
            unpack = unpack,
            check = check,
            attempts = attempts,
            timeoutMillis = 2_000,
            retryDelayMillis = 10,
            maxBytes = maxBytes,
            lockPollMillis = 20,
            isWindows = isWindows,
        )
    }
}
