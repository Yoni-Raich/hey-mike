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

import dev.androidagent.core.RuntimePhase
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The host over a locator that searches a temporary folder with a fake version; every process is a `FakeChild`.
 * No real `claude` is looked for or started here.
 */
class DesktopClaudeHostTest {
    @get:Rule val temp = TemporaryFolder()

    private val paths: DesktopPaths by lazy { DesktopPaths(File(temp.root, "Mike root שלום")) }
    private val bin: File by lazy { File(temp.root, "bin").apply { mkdirs() } }
    private val exe: File get() = File(bin, "claude.exe")
    private val hosts = mutableListOf<DesktopClaudeHost>()
    private val started = mutableListOf<Process>()
    private val trees = TreeFiles()

    /** What the fake `--version` answers, and how often it was asked. */
    @Volatile private var answer: String? = "2.1.337"
    private val versionCalls = AtomicInteger()

    /** How a command is built from the executable and the arguments: a `FakeChild` mode. */
    @Volatile private var program: (List<String>) -> List<String> = { FakeChild.command("sleep") }

    /** A made-up environment: what a JVM needs to start, a temp folder for JNA, and a key that must never pass. */
    private val inherited: Map<String, String> = buildMap {
        if (EngineProcesses.isWindows) put("SystemRoot", System.getenv("SystemRoot")) else put("PATH", System.getenv("PATH"))
        // The child JVM decodes Hebrew arguments and paths using the POSIX locale.
        if (System.getProperty("os.name") == "Linux") put("LANG", "C.UTF-8")
        put("TEMP", System.getProperty("java.io.tmpdir"))
        put("TMP", System.getProperty("java.io.tmpdir"))
        put("ANTHROPIC_API_KEY", "secret")
    }

    @After
    fun cleanUp() {
        runBlocking { hosts.forEach { runCatching { it.stopAll() } } }
        for (process in started) runCatching { process.destroyForcibly() }
        trees.forceAll()
        for (process in started) runCatching { process.waitFor(5, TimeUnit.SECONDS) }
    }

    private fun locator() = ClaudeLocator(env = { mapOf("PATH" to bin.path) }, windows = true) {
        versionCalls.incrementAndGet()
        answer
    }

    private fun host(): DesktopClaudeHost =
        DesktopClaudeHost(paths, locator(), { inherited }) { _, args -> program(args) }.also { hosts += it }

    private fun install(): File = exe.apply { writeText("claude") }

    private fun realExe(): File = exe.toPath().toRealPath().toFile()

    private suspend fun DesktopClaudeHost.startTracked(args: List<String>, directory: File, extraEnv: Map<String, String> = emptyMap()) =
        start(args, directory, extraEnv).also { started += it }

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
    fun `before the first prepare`() {
        val host = host()
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        assertEquals("Claude Code has not been looked for yet", host.status.value.message)
        assertEquals("", host.runtimeIdentity)
    }

    @Test(timeout = 60_000)
    fun `not installed`() = runBlocking {
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        assertEquals("Claude Code is not installed on this computer.", host.status.value.message)
        assertEquals("", host.runtimeIdentity)
        try {
            host.startTracked(listOf("x"), temp.root)
            fail("started without claude")
        } catch (e: IllegalStateException) {
            assertEquals("Claude Code is not installed on this computer.", e.message)
        }
        assertEquals(0, versionCalls.get())
    }

