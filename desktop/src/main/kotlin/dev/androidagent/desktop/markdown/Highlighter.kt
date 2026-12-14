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

/** What a piece of code is, for its colour (the mockups' `kw`, `str`, `com`, `fn`, `num`). */
enum class TokenKind { PLAIN, KEYWORD, STRING, COMMENT, FUNCTION, NUMBER, VARIABLE, ADDED, REMOVED }

/** A piece of one line of code. */
data class Token(val kind: TokenKind, val text: String)

/**
 * A small highlighter for code blocks (task B3): keywords, strings, comments, function names and
 * numbers for Kotlin, Java, JavaScript and TypeScript, Python, JSON, shell and PowerShell, XML and
 * HTML; added and removed lines for diff; one plain token per line for anything else. It reads
 * one character at a time and never backtracks, so a long block is fast; a block comment or a
 * multi-line string carries over to the next line.
 */
object Highlighter {
    /** The language a fence's info string names, or null when it names none this highlighter knows. */
    fun languageOf(name: String?): Language? = name?.trim()?.lowercase()?.let { ALIASES[it] }

    enum class Language { KOTLIN, JAVA, JAVASCRIPT, TYPESCRIPT, PYTHON, JSON, SHELL, POWERSHELL, XML, DIFF }

    /** [code] cut into lines (at `\n`), each line into tokens; joined, a line's tokens give the line back. */
    fun lines(code: String, language: String?): List<List<Token>> {
        val lines = code.split('\n')
        val lang = languageOf(language) ?: return lines.map { listOf(Token(TokenKind.PLAIN, it)) }
        return when (lang) {
            Language.DIFF -> lines.map { listOf(Token(diffKind(it), it)) }
            Language.XML -> MarkupLexer().run(lines)
            else -> CodeLexer(SPECS.getValue(lang)).run(lines)
        }
    }

    private fun diffKind(line: String): TokenKind = when {
        line.startsWith("+++") || line.startsWith("---") -> TokenKind.FUNCTION
        line.startsWith("+") -> TokenKind.ADDED
        line.startsWith("-") -> TokenKind.REMOVED
        line.startsWith("@@") -> TokenKind.KEYWORD
        line.startsWith("diff ") || line.startsWith("index ") -> TokenKind.COMMENT
        else -> TokenKind.PLAIN
    }

    private val ALIASES: Map<String, Language> = buildMap {
        listOf("kotlin", "kt", "kts").forEach { put(it, Language.KOTLIN) }
        listOf("java").forEach { put(it, Language.JAVA) }
        listOf("javascript", "js", "jsx", "mjs", "cjs", "node").forEach { put(it, Language.JAVASCRIPT) }
        listOf("typescript", "ts", "tsx", "mts", "cts").forEach { put(it, Language.TYPESCRIPT) }
        listOf("python", "py", "python3", "py3").forEach { put(it, Language.PYTHON) }
        listOf("json", "jsonc", "json5").forEach { put(it, Language.JSON) }
        listOf("sh", "bash", "shell", "zsh", "console", "shellsession").forEach { put(it, Language.SHELL) }
        listOf("powershell", "ps1", "ps", "pwsh", "psm1").forEach { put(it, Language.POWERSHELL) }
        listOf("xml", "html", "htm", "xhtml", "svg", "plist", "xaml", "vue").forEach { put(it, Language.XML) }
        listOf("diff", "patch", "udiff").forEach { put(it, Language.DIFF) }
    }

    /** How a C-like or script language looks. */
    private class Spec(
        val keywords: Set<String>,
        val lineComments: List<String>,
        val blockComment: Pair<String, String>? = null,
        val quotes: String = "\"'",
        /** Quotes whose string may run over several lines (`"""`, backtick). */
        val multiLine: List<String> = emptyList(),
        /** A sign that starts a variable name (`$` in shell and PowerShell). */
        val variable: Char? = null,
        val ignoreCase: Boolean = false,
        /** Characters an identifier may hold beyond letters, digits and `_`. */
        val identExtra: String = "",
        /** The first word of a command is a function (shell, PowerShell). */
        val commands: Boolean = false,
        /** A string before a `:` is a key (JSON). */
        val keys: Boolean = false,
        /** `#` starts a comment only at the start of a word (shell). */
        val hashAtWordStart: Boolean = false,
        /** `@name` is a decorator or an annotation. */
        val annotations: Boolean = false,
    )

