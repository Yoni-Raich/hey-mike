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

import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * Takes secrets out of text before it reaches a log, a problem record or a diagnostics bundle (facts §10, ruling 18).
 * Used by both apps. It does not take out chat text: a report must not hold any, so see [ProblemLog.report].
 *
 * Every row of facts §10 is here, widened where the row as written let a secret through (each widening is
 * named at its rule), plus a few rows facts §10 does not have: a private key block, a password in a URL, a
 * sign-in code in plain text, any `name=value` whose name reads as a secret, and paths inside the engines'
 * sign-in folders. A rule keeps the name and puts [MARK] for the value. Over-redaction is accepted; a leak
 * is not.
 *
 * Every pattern is linear on any input: no nested open-ended repetition, repeated groups only where each
 * turn consumes a fixed escape, and `name=value` pairs are judged in code rather than by alternation.
 */
object Redactor {
    internal const val MARK = "<redacted>"

    /** What [redact] returns if a pattern itself fails (a stack overflow in the regex engine, say). */
    internal const val UNREDACTABLE = "<unredactable text>"

    private const val CI = Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE

    /** A word character on either side of a name; Hebrew letters count, so a name glued to Hebrew still matches. */
    private const val NOT_AFTER_WORD = "(?<![A-Za-z0-9_])"

    private class Rule(val pattern: Pattern, val replace: (Matcher) -> String)

    private fun rule(regex: String, flags: Int = 0, replace: (Matcher) -> String) =
        Rule(Pattern.compile(regex, flags), replace)

    private fun g(m: Matcher, i: Int): String = m.group(i) ?: ""

    private const val SECRET_JSON_NAMES =
        "access_?token|refresh_?token|id_?token|api_?key|password|secret|client_?secret|code|user_?code|" +
            "device_?code|authorization_?code"

    private val rules: List<Rule> = listOf(
        // Extra: a PEM private key, which spans lines. The body goes, the armour lines stay.
        rule("""(-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----)[\s\S]*?(-----END [A-Z0-9 ]*PRIVATE KEY-----|\z)""") {
            g(it, 1) + MARK + g(it, 2)
        },
        // Row 5, JSON fields. Widened: `client_?secret` and `authorization_?code` take either spelling, and an
        // escaped quote inside the value does not end it early (unrolled, so a long value cannot overflow).
        rule("""("(?:$SECRET_JSON_NAMES)"\s*:\s*")[^"\\]*+(?:\\.[^"\\]*+)*+(")""", CI) { g(it, 1) + MARK + g(it, 2) },
        // Row 5 again for JSON inside a JSON string (`{\"access_token\":\"…\"}`), as a logged protocol line is.
        rule("""(\\"(?:$SECRET_JSON_NAMES)\\"\s*:\s*\\")(?:[^"\\]++|\\{4}|\\{3}")*+(\\")""", CI) {
            g(it, 1) + MARK + g(it, 2)
        },
        // Row 1. Widened: the scheme after `Authorization:` (`Bearer`, `Basic`, …) is kept and the credential
        // after it goes (as written, the row took the word `Bearer` for the value and left the token); quotes
        // and escaped quotes may sit around the separator; the word must stand alone (`authorization_code`
        // is row 5's).
        rule(
            NOT_AFTER_WORD + """(authorization|bearer)(?![A-Za-z0-9_-])(\\?"?\s*[:=]?\s*)(\\?"?)""" +
                """((?:bearer|basic|token|digest|negotiate)\s+)?[^\s",}\\]+""",
            CI,
        ) { g(it, 1) + g(it, 2) + g(it, 3) + g(it, 4) + MARK },
        // Extra: an API key header, and cookies (the whole rest of the line).
        rule(NOT_AFTER_WORD + """((?:x-)?api-key\s*:\s*)[^\s",}\\]+""", CI) { g(it, 1) + MARK },
        rule(NOT_AFTER_WORD + """((?:set-)?cookie\s*:\s*)[^\r\n]+""", CI) { g(it, 1) + MARK },
        // Row 7, query strings. Widened: a fragment (`#access_token=`) too.
        rule("""([?&#](?:code|token|access_token|refresh_token|id_token|state|code_verifier)=)[^&\s"]+""", CI) {
            g(it, 1) + MARK
        },
        // Extra: a password in a URL (`https://user:password@host`).
        rule("""(://[^/\s:@]+:)[^@\s/]+@""") { g(it, 1) + MARK + "@" },
        // Row 6, as written (case-insensitive; the word boundary also holds next to Hebrew).
        rule(NOT_AFTER_WORD + """(accessToken|refreshToken|idToken|apiKey|password|secret)=[^,)\s]+""", CI) {
            g(it, 1) + "=" + MARK
        },
        // Row 8, environment dumps, as written.
        rule("""(ANTHROPIC_[A-Z_]*|CLAUDE_CODE_OAUTH_TOKEN|OPENAI_API_KEY|CODEX_[A-Z_]*TOKEN)=\S+""", CI) {
            g(it, 1) + "=" + MARK
        },
        // Row 2, a JWT.
        rule("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}""") { MARK },
        // Row 3, OpenAI and Anthropic keys.
        rule("""sk-(ant-)?[A-Za-z0-9_-]{16,}""") { "sk-" + g(it, 1) + MARK },
        // Google API keys, in both of their shapes.
        rule("""\b(AIza|AQ\.)[A-Za-z0-9_-]{30,}""") { g(it, 1) + MARK },
        // Row 4, GitHub tokens.
        rule("""(gh[pousr]_)[A-Za-z0-9]{20,}""") { g(it, 1) + MARK },
        // Extra: a sign-in code in plain text (`code: ABCD-1234`). A value with no letter (an exit code) stays.
        rule("""(?<![A-Za-z0-9])(code\s*[:=]\s*)(?=[^\s",}&]*[A-Za-z])[^\s",}&]+""", CI) { g(it, 1) + MARK },
        // Extra: whatever follows the engines' sign-in folders in a path: `~\.codex\auth.json`,
        // `~/.claude/.credentials.json`, `~\.claude.json`, Mike's own `codex-home` and `codex-accounts`.
        rule("""([\\/]+(?:\.codex|\.claude|codex-home|codex-accounts))([^\s"'<>|,;)\]]+)""", CI) { g(it, 1) + MARK },
    )

