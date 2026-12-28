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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.zip.ZipFile

class DiagnosticsBundleTest {
    @get:Rule val tmp = TemporaryFolder()
    private val home = "C:\\Users\\Dana Levi"
    private val clock = { Instant.parse("2026-12-09T10:11:12Z").toEpochMilli() }
    private val zone = ZoneId.of("Asia/Jerusalem")

    private fun folders(): Pair<File, File> {
        val root = File(tmp.root, "שורש עם רווח")
        return File(root, "logs") to File(root, "diagnostics")
    }

    private fun entries(zip: File): Map<String, String> = ZipFile(zip).use { z ->
        z.entries().toList().associate { it.name to z.getInputStream(it).readBytes().toString(Charsets.UTF_8) }
    }

    @Test
    fun `the zip holds logs_mike-0_log, logs_mike-1_log and about_txt, nothing else`() {
        val (logs, out) = folders()
        logs.mkdirs()
        File(logs, "mike-0.log").writeText("zero\n")
        File(logs, "mike-1.log").writeText("one\n")
        File(logs, "mike-0.log.lck").writeText("")
        File(logs, "other.txt").writeText("not mine")
        val zip = DiagnosticsBundle(logs, out, home, { listOf("Mike 1.0", "Windows 11") }, clock, zone).write()
        val e = entries(zip)
        assertEquals(setOf("logs/mike-0.log", "logs/mike-1.log", "about.txt"), e.keys)
        assertEquals("zero\n", e["logs/mike-0.log"])
        assertTrue(e["about.txt"]!!.contains("Mike 1.0") && e["about.txt"]!!.contains("Windows 11"))
    }

    @Test
    fun `no entry holds a token or the profile path`() {
        val (logs, out) = folders()
        logs.mkdirs()
        File(logs, "mike-0.log").writeText(
            "opened c:/users/dana levi/project\nAuthorization: Bearer SECRET-1\n" +
                "ANTHROPIC_API_KEY=SECRET-2\nC:\\USERS\\DANA LEVI\\.codex\\auth.json\n", Charsets.UTF_8,
        )
        val about = { listOf("root C:\\Users\\Dana Levi\\AppData\\Local\\HeyMike", "token=SECRET-3") }
        val e = entries(DiagnosticsBundle(logs, out, home, about, clock, zone).write())
        for ((name, body) in e) {
            assertFalse("$name: $body", body.contains("SECRET"))
            assertFalse("$name: $body", body.lowercase().contains("dana levi"))
            assertFalse("$name: $body", body.contains("auth.json"))
        }
        assertTrue(e["logs/mike-0.log"]!!.contains("opened ~/project"))
    }

    @Test
    fun `no words of a chat reach the zip, by any way they get into the log`() {
        val (logs, out) = folders()
        val canary = "פגישה עם דנה canary-7"
        try {
            MikeLog.install(logs)
            MikeLog.logger("mike.start").info("The node is ready: 3 chats")
            MikeLog.logger("mike.session").log(
                java.util.logging.Level.SEVERE, "Uncaught error on thread worker",
                IllegalStateException("cannot parse {\"text\":\"$canary\"}\n$canary on a second line", java.io.IOException("a: $canary")),
            )
            println("a library prints $canary")
            System.err.println("dev.lib.Client: $canary")
            java.util.logging.Logger.getLogger("some.library").warning("sent $canary\nand $canary")
            MikeLog.flush()
        } finally {
            MikeLog.uninstall()
        }
        assertTrue("the log on this computer keeps it", File(logs, "mike-0.log").readText().contains("canary-7"))
        val e = entries(DiagnosticsBundle(logs, out, home, { listOf("Mike 1.0") }, clock, zone, { "a crash in Shell.kt:12" }).write())
        for ((name, body) in e) assertFalse("$name: $body", body.contains("canary") || body.contains("דנה"))
        val log = e["logs/mike-0.log"]!!
        assertTrue(log, log.contains("INFO mike.start: The node is ready: 3 chats"))
        assertTrue(log, log.contains("java.lang.IllegalStateException\n"))
        assertTrue(log, log.contains("Caused by: java.io.IOException\n"))
        assertTrue(log, log.contains("\tat org.junit.runners.ParentRunner.run(ParentRunner.java:"))
        assertTrue(log, log.contains("WARNING some.library: <left out>"))
        assertEquals("a crash in Shell.kt:12", e["problems.txt"])
    }

    @Test
    fun `the file name carries the local time`() {
        val (logs, out) = folders()
        val zip = DiagnosticsBundle(logs, out, home, { emptyList() }, clock, zone).write()
        assertEquals("mike-diagnostics-20261209-121112.zip", zip.name)
        assertEquals(out.absoluteFile, zip.parentFile.absoluteFile)
        assertEquals(listOf(zip.name), out.list()!!.toList())
    }

    @Test
    fun `a missing logs folder gives a zip with about_txt only`() {
        val (logs, out) = folders()
        val zip = DiagnosticsBundle(logs, out, home, { listOf("about") }, clock, zone).write()
        assertEquals(setOf("about.txt"), entries(zip).keys)
    }
}
