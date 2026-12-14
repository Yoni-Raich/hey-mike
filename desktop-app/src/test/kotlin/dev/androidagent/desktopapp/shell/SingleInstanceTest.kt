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

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class SingleInstanceTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var folder: File
    private val children = mutableListOf<Process>()
    private val opened = mutableListOf<SingleInstance>()

    @Before fun setUp() {
        folder = File(tmp.root, "מופע עם רווח")
    }

    @After fun tearDown() {
        opened.forEach { it.close() }
        for (child in children) {
            runCatching { child.outputStream.close() }
            if (!child.waitFor(5, TimeUnit.SECONDS)) child.destroyForcibly().waitFor(5, TimeUnit.SECONDS)
        }
    }

    private fun instance(allowForeground: (Long) -> Unit = {}) = SingleInstance(folder, allowForeground).also { opened += it }

    /** A child JVM that claims [folder]; its standard output, line by line. */
    private inner class Child {
        val process: Process
        val lines = LinkedBlockingQueue<String>()
        private val seen: MutableList<String> = Collections.synchronizedList(mutableListOf())

        init {
            val java = File(File(System.getProperty("java.home"), "bin"), if (isWindows) "java.exe" else "java")
            val builder = ProcessBuilder(
                java.path, "-cp", System.getProperty("java.class.path"),
                "dev.androidagent.desktopapp.shell.HoldInstanceKt", folder.path,
            )
            builder.environment()[HOLD_FOLDER_ENV] = folder.path
            builder.redirectError(File(tmp.root, "child-${children.size}.err"))
            process = builder.start()
            children += process
            Thread {
                process.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                    seen += line.trim()
                    lines.put(line.trim())
                }
            }.apply { isDaemon = true; start() }
        }

        /** Waits, at most 10 s, for the next line, and checks it. */
        fun expect(line: String) {
            val next = lines.poll(10, TimeUnit.SECONDS)
            assertEquals("the child's next line", line, next)
        }

        fun printed(): List<String> = synchronized(seen) { seen.toList() }
    }

    private fun startHolder(): Child = Child().apply { expect("held") }

    @Test
    fun `a second process sees the first and asks it to show`() {
        val child = startHolder()
        val here = instance()
        assertFalse(here.claim { error("not the first") })
        assertTrue(here.askToShow())
        child.expect("shown")
    }

    @Test
    fun `the right to come to the front is given to the first process's pid`() {
        val child = startHolder()
        val pids: MutableList<Long> = Collections.synchronizedList(mutableListOf())
        val here = instance { pids += it }
        assertFalse(here.claim {})
        assertTrue(here.askToShow())
        child.expect("shown")
        assertTrue(pids.isNotEmpty())
        assertEquals(setOf(child.process.pid()), pids.toSet())
    }

    @Test
    fun `a wrong token is ignored and the next right one still works`() {
        val child = startHolder()
        val port = Regex(""""port"\s*:\s*(\d+)""").find(File(folder, "instance.json").readText())!!.groupValues[1].toInt()
        Socket().use { socket ->
            socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), 5_000)
            socket.soTimeout = 10_000
            socket.getOutputStream().apply { write("show ${"0".repeat(64)}\n".toByteArray(Charsets.US_ASCII)); flush() }
            assertEquals("the connection closes without an answer", -1, socket.getInputStream().read())
        }
        assertTrue(instance().askToShow())
        child.expect("shown")
        assertEquals(listOf("held", "shown"), child.printed())
    }

    @Test
    fun `a first process killed hard leaves the lock free`() {
        val child = startHolder()
        child.process.destroyForcibly()
        assertTrue(child.process.waitFor(10, TimeUnit.SECONDS))
        val here = instance()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2)
        var claimed = here.claim {}
        while (!claimed && System.nanoTime() < deadline) {
            Thread.sleep(20)
            claimed = here.claim {}
        }
        assertTrue("claimed within 2 s of the kill", claimed)
    }

    @Test
    fun `a stale instance json with a dead port gives false within the timeout`() {
        folder.mkdirs()
        val deadPort = ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { it.localPort }
        File(folder, "instance.json").writeText("""{"pid":${ProcessHandle.current().pid()},"port":$deadPort,"token":"${"ab".repeat(32)}"}""")
        val start = System.nanoTime()
        assertFalse(instance().askToShow(timeoutMillis = 500))
        val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
        assertTrue("took $elapsed ms", elapsed < 3_000)
    }

    @Test
    fun `close removes instance json and frees the lock`() {
        val first = instance()
        assertTrue(first.claim {})
        val json = File(folder, "instance.json")
        assertTrue(json.isFile)
        val text = json.readText()
        assertTrue(Regex("""^\{"pid":\d+,"port":\d+,"token":"[0-9a-f]{64}"}$""").matches(text))
        assertTrue(text.contains("\"pid\":${ProcessHandle.current().pid()},"))
        first.close()
        first.close()
        assertFalse(json.exists())
        val second = instance()
        assertTrue(second.claim {})
        second.close()
        assertNull(folder.listFiles { f -> f.name.endsWith(".tmp") }?.firstOrNull())
    }

    @Test
    fun `two objects in one JVM, the second claim is false`() {
        // onShow runs on the listener's thread after "ok" is written, so it is awaited, not read at once.
        val shown = CountDownLatch(1)
        val first = instance()
        assertTrue(first.claim { shown.countDown() })
        val second = instance()
        assertFalse(second.claim {})
        assertTrue(second.askToShow())
        assertTrue(shown.await(10, TimeUnit.SECONDS))
    }

    private companion object {
        val isWindows = System.getProperty("os.name").startsWith("Windows")
    }
}
