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

package dev.androidagent.core

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * A small arithmetic expression for a live card: numbers, names, `+ - * / % ^`,
 * comparisons, `&& || !` and a closed set of functions. It only computes a
 * number. There is no assignment, no loop, no string and no call out of it,
 * so a card the model wrote can never run code.
 *
 * Comparisons and logic give 1 or 0. Anything not finite (a division by zero)
 * stays NaN or infinite; the card shows it as a dash.
 */
class LiveExpr private constructor(val source: String, private val root: Node) {

    /** Every name the expression reads. */
    val names: Set<String> by lazy { mutableSetOf<String>().also { root.collect(it) } }

    /** The value with [env]; a name missing from [env] reads as NaN. */
    fun eval(env: (String) -> Double): Double = root.eval(env)

    fun eval(env: Map<String, Double>): Double = eval { env[it] ?: Double.NaN }

    override fun toString(): String = source

    companion object {
        const val MAX_LENGTH = 400
        const val MAX_DEPTH = 32

        /** Functions and how many arguments each takes. */
        val FUNCTIONS: Map<String, IntRange> = mapOf(
            "min" to 1..8, "max" to 1..8, "round" to 1..2, "floor" to 1..1, "ceil" to 1..1, "abs" to 1..1,
            "sqrt" to 1..1, "pow" to 2..2, "ln" to 1..1, "log" to 1..1, "exp" to 1..1, "if" to 3..3, "clamp" to 3..3,
        )
        private val CONSTANTS = mapOf("pi" to Math.PI, "e" to Math.E)

        /** [text] parsed, or a reason the model can fix. */
        fun parse(text: String): Result<LiveExpr> = runCatching {
            val source = text.trim()
            require(source.isNotEmpty()) { "an expression is empty" }
            require(source.length <= MAX_LENGTH) { "an expression is longer than $MAX_LENGTH characters" }
            val parser = Parser(tokens(source))
            val node = parser.expression(0)
            parser.end()
            LiveExpr(source, node)
        }

        private sealed interface Token {
            data class Num(val value: Double) : Token
            data class Name(val text: String) : Token
            data class Op(val text: String) : Token
        }

        private fun tokens(s: String): List<Token> {
            val out = mutableListOf<Token>()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    c.isWhitespace() -> i++
                    c.isDigit() || (c == '.' && i + 1 < s.length && s[i + 1].isDigit()) -> {
                        val start = i
                        while (i < s.length && (s[i].isDigit() || s[i] == '.' || s[i] == '_')) i++
                        if (i < s.length && (s[i] == 'e' || s[i] == 'E') && i + 1 < s.length &&
                            (s[i + 1].isDigit() || ((s[i + 1] == '-' || s[i + 1] == '+') && i + 2 < s.length && s[i + 2].isDigit()))
                        ) {
                            i += 2
                            while (i < s.length && s[i].isDigit()) i++
                        }
                        val raw = s.substring(start, i).replace("_", "")
                        out += Token.Num(raw.toDoubleOrNull() ?: throw IllegalArgumentException("\"$raw\" is not a number"))
                    }
                    c.isLetter() || c == '_' -> {
                        val start = i
                        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                        out += Token.Name(s.substring(start, i))
                    }
                    else -> {
                        val two = if (i + 1 < s.length) s.substring(i, i + 2) else ""
                        if (two in setOf("<=", ">=", "==", "!=", "&&", "||", "**")) {
                            out += Token.Op(if (two == "**") "^" else two); i += 2
                        } else if (c in "+-*/%^()<>!,?:") {
                            out += Token.Op(c.toString()); i++
                        } else {
                            throw IllegalArgumentException("\"$c\" cannot be used in an expression")
                        }
                    }
                }
            }
            return out
        }

        private sealed interface Node {
            fun eval(env: (String) -> Double): Double
            fun collect(into: MutableSet<String>) {}
        }

        private data class Num(val value: Double) : Node {
            override fun eval(env: (String) -> Double) = value
        }

        private data class Ref(val name: String) : Node {
            override fun eval(env: (String) -> Double) = env(name)
            override fun collect(into: MutableSet<String>) { into += name }
        }

        private data class Unary(val op: String, val arg: Node) : Node {
            override fun eval(env: (String) -> Double): Double {
                val v = arg.eval(env)
                return when (op) {
                    "-" -> -v
                    "!" -> if (v == 0.0) 1.0 else 0.0
                    else -> v
                }
            }
            override fun collect(into: MutableSet<String>) = arg.collect(into)
        }

        private data class Binary(val op: String, val left: Node, val right: Node) : Node {
            override fun eval(env: (String) -> Double): Double {
                // && and || look at the right side only when they must, like a programmer expects.
                if (op == "&&") return if (left.eval(env) != 0.0 && right.eval(env) != 0.0) 1.0 else 0.0
                if (op == "||") return if (left.eval(env) != 0.0 || right.eval(env) != 0.0) 1.0 else 0.0
                val a = left.eval(env)
                val b = right.eval(env)
                return when (op) {
                    "+" -> a + b
                    "-" -> a - b
                    "*" -> a * b
                    "/" -> a / b
                    "%" -> a % b
                    "^" -> a.pow(b)
                    "<" -> bool(a < b)
                    "<=" -> bool(a <= b)
                    ">" -> bool(a > b)
                    ">=" -> bool(a >= b)
                    "==" -> bool(abs(a - b) <= 1e-9 * maxOf(1.0, abs(a), abs(b)))
                    "!=" -> bool(abs(a - b) > 1e-9 * maxOf(1.0, abs(a), abs(b)))
                    else -> Double.NaN
                }
            }
            override fun collect(into: MutableSet<String>) { left.collect(into); right.collect(into) }
        }

        private data class Ternary(val test: Node, val yes: Node, val no: Node) : Node {
            override fun eval(env: (String) -> Double) = if (test.eval(env) != 0.0) yes.eval(env) else no.eval(env)
            override fun collect(into: MutableSet<String>) { test.collect(into); yes.collect(into); no.collect(into) }
        }

        private data class Call(val name: String, val args: List<Node>) : Node {
            override fun eval(env: (String) -> Double): Double {
                if (name == "if") return if (args[0].eval(env) != 0.0) args[1].eval(env) else args[2].eval(env)
                val v = args.map { it.eval(env) }
                return when (name) {
                    "min" -> v.min()
                    "max" -> v.max()
                    "round" -> {
                        val places = if (v.size > 1) v[1].toInt().coerceIn(0, 10) else 0
                        val scale = 10.0.pow(places)
                        Math.round(v[0] * scale) / scale
                    }
                    "floor" -> floor(v[0])
                    "ceil" -> ceil(v[0])
                    "abs" -> abs(v[0])
                    "sqrt" -> sqrt(v[0])
                    "pow" -> v[0].pow(v[1])
                    "ln" -> ln(v[0])
                    "log" -> log10(v[0])
                    "exp" -> exp(v[0])
                    "clamp" -> v[0].coerceIn(minOf(v[1], v[2]), maxOf(v[1], v[2]))
                    else -> Double.NaN
                }
            }
            override fun collect(into: MutableSet<String>) = args.forEach { it.collect(into) }
        }

        private fun bool(b: Boolean) = if (b) 1.0 else 0.0

        /** Precedence climbing. Higher binds tighter; ^ is right-associative. */
        private class Parser(val tokens: List<Token>) {
            var at = 0
            var depth = 0

            fun peek(): Token? = tokens.getOrNull(at)
            fun isOp(text: String) = (peek() as? Token.Op)?.text == text

            fun end() {
                if (at < tokens.size) throw IllegalArgumentException("unexpected \"${show(tokens[at])}\"")
            }

            fun expect(text: String) {
                if (!isOp(text)) throw IllegalArgumentException("expected \"$text\"" + (peek()?.let { " before \"${show(it)}\"" } ?: " at the end"))
                at++
            }

            fun show(t: Token) = when (t) {
                is Token.Num -> t.value.toString()
                is Token.Name -> t.text
                is Token.Op -> t.text
            }

            fun expression(minLevel: Int): Node {
                if (++depth > MAX_DEPTH) throw IllegalArgumentException("an expression is nested too deeply")
                try {
                    var left = unary()
                    while (true) {
                        val op = (peek() as? Token.Op)?.text ?: break
                        if (op == "?") {
                            if (minLevel > 0) break
                            at++
                            val yes = expression(0)
                            expect(":")
                            val no = expression(0)
                            left = Ternary(left, yes, no)
                            continue
                        }
                        val level = LEVELS[op] ?: break
                        if (level < minLevel) break
                        at++
                        val right = expression(if (op == "^") level else level + 1)
                        left = Binary(op, left, right)
                    }
                    return left
                } finally {
                    depth--
                }
            }

            fun unary(): Node {
                if (isOp("-") || isOp("+") || isOp("!")) {
                    val op = (peek() as Token.Op).text
                    at++
                    if (++depth > MAX_DEPTH) throw IllegalArgumentException("an expression is nested too deeply")
                    try {
                        // -x^2 is -(x^2), as in maths.
                        return Unary(op, expression(LEVELS.getValue("^")))
                    } finally {
                        depth--
                    }
                }
                return primary()
            }

            fun primary(): Node {
                return when (val t = peek() ?: throw IllegalArgumentException("an expression ends too early")) {
                    is Token.Num -> { at++; Num(t.value) }
                    is Token.Name -> {
                        at++
                        if (isOp("(")) {
                            val arity = FUNCTIONS[t.text] ?: throw IllegalArgumentException(
                                "\"${t.text}\" is not a function; use ${FUNCTIONS.keys.joinToString(", ")}",
                            )
                            at++
                            val args = mutableListOf<Node>()
                            if (!isOp(")")) {
                                args += expression(0)
                                while (isOp(",")) { at++; args += expression(0) }
                            }
                            expect(")")
                            if (args.size !in arity) throw IllegalArgumentException("${t.text}() takes ${arity.first}" +
                                (if (arity.last != arity.first) " to ${arity.last}" else "") + " arguments")
                            Call(t.text, args)
                        } else {
                            CONSTANTS[t.text]?.let { Num(it) } ?: Ref(t.text)
                        }
                    }
                    is Token.Op -> when (t.text) {
                        "(" -> { at++; expression(0).also { expect(")") } }
                        else -> throw IllegalArgumentException("unexpected \"${t.text}\"")
                    }
                }
            }

            companion object {
                val LEVELS = mapOf(
                    "||" to 1, "&&" to 2,
                    "==" to 3, "!=" to 3,
                    "<" to 4, "<=" to 4, ">" to 4, ">=" to 4,
                    "+" to 5, "-" to 5,
                    "*" to 6, "/" to 6, "%" to 6,
                    "^" to 8,
                )
            }
        }
    }
}
