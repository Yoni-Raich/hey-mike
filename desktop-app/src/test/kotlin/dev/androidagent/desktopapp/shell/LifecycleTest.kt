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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LifecycleTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var logs: File
    private val events: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val notices: MutableList<Throwable> = Collections.synchronizedList(mutableListOf())

    @Before fun setUp() {
        logs = File(tmp.root, "יומן עם רווח")
        MikeLog.install(logs)
    }

    @After fun tearDown() { MikeLog.uninstall() }

    private fun lifecycle(cap: Long = 5_000) = Lifecycle(
        capMillis = cap,
        exit = { events += "exit $it" },
        halt = { events += "halt $it" },
        crashNotice = { events += "notice"; notices += it },
    )

    private fun logText(): String {
        MikeLog.flush()
        return File(logs, "mike-0.log").readText(Charsets.UTF_8)
    }

    /** Polls a condition with a 10 s deadline (the constraint's limit for real threads). */
    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            check(System.nanoTime() < deadline) { "timed out waiting for $what" }
            Thread.onSpinWait()
        }
    }

    @Test
    fun `steps run in reverse order, once, then exit(0)`() {
        val l = lifecycle()
        for (name in listOf("a", "b", "c")) l.onStop(name) { events += name }
        assertFalse(l.stopping)
        l.stop(0)
        assertTrue(l.stopping)
        l.stop(0)
        assertEquals(listOf("c", "b", "a", "exit 0"), events.toList())
    }

    @Test
    fun `a step that throws does not stop the others`() {
        val l = lifecycle()
        l.onStop("a") { events += "a" }
        l.onStop("b") { throw IllegalStateException("step b broke") }
        l.onStop("c") { events += "c" }
        l.stop(0)
        assertEquals(listOf("c", "a", "exit 0"), events.toList())
        assertTrue(logText().contains("step b broke"))
    }

    @Test
    fun `a stop from two threads runs the steps once`() {
        val l = lifecycle()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        l.onStop("slow") { events += "slow"; entered.countDown(); release.await() }
        val a = Thread { l.stop(0) }.apply { start() }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        val b = Thread { l.stop(0) }.apply { start() }
        waitFor("the second stop to wait") { b.state == Thread.State.TIMED_WAITING }
        release.countDown()
        a.join(10_000)
        b.join(10_000)
        assertEquals(listOf("slow", "exit 0"), events.toList())
    }

    @Test
    fun `steps that hang past the cap end with halt(0), not exit`() {
        val l = lifecycle(cap = 20)
        val release = CountDownLatch(1)
        l.onStop("hangs") { release.await() }
        try {
            l.stop(0)
            assertEquals(listOf("halt 0"), events.toList())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun `fatal logs, runs the steps, shows the notice and exits 1`() {
        val l = lifecycle()
        l.onStop("a") { events += "a" }
        // Slow on purpose: the steps must still wait until the error is kept.
        l.onUncaught = { t, stops -> Thread.sleep(100); events += "kept ${t.javaClass.simpleName} $stops"; error("a broken problem log") }
        val error = IllegalStateException("the UI broke with Bearer SECRET-1")
        l.fatal(error)
        assertEquals(listOf("kept IllegalStateException true", "a", "notice", "exit 1"), events.toList())
        assertEquals(listOf<Throwable>(error), notices.toList())
        val log = logText()
        assertTrue(log.contains("java.lang.IllegalStateException: the UI broke with Bearer <redacted>"))
        assertTrue(log.contains("\tat dev.androidagent.desktopapp.shell.LifecycleTest"))
        assertFalse(log.contains("SECRET-1"))
    }

    @Test
    fun `a second fatal during the first only logs`() {
        val l = lifecycle()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        l.onStop("slow") { entered.countDown(); release.await() }
        val first = IllegalStateException("first")
        val a = Thread { l.fatal(first) }.apply { start() }
        assertTrue(entered.await(10, TimeUnit.SECONDS))
        l.fatal(IllegalArgumentException("second fatal"))
        assertEquals(emptyList<String>(), events.toList())
        release.countDown()
        a.join(10_000)
        assertEquals(listOf("notice", "exit 1"), events.toList())
        assertEquals(listOf<Throwable>(first), notices.toList())
        assertTrue(logText().contains("second fatal"))
    }

    @Test
    fun `an exception on a non-UI thread is logged and nothing stops`() {
        val l = lifecycle()
        l.onStop("a") { events += "a" }
        val kept = mutableListOf<Boolean>()
        l.onUncaught = { _, stops -> kept += stops }
        val before = Thread.getDefaultUncaughtExceptionHandler()
        l.install()
        try {
            val handler = Thread.getDefaultUncaughtExceptionHandler()!!
            handler.uncaughtException(Thread("worker ?token=SECRET-2"), IllegalStateException("background accessToken=SECRET-3"))
            assertFalse(l.stopping)
            assertEquals(listOf(false), kept)
            assertEquals(emptyList<String>(), events.toList())
            val log = logText()
            assertTrue(log.contains(" SEVERE "))
            assertTrue(log.contains("background accessToken=<redacted>"))
            assertFalse(log.contains("SECRET"))
        } finally {
            l.uninstall()
        }
        assertTrue(Thread.getDefaultUncaughtExceptionHandler() === before)
    }

    @Test
    fun `an exception on a UI thread is fatal`() {
        val l = lifecycle()
        l.install()
        try {
            Thread.getDefaultUncaughtExceptionHandler()!!
                .uncaughtException(Thread("AWT-EventQueue-0"), IllegalStateException("ui"))
            assertEquals(listOf("notice", "exit 1"), events.toList())
        } finally {
            l.uninstall()
        }
    }
}
