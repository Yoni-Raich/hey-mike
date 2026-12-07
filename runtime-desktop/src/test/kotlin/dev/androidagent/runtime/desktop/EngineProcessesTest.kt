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

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EngineProcessesTest {
    @get:Rule val temp = TemporaryFolder()

    /** Everything a test started; [cleanUp] ends it even when the test failed. */
    private val started = mutableListOf<Process>()
    private val pids = mutableListOf<Long>()

    @After
    fun cleanUp() {
        for (process in started) runCatching { process.destroyForcibly() }
        for (pid in pids) ProcessHandle.of(pid).ifPresent { runCatching { it.destroyForcibly() } }
        for (process in started) runCatching { process.waitFor(5, TimeUnit.SECONDS) }
    }

    private val env: Map<String, String> = System.getenv()

    private fun start(vararg args: String, directory: File = temp.root, environment: Map<String, String> = env): Process =
        EngineProcesses.start(FakeChild.command(*args), directory, environment).also { started += it }

    /** Waits for the two pids a `tree` child writes, and remembers them for [cleanUp]. */
    private fun treePids(file: File): List<Long> {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (System.nanoTime() < deadline) {
            if (file.isFile) {
                val read = file.readLines().filter { it.isNotBlank() }.map { it.trim().toLong() }
                if (read.size == 2) return read.also { pids += it }
            }
            Thread.sleep(50)
        }
        throw AssertionError("No pids in $file")
    }

    private fun waitForFile(file: File): String {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (System.nanoTime() < deadline) {
            if (file.isFile) return file.readText(Charsets.UTF_8)
            Thread.sleep(50)
        }
        throw AssertionError("No file $file")
    }

    private fun alive(pid: Long): Boolean = ProcessHandle.of(pid).map { it.isAlive }.orElse(false)

    private fun assertAllGone(pids: List<Long>) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (System.nanoTime() < deadline && pids.any(::alive)) Thread.sleep(50)
        assertEquals("still alive", emptyList<Long>(), pids.filter(::alive))
    }

    @Test(timeout = 60_000)
    fun `a child talks over its pipes`() {
        val child = start("echo")
        child.outputStream.write("hello\n".toByteArray())
        child.outputStream.flush()
        assertEquals("hello", child.inputStream.bufferedReader().readLine())
        child.outputStream.close()
        assertTrue(child.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, child.exitValue())
        assertFalse(child.isAlive)
    }

    @Test(timeout = 60_000)
    fun `arguments arrive exactly`() {
        val arguments = listOf("a b", "שלום עולם", "quote\"inside", "back\\slash\\", "", "%PATH%", "a&b|c")
        val out = File(temp.root, "args.txt")
        val child = start("args", out.path, *arguments.toTypedArray())
        assertTrue(child.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, child.exitValue())
        assertEquals(arguments, out.readText(Charsets.UTF_8).split("\n").dropLast(1))
    }

    @Test(timeout = 60_000)
    fun `the working folder may have spaces and Hebrew letters`() {
        val folder = File(temp.root, "תיקייה עם רווח").apply { mkdirs() }
        val child = start("args", "relative.txt", "שלום", directory = folder)
        assertTrue(child.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, child.exitValue())
        assertEquals("שלום\n", File(folder, "relative.txt").readText(Charsets.UTF_8))
    }

    @Test(timeout = 60_000)
    fun `the environment is exactly the one given`() {
        val given = if (EngineProcesses.isWindows) {
            mapOf("MIKE_ONE" to "1", "SystemRoot" to System.getenv("SystemRoot"))
        } else {
            mapOf("MIKE_ONE" to "1", "PATH" to System.getenv("PATH"))
        }
        val own = listOf("JAVA_HOME", "USERNAME", "USER").filter { System.getenv(it) != null }
        assumeTrue("the test JVM has none of the names to check", own.isNotEmpty())
        val out = File(temp.root, "env.txt")
        val child = start("env", out.path, environment = given)
        val lines = waitForFile(out).lines()
        child.outputStream.close()
        assertTrue(child.waitFor(30, TimeUnit.SECONDS))
        assertTrue(lines.toString(), "MIKE_ONE=1" in lines)
        val names = lines.map { it.substringBefore('=').uppercase() }.toSet()
        for (name in own) assertFalse("$name reached the child", name.uppercase() in names)
    }

    @Test(timeout = 60_000)
    fun `two names differing only in case are refused`() {
        assertThrows(IllegalArgumentException::class.java) {
            start("exit", "0", environment = mapOf("Path" to "a", "PATH" to "b"))
        }
    }

    @Test(timeout = 60_000)
    fun `destroy ends the tree`() {
        val out = File(temp.root, "tree.txt")
        val root = start("tree", out.path)
        val pids = treePids(out)
        root.destroy()
        assertAllGone(pids)
    }

    @Test(timeout = 60_000)
    fun `destroyForcibly ends the tree`() {
        val out = File(temp.root, "tree.txt")
        val root = start("tree", out.path)
        val pids = treePids(out)
        root.destroyForcibly()
        assertAllGone(pids)
    }

    @Test(timeout = 60_000)
    fun `a root that exits leaves nothing behind`() {
        val out = File(temp.root, "tree.txt")
        val root = start("tree", out.path)
        val pids = treePids(out)
        root.outputStream.close()
        assertTrue(root.waitFor(30, TimeUnit.SECONDS))
        assertAllGone(pids)
    }

    @Test(timeout = 90_000)
    fun `stop ends several trees and never throws`() {
        val files = (1..3).map { File(temp.root, "tree$it.txt") }
        val roots = files.map { start("tree", it.path) }
        val all = files.flatMap(::treePids)
        roots[0].outputStream.close()
        assertTrue(roots[0].waitFor(30, TimeUnit.SECONDS))
        EngineProcesses.stop(roots)
        assertAllGone(all)
        roots.forEach { assertFalse(it.isAlive) }
        EngineProcesses.stop(roots)
        EngineProcesses.stop(emptyList())
    }

    @Test(timeout = 60_000)
    fun `when the parent is killed the tree dies`() {
        assumeTrue(EngineProcesses.isWindows)
        val out = File(temp.root, "tree.txt")
        val parent = ProcessBuilder(FakeChild.command(FakeParent::class.java, "hold", out.path))
            .directory(temp.root)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        started += parent
        val pids = treePids(out)
        parent.destroyForcibly()
        assertAllGone(pids)
    }

    @Test(timeout = 60_000)
    fun `no console window appears`() {
        assumeTrue(EngineProcesses.isWindows)
        val out = File(temp.root, "window.txt")
        val parent = ProcessBuilder(FakeChild.command(FakeParent::class.java, "window", out.path, windowless = true))
            .directory(temp.root)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
        started += parent
        assertTrue(parent.waitFor(30, TimeUnit.SECONDS))
        assertEquals(0, parent.exitValue())
        assertEquals("false", out.readText())
    }

    @Test(timeout = 60_000)
    fun `a missing program is an IOException`() {
        val missing = File(temp.root, "no-such-program.exe").path
        val error = assertThrows(IOException::class.java) {
            EngineProcesses.start(listOf(missing, "x"), temp.root, env)
        }
        assertTrue(error.message, error.message.orEmpty().contains("no-such-program"))
    }
}
