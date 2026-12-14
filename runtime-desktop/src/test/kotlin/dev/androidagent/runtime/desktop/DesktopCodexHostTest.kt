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
import dev.androidagent.core.RuntimePhase
import java.io.File
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlin.random.Random
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DesktopCodexHostTest {
    @get:Rule val temp = TemporaryFolder()

    private val bytes = Random(11).nextBytes(100_000)
    private val paths: DesktopPaths by lazy { DesktopPaths(File(temp.root, "Mike root")) }
    private val hosts = mutableListOf<DesktopCodexHost>()
    private val started = mutableListOf<Process>()
    private val servers = mutableListOf<PackageServer>()
    private val trees = TreeFiles()
    private val release = CountDownLatch(1)

    @After
    fun cleanUp() {
        release.countDown()
        runBlocking { hosts.forEach { runCatching { it.stop() } } }
        for (process in started) runCatching { process.destroyForcibly() }
        trees.forceAll()
        for (process in started) runCatching { process.waitFor(5, TimeUnit.SECONDS) }
        servers.forEach { it.close() }
    }

    /** A made-up environment: only what a JVM needs to start. Never the real one. */
    private val inherited: Map<String, String> = if (EngineProcesses.isWindows) {
        mapOf("SystemRoot" to System.getenv("SystemRoot"))
    } else {
        mapOf("PATH" to System.getenv("PATH"))
    }

    private fun server(answer: (Int, HttpExchange) -> Unit) = PackageServer(answer).also { servers += it }

    private fun installer(url: String = "http://127.0.0.1:9/none", attempts: Int = 3) =
        PackageServer.installer(paths.codexRuntime, url, bytes, attempts = attempts)

    private fun installed(): CodexPackageInstaller {
        val installer = installer()
        installer.executable.parentFile.mkdirs()
        installer.executable.writeText("stand-in")
        return installer
    }

    private fun host(
        installer: CodexPackageInstaller = installed(),
        codexHome: File? = null,
        environment: Map<String, String> = inherited,
        command: (File) -> List<String> = { FakeChild.command("sleep") },
    ) = DesktopCodexHost(paths, installer, codexHome, { environment }, command).also { hosts += it }

    private suspend fun DesktopCodexHost.start(): Process = startAppServer().also { started += it }

    private fun waitForFile(file: File): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (System.nanoTime() < deadline) {
            if (file.isFile) return file.readText(Charsets.UTF_8)
            Thread.sleep(50)
        }
        throw AssertionError("No file $file")
    }

    private fun environmentOf(file: File): Map<String, String> =
        waitForFile(file).lines().filter { it.contains('=') }.associate { it.substringBefore('=') to it.substringAfter('=') }

    @Test(timeout = 60_000)
    fun `status before anything`() {
        val missing = host(installer = installer())
        assertEquals(RuntimePhase.MISSING, missing.status.value.phase)
        assertEquals("Codex is not downloaded yet", missing.status.value.message)
        val ready = host()
        assertEquals(RuntimePhase.READY, ready.status.value.phase)
        assertEquals("9.9.9", ready.status.value.version)
        assertEquals("Codex 9.9.9", ready.status.value.message)
        assertEquals(paths.codexScratch, ready.homeDirectory)
    }

    @Test(timeout = 60_000)
    fun `prepare downloads and reports`() = runBlocking {
        val server = server { _, exchange ->
            PackageServer.sendHalf(exchange, bytes)
            release.await(30, TimeUnit.SECONDS)
            exchange.responseBody.write(bytes, bytes.size / 2, bytes.size - bytes.size / 2)
        }
        val host = host(installer = installer(server.url))
        val preparing = async(Dispatchers.Default) { host.prepare() }
        // Half the body has arrived: the download's progress is in the status.
        val seen = withTimeout(30_000) {
            host.status.first { it.phase == RuntimePhase.PREPARING && (it.progress ?: 0f) > 0f }
        }
        assertEquals("Downloading Codex", seen.message)
        assertTrue(seen.toString(), seen.progress!! <= 1f)
        release.countDown()
        withTimeout(30_000) { preparing.await() }
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("9.9.9", host.status.value.version)
        // Installed now: a second prepare changes nothing and asks nothing.
        val before = host.status.value
        host.prepare()
        assertSame(before, host.status.value)
        assertEquals(1, server.requests.get())
    }

    @Test(timeout = 60_000)
    fun `prepare failure is an ERROR status with the message`() = runBlocking {
        val server = server { _, exchange -> PackageServer.sendWhole(exchange, bytes) }
        val url = server.url
        server.close()
        val host = host(installer = installer(url, attempts = 1))
        try {
            host.prepare()
            fail("prepare did not throw")
        } catch (e: CodexInstallException) {
            assertEquals(RuntimePhase.ERROR, host.status.value.phase)
            assertEquals(e.message, host.status.value.message)
            assertTrue(e.message, e.message.orEmpty().startsWith("Could not download Codex:"))
        }
    }

    @Test(timeout = 60_000)
    fun `the app-server starts where and how it should`() = runBlocking {
        val home = File(temp.root, "mike home")
        val ownEnv = File(temp.root, "own.env")
        val own = host(codexHome = home, command = { FakeChild.command("env", ownEnv.path) })
        own.start()
        assertEquals(RuntimePhase.RUNNING, own.status.value.phase)
        assertTrue(paths.codexScratch.isDirectory)
        assertTrue(home.isDirectory)
        val seen = environmentOf(ownEnv)
        assertEquals(home.absolutePath, seen["CODEX_HOME"])
        assertEquals("1", seen["NO_COLOR"])
        own.stop()

        val userEnv = File(temp.root, "user.env")
        val user = host(
            environment = inherited + ("CODEX_HOME" to "the user's own"),
            command = { FakeChild.command("env", userEnv.path) },
        )
        user.start()
        assertEquals("the user's own", environmentOf(userEnv)["CODEX_HOME"])
        user.stop()

        // The `args` fake reads its real command line through JNA, which needs a temp folder to unpack into.
        val where = host(
            environment = inherited + ("TEMP" to temp.root.path) + ("TMP" to temp.root.path),
            command = { FakeChild.command("args", "where.txt", "here") },
        )
        val process = where.start()
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, process.exitValue())
        assertEquals("here\n", File(paths.codexScratch, "where.txt").readText(Charsets.UTF_8))
    }

    @Test(timeout = 60_000)
    fun `a second start ends the first`() = runBlocking {
        val host = host()
        val first = host.start()
        val second = host.start()
        assertFalse(first.isAlive)
        assertTrue(second.isAlive)
        assertEquals(RuntimePhase.RUNNING, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `stop ends the tree and reports READY`() = runBlocking {
        val file = File(temp.root, "tree.txt")
        val host = host(command = { FakeChild.command("tree", file.path) })
        host.start()
        val handles = trees.read(file)
        assertEquals(2, handles.size)
        host.stop()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("Codex 9.9.9", host.status.value.message)
        TreeFiles.assertAllGone(handles)
    }

    @Test(timeout = 60_000)
    fun `stop twice and stop with nothing running do nothing`() = runBlocking {
        val missing = host(installer = installer())
        missing.stop()
        assertEquals(RuntimePhase.MISSING, missing.status.value.phase)
        val host = host()
        val before = host.status.value
        host.stop()
        assertEquals(before, host.status.value)
        val process = host.start()
        host.stop()
        host.stop()
        assertFalse(process.isAlive)
        assertEquals(RuntimePhase.READY, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `a process that dies by itself turns the status back to READY`() = runBlocking {
        val host = host(command = { FakeChild.command("exit", "3") })
        host.start()
        val status = withTimeout(30_000) { host.status.first { it.phase == RuntimePhase.READY } }
        assertEquals("Codex stopped (exit 3)", status.message)
        assertEquals("9.9.9", status.version)
    }

    @Test(timeout = 60_000)
    fun `a start cancelled from another dispatcher leaves nothing running`() = runBlocking {
        val file = File(temp.root, "tree.txt")
        val entered = CountDownLatch(1)
        val go = CountDownLatch(1)
        val host = host(command = {
            entered.countDown()
            go.await(30, TimeUnit.SECONDS)
            FakeChild.command("tree", file.path)
        })
        val before = ProcessHandle.current().descendants().map { it.pid() }.toList().toSet()
        val start = launch(Dispatchers.Default) { host.startAppServer() }
        withContext(Dispatchers.IO) { assertTrue(entered.await(30, TimeUnit.SECONDS)) }
        start.cancel()
        go.countDown()
        withTimeout(30_000) { start.join() }
        assertTrue(start.isCancelled)
        // The process was started all the same (no ERROR): it must be ended, not lost. It may end before it could
        // write its pids, so look at what this JVM started since.
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        fun fresh() = ProcessHandle.current().descendants().filter { it.pid() !in before && it.isAlive }.map { it.pid() }.toList()
        while (fresh().isNotEmpty() && System.nanoTime() < deadline) delay(50)
        assertEquals(emptyList<Long>(), fresh())
    }

    @Test(timeout = 60_000)
    fun `a restart cancelled during prepare leaves nothing running`() = runBlocking {
        val server = server { _, exchange ->
            release.await(30, TimeUnit.SECONDS)
            PackageServer.sendWhole(exchange, bytes)
        }
        val installer = installer(server.url)
        installer.executable.parentFile.mkdirs()
        installer.executable.writeText("stand-in")
        val file = File(temp.root, "tree.txt")
        val host = host(installer = installer, command = { FakeChild.command("tree", file.path) })
        host.start()
        val handles = trees.read(file)
        // The runtime is gone: the restart ends the running process, then downloads again.
        assertTrue(installer.executable.delete())
        val restart = launch(Dispatchers.Default) { host.startAppServer() }
        withTimeout(30_000) { host.status.first { it.phase == RuntimePhase.PREPARING } }
        restart.cancel()
        withTimeout(30_000) { restart.join() }
        TreeFiles.assertAllGone(handles)
        assertNotEquals(RuntimePhase.RUNNING, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `a stop whose caller is cancelled still ends the process`() = runBlocking {
        val file = File(temp.root, "tree.txt")
        val host = host(command = { FakeChild.command("tree", file.path) })
        host.start()
        val handles = trees.read(file)
        // The caller resumes on a thread the test keeps busy until after the cancel: the stop is always cancelled
        // while the process is being ended, never after it returned.
        val thread = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        thread.execute { gate.await(30, TimeUnit.SECONDS) }
        val caller = thread.asCoroutineDispatcher()
        try {
            // Runs up to the stop's first suspension here and now.
            val stopping = launch(caller, start = CoroutineStart.UNDISPATCHED) { host.stop() }
            stopping.cancel()
            gate.countDown()
            withTimeout(30_000) { stopping.join() }
        } finally {
            caller.close()
        }
        TreeFiles.assertAllGone(handles)
        assertNotEquals(RuntimePhase.RUNNING, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `after stop the message is the version, also when the process was ended from outside`() = runBlocking {
        val host = host()
        val process = host.start()
        process.destroy()
        withTimeout(30_000) { host.status.first { it.message.startsWith("Codex stopped") } }
        host.stop()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("Codex 9.9.9", host.status.value.message)
    }

    @Test(timeout = 60_000)
    fun `an old process that ends does not touch a newer one`() = runBlocking {
        val host = host()
        val first = host.start()
        val second = host.start()
        withContext(Dispatchers.IO) { first.onExit().get(30, TimeUnit.SECONDS) }
        delay(300)
        assertTrue(second.isAlive)
        assertEquals(RuntimePhase.RUNNING, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `prepare on a runtime installed meanwhile turns MISSING into READY`() = runBlocking {
        val installer = installer()
        val host = host(installer = installer)
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        installer.executable.parentFile.mkdirs()
        installer.executable.writeText("stand-in")
        host.prepare()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("Codex 9.9.9", host.status.value.message)
    }

    @Test(timeout = 60_000)
    fun `a prepare held in the installer while a start completes does not turn RUNNING into READY`() = runBlocking {
        val server = server { _, exchange ->
            release.await(30, TimeUnit.SECONDS)
            PackageServer.sendWhole(exchange, bytes)
        }
        val host = host(installer = installer(server.url))
        // The start holds the install and downloads.
        val start = launch(Dispatchers.Default) { started += host.startAppServer() }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (server.requests.get() == 0 && System.nanoTime() < deadline) delay(20)
        assertEquals(1, server.requests.get())
        // The second prepare runs on one thread through a dispatcher that counts its dispatches: the first starts
        // it, the second resumes it after its install check on Dispatchers.IO found nothing installed. From there it
        // runs without suspending until it waits for the installer, which the start holds. So once a task queued
        // after that second dispatch has run, the prepare is known to wait inside the installer. Its thread is then
        // kept busy until the start has finished, so its last status write comes after RUNNING.
        val thread = Executors.newSingleThreadExecutor()
        val gate = CountDownLatch(1)
        val dispatches = AtomicInteger()
        val caller = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                dispatches.incrementAndGet()
                thread.execute(block)
            }
        }
        try {
            val preparing = launch(caller) { host.prepare() }
            withTimeout(30_000) { while (dispatches.get() < 2) delay(10) }
            withContext(Dispatchers.IO) { thread.submit {}.get(30, TimeUnit.SECONDS) }
            assertEquals("the prepare resumed again: it did not wait in the installer", 2, dispatches.get())
            assertFalse(preparing.isCompleted)
            thread.execute { gate.await(30, TimeUnit.SECONDS) }
            release.countDown()
            withTimeout(30_000) { start.join() }
            assertEquals(RuntimePhase.RUNNING, host.status.value.phase)
            gate.countDown()
            withTimeout(30_000) { preparing.join() }
        } finally {
            gate.countDown()
            thread.shutdown()
        }
        assertEquals(RuntimePhase.RUNNING, host.status.value.phase)
        assertTrue(started.single().isAlive)
    }

    @Test(timeout = 60_000)
    fun `an app-server the engine kills itself takes its children with it`() = runBlocking {
        assumeTrue(EngineProcesses.isWindows)
        val process = host(command = { PingTree.command() }).start()
        val ping = PingTree.child(process)
        process.destroyForcibly()
        PingTree.assertEnds(ping)
    }

    @Test(timeout = 60_000)
    fun `an app-server that ends some other way takes its children with it`() = runBlocking {
        assumeTrue(EngineProcesses.isWindows)
        val process = host(command = { PingTree.command() }).start()
        val ping = PingTree.child(process)
        ProcessHandle.of(process.pid()).ifPresent { it.destroyForcibly() }
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        PingTree.assertEnds(ping)
    }

    @Test
    fun `the real command line`() {
        val executable = File("X")
        assertEquals(listOf(executable.path, "--listen", "stdio://"), DesktopCodexHost.appServerCommand(executable))
    }

    @Test(timeout = 60_000)
    fun `a start failure is an ERROR status`() = runBlocking {
        val missing = File(temp.root, "no such program.exe")
        val host = host(command = { listOf(missing.path) })
        try {
            host.start()
            fail("the start did not throw")
        } catch (e: IOException) {
            assertEquals(RuntimePhase.ERROR, host.status.value.phase)
            assertTrue(host.status.value.message, host.status.value.message.startsWith("Codex did not start: "))
        }
        assertNull(started.firstOrNull())
    }
}
