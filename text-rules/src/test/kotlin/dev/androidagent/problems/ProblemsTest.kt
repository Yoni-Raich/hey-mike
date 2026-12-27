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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProblemsTest {
    /** Texts the engines, the network and the store really give, with the kind the user must be told. */
    private val samples = listOf(
        ProblemKind.LIMIT to "You've hit your usage limit. Try again at 18:00.",
        ProblemKind.LIMIT to "Claude AI usage limit reached|1766700000",
        ProblemKind.LIMIT to "unexpected status 429 Too Many Requests",
        ProblemKind.SIGN_IN to "Your access token could not be refreshed because your refresh token was already used. Please log out and sign in again.",
        ProblemKind.SIGN_IN to "Invalid API key · Please run /login",
        ProblemKind.SIGN_IN to "unexpected status 401 Unauthorized: Missing bearer",
        ProblemKind.MODEL to """{"type":"error","status":400,"error":{"type":"invalid_request_error","message":"The 'gpt-9' model is not supported when using Codex with a ChatGPT account."}}""",
        ProblemKind.NETWORK to "stream disconnected before completion: error sending request for url (https://chatgpt.com/backend-api/codex/responses)",
        ProblemKind.NETWORK to "java.net.UnknownHostException: Unable to resolve host \"chatgpt.com\"",
        ProblemKind.NETWORK to "Reconnecting... timed out",
        ProblemKind.STORAGE to "android.database.sqlite.SQLiteFullException: database or disk is full (code 13 SQLITE_FULL)",
        ProblemKind.STORAGE to "write failed: ENOSPC (No space left on device)",
        ProblemKind.ENGINE_MISSING to "Claude Code is not installed on this computer",
        ProblemKind.ENGINE to "Codex app-server exited with code 137",
        ProblemKind.RUN to "Something unusual happened",
    )

    @Test
    fun `each failure text gets its kind`() {
        for ((kind, raw) in samples) assertEquals(raw, kind, Problems.kindOf(raw))
    }

    @Test
    fun `ordinary words decide nothing`() {
        for (raw in listOf("The limit of the array was wrong", "Could not read the file", "The disk image is old", "The sign on the door"))
            assertEquals(raw, ProblemKind.RUN, Problems.kindOf(raw))
    }

    @Test
    fun `every kind says what failed, what Mike did and what to do, with and without an engine`() {
        for (kind in ProblemKind.entries) for (engine in listOf(null, "Codex", "")) {
            val p = Problems.of(kind, engine)
            for (text in listOf(p.title, p.done, p.next)) {
                assertTrue("$kind: $text", text.length in 8..160)
                assertFalse("$kind: $text", text.contains("null") || text.contains("  "))
            }
            assertTrue("$kind", p.done.endsWith(".") && p.next.endsWith(".") && !p.title.endsWith("."))
        }
    }

    @Test
    fun `no headline or sentence shows JSON, a stack trace or a class name`() {
        val raws = samples.map { it.second } + listOf(
            """{"error":{"code":"x","data":[1,2]}}""",
            "java.lang.IllegalStateException: bad\n\tat dev.androidagent.core.X.run(X.kt:12)",
            "at dev.androidagent.core.X.run(X.kt:12)", "", "-32603",
        )
        for (raw in raws) for (kind in ProblemKind.entries) {
            val p = Problems.ofRun(raw, "Codex", kind)
            for (text in listOfNotNull(p.title, p.done, p.next, p.said)) {
                assertFalse("$raw -> $text", text.contains('{') || text.contains("(X.kt") || text.contains("Exception"))
            }
        }
    }

    @Test
    fun `the engine's own sentence is taken out of its JSON`() {
        val p = Problems.ofRun(samples.first { it.first == ProblemKind.MODEL }.second, "Codex")
        assertEquals("Codex does not accept this model", p.title)
        assertEquals("The 'gpt-9' model is not supported when using Codex with a ChatGPT account.", p.said)
        assertEquals("The \"x\" tool failed", Problems.sentenceIn("""{"message":"The \"x\" tool failed"}"""))
        assertEquals("The \"x\" tool failed", Problems.sentenceIn("""{"e":"{\"message\":\"The \\\"x\\\" tool failed\"}"}"""))
        assertNull(Problems.sentenceIn("""{"a":1}"""))
        assertNotNull(Problems.sentenceIn("word ".repeat(100))?.takeIf { it.length <= 201 && it.endsWith("…") })
    }

    @Test
    fun `how a process ended stands only under Details`() {
        for (raw in listOf("Codex app-server exited code=137", "Codex app-server exited with code 137", "claude exited with status 1", "killed by SIGSYS")) {
            val p = Problems.ofRun(raw, "Codex", ProblemKind.ENGINE)
            assertNull(raw, p.said)
            assertEquals(raw, p.detail)
        }
        assertNotNull(Problems.sentenceIn("The exit of the tunnel is closed"))
    }

    @Test
    fun `the detail keeps the raw text without its secrets`() {
        val p = Problems.ofRun("boom Authorization: Bearer abcdef123456 at step 4", "Claude")
        assertTrue(p.detail, p.detail.contains("boom") && p.detail.contains("step 4"))
        assertFalse(p.detail, p.detail.contains("abcdef123456"))
        assertFalse(p.said.orEmpty(), p.said.orEmpty().contains("abcdef123456"))
    }

    @Test
    fun `an unconfirmed step is said, not hidden`() {
        assertTrue(Problems.ofRun("connection lost", "Codex", uncertain = true).done.contains("may have happened"))
        assertFalse(Problems.ofRun("connection lost", "Codex").done.contains("may have happened"))
        // Sending again may do the unconfirmed step twice, so checking comes first.
        assertTrue(Problems.ofRun("", "Codex", uncertain = true).next.startsWith("Check what was done."))
        assertTrue(Problems.ofRun("", "Codex").next.startsWith("Send the message again."))
    }

    @Test(timeout = 5_000)
    fun `a very long text is read in time`() {
        Problems.ofRun("\\\"message\\\":\\\"" + "\\\"a ".repeat(50_000), "Codex")
        Problems.ofRun("model ".repeat(50_000), "Codex")
        Problems.ofRun("claude ".repeat(50_000), "Codex")
    }
}
