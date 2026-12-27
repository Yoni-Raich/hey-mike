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
import org.junit.Assert.assertTrue
import org.junit.Test

class RedactorTest {
    private val jwt = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyXzEyMzQ1In0.c2lnbmF0dXJlX29mX3RoZV90b2tlbg"
    private val sha256 = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08"
    private val nearMisses = listOf("a sentence with the word token in it", "sha256 $sha256")

    private fun assertGone(input: String, vararg secrets: String): String {
        val out = Redactor.redact(input)
        for (s in secrets) assertFalse("'$s' is still in: $out", out.contains(s))
        assertTrue("no marker in: $out", out.contains("<redacted>"))
        return out
    }

    private fun assertNearMissesStay() {
        for (n in nearMisses) assertEquals(n, Redactor.redact(n))
    }

    @Test
    fun `row 1 - an authorization header`() {
        val out = assertGone("Authorization: Bearer abcdef123456", "abcdef123456")
        assertEquals("Authorization: Bearer <redacted>", out)
        assertGone("""{"Authorization":"Bearer abcdef123456"}""", "abcdef123456")
        assertGone("""{\"Authorization\":\"Bearer abcdef123456\"}""", "abcdef123456")
        assertGone("bearer=qwerty98765", "qwerty98765")
        assertNearMissesStay()
    }

    @Test
    fun `row 2 - a JWT`() {
        assertGone("token is $jwt here", jwt.substring(10))
        assertNearMissesStay()
    }