    /**
     * A name in `name=value` (a Kotlin `toString`, an environment dump, a header map) or `name: value` (plain
     * text); group 2 is the separator.
     */
    private val NAMED_VALUE = Pattern.compile(NOT_AFTER_WORD + """([A-Za-z_][A-Za-z0-9_.-]*+)(=|:[ \t]*)""")

    /** A JSON field `"name": "` or, inside a JSON string, `\"name\": \"`; group 1 is the backslash if escaped. */
    private val JSON_FIELD = Pattern.compile("(\\\\?)\"([A-Za-z_][A-Za-z0-9_.-]*+)\\\\?\"\\s*:\\s*\\\\?\"")

    private val SECRET_NAME_ENDINGS = listOf(
        "token", "secret", "password", "passwd", "pwd", "apikey", "credential", "credentials", "usercode",
        "devicecode", "authcode", "authorizationcode", "privatekey", "cookie", "codeverifier", "sessionkey",
        "accesskey", "auth",
    )

    /** True when a `name=value` name reads as a secret: `accessToken`, `MY_SERVICE_SECRET`, `client.secret`. */
    internal fun isSecretName(name: String): Boolean {
        val n = squash(name)
        return n.contains("secret") || n.contains("password") || SECRET_NAME_ENDINGS.any { n.endsWith(it) }
    }

    /**
     * The narrower test for `name: value` in plain text, where a class name is often the prefix of a line
     * (`DpapiSecretBox: opened`) or of a stack frame (`DpapiSecretBox.kt:40`): no dot, and the name must end
     * as a secret does.
     */
    private fun isSecretLabel(name: String): Boolean =
        '.' !in name && squash(name).let { n -> SECRET_NAME_ENDINGS.any { n.endsWith(it) } }

    private fun squash(name: String) = name.lowercase().filter { it != '_' && it != '-' && it != '.' }

    /** [text] with every pattern of facts §10 replaced; never throws; idempotent. */
    fun redact(text: String): String = redactOrNull(text) ?: UNREDACTABLE

    /** [text] with [userHome] (any letter case, either slash) replaced by "~", then redacted. */
    fun redactForSharing(text: String, userHome: String): String =
        try {
            redact(replaceHome(text, userHome))
        } catch (_: Throwable) {
            UNREDACTABLE
        }

    /** [redact], or null when a pattern failed; the log writes such a record as `<unredactable record>`. */
    fun redactOrNull(text: String): String? =
        try {
            var out = text
            for (r in rules) out = apply(r, out)
            redactNamedValues(redactJsonFields(out))
        } catch (_: Throwable) {
            null
        }

