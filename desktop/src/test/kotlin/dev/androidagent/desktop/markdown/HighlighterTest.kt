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

package dev.androidagent.desktop.markdown

import dev.androidagent.desktop.markdown.TokenKind.ADDED
import dev.androidagent.desktop.markdown.TokenKind.COMMENT
import dev.androidagent.desktop.markdown.TokenKind.FUNCTION
import dev.androidagent.desktop.markdown.TokenKind.KEYWORD
import dev.androidagent.desktop.markdown.TokenKind.NUMBER
import dev.androidagent.desktop.markdown.TokenKind.PLAIN
import dev.androidagent.desktop.markdown.TokenKind.REMOVED
import dev.androidagent.desktop.markdown.TokenKind.STRING
import dev.androidagent.desktop.markdown.TokenKind.VARIABLE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HighlighterTest {
    /** The tokens of [line] in [language] that are not plain. */
    private fun marked(line: String, language: String): List<Pair<TokenKind, String>> {
        val tokens = Highlighter.lines(line, language).single()
        assertEquals("the tokens give the line back", line, tokens.joinToString("") { it.text })
        return tokens.filter { it.kind != PLAIN }.map { it.kind to it.text }
    }

    @Test
    fun `kotlin`() {
        val tokens = Highlighter.lines("val x = \"a\" // c", "kotlin").single()
        assertEquals(listOf(KEYWORD, PLAIN, STRING, PLAIN, COMMENT), tokens.map { it.kind })
        assertEquals(listOf("val", " x = ", "\"a\"", " ", "// c"), tokens.map { it.text })
        assertEquals(listOf(KEYWORD to "fun", FUNCTION to "parseAge", KEYWORD to "null"), marked("fun parseAge(text: String): Int? = null", "kt"))
        assertEquals(listOf(FUNCTION to "@Test", NUMBER to "42"), marked("@Test val n = 42", "kotlin").filter { it.first != KEYWORD })
    }

    @Test
    fun `java`() {
        assertEquals(listOf(KEYWORD to "int", NUMBER to "42", COMMENT to "// answer"), marked("int n = 42; // answer", "java"))
    }

    @Test
    fun `javascript and typescript`() {
        assertEquals(listOf(KEYWORD to "const", FUNCTION to "fetch", STRING to "'/api'"), marked("const r = fetch('/api');", "js"))
        assertEquals(listOf(KEYWORD to "let", KEYWORD to "number", NUMBER to "1.5", STRING to "`t`"), marked("let n: number = 1.5 + `t`", "typescript"))
    }

    @Test
    fun `python`() {
        assertEquals(
            listOf(KEYWORD to "def", FUNCTION to "run", KEYWORD to "return", STRING to "\"y\"", COMMENT to "# done"),
            marked("def run(x): return \"y\"  # done", "python"),
        )
    }

    @Test
    fun `json`() {
        assertEquals(
            listOf(KEYWORD to "\"key\"", STRING to "\"value\"", KEYWORD to "\"n\"", NUMBER to "12", KEYWORD to "\"ok\"", KEYWORD to "true"),
            marked("{\"key\": \"value\", \"n\": 12, \"ok\": true}", "json"),
        )
    }

    @Test
    fun `shell and powershell`() {
        assertEquals(listOf(FUNCTION to "./gradlew", COMMENT to "# tests"), marked("./gradlew :core:test --info # tests", "bash"))
        assertEquals(listOf(FUNCTION to "echo", STRING to "\"\$HOME\"", FUNCTION to "grep"), marked("echo \"\$HOME\" | grep x", "sh"))
        assertEquals(
            listOf(FUNCTION to "Get-ChildItem", VARIABLE to "\$env:TEMP", COMMENT to "# all"),
            marked("Get-ChildItem \$env:TEMP -Recurse # all", "powershell"),
        )
    }

    @Test
    fun `xml and html`() {
        assertEquals(
            listOf(KEYWORD to "a", FUNCTION to "href", STRING to "\"x\"", KEYWORD to "a", COMMENT to "<!-- c -->"),
            marked("<a href=\"x\">t</a> <!-- c -->", "html"),
        )
    }

    @Test
    fun `diff`() {
        val lines = Highlighter.lines("--- a/f.kt\n+++ b/f.kt\n@@ -1 +1 @@\n-old\n+new\n same", "diff")
        assertEquals(listOf(FUNCTION, FUNCTION, KEYWORD, REMOVED, ADDED, PLAIN), lines.map { it.single().kind })
    }

    @Test
    fun `a block comment and a long string carry over to the next lines`() {
        val lines = Highlighter.lines("/* one\ntwo */ val x\ns = \"\"\"a\nb\"\"\" + 1", "kotlin")
        assertEquals(COMMENT, lines[0].single().kind)
        assertEquals(listOf(COMMENT to "two */", KEYWORD to "val"), lines[1].filter { it.kind != PLAIN }.map { it.kind to it.text })
        assertEquals(STRING, lines[3].first().kind)
        assertEquals(NUMBER, lines[3].last().kind)
    }

    @Test
    fun `an unknown language gives one plain token per line`() {
        val code = "IDENTIFICATION DIVISION.\n\nPROGRAM-ID. HELLO."
        for (language in listOf("cobol", null, "", "mike-card")) {
            val lines = Highlighter.lines(code, language)
            assertEquals(code.split('\n').map { listOf(Token(PLAIN, it)) }, lines)
        }
    }

    @Test
    fun `ten thousand lines finish within a second`() {
        val line = "    fun parse(text: String): Int? = text.trim().toIntOrNull() ?: 42 // \"quoted\" /* c */"
        val code = List(10_000) { line }.joinToString("\n")
        Highlighter.lines(code.take(2_000), "kotlin") // warm up
        for (language in listOf("kotlin", "python", "bash", "html", "diff")) {
            val started = System.nanoTime()
            val lines = Highlighter.lines(code, language)
            val millis = (System.nanoTime() - started) / 1_000_000
            assertEquals(10_000, lines.size)
            assertTrue("$language took $millis ms", millis < 1_000)
        }
    }
}
