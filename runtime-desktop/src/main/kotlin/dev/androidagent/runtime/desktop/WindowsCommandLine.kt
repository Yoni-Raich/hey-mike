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
package dev.androidagent.runtime.desktop

/**
 * Arguments for `ProcessBuilder` on Windows, so that a program which splits its command line by the usual
 * Microsoft C runtime rules receives each argument exactly.
 *
 * By default the JDK joins the arguments into one command line without escaping a quote inside an argument:
 * `quote"inside` then opens a quoted run that swallows the arguments after it. An argument that already starts
 * and ends with a quote is passed through unchanged, so every argument after the program is quoted here.
 *
 * When `jdk.lang.Process.allowAmbiguousCommands` is `false`, the JDK quotes correctly by itself but refuses a
 * quoted argument with a quote inside; then the arguments are left as they are, and one that starts and ends
 * with a quote is refused, because the JDK would drop those quotes.
 */
internal object WindowsCommandLine {
    fun arguments(command: List<String>, jdkQuotes: Boolean): List<String> {
        if (jdkQuotes) {
            command.drop(1).forEach { argument ->
                require(argument.length < 2 || !(argument.startsWith('"') && argument.endsWith('"'))) {
                    "An argument may not start and end with a quote"
                }
            }
            return command
        }
        return listOf(command.first()) + command.drop(1).map(::quote)
    }

    /** [argument] in quotes, with each quote and the backslashes before it escaped. */
    fun quote(argument: String): String = buildString {
        append('"')
        var backslashes = 0
        for (c in argument) {
            when (c) {
                '\\' -> backslashes++
                '"' -> {
                    repeat(backslashes * 2 + 1) { append('\\') }
                    append('"')
                    backslashes = 0
                }
                else -> {
                    repeat(backslashes) { append('\\') }
                    append(c)
                    backslashes = 0
                }
            }
        }
        repeat(backslashes * 2) { append('\\') }
        append('"')
    }
}
