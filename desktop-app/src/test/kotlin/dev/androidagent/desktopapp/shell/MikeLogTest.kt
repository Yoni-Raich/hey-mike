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
import java.util.logging.FileHandler
import java.util.logging.Level
import java.util.logging.Logger

class MikeLogTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var logs: File

    @Before fun setUp() { logs = File(tmp.root, "יומן עם רווח") }
    @After fun tearDown() { MikeLog.uninstall() }

    private fun text(name: String = "mike-0.log"): String {
        MikeLog.flush()
        return File(logs, name).readText(Charsets.UTF_8)
    }

    @Test
    fun `a record reaches mike-0_log in UTF-8 with Hebrew intact`() {
        MikeLog.install(logs)
        MikeLog.logger("mike.test").info("שלום עולם")
        val line = text().lines().first { it.contains("mike.test") }
        assertTrue(line, Regex("""^\d{4}-\d\d-\d\dT\S+Z INFO mike\.test: שלום עולם$""").matches(line))
    }

    @Test
    fun `a token logged through a logger is not in the file`() {
        MikeLog.install(logs)
        MikeLog.logger("mike.test").info("signed in with Authorization: Bearer tok-SECRET-1 and ?code=SECRET-2")
        val t = text()
        assertFalse(t.contains("SECRET"))
        assertTrue(t.contains("<redacted>"))
    }

    @Test
    fun `an exception's message is redacted and its stack is there`() {
        MikeLog.install(logs)
        MikeLog.logger("mike.test").log(Level.SEVERE, "failed", IllegalStateException("refreshToken=SECRET-3 rejected"))
        val t = text()
        assertFalse(t.contains("SECRET-3"))
        assertTrue(t.contains("java.lang.IllegalStateException: refreshToken=<redacted> rejected"))
        assertTrue(t.contains("\tat dev.androidagent.desktopapp.shell.MikeLogTest"))
    }

    @Test
    fun `System_err_println of a key is redacted in the file`() {
        MikeLog.install(logs)
        System.err.println("key sk-ant-api03-SECRETSECRETSECRET4")
        System.out.println("plain out line")
        val t = text()
        assertFalse(t.contains("SECRETSECRET"))
        assertTrue(t.contains(" stderr: key sk-ant-<redacted>"))
        assertTrue(t.contains(" stdout: plain out line"))
    }

    @Test
    fun `a secret printed in pieces on one line is still redacted`() {
        MikeLog.install(logs)
        System.err.print("Authorization: Bearer ")
        System.err.flush()
        System.err.print("SECRET-")
        System.err.flush()
        System.err.println("PIECES")
        val t = text()
        assertFalse(t.contains("SECRET"))
        assertFalse(t.contains("PIECES"))
    }

    @Test
    fun `a secret in a logger name is redacted`() {
        MikeLog.install(logs)
        MikeLog.logger("cb?token=SECRET-5").info("hello")
        assertFalse(text().contains("SECRET-5"))
    }

    @Test
    fun `a record the redactor cannot read is written as unredactable`() {
        MikeLog.install(logs)
        val bad = object : RuntimeException() {
            override val message: String get() = throw IllegalStateException("no")
        }
        MikeLog.logger("cb?token=SECRET-6").log(Level.WARNING, "x", bad)
        val t = text()
        assertTrue(t, t.contains(" WARNING <unredactable record>"))
        assertFalse(t.contains("SECRET-6"))
    }

    @Test
    fun `2 MB is rolled to mike-1_log and at most five files exist`() {
        MikeLog.install(logs)
        val log = MikeLog.logger("mike.test")
        val chunk = "x".repeat(200_000)
        repeat(70) { log.info(chunk) }
        MikeLog.flush()
        assertTrue(File(logs, "mike-1.log").isFile)
        val files = logs.listFiles()!!.filter { it.name.startsWith("mike-") && it.name.endsWith(".log") }
        assertTrue(files.map { it.name }.toString(), files.size <= 5)
        assertFalse(File(logs, "mike-5.log").exists())
        assertTrue(files.all { it.length() <= 2_000_000 + 300_000 })
    }

    @Test
    fun `install twice keeps one handler`() {
        MikeLog.install(logs)
        MikeLog.install(logs)
        assertEquals(1, Logger.getLogger("").handlers.count { it is FileHandler })
    }

    @Test
    fun `a second install with another folder moves the log there`() {
        val other = File(tmp.root, "100% אחר")
        MikeLog.install(logs)
        MikeLog.install(other)
        MikeLog.logger("mike.test").info("moved")
        MikeLog.flush()
        assertEquals(1, Logger.getLogger("").handlers.count { it is FileHandler })
        assertTrue(File(other, "mike-0.log").readText(Charsets.UTF_8).contains("moved"))
        assertFalse(File(logs, "mike-0.log").readText(Charsets.UTF_8).contains("moved"))
    }

    @Test
    fun `uninstall restores the streams`() {
        val out = System.out
        val err = System.err
        MikeLog.install(logs)
        assertTrue(System.out !== out)
        MikeLog.uninstall()
        assertTrue(System.out === out && System.err === err)
        assertEquals(0, Logger.getLogger("").handlers.count { it is FileHandler })
    }
}