    private val KOTLIN = Spec(
        words(
            "package import class interface object fun val var if else when for while do return break continue " +
                "try catch finally throw in is as typealias this super null true false private public internal " +
                "protected override open abstract sealed data enum companion const lateinit inline suspend " +
                "operator infix tailrec vararg out by get set init constructor annotation where reified crossinline noinline actual expect value",
        ),
        listOf("//"), "/*" to "*/", "\"'", listOf("\"\"\""), annotations = true,
    )
    private val JAVA = Spec(
        words(
            "package import class interface enum extends implements new return if else for while do switch case default " +
                "break continue try catch finally throw throws this super null true false public private protected static " +
                "final abstract synchronized volatile transient native void int long short byte char boolean float double var record yield instanceof",
        ),
        listOf("//"), "/*" to "*/", "\"'", listOf("\"\"\""), annotations = true,
    )
    private val JS_WORDS = "var let const function return if else for while do switch case default break continue new delete typeof " +
        "instanceof in of try catch finally throw class extends super this null undefined true false import export from as " +
        "async await yield static get set void"
    private val JAVASCRIPT = Spec(words(JS_WORDS), listOf("//"), "/*" to "*/", "\"'`", listOf("`"), identExtra = "$")
    private val TYPESCRIPT = Spec(
        words("$JS_WORDS interface type enum implements private public protected readonly declare namespace abstract keyof is any unknown never string number boolean"),
        listOf("//"), "/*" to "*/", "\"'`", listOf("`"), identExtra = "$", annotations = true,
    )
    private val PYTHON = Spec(
        words(
            "def class return if elif else for while in not and or is import from as try except finally raise with " +
                "lambda pass break continue global nonlocal yield async await None True False del assert match case self",
        ),
        listOf("#"), null, "\"'", listOf("\"\"\"", "'''"), annotations = true,
    )
    private val JSON = Spec(words("true false null"), listOf("//"), "/*" to "*/", "\"", keys = true)
    private val SHELL = Spec(
        words(
            "if then else elif fi for while until do done case esac in function return local export readonly declare " +
                "unset shift exit break continue select time source alias set",
        ),
        listOf("#"), null, "\"'", variable = '$', identExtra = "./-", commands = true, hashAtWordStart = true,
    )
    private val POWERSHELL = Spec(
        words(
            "if else elseif function return foreach for while do until switch param begin process end try catch finally " +
                "throw break continue in trap filter class enum using exit -eq -ne -gt -ge -lt -le -like -notlike -match " +
                "-notmatch -contains -notcontains -and -or -not -is -isnot -replace \$true \$false \$null",
        ),
        listOf("#"), "<#" to "#>", "\"'", variable = '$', ignoreCase = true, identExtra = "-.", commands = true,
    )
    private val SPECS = mapOf(
        Language.KOTLIN to KOTLIN, Language.JAVA to JAVA, Language.JAVASCRIPT to JAVASCRIPT, Language.TYPESCRIPT to TYPESCRIPT,
        Language.PYTHON to PYTHON, Language.JSON to JSON, Language.SHELL to SHELL, Language.POWERSHELL to POWERSHELL,
    )

    private fun words(list: String): Set<String> = list.split(' ').filter { it.isNotEmpty() }.toSet()

    /** Collects tokens of one line, joining neighbours of one kind. */
    private class LineOut {
        val tokens = mutableListOf<Token>()
        fun add(kind: TokenKind, text: String) {
            if (text.isEmpty()) return
            val last = tokens.lastOrNull()
            if (last != null && last.kind == kind) tokens[tokens.lastIndex] = Token(kind, last.text + text) else tokens += Token(kind, text)
        }
    }

    private class CodeLexer(val spec: Spec) {
        /** The end mark of a block comment or multi-line string still open at the end of a line. */
        private var openEnd: String? = null
        private var openKind = TokenKind.PLAIN

        fun run(lines: List<String>): List<List<Token>> = lines.map(::line)

