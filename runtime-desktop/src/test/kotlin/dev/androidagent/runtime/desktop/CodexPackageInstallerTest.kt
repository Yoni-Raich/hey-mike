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
import dev.androidagent.remote.WindowsHost
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * A package server on `127.0.0.1`: [answer] gets the number of this request (1 for the first) and the exchange,
 * which is closed after it. Counts requests in [requests].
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

        fun installer(
            root: File,
            url: String,
            bytes: ByteArray,
            arch: String = "x86_64",
            unpack: (File, File) -> Unit = fakeUnpack,
            check: (File) -> String? = { "9.9.9" },
            attempts: Int = 3,
        ) = CodexPackageInstaller(
            root,
            CodexPackagePin("9.9.9", mapOf("x86_64" to sha256(bytes))) { url },
            arch,
            unpack = unpack,
            check = check,
            attempts = attempts,
            timeoutMillis = 2_000,
            retryDelayMillis = 10,
        )
    }
}

class CodexPackageInstallerTest {
    @get:Rule val temp = TemporaryFolder()

    private val bytes = Random(7).nextBytes(300_000)
    private val servers = mutableListOf<PackageServer>()
    private val release = CountDownLatch(1)

    private val root: File get() = File(temp.root, "runtime")

    @After
    fun cleanUp() {
        release.countDown()
        servers.forEach { it.close() }
    }

    private fun server(answer: (Int, HttpExchange) -> Unit) = PackageServer(answer).also { servers += it }

    private fun installer(
        server: PackageServer,
        served: ByteArray = bytes,
        arch: String = "x86_64",
        unpack: (File, File) -> Unit = PackageServer.fakeUnpack,
        check: (File) -> String? = { "9.9.9" },
    ) = PackageServer.installer(root, server.url, served, arch, unpack, check)

    private fun assertRootEmpty() {
        assertEquals(emptyList<String>(), root.list().orEmpty().toList())
    }

    private fun assertFailsWith(expected: String, prefix: Boolean = false, block: suspend () -> Unit) {
        try {
            runBlocking { block() }
            fail("no CodexInstallException")
        } catch (e: CodexInstallException) {
            if (prefix) assertTrue(e.message, e.message.orEmpty().startsWith(expected)) else assertEquals(expected, e.message)
        }
    }

