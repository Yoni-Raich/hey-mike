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

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * A release server on `127.0.0.1` standing in for GitHub: each path answers with its route, anything else 404.
 * [requests] lists every path asked for, in order. Nothing here reaches the network.
 */
internal class ReleaseServer : AutoCloseable {
    val requests: MutableList<String> = CopyOnWriteArrayList()
    /** The `User-Agent` and `Accept` headers of each request, by path. */
    val headers: MutableMap<String, Pair<String?, String?>> = ConcurrentHashMap()
    private val routes = ConcurrentHashMap<String, (HttpExchange) -> Unit>()
    private val threads: ExecutorService = Executors.newCachedThreadPool { runnable -> Thread(runnable).apply { isDaemon = true } }
    private val server: HttpServer = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = threads
        createContext("/") { exchange ->
            val path = exchange.requestURI.rawPath
            requests += path
            headers[path] = exchange.requestHeaders.getFirst("User-Agent") to exchange.requestHeaders.getFirst("Accept")
            try {
                val route = routes[path]
                if (route == null) exchange.sendResponseHeaders(404, -1) else route(exchange)
            } catch (_: Throwable) {
                // The client went away or the test let go: the exchange ends below.
            } finally {
                runCatching { exchange.close() }
            }
        }
        start()
    }

    val port: Int = server.address.port
    fun url(path: String): String = "http://127.0.0.1:$port$path"

    fun route(path: String, answer: (HttpExchange) -> Unit) {
        routes[path] = answer
    }

    fun bytes(path: String, data: ByteArray) = route(path) { sendWhole(it, data) }

    fun text(path: String, data: String) = bytes(path, data.toByteArray(Charsets.UTF_8))

    fun redirect(path: String, location: String, code: Int = 302) = route(path) { exchange ->
        exchange.responseHeaders.add("Location", location)
        exchange.sendResponseHeaders(code, -1)
    }

    /**
     * A whole release of [version] on this server: `/latest` (tag `v<version>`), the msi at `/dl/<name>`, its
     * `.sha256` (of [checksumOf], so a test can make it differ), and a phone APK that must be ignored.
     */
    fun release(
        version: String,
        msi: ByteArray,
        checksumOf: ByteArray = msi,
        notes: String = "https://github.com/Yoni-Raich/hey-mike/releases/tag/v$version",
        msiUrl: String? = null,
    ): String {
        val name = "hey-mike-desktop-$version.msi"
        text(
            "/latest",
            releaseJson(
                "v$version",
                notes,
                listOf(
                    Asset("hey-mike-$version.apk", url("/dl/hey-mike-$version.apk"), 1234),
                    Asset(name, msiUrl ?: url("/dl/$name"), msi.size.toLong()),
                    Asset("$name.sha256", url("/dl/$name.sha256"), 90),
                ),
            ),
        )
        bytes("/dl/$name", msi)
        text("/dl/$name.sha256", "${sha256(checksumOf)}  $name\n")
        return name
    }

    override fun close() {
        server.stop(0)
        threads.shutdownNow()
    }

    data class Asset(val name: String, val url: String, val size: Long)

    companion object {
        fun sendWhole(exchange: HttpExchange, bytes: ByteArray) {
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.write(bytes)
        }

        fun sha256(bytes: ByteArray): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

        fun releaseJson(tag: String?, notes: String?, assets: List<Asset>): String {
            fun str(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
            val fields = mutableListOf<String>()
            if (tag != null) fields += "\"tag_name\": ${str(tag)}"
            if (notes != null) fields += "\"html_url\": ${str(notes)}"
            fields += "\"draft\": false"
            fields += "\"assets\": [" + assets.joinToString(", ") {
                "{\"name\": ${str(it.name)}, \"browser_download_url\": ${str(it.url)}, \"size\": ${it.size}, \"state\": \"uploaded\"}"
            } + "]"
            return fields.joinToString(",\n", prefix = "{\n", postfix = "\n}")
        }

        /** Bytes that stand for an installer: [size] bytes, not all equal. */
        fun msiBytes(size: Int = 200_000): ByteArray = ByteArray(size) { (it * 31 + 7).toByte() }
    }
}