    @Test(timeout = 60_000)
    fun `too old`() = runBlocking {
        install()
        answer = "2.1.100"
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.ERROR, host.status.value.phase)
        assertEquals(
            "Claude Code 2.1.100 is too old. Mike needs 2.1.293 or newer. Run `claude update`.",
            host.status.value.message,
        )
        try {
            host.startTracked(listOf("x"), temp.root)
            fail("started a claude that is too old")
        } catch (e: IllegalStateException) {
            assertEquals(host.status.value.message, e.message)
        }
    }

    @Test(timeout = 60_000)
    fun ready() = runBlocking {
        install()
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertEquals("Claude Code 2.1.337", host.status.value.message)
        assertEquals("2.1.337", host.status.value.version)
        assertEquals("${realExe().path}|2.1.337", host.runtimeIdentity)
        assertTrue(host.runtimeIdentity.startsWith(realExe().path))
        assertTrue(host.runtimeIdentity.endsWith("|2.1.337"))
    }

    @Test(timeout = 60_000)
    fun `an update is noticed`() = runBlocking {
        install()
        val host = host()
        host.prepare()
        assertEquals(1, versionCalls.get())
        // Untouched: asked once only.
        host.prepare()
        host.prepare()
        assertEquals(1, versionCalls.get())
        // `claude update` replaced the file.
        exe.writeText("claude, a newer build")
        assertTrue(exe.setLastModified(exe.lastModified() + 10_000))
        answer = "2.1.400"
        host.prepare()
        assertEquals(2, versionCalls.get())
        assertTrue(host.runtimeIdentity, host.runtimeIdentity.endsWith("|2.1.400"))
        assertEquals("Claude Code 2.1.400", host.status.value.message)
        host.prepare()
        assertEquals(2, versionCalls.get())
    }

    @Test(timeout = 60_000)
    fun `installed after Mike started`() = runBlocking {
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        install()
        host.prepare()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `removed after Mike found it`() = runBlocking {
        install()
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.READY, host.status.value.phase)
        assertTrue(exe.delete())
        host.prepare()
        assertEquals(RuntimePhase.MISSING, host.status.value.phase)
        assertEquals("", host.runtimeIdentity)
    }

    @Test(timeout = 60_000)
    fun `a chat process gets its folder, arguments and environment`() = runBlocking {
        install()
        val host = host()
        val dir = File(temp.root, "project שלום").apply { mkdirs() }
        // The arguments arrive in a file named relative to the working folder: it lands there only when the
        // process ran there.
        program = { args -> FakeChild.command("args", "args.txt") + args }
        val process = host.startTracked(listOf("x y", "שלום"), dir, mapOf("MCP_TIMEOUT" to "30000"))
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, process.exitValue())
        assertEquals("x y\nשלום\n", File(dir, "args.txt").readText(Charsets.UTF_8))

        val envFile = File(temp.root, "env.txt")
        program = { FakeChild.command("env", envFile.path) }
        host.startTracked(listOf("x"), dir, mapOf("MCP_TIMEOUT" to "30000"))
        val seen = environmentOf(envFile)
        assertEquals("30000", seen["MCP_TIMEOUT"])
        assertEquals("1", seen["NO_COLOR"])
        assertEquals("1", seen["DISABLE_AUTOUPDATER"])
        assertNull(seen.keys.firstOrNull { it.equals("ANTHROPIC_API_KEY", ignoreCase = true) })
        assertTrue(seen.values.none { it == "secret" })
    }

    @Test(timeout = 60_000)
    fun `a working folder that does not exist is refused`() = runBlocking {
        install()
        val host = host()
        try {
            host.startTracked(listOf("x"), File(temp.root, "no such folder"))
            fail("started in a folder that does not exist")
        } catch (_: IllegalArgumentException) {
        }
        try {
            host.startTracked(listOf("x"), temp.newFile("a file"))
            fail("started in a file")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(started.isEmpty())
    }

    @Test(timeout = 60_000)
    fun `startChat writes Mike's files and passes their paths`() = runBlocking {
        install()
        val host = host()
        val cwd = File(temp.root, "project").apply { mkdirs() }
        val folder = paths.claudeChat("chat-1")
        // A file of the same name from an earlier start is replaced whole, never appended to.
        folder.mkdirs()
        File(folder, "mcp.json").writeText("an older, longer content")
        program = { args -> FakeChild.command("args", "args.txt") + args }
        var received: Map<String, String>? = null
        val process = host.startChat(
            "chat-1",
            cwd.path,
            mapOf("mcp.json" to "{}", "system-prompt.md" to "שלום"),
            emptyMap(),
        ) { files ->
            received = files
            listOf("--mcp-config", files.getValue("mcp.json"))
        }.also { started += it }
        assertTrue(process.waitFor(30, TimeUnit.SECONDS))
        val mcp = File(folder, "mcp.json")
        val prompt = File(folder, "system-prompt.md")
        assertEquals(mapOf("mcp.json" to mcp.absolutePath, "system-prompt.md" to prompt.absolutePath), received)
        assertTrue(received!!.values.all { File(it).isAbsolute })
        assertEquals("{}", String(mcp.readBytes(), Charsets.UTF_8))
        assertEquals("שלום", String(prompt.readBytes(), Charsets.UTF_8))
        assertEquals(setOf("mcp.json", "system-prompt.md"), folder.list()!!.toSet())
        assertEquals("--mcp-config\n${mcp.absolutePath}\n", File(cwd, "args.txt").readText(Charsets.UTF_8))
    }

    @Test(timeout = 60_000)
    fun `startChat refuses bad names`() = runBlocking {
        install()
        val host = host()
        val cwd = temp.root.path
        fun refused(chatId: String, name: String) {
            try {
                runBlocking { host.startChat(chatId, cwd, mapOf(name to "x"), emptyMap()) { emptyList() } }
                fail("accepted $chatId / $name")
            } catch (_: IllegalArgumentException) {
            }
        }
        refused("..", "mcp.json")
        refused("a/b", "mcp.json")
        val rewrittenByWindows = listOf("...", "x.", "x ", "NUL", "nul.txt", "COM1.json")
        for (name in listOf("..\\x", "a/b", "", ".", "..", "x".repeat(65)) + rewrittenByWindows) refused("chat-1", name)
        assertTrue(started.isEmpty())
        assertFalse(paths.claudeChat("chat-1").exists())
    }

    @Test(timeout = 60_000)
    fun `stopAll ends every tree`() = runBlocking {
        install()
        val host = host()
        val first = File(temp.root, "tree1.txt")
        val second = File(temp.root, "tree2.txt")
        program = { FakeChild.command("tree", first.path) }
        host.startTracked(emptyList(), temp.root)
        program = { FakeChild.command("tree", second.path) }
        host.startTracked(emptyList(), temp.root)
        val handles = trees.read(first) + trees.read(second)
        assertEquals(4, handles.size)
        host.stopAll()
        TreeFiles.assertAllGone(handles)
        host.stopAll()
    }

    @Test(timeout = 60_000)
    fun `forgetChat removes the chat's folder and nothing else`() = runBlocking {
        val host = host()
        val chat = paths.claudeChat("chat-1").apply { mkdirs() }
        File(chat, "mcp.json").writeText("{}")
        val other = paths.claudeChat("chat-2").apply { mkdirs() }
        File(other, "mcp.json").writeText("{}")
        host.forgetChat("chat-1")
        assertFalse(chat.exists())
        assertTrue(File(other, "mcp.json").isFile)
        host.forgetChat("chat-1") // Nothing there: harmless.
        try {
            host.forgetChat("..")
            fail("forgot ..")
        } catch (_: IllegalArgumentException) {
        }
        assertTrue(File(other, "mcp.json").isFile)

        // A link inside the folder to an outside folder goes as a link: the outside folder keeps its file. A
        // symbolic link needs a privilege on Windows; a junction (made through JNA) does not.
        val outside = File(temp.root, "outside").apply { mkdirs() }
        File(outside, "keep.txt").writeText("mine")
        chat.mkdirs()
        val link = File(chat, "link")
        val made = Junctions.linkFolder(link, outside)
        assumeTrue("this system refuses to make a link", made)
        host.forgetChat("chat-1")
        assertFalse(chat.exists())
        assertEquals("mine", File(outside, "keep.txt").readText())
        assertTrue(File(other, "mcp.json").isFile)
    }

    @Test(timeout = 60_000)
    fun `found but not answering is an ERROR, not missing`() = runBlocking {
        install()
        answer = null
        val host = host()
        host.prepare()
        assertEquals(RuntimePhase.ERROR, host.status.value.phase)
        assertEquals(
            "Claude Code was found but did not answer. Run `claude --version` in a terminal to see why.",
            host.status.value.message,
        )
        assertEquals("", host.runtimeIdentity)
        try {
            host.startTracked(listOf("x"), temp.root)
            fail("started a claude that did not answer")
        } catch (e: IllegalStateException) {
            assertEquals(host.status.value.message, e.message)
        }
    }

    @Test(timeout = 60_000)
    fun `a non-answer is remembered until the file changes`() = runBlocking {
        install()
        answer = null
        val host = host()
        host.prepare()
        host.prepare()
        host.prepare()
        assertEquals(1, versionCalls.get())
        exe.writeText("claude, repaired")
        assertTrue(exe.setLastModified(exe.lastModified() + 10_000))
        answer = "2.1.337"
        host.prepare()
        assertEquals(2, versionCalls.get())
        assertEquals(RuntimePhase.READY, host.status.value.phase)
    }

    @Test(timeout = 60_000)
    fun `prepare creates the home folder`() = runBlocking {
        val host = host()
        assertFalse(paths.claudeScratch.exists())
        host.prepare()
        assertTrue(paths.claudeScratch.isDirectory)
    }

    @Test(timeout = 60_000)
    fun `a home folder that cannot be made is an ERROR naming it`() = runBlocking {
        install()
        // A file where Mike's node folder belongs.
        paths.root.mkdirs()
        paths.node.writeText("in the way")
        val host = host()
        try {
            host.prepare()
            fail("prepare did not throw")
        } catch (_: java.io.IOException) {
        }
        assertEquals(RuntimePhase.ERROR, host.status.value.phase)
        assertEquals("Mike could not create its folder ${paths.claudeScratch.path}.", host.status.value.message)
        assertEquals("", host.runtimeIdentity)
        assertEquals(0, versionCalls.get())
    }

    @Test(timeout = 60_000)
    fun `stopAll waits for a start in flight and ends it`() = runBlocking {
        install()
        val host = host()
        val entered = CountDownLatch(1)
        val go = CountDownLatch(1)
        program = {
            entered.countDown()
            go.await(30, TimeUnit.SECONDS)
            FakeChild.command("sleep")
        }
        val starting = async(Dispatchers.Default) { host.start(emptyList(), temp.root, emptyMap()) }
        withContext(Dispatchers.IO) { assertTrue(entered.await(30, TimeUnit.SECONDS)) }
        val stopping = launch(Dispatchers.Default) { host.stopAll() }
        delay(300)
        assertFalse("stopAll returned while a start was in flight", stopping.isCompleted)
        go.countDown()
        withTimeout(30_000) { stopping.join() }
        val process = withTimeout(30_000) { starting.await() }.also { started += it }
        assertFalse("a process started before stopAll is alive after it", process.isAlive)
    }

    @Test(timeout = 60_000)
    fun `a start cancelled from another dispatcher leaves nothing running`() = runBlocking {
        install()
        val host = host()
        val file = File(temp.root, "tree.txt")
        val entered = CountDownLatch(1)
        val go = CountDownLatch(1)
        program = {
            entered.countDown()
            go.await(30, TimeUnit.SECONDS)
            FakeChild.command("tree", file.path)
        }
        val before = ProcessHandle.current().descendants().map { it.pid() }.toList().toSet()
        val start = launch(Dispatchers.Default) { host.start(emptyList(), temp.root, emptyMap()) }
        withContext(Dispatchers.IO) { assertTrue(entered.await(30, TimeUnit.SECONDS)) }
        start.cancel()
        go.countDown()
        withTimeout(30_000) { start.join() }
        assertTrue(start.isCancelled)
        // The process was started all the same: it must be ended, not lost. It may end before it could write its
        // pids, so look at what this JVM started since.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        fun fresh() = ProcessHandle.current().descendants().filter { it.pid() !in before && it.isAlive }.map { it.pid() }.toList()
        while (fresh().isNotEmpty() && System.nanoTime() < deadline) delay(50)
        assertEquals(emptyList<Long>(), fresh())
    }

    /** A chat's process as the Claude engine gets it from `ClaudeComputer.startChat`: a `cmd` parent with a `ping` child. */
    private suspend fun pingChat(host: DesktopClaudeHost): Process {
        program = { PingTree.command() }
        val cwd = File(temp.root, "project שלום").apply { mkdirs() }
        return host.startChat("chat-1", cwd.path, mapOf("mcp.json" to "{}"), emptyMap()) { emptyList() }.also { started += it }
    }

    @Test(timeout = 60_000)
    fun `a chat process the engine kills itself takes its children with it`() = runBlocking {
        assumeTrue(EngineProcesses.isWindows)
        install()
        val process = pingChat(host())
        val ping = PingTree.child(process)
        // As `endIfLevelStale` and `Chat.kill` do: destroyForcibly on the Process, no host call.
        process.destroyForcibly()
        PingTree.assertEnds(ping)
    }

    @Test(timeout = 60_000)
    fun `a chat process that ends some other way takes its children with it`() = runBlocking {
        assumeTrue(EngineProcesses.isWindows)
        install()
        val process = pingChat(host())
        val ping = PingTree.child(process)
        // Only the parent is ended, from outside the Process object: the job must still end the child.
        ProcessHandle.of(process.pid()).ifPresent { it.destroyForcibly() }
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        PingTree.assertEnds(ping)
    }

    @Test
    fun `homeDirectory is Mike's scratch folder`() {
        assertEquals(paths.claudeScratch, host().homeDirectory)
    }

    @Test(timeout = 60_000)
    fun `the real command line`() {
        val executable = File("claude.exe")
        assertEquals(listOf(executable.path, "-p", "x y"), DesktopClaudeHost.claudeCommand(executable, listOf("-p", "x y")))
    }
}
