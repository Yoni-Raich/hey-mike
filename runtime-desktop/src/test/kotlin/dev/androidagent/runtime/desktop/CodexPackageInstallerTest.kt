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
import com.sun.nio.file.ExtendedOpenOption
import dev.androidagent.remote.WindowsHost
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.AccessDeniedException
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
        check: (File, Map<String, String>) -> String? = { _, _ -> "9.9.9" },
    ) = PackageServer.installer(root, server.url, served, arch, unpack, check)

    /** Opens [file] so that Windows refuses to delete it while the channel is open. */
    private fun holdOpen(file: File): FileChannel =
        FileChannel.open(file.toPath(), StandardOpenOption.READ, ExtendedOpenOption.NOSHARE_DELETE)

    private fun assertRootEmpty() {
        assertEquals(emptyList<String>(), PackageServer.names(root))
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
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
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
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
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
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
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
            installer(server, check = { _, _ -> null }).ensureInstalled()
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
        try {
            packer.outputStream.close()
            assertTrue(packer.waitFor(30, TimeUnit.SECONDS))
            val output = packer.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(output, 0, packer.exitValue())
        } finally {
            if (packer.isAlive) {
                packer.destroyForcibly()
                packer.waitFor(5, TimeUnit.SECONDS)
            }
        }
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
        assertEquals(listOf("9.9.9"), PackageServer.names(folder))
    }

    @Test(timeout = 60_000)
    fun `the start check gets a home of Mike's own`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        var seen: Map<String, String>? = null
        var homeExisted = false
        val installer = PackageServer.installer(
            root,
            server.url,
            bytes,
            inherited = mapOf("CODEX_HOME" to "the user's own", "Codex_Home" to "the user's other", "A" to "b"),
            check = { _, environment ->
                seen = environment
                homeExisted = File(environment.getValue("CODEX_HOME")).isDirectory
                "9.9.9"
            },
        )
        installer.ensureInstalled()
        val environment = seen!!
        val home = File(root, "check-home")
        assertEquals(listOf("CODEX_HOME"), environment.keys.filter { it.equals("CODEX_HOME", ignoreCase = true) })
        assertEquals(home.absolutePath, environment["CODEX_HOME"])
        assertEquals("b", environment["A"])
        assertTrue(homeExisted)
        assertFalse(home.exists())
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
    }

    @Test(timeout = 60_000)
    fun `an install another process finished meanwhile is kept`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val other = File(root, "9.9.9/bin/codex-app-server.exe")
        val installer = installer(server, check = { _, _ ->
            // Another Mike process finishes its install just before this one moves its own into place.
            other.parentFile.mkdirs()
            other.writeText("the other process's")
            "9.9.9"
        })
        assertEquals(other, installer.ensureInstalled())
        assertEquals("the other process's", other.readText())
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
    }

    @Test(timeout = 60_000)
    fun `a second process holding the install lock is waited for`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        root.mkdirs()
        val channel = FileChannel.open(File(root, PackageServer.LOCK_FILE).toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        try {
            val held = channel.lock()
            val install = async(Dispatchers.Default) { installer(server).ensureInstalled() }
            delay(500)
            assertFalse(install.isCompleted)
            assertEquals(0, server.requests.get())
            held.release()
            assertTrue(withTimeout(30_000) { install.await() }.isFile)
            assertEquals(1, server.requests.get())
        } finally {
            channel.close()
        }
    }

    @Test(timeout = 60_000)
    fun `SystemRoot must be an absolute folder that holds tar`() {
        val archive = File(temp.root, "a.tar.gz").apply { writeText("x") }
        val into = File(temp.root, "into")
        for (systemRoot in listOf("Windows", temp.root.path)) {
            try {
                CodexPackageInstaller.tarUnpack(archive, into, mapOf("SystemRoot" to systemRoot))
                fail("tar started with SystemRoot=$systemRoot")
            } catch (e: CodexInstallException) {
                assertEquals("Unpacking Codex failed (no SystemRoot).", e.message)
            }
        }
    }

    @Test(timeout = 60_000)
    fun `a download larger than the limit is refused`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val installer = PackageServer.installer(root, server.url, bytes, maxBytes = 1_000)
        assertFailsWith("Could not download Codex: the file is larger than expected") { installer.ensureInstalled() }
        assertEquals(3, server.requests.get())
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `a refused file names what happened`() {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val blocked = File(root, "9.9.9.part").path
        assertFailsWith("Could not install Codex: access to $blocked was refused") {
            installer(server, unpack = { _, _ -> throw AccessDeniedException(blocked) }).ensureInstalled()
        }
        assertRootEmpty()
    }

    @Test(timeout = 60_000)
    fun `leftovers of other versions and runs are cleared, version-like files are kept`() = runBlocking {
        File(root, "1.0.0.part/bin").mkdirs()
        File(root, "1.0.0.part/bin/x").writeText("half")
        File(root, "codex-1.0.0-x86_64.tar.gz").writeText("an archive whose delete failed")
        File(root, "check-home/x").apply { parentFile.mkdirs() }.writeText("a check that crashed")
        File(root, "2.0.0").writeText("a file, not a version folder")
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        installer(server).ensureInstalled()
        assertEquals(listOf("2.0.0", "9.9.9"), PackageServer.names(root))
        assertEquals("a file, not a version folder", File(root, "2.0.0").readText())
    }

    @Test(timeout = 60_000)
    fun `a leftover of another version that cannot be deleted does not fail the install`() = runBlocking {
        // Windows refuses to delete a file held open without delete sharing (the JDK shares delete by default, hence
        // NOSHARE_DELETE); elsewhere the delete would succeed.
        assumeTrue(EngineProcesses.isWindows)
        val held = File(root, "1.0.0.part/bin/x").apply { parentFile.mkdirs() }
        held.writeText("half")
        val archive = File(root, "codex-1.0.0-x86_64.tar.gz").apply { writeText("an old archive") }
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        holdOpen(held).use { _ ->
            holdOpen(archive).use { _ ->
                assertFalse("the hold does not stop a delete", runCatching { Files.delete(archive.toPath()) }.isSuccess)
                assertTrue(installer(server).ensureInstalled().isFile)
                assertTrue(held.isFile)
            }
        }
        assertTrue(File(root, "9.9.9/bin/codex-app-server.exe").isFile)
    }

    @Test(timeout = 60_000)
    fun `a file in the place of the version folder fails the install and is kept`() {
        root.mkdirs()
        val inTheWay = File(root, "9.9.9").apply { writeText("not a folder") }
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("Could not install Codex: ${inTheWay.path} is in the way and is not a folder.") {
            installer(server).ensureInstalled()
        }
        assertEquals("not a folder", inTheWay.readText())
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
    }

    @Test(timeout = 60_000)
    fun `a file in the place of the version folder fails before the download`() {
        root.mkdirs()
        val inTheWay = File(root, "9.9.9").apply { writeText("not a folder") }
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("Could not install Codex: ${inTheWay.path} is in the way and is not a folder.") {
            installer(server).ensureInstalled()
        }
        assertEquals(0, server.requests.get())
        assertEquals("not a folder", inTheWay.readText())
    }

    @Test(timeout = 60_000)
    fun `a junction in the place of the version folder fails the install and is kept`() {
        val outside = File(temp.root, "outside").apply { mkdirs() }
        File(outside, "keep.txt").writeText("mine")
        root.mkdirs()
        val link = File(root, "9.9.9")
        assumeTrue("this system lets the test make neither a link nor a junction", Junctions.linkFolder(link, outside))
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        assertFailsWith("Could not install Codex: ${link.path} is in the way and is not a folder.") {
            installer(server).ensureInstalled()
        }
        assertEquals(0, server.requests.get())
        assertTrue(Files.exists(link.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS))
        assertEquals("mine", File(link, "keep.txt").readText())
        assertEquals(listOf("keep.txt"), outside.list()!!.toList())
    }

    @Test(timeout = 60_000)
    fun `the clean-up after an install removes a leftover check-home`() {
        // The clean-up alone, without the leftovers step that runs before a download: a check-home whose delete
        // failed after the start check goes with the next install's clean-up.
        File(root, "check-home/x").apply { parentFile.mkdirs() }.writeText("a check whose delete failed")
        File(root, "9.9.9/bin").mkdirs()
        File(root, "9.9.9/bin/codex-app-server.exe").writeText("installed")
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        installer(server).removeOtherVersions()
        assertEquals(listOf("9.9.9"), PackageServer.names(root))
        assertEquals(0, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `the Windows pin is refused off Windows`() {
        val installer = PackageServer.installer(root, "http://127.0.0.1:9/none", bytes, arch = "riscv64", pin = CodexPackagePin.WINDOWS, isWindows = false)
        assertFailsWith("Mike's Codex runtime is for Windows only in this release.") { installer.ensureInstalled() }
        assertFalse(root.exists())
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
