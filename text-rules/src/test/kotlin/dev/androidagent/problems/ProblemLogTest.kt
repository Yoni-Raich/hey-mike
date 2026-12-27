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

package dev.androidagent.problems

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.ZoneOffset

class ProblemLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private var now = 1_766_700_000_000L
    private val folder get() = File(tmp.root, "problems")
    private fun log() = ProblemLog(folder, "1.0.0 (1311)", { now })

    private val chatText = "CANARY-CHAT the doctor said on Tuesday"
    private val secret = "sk-ant-api03-CANARYSECRETCANARYSECRET"

    @Test
    fun `a report holds no chat text, no secret and no message`() {
        val log = log()
        log.recordError(ProblemKind.BACKGROUND, "AgentGraph", IllegalStateException("Could not send \"$chatText\"", RuntimeException("key $secret $chatText")))
        log.record(ProblemKind.RUN, "run", "Codex", detail = "The prompt was: $chatText, Authorization: Bearer $secret")
        CrashRecorder(log, null).uncaughtException(Thread.currentThread(), Error(chatText))
        val report = log.report(listOf("Mike 1.0.0", "token=$secret"), ZoneOffset.UTC)
        assertFalse(report, report.contains("CANARY"))
        assertTrue(report, report.contains("java.lang.IllegalStateException") && report.contains("caused by java.lang.RuntimeException"))
        assertTrue(report, report.contains("ProblemLogTest") && report.contains("CRASH") && report.contains("Codex"))
        // The raw text stays on the device, for the user's own eyes, and never with a secret in it.
        val stored = folder.listFiles()!!.joinToString { it.readText() }
        assertTrue(stored.contains(chatText))
        assertFalse(stored, stored.contains("CANARYSECRET"))
    }

    @Test
    fun `entries come back newest first after a restart`() {
        val log = log()
        log.record(ProblemKind.SYNC, "sync", facts = listOf("status=503"), detail = "line one\n\nline two = x")
        now += 60_000
        log.record(ProblemKind.NETWORK, "run", "Claude")
        val back = log().entries()
        assertEquals(listOf(ProblemKind.NETWORK, ProblemKind.SYNC), back.map { it.kind })
        assertEquals(listOf("status=503"), back[1].facts)
        assertEquals("line one\n\nline two = x", back[1].detail)
        assertEquals("Mike lost the connection to Claude", back[0].problem.title)
        assertEquals(log.entries(), back)
    }

    @Test
    fun `the same problem in a row is one entry with a count`() {
        val log = log()
        repeat(5) { log.record(ProblemKind.SYNC, "sync", detail = "offline"); now += 30_000 }
        assertEquals(listOf(5), log.entries().map { it.times })
        now += 3_600_000
        log.record(ProblemKind.SYNC, "sync", detail = "offline")
        assertEquals(listOf(1, 5), log.entries().map { it.times })
    }

    @Test
    fun `the log stays small`() {
        val log = log()
        repeat(ProblemLog.KEPT + 15) {
            log.record(ProblemKind.RUN, "run $it", facts = List(1_000) { "x".repeat(100) }, detail = "d".repeat(100_000))
            now += 1_000
        }
        val files = folder.listFiles()!!
        assertEquals(ProblemLog.KEPT, files.size)
        assertTrue(files.all { it.length() < 16_000 })
        assertEquals("run ${ProblemLog.KEPT + 14}", log.entries().first().source)
    }

    @Test
    fun `a disk that takes nothing keeps the entry in memory, and a damaged file is passed over`() {
        folder.parentFile!!.mkdirs()
        folder.writeText("a file where the folder should be")
        val log = log()
        log.record(ProblemKind.STORAGE, "chat", detail = "disk is full")
        assertEquals(listOf(ProblemKind.STORAGE), log.entries().map { it.kind })
        folder.delete(); folder.mkdirs()
        File(folder, "problem-1-0.txt").writeText("not mine")
        File(folder, "problem-2-0.txt").writeBytes(ByteArray(100_000))
        assertEquals(1, log.entries().size)
    }

    @Test
    fun `a crash is kept and still ends the app, also when keeping it fails`() {
        val reached = mutableListOf<Throwable>()
        val next = Thread.UncaughtExceptionHandler { _, e -> reached += e }
        val log = log()
        val first = IllegalArgumentException("one")
        CrashRecorder(log, next).uncaughtException(Thread("OkHttp https://my-computer.local/x"), first)
        assertSame(first, reached.single())
        assertEquals("thread OkHttp", log.entries().single().source)
        // An error that breaks while it is read.
        val broken = object : RuntimeException() {
            override val message: String get() = throw IllegalStateException("no message")
            override val cause: Throwable get() = throw OutOfMemoryError("no memory")
        }
        now += 1_000
        CrashRecorder(log, next).uncaughtException(Thread.currentThread(), broken)
        assertSame(broken, reached.last())
        assertEquals(2, log.entries().size)
        // A cause that points back at itself ends.
        val loop = RuntimeException("a"); val b = RuntimeException("b", loop); loop.initCause(b)
        now += 1_000
        log.recordError(ProblemKind.BACKGROUND, "loop", loop)
        assertEquals(3, log.entries().size)
    }
}