    private fun apply(rule: Rule, text: String): String {
        val m = rule.pattern.matcher(text)
        if (!m.find()) return text
        val sb = StringBuilder(text.length)
        var last = 0
        do {
            sb.append(text, last, m.start()).append(rule.replace(m))
            last = m.end()
        } while (m.find())
        return sb.append(text, last, text.length).toString()
    }

    /**
     * Each `name=value` whose name [isSecretName] loses its value. A quoted value goes up to its closing quote;
     * an environment-style name (capitals, digits, `_`) keeps its value to the end of the line, spaces included,
     * or to `,` / `}` as in a printed map; any other name's value ends at a space or `, ) & " ' } ] ;`.
     */
    private fun redactNamedValues(text: String): String {
        val m = NAMED_VALUE.matcher(text)
        var sb: StringBuilder? = null
        var last = 0
        while (m.find()) {
            val name = m.group(1)
            val start = m.end()
            val secret = if (m.group(2) == "=") isSecretName(name) else isSecretLabel(name)
            if (!secret || start >= text.length) continue
            val end: Int
            val replacement: String
            if (text[start] == '"') {
                val close = text.indexOf('"', start + 1)
                end = if (close >= 0) close + 1 else lineEnd(text, start)
                replacement = "\"" + MARK + "\""
            } else {
                val envStyle = m.group(2) == "=" && name.all { it.isUpperCase() || it.isDigit() || it == '_' }
                var e = start
                while (e < text.length && !endsValue(text[e], envStyle)) e++
                end = e
                replacement = MARK
            }
            if (end <= start) continue
            val out = sb ?: StringBuilder(text.length).also { sb = it }
            out.append(text, last, start).append(replacement)
            last = end
        }
        val out = sb ?: return text
        return out.append(text, last, text.length).toString()
    }

    /**
     * Each JSON string field with a secret name (`"session_token": "…"`, beyond row 5's list) loses its
     * value. In plain JSON the value ends at a quote after an even run of backslashes; inside a JSON string
     * (`\"name\":\"…\"`) at a quote after a run of 4n+1 (an inner quote is 4n+3). With no end, to the line end.
     */
    private fun redactJsonFields(text: String): String {
        val m = JSON_FIELD.matcher(text)
        var sb: StringBuilder? = null
        var last = 0
        while (m.find()) {
            // Wider than `name=value`: only string values reach here, so `token` anywhere in the name counts
            // (`refreshTokenV2`), while counts such as `"input_tokens": 12` are numbers and never match.
            val name = m.group(2)
            if (!isSecretName(name) && !squash(name).contains("token")) continue
            val escaped = m.group(1).isNotEmpty()
            val start = m.end()
            var end = -1
            var slashes = 0
            var i = start
            while (i < text.length && text[i] != '\n' && text[i] != '\r') {
                val c = text[i]
                if (c == '"') {
                    if (if (escaped) slashes % 4 == 1 else slashes % 2 == 0) {
                        end = i - (if (escaped) 1 else 0)
                        break
                    }
                    slashes = 0
                } else if (c == '\\') {
                    slashes++
                } else {
                    slashes = 0
                }
                i++
            }
            if (end < 0) end = i
            if (end <= start) continue
            val out = sb ?: StringBuilder(text.length).also { sb = it }
            out.append(text, last, start).append(MARK)
            last = end
        }
        val out = sb ?: return text
        return out.append(text, last, text.length).toString()
    }

    private fun lineEnd(text: String, from: Int): Int {
        var e = from
        while (e < text.length && text[e] != '\n' && text[e] != '\r') e++
        return e
    }

    private fun endsValue(c: Char, envStyle: Boolean): Boolean =
        if (envStyle) {
            c == '\n' || c == '\r' || c == ',' || c == '}'
        } else {
            c.isWhitespace() || c == ',' || c == ')' || c == '&' || c == '"' || c == '\'' || c == '}' ||
                c == ']' || c == ';'
        }

    /** Every spelling of [userHome] (any case, `\` or `/`, doubled slashes as in JSON) becomes `~`. */
    private fun replaceHome(text: String, userHome: String): String {
        val home = userHome.trimEnd('\\', '/')
        if (home.isBlank()) return text
        val regex = buildString {
            for (c in home) {
                if (c == '\\' || c == '/') append("""[\\/]+""") else append(Pattern.quote(c.toString()))
            }
            append("""(?![\p{L}\p{N}_])""")
        }
        return Pattern.compile(regex, CI).matcher(text).replaceAll(Matcher.quoteReplacement("~"))
    }
}