    @Test(timeout = 60_000)
    fun `a first install`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val installer = installer(server)
        val seen = CopyOnWriteArrayList<Float?>()
        val file = installer.ensureInstalled { seen += it }
        assertEquals(File(File(File(root, "9.9.9"), "bin"), "codex-app-server.exe"), file)
        assertTrue(file.isFile)
        assertEquals(listOf("9.9.9"), root.list()!!.toList())
        assertTrue(installer.isInstalled())
        val values = seen.filterNotNull()
        assertTrue(seen.toString(), values.any { it > 0f })
        assertTrue(seen.toString(), values.all { it <= 1f })
    }

    @Test(timeout = 60_000)
    fun `an installed version asks the network nothing`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val installer = installer(server)
        installer.ensureInstalled()
        assertEquals(installer.executable, installer.ensureInstalled())
        assertEquals(1, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `a wrong checksum is retried, then refused`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, Random(8).nextBytes(1_000)) }
        assertFailsWith("The Codex download did not match its checksum.") { installer(server).ensureInstalled() }
        assertEquals(3, server.requests.get())
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `a download that breaks is retried`() = runBlocking {
        val server = server { number, exchange ->
            if (number <= 2) PackageServer.sendHalf(exchange, bytes) else PackageServer.sendWhole(exchange, bytes)
        }
        val installer = installer(server)
        assertTrue(installer.ensureInstalled().isFile)
        assertEquals(3, server.requests.get())
        assertEquals(listOf("9.9.9"), root.list()!!.toList())
    }

    @Test(timeout = 60_000)
    fun `a server that is down`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val installer = installer(server)
        server.close()
        assertFailsWith("Could not download Codex:", prefix = true) { installer.ensureInstalled() }
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `leftovers of a crash are cleared`() = runBlocking {
        File(root, "9.9.9.part/bin").mkdirs()
        File(root, "9.9.9.part/bin/x").writeText("half")
        File(root, "codex-9.9.9-x86_64.tar.gz.part").writeText("half")
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        installer(server).ensureInstalled()
        assertFalse(File(root, "9.9.9.part").exists())
        assertFalse(File(root, "codex-9.9.9-x86_64.tar.gz.part").exists())
        assertFalse("a leftover file reached the version", File(root, "9.9.9/bin/x").exists())
        assertEquals(listOf("9.9.9"), root.list()!!.toList())
    }

    @Test(timeout = 60_000)
    fun `a package without the executable`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("The Codex package has an unexpected layout.") {
            installer(server, unpack = { _, _ -> }).ensureInstalled()
        }
        assertFalse(File(root, "9.9.9").exists())
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `a package that does not start`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("The downloaded Codex did not start", prefix = true) {
            installer(server, check = { null }).ensureInstalled()
        }
        assertFalse(File(root, "9.9.9").exists())
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `two callers, one download`() = runBlocking {
        val called = CountDownLatch(2)
        val server = server { _, exchange ->
            called.await(30, TimeUnit.SECONDS)
            Thread.sleep(200) // Both callers are inside ensureInstalled by now.
            PackageServer.sendWhole(exchange, bytes)
        }
        val installer = installer(server)
        val first = async(Dispatchers.Default) { called.countDown(); installer.ensureInstalled() }
        val second = async(Dispatchers.Default) { called.countDown(); installer.ensureInstalled() }
        assertEquals(installer.executable, first.await())
        assertEquals(installer.executable, second.await())
        assertEquals(1, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `two installers of one folder share one download`() = runBlocking {
        val called = CountDownLatch(2)
        val server = server { _, exchange ->
            called.await(30, TimeUnit.SECONDS)
            Thread.sleep(200)
            PackageServer.sendWhole(exchange, bytes)
        }
        val first = async(Dispatchers.Default) { called.countDown(); installer(server).ensureInstalled() }
        val second = async(Dispatchers.Default) { called.countDown(); installer(server).ensureInstalled() }
        assertTrue(first.await().isFile)
        assertTrue(second.await().isFile)
        assertEquals(1, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `an older version is removed, a folder that is not a version is kept`() = runBlocking {
        File(root, "1.0.0/bin").mkdirs()
        File(root, "1.0.0/bin/x").writeText("old")
        File(root, "notes").mkdirs()
        File(root, "notes/x").writeText("mine")
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        installer(server).ensureInstalled()
        assertFalse(File(root, "1.0.0").exists())
        assertFalse(File(root, "1.0.0.gone").exists())
        assertEquals("mine", File(root, "notes/x").readText())
    }

    @Test(timeout = 60_000)
    fun `an unknown architecture`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("Mike has no Codex runtime for this computer (riscv64).") {
            installer(server, arch = "riscv64").ensureInstalled()
        }
        assertEquals(0, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `cancelled in the middle`() = runBlocking {
        val server = server { _, exchange ->
            PackageServer.sendHalf(exchange, bytes)
            release.await(30, TimeUnit.SECONDS)
        }
        val installer = installer(server)
        val sawBytes = CompletableDeferred<Unit>()
        var thrown: Throwable? = null
        val job = launch(Dispatchers.Default) {
            try {
                installer.ensureInstalled { if (it != null && it > 0f) sawBytes.complete(Unit) }
            } catch (t: Throwable) {
                thrown = t
                throw t
            }
        }
        withTimeout(10_000) { sawBytes.await() }
        job.cancel()
        withTimeout(10_000) { job.join() }
        assertTrue(thrown.toString(), thrown is CancellationException)
        assertEquals(1, server.requests.get())
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `a body that stops arriving ends the download`() {
        val server = server { _, exchange ->
            PackageServer.sendHalf(exchange, bytes)
            release.await(30, TimeUnit.SECONDS)
        }
        val installer = PackageServer.installer(root, server.url, bytes, attempts = 1)
        assertFailsWith("Could not download Codex: no data for 2 s") { installer.ensureInstalled() }
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `the real tar unpacks a real archive`() = runBlocking {
        assumeTrue(EngineProcesses.isWindows)
        val systemRoot = System.getenv("SystemRoot")
        val source = File(temp.root, "package source")
        File(source, "bin").mkdirs()
        File(source, "bin/codex-app-server.exe").writeBytes(Random(9).nextBytes(5_000))
        val archive = File(temp.root, "package.tar.gz")
        val tar = File(File(systemRoot, "System32"), "tar.exe").path
        val packer = ProcessBuilder(tar, "-czf", archive.path, "-C", source.path, "bin").redirectErrorStream(true).start()
        packer.outputStream.close()
        val output = packer.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(packer.waitFor(30, TimeUnit.SECONDS))
        assertEquals(output, 0, packer.exitValue())
        val packed = archive.readBytes()
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, packed) }
        val folder = File(temp.root, "Mike root שלום")
        val installer = PackageServer.installer(
            folder,
            server.url,
            packed,
            unpack = { file, into -> CodexPackageInstaller.tarUnpack(file, into, mapOf("SystemRoot" to systemRoot)) },
        )
        val file = installer.ensureInstalled()
        assertTrue(file.isFile)
        assertEquals(File(source, "bin/codex-app-server.exe").readBytes().toList(), file.readBytes().toList())
        assertEquals(listOf("9.9.9"), folder.list()!!.toList())
    }

    @Test
    fun `the Windows pin`() {
        val pin = CodexPackagePin.WINDOWS
        assertEquals(WindowsHost.CODEX_VERSION, pin.version)
        assertEquals(WindowsHost.PACKAGE_SHA256, pin.sha256ByArch)
        assertEquals(
            "https://github.com/openai/codex/releases/download/rust-v" + WindowsHost.CODEX_VERSION +
                "/codex-app-server-package-x86_64-pc-windows-msvc.tar.gz",
            pin.url("x86_64"),
        )
        assertEquals("x86_64", CodexPackagePin.hostArch("amd64"))
        assertEquals("aarch64", CodexPackagePin.hostArch("aarch64"))
        assertEquals("aarch64", CodexPackagePin.hostArch("arm64"))
    }
}