        private fun isIdentStart(c: Char) = c.isLetter() || c == '_' || (c in spec.identExtra && c != '-' && c != '/' && c != '.')
        private fun isIdent(c: Char) = c.isLetterOrDigit() || c == '_' || c in spec.identExtra

        private fun line(line: String): List<Token> {
            val out = LineOut()
            var i = 0
            var commandNext = spec.commands
            openEnd?.let { end ->
                val close = line.indexOf(end)
                if (close < 0) {
                    out.add(openKind, line)
                    return out.tokens
                }
                out.add(openKind, line.substring(0, close + end.length))
                i = close + end.length
                openEnd = null
            }
            while (i < line.length) {
                val c = line[i]
                // Comments.
                val lineComment = spec.lineComments.firstOrNull { line.startsWith(it, i) }
                if (lineComment != null && (!spec.hashAtWordStart || i == 0 || line[i - 1].isWhitespace())) {
                    out.add(TokenKind.COMMENT, line.substring(i))
                    break
                }
                val block = spec.blockComment
                if (block != null && line.startsWith(block.first, i)) {
                    val close = line.indexOf(block.second, i + block.first.length)
                    if (close < 0) {
                        out.add(TokenKind.COMMENT, line.substring(i))
                        openEnd = block.second
                        openKind = TokenKind.COMMENT
                        break
                    }
                    out.add(TokenKind.COMMENT, line.substring(i, close + block.second.length))
                    i = close + block.second.length
                    continue
                }
                // Strings.
                val multi = spec.multiLine.firstOrNull { line.startsWith(it, i) }
                if (multi != null) {
                    val close = line.indexOf(multi, i + multi.length)
                    if (close < 0) {
                        out.add(TokenKind.STRING, line.substring(i))
                        openEnd = multi
                        openKind = TokenKind.STRING
                        break
                    }
                    out.add(TokenKind.STRING, line.substring(i, close + multi.length))
                    i = close + multi.length
                    commandNext = false
                    continue
                }
                if (c in spec.quotes) {
                    // A shell's single quotes know no escapes.
                    val escapes = !(spec.commands && c == '\'')
                    var j = i + 1
                    while (j < line.length && line[j] != c) j += if (escapes && line[j] == '\\') 2 else 1
                    val end = minOf(j + 1, line.length)
                    val kind = if (spec.keys && line.substring(end).trimStart().startsWith(":")) TokenKind.KEYWORD else TokenKind.STRING
                    out.add(kind, line.substring(i, end))
                    i = end
                    commandNext = false
                    continue
                }
                // Variables and annotations.
                if (spec.variable != null && c == spec.variable && i + 1 < line.length && (isIdent(line[i + 1]) || line[i + 1] == '{')) {
                    var j = i + 1
                    if (line[j] == '{') {
                        val close = line.indexOf('}', j)
                        j = if (close < 0) line.length else close + 1
                    } else {
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '_' || line[j] == ':')) j++
                    }
                    val word = line.substring(i, j)
                    out.add(if (word.lowercase() in spec.keywords) TokenKind.KEYWORD else TokenKind.VARIABLE, word)
                    i = j
                    commandNext = false
                    continue
                }
                if (spec.annotations && c == '@' && i + 1 < line.length && isIdentStart(line[i + 1])) {
                    var j = i + 1
                    while (j < line.length && (isIdent(line[j]) || line[j] == '.')) j++
                    out.add(TokenKind.FUNCTION, line.substring(i, j))
                    i = j
                    continue
                }
                // Numbers.
                if (c.isDigit() && (i == 0 || !isIdent(line[i - 1]))) {
                    var j = i + 1
                    while (j < line.length && (line[j].isLetterOrDigit() || line[j] == '.' || line[j] == '_') &&
                        !(line[j] == '.' && (j + 1 >= line.length || !line[j + 1].isDigit()))
                    ) j++
                    out.add(TokenKind.NUMBER, line.substring(i, j))
                    i = j
                    commandNext = false
                    continue
                }
                // Words: keywords, functions, commands.
                val optionStart = c == '-' && spec.commands && i + 1 < line.length && line[i + 1].isLetter() && (i == 0 || line[i - 1].isWhitespace())
                val pathStart = spec.commands && (c == '.' || c == '/') && i + 1 < line.length && !line[i + 1].isWhitespace() && (i == 0 || line[i - 1].isWhitespace())
                if (isIdentStart(c) || optionStart || pathStart) {
                    var j = i + 1
                    while (j < line.length && isIdent(line[j])) j++
                    val word = line.substring(i, j)
                    val key = if (spec.ignoreCase) word.lowercase() else word
                    val kind = when {
                        key in spec.keywords -> TokenKind.KEYWORD
                        commandNext && !optionStart -> TokenKind.FUNCTION
                        spec.commands && word.contains('-') && word.first().isUpperCase() -> TokenKind.FUNCTION
                        !spec.commands && nextNonSpace(line, j) == '(' -> TokenKind.FUNCTION
                        else -> TokenKind.PLAIN
                    }
                    out.add(kind, word)
                    if (kind != TokenKind.KEYWORD) commandNext = false
                    i = j
                    continue
                }
                // A command starts again after a pipe or a separator.
                if (spec.commands && (c == '|' || c == ';' || c == '&' || c == '(' || c == '{')) commandNext = true
                out.add(TokenKind.PLAIN, c.toString())
                i++
            }
            return out.tokens
        }

        private fun nextNonSpace(line: String, from: Int): Char? {
            var j = from
            while (j < line.length && line[j] == ' ') j++
            return line.getOrNull(j)
        }
    }

    /** XML and HTML: tags, attribute names, values, comments and entities. */
    private class MarkupLexer {
        private var inComment = false
        private var inTag = false

        fun run(lines: List<String>): List<List<Token>> = lines.map(::line)

        private fun line(line: String): List<Token> {
            val out = LineOut()
            var i = 0
            while (i < line.length) {
                if (inComment) {
                    val close = line.indexOf("-->", i)
                    if (close < 0) {
                        out.add(TokenKind.COMMENT, line.substring(i))
                        return out.tokens
                    }
                    out.add(TokenKind.COMMENT, line.substring(i, close + 3))
                    i = close + 3
                    inComment = false
                    continue
                }
                val c = line[i]
                if (!inTag) {
                    when {
                        line.startsWith("<!--", i) -> inComment = true
                        c == '<' && i + 1 < line.length && (line[i + 1].isLetter() || line[i + 1] in "/?!") -> {
                            var j = i + 1
                            while (j < line.length && line[j] in "/?!") j++
                            out.add(TokenKind.PLAIN, line.substring(i, j))
                            val nameStart = j
                            while (j < line.length && (line[j].isLetterOrDigit() || line[j] in ":-_.")) j++
                            out.add(TokenKind.KEYWORD, line.substring(nameStart, j))
                            i = j
                            inTag = true
                        }
                        c == '&' -> {
                            val semi = line.indexOf(';', i)
                            val end = if (semi in (i + 1)..(i + 10)) semi + 1 else i + 1
                            out.add(if (end > i + 1) TokenKind.NUMBER else TokenKind.PLAIN, line.substring(i, end))
                            i = end
                        }
                        else -> {
                            out.add(TokenKind.PLAIN, c.toString())
                            i++
                        }
                    }
                    continue
                }
                when {
                    c == '>' || line.startsWith("/>", i) || line.startsWith("?>", i) -> {
                        val len = if (c == '>') 1 else 2
                        out.add(TokenKind.PLAIN, line.substring(i, i + len))
                        i += len
                        inTag = false
                    }
                    c == '"' || c == '\'' -> {
                        val close = line.indexOf(c, i + 1)
                        val end = if (close < 0) line.length else close + 1
                        out.add(TokenKind.STRING, line.substring(i, end))
                        i = end
                    }
                    c.isLetter() || c == '_' || c == ':' || c == '@' -> {
                        var j = i + 1
                        while (j < line.length && (line[j].isLetterOrDigit() || line[j] in ":-_.")) j++
                        out.add(TokenKind.FUNCTION, line.substring(i, j))
                        i = j
                    }
                    else -> {
                        out.add(TokenKind.PLAIN, c.toString())
                        i++
                    }
                }
            }
            return out.tokens
        }
    }
}