    @Test
    fun `Google API keys`() {
        // Made up, and in two parts so that secret scanners do not report it.
        assertGone("key AIza" + "SyABCDEFGHIJKLMNOPQRSTUVWXYZ0123456 used", "ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        assertGone("key AQ.Ab8RABCDEFGHIJKLMNOPQRSTUVWXYZ0123456 used", "ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        assertNearMissesStay()
    }

    @Test
    fun `row 3 - OpenAI and Anthropic keys`() {
        assertGone("key sk-proj-ABCDEFGHIJKLMNOPQRST used", "ABCDEFGHIJKLMNOPQRST")
        assertGone("key sk-ant-api03-ABCDEFGHIJKLMNOPQRST used", "ABCDEFGHIJKLMNOPQRST")
        assertNearMissesStay()
    }

    @Test
    fun `row 4 - GitHub tokens`() {
        assertGone("push with ghp_ABCDEFGHIJKLMNOPQRSTUVWX now", "ABCDEFGHIJKLMNOPQRSTUVWX")
        assertGone("gho_ABCDEFGHIJKLMNOPQRSTUVWX", "ABCDEFGHIJKLMNOPQRSTUVWX")
        assertNearMissesStay()
    }

    @Test
    fun `row 5 - JSON fields`() {
        val out = assertGone("""{"access_token":"at-111","refresh_token": "rt-222","id_token":"it-333"}""", "at-111", "rt-222", "it-333")
        assertTrue(out.contains("\"access_token\":\"<redacted>\""))
        assertGone("""{"apiKey":"k-444","password":"p\"w-555","client_secret":"cs-666"}""", "k-444", "w-555", "cs-666")
        assertGone("{\n  \"refresh_token\":\n    \"rt-multi-line\"\n}", "rt-multi-line")
        assertGone("""msg {\"access_token\":\"nested-777\"}""", "nested-777")
        assertNearMissesStay()
    }

    @Test
    fun `row 6 - Kotlin toString of a data class`() {
        assertGone("Tokens(accessToken=at-1, refreshToken=rt-2, idToken=it-3, apiKey=k-4, password=p-5, secret=s-6)",
            "at-1", "rt-2", "it-3", "k-4", "p-5", "s-6")
        assertGone("Device(userCode=WXYZ-9876, clientSecret=cs-7)", "WXYZ-9876", "cs-7")
        assertNearMissesStay()
    }

    @Test
    fun `row 7 - query strings`() {
        val out = assertGone("GET https://auth.example/cb?code=c-123&state=st-456&scope=openid", "c-123", "st-456")
        assertTrue(out.contains("scope=openid"))
        assertGone("https://x.example/?access_token=at-9&x=1#id_token=it-8", "at-9", "it-8")
        assertGone("redirect ?token=tk-77 and ?code_verifier=cv-66", "tk-77", "cv-66")
        assertNearMissesStay()
    }

    @Test
    fun `row 8 - environment dumps`() {
        assertGone("ANTHROPIC_API_KEY=ak-1\nCLAUDE_CODE_OAUTH_TOKEN=ct-2\nOPENAI_API_KEY=ok-3\nCODEX_REFRESH_TOKEN=cr-4",
            "ak-1", "ct-2", "ok-3", "cr-4")
        val out = assertGone("PATH=C:\\bin\nMY_SERVICE_SECRET=two words here\nGH_PASSWORD=pw-9", "two words", "pw-9")
        assertTrue(out.contains("PATH=C:\\bin"))
        assertNearMissesStay()
    }

    @Test
    fun `ExternalChatgptTokens keeps accountId and loses the token`() {
        val out = Redactor.redact("ExternalChatgptTokens(accessToken=$jwt, accountId=acc_1)")
        assertFalse(out.contains(jwt.substring(10)))
        assertTrue(out.contains("accountId=acc_1"))
    }

    @Test
    fun `a JSON body with code`() {
        val out = Redactor.redact("""{"code":"ABCD-1234","status":200}""")
        assertFalse(out.contains("ABCD-1234"))
        assertTrue(out.contains("\"status\":200"))
    }

    @Test
    fun `a sign-in code in plain text`() {
        assertGone("Enter the one-time code: ABCD-12345", "ABCD-12345")
        assertEquals("the app-server exited with exit code: 1", Redactor.redact("the app-server exited with exit code: 1"))
    }

    @Test
    fun `any JSON field with a secret name, plain or inside a JSON string`() {
        val out = assertGone("""{"session_token":"st-1","name":"Dana","x":{"clientSecretValue":"a\"b-2"}}""", "st-1", "b-2")
        assertTrue(out.contains("\"name\":\"Dana\""))
        val nested = """line {\"refreshTokenV2\":\"r1\\\"r2\",\"model\":\"gpt\"}"""
        val n = assertGone(nested, "r1", "r2")
        assertTrue(n, n.contains("""\"model\":\"gpt\""""))
    }

    @Test
    fun `a secret in plain name-colon text and a cookie`() {
        assertGone("password: hunter2 was sent", "hunter2")
        assertGone("session token: tok-12 accepted", "tok-12")
        assertGone("Cookie: sid=abc123; theme=dark", "abc123")
        val frame = "\tat dev.androidagent.runtime.DpapiSecretBox.open(DpapiSecretBox.kt:40)"
        assertEquals(frame, Redactor.redact(frame))
        assertEquals("DpapiSecretBox: opened", Redactor.redact("DpapiSecretBox: opened"))
    }

    @Test
    fun `a private key across lines`() {
        val pem = "-----BEGIN PRIVATE KEY-----\nMIIEvQIBADANBgkqhkiG9w0BAQEFAASC\nBKcwggSjAgEAAoIBAQC7\n-----END PRIVATE KEY-----"
        assertGone("key:\n$pem\nafter", "MIIEvQIBADANBgkqhkiG9w0BAQEFAASC", "BKcwggSjAgEAAoIBAQC7")
    }

    @Test
    fun `a path under an engine folder`() {
        assertGone("read C:\\Users\\dana\\.codex\\auth.json failed", "auth.json")
        assertGone("read /home/dana/.claude/.credentials.json", "credentials")
        assertGone("read C:\\Users\\dana\\.claude.json", ".claude.json")
        assertGone("D:\\HeyMike\\codex-home\\auth.json", "auth.json")
    }

    @Test
    fun `a URL with a password`() {
        assertGone("proxy https://user:hunter22@proxy.example:8080", "hunter22")
    }

    @Test
    fun `Hebrew text around a token keeps its letters`() {
        val out = Redactor.redact("שלום Authorization: Bearer abcdef123456 עולם, accessToken=xyz987שלום")
        assertFalse(out.contains("abcdef123456"))
        assertFalse(out.contains("xyz987"))
        assertTrue(out.startsWith("שלום "))
        assertTrue(out.contains(" עולם,"))
        assertEquals("שלום עולם, אין כאן סוד", Redactor.redact("שלום עולם, אין כאן סוד"))
    }

    @Test
    fun `redact of redacted text is the same`() {
        val corpus = listOf(
            "Authorization: Bearer abcdef123456", "token is $jwt here", "sk-ant-api03-ABCDEFGHIJKLMNOPQRST",
            "ghp_ABCDEFGHIJKLMNOPQRSTUVWX", """{"access_token":"at-111","code":"ABCD"}""", """{\"password\":\"x\"}""",
            "Tokens(accessToken=at-1, password=p-5)", "?code=c-123&state=st", "ANTHROPIC_API_KEY=ak-1",
            "MY_SECRET=a b c", "one-time code: ABCD-12345", "C:\\Users\\dana\\.codex\\auth.json",
            "-----BEGIN PRIVATE KEY-----\nabc\n-----END PRIVATE KEY-----", "https://u:p4ss@h", "Authorization failed",
            "Bearer", "userCode=\"WXYZ\"", """{"session_token":"a\"b"}""", """{\"idTok\":\"x\\\"y\",\"sessionToken\":\"q\"}""",
            "password: hunter2", "Cookie: a=b; c=d",
        )
        for (text in corpus) {
            val once = Redactor.redact(text)
            assertEquals("not idempotent for: $text", once, Redactor.redact(once))
        }
    }

    @Test
    fun `the profile path in either slash and any case becomes ~`() {
        val home = "C:\\Users\\Dana Levi"
        val text = "a C:\\Users\\Dana Levi\\x b c:/users/dana levi/y c C:\\\\USERS\\\\DANA LEVI\\\\z d C:\\Users\\Dana Levine"
        val out = Redactor.redactForSharing(text, home)
        assertEquals("a ~\\x b ~/y c ~\\\\z d C:\\Users\\Dana Levine", out)
        assertEquals("a ~/.codex<redacted>", Redactor.redactForSharing("a C:/Users/Dana Levi/.codex/auth.json", home))
        assertEquals("plain", Redactor.redactForSharing("plain", ""))
    }

    @Test
    fun `a 1 MB line with no secret returns in a few seconds`() {
        val unit = "the word token in a=b sentence, \"name\": \"x\" path C:\\data\\file code 404 Bearer-less eyJ.x "
        val line = buildString { while (length < 1_000_000) append(unit) }
        val letters = "a".repeat(1_000_000)
        // Warm the JIT on a tenth of the size, so the time below is the redactor's, not the compiler's.
        Redactor.redact(unit.repeat(1_000))
        val start = System.nanoTime()
        val out = Redactor.redact(line)
        val out2 = Redactor.redact(letters)
        val millis = (System.nanoTime() - start) / 1_000_000
        assertEquals(line, out)
        assertEquals(letters, out2)
        // A guard against a runaway pattern, not a speed test: 5 s leaves room on a slow machine.
        assertTrue("took $millis ms", millis < 5_000)
    }
}
