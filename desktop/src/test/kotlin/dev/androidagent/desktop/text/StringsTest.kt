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

package dev.androidagent.desktop.text

import java.lang.reflect.Method
import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every group of [MikeStrings] passes through these rules: a group added to [MikeStrings] (task A7
 * and phase B) is found by reflection, with no change here. A text is every `String` property,
 * every element of a `List<String>` property, and every function whose parameters are all
 * numbers or strings, called with 0, 1, 2, 3 and 11.
 */
class StringsTest {
    private val english = texts(MikeStrings.of(Language.ENGLISH))
    private val hebrew = texts(MikeStrings.of(Language.HEBREW))

    /**
     * The product and technical names written in Latin letters in both languages: the one list
     * in main code, [LatinNames]. A group whose Hebrew needs another name adds a line there;
     * anything else in Latin letters goes through `Bidi.ltr`. The longest names come first, so
     * `Claude Code` is taken whole.
     */
    private val latinAllowed = Regex("\\b(" + LatinNames.all.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) } + ")\\b")

    @Test
    fun `the Latin allow-list lets through its names and nothing else`() {
        assertEquals("", latinAllowed.replace("Mike", ""))
        assertEquals(" A", latinAllowed.replace("Mike A", ""))
        assertEquals("X", latinAllowed.replace("X", ""))
        assertEquals("Mikes", latinAllowed.replace("Mikes", ""))
        assertEquals(" ו ", latinAllowed.replace("Claude Code ו GitHub", ""))
        assertEquals("Codes", latinAllowed.replace("Codes", ""))
        assertEquals(LatinNames.all.size, LatinNames.all.distinct().size)
    }

    @Test
    fun `every group of MikeStrings is walked`() {
        val groups = texts(MikeStrings.of(Language.ENGLISH)).keys.map { it.substringBefore('.') }.toSet()
        assertTrue("core", "core" in groups)
        assertTrue("shell", "shell" in groups)
        // Every group is a member, even while it has no text yet: language, core, shell and the thirteen screen groups.
        val members = MikeStrings::class.java.methods.filter { it.name.startsWith("get") && it.parameterCount == 0 && it.declaringClass == MikeStrings::class.java }
        assertEquals(16, members.size)
    }

    @Test
    fun `Hebrew counts say one, the pair and the plural`() {
        val he = CoreStringsHe
        assertEquals("צ'אט אחד", he.chats(1))
        assertEquals("שני צ'אטים", he.chats(2))
        assertEquals("3 צ'אטים", he.chats(3))
        assertEquals("שלב אחד", he.steps(1))
        assertEquals("שני שלבים", he.steps(2))
        assertEquals("3 שלבים", he.steps(3))
        assertEquals("11 שלבים", he.steps(11))
        assertEquals("הודעה אחת", he.messages(1))
        assertEquals("שתי הודעות", he.messages(2))
        assertEquals("3 הודעות", he.messages(3))
        assertEquals("אחד צריך אותך", he.needYou(1))
        assertEquals("שניים צריכים אותך", he.needYou(2))
        assertEquals("3 צריכים אותך", he.needYou(3))
        assertEquals("מה שכבר רץ נשאר כפי שהוא.", he.stepsAlreadyRanStay)
        assertTrue(hebrew.values.none { "צעד" in it })
    }

    @Test
    fun `both languages have the same members`() {
        assertEquals(english.keys, hebrew.keys)
        assertTrue("no texts found", english.size > 50)
    }

    @Test
    fun `no member is blank`() {
        for ((key, text) in english + hebrew.mapKeys { "he:${it.key}" }) {
            assertTrue("$key is blank", text.isNotBlank())
        }
    }

    @Test
    fun `Hebrew differs from English`() {
        for ((key, en) in english) {
            val he = hebrew.getValue(key)
            if (he == en) {
                assertTrue("$key is the same in Hebrew: '$he'", latinAllowed.replace(he, "").none { it.isLetter() })
            }
        }
    }

    @Test
    fun `Hebrew holds no Latin letters outside the allow-list and what Bidi ltr wraps`() {
        for ((key, he) in hebrew) {
            val rest = latinAllowed.replace(withoutIsolates(he), "")
            assertTrue("$key holds Latin letters: '$he'", rest.none { it in 'A'..'Z' || it in 'a'..'z' })
        }
    }

    @Test
    fun `no text holds a forbidden word`() {
        for ((key, text) in english + hebrew.mapKeys { "he:${it.key}" }) {
            assertTrue("$key: '$text'", forbidden(text) == null)
        }
    }

    @Test
    fun `the forbidden-word rule catches what it must`() {
        assertEquals("cancelled", forbidden("Run cancelled"))
        assertEquals("Reverted", forbidden("Reverted 2 files"))
        assertEquals("undone", forbidden("Your changes were undone."))
        assertEquals("בוטל", forbidden("הצעד בוטל"))
        assertEquals("שוחזר", forbidden("הקובץ שוחזר"))
        assertEquals("הוחזר", forbidden("המצב הוחזר"))
        assertEquals(null, forbidden("Cancel"))
        assertEquals(null, forbidden("Stopped by you. Steps that already ran are not undone."))
    }

    @Test
    fun `no English text ends with a space or has two spaces`() {
        for ((key, text) in english) {
            assertTrue("$key: '$text'", !text.startsWith(' ') && !text.endsWith(' ') && "  " !in text)
            assertTrue("$key: '$text'", '\n' !in text && '\t' !in text)
        }
    }

    private fun forbidden(text: String): String? {
        Regex("(?i)\\b(cancell?ed|reverted)\\b").find(text)?.let { return it.value }
        Regex("בוטל|שוחזר|הוחזר").find(text)?.let { return it.value }
        val outsideTheSentence = text.replace("Steps that already ran are not undone.", "")
        return Regex("(?i)undone").find(outsideTheSentence)?.value
    }

    // What `Bidi` wraps (an embedding, LRE or RLE to PDF; isolates in older text) is a value, not a word of the sentence.
    private fun withoutIsolates(text: String): String =
        Regex("[\u202A\u202B][^\u202C]*\u202C|[\u2066\u2067\u2068][^\u2069]*\u2069").replace(text, "")

    companion object {
        private val numbers = listOf(0, 1, 2, 3, 11)

        /** Every text of every group of [strings], by `group.member(arguments)`. */
        fun texts(strings: MikeStrings): Map<String, String> {
            val result = linkedMapOf<String, String>()
            for (getter in getters(strings.javaClass)) {
                val group = getter.invoke(strings)
                if (group is Language) continue
                collect(getter.name.removePrefix("get").replaceFirstChar(Char::lowercaseChar), group, result)
            }
            return result
        }

        private fun collect(groupName: String, group: Any, into: MutableMap<String, String>) {
            val methods = group.javaClass.methods
                .filter { it.declaringClass != Any::class.java && !Modifier.isStatic(it.modifiers) }
                .sortedBy { it.name + it.parameterCount }
            for (method in methods) {
                val types = method.parameterTypes
                when {
                    types.isEmpty() && method.returnType == String::class.java ->
                        into["$groupName.${method.name}"] = method.invoke(group) as String
                    types.isEmpty() && List::class.java.isAssignableFrom(method.returnType) ->
                        (method.invoke(group) as List<*>).forEachIndexed { i, item ->
                            into["$groupName.${method.name}[$i]"] = item as String
                        }
                    types.isNotEmpty() && method.returnType == String::class.java && types.all(::isSimple) ->
                        for (n in numbers) {
                            into["$groupName.${method.name}($n)"] = method.invoke(group, *types.map { arg(it, n) }.toTypedArray()) as String
                        }
                }
            }
        }

        private fun getters(type: Class<*>): List<Method> = type.methods
            .filter { it.name.startsWith("get") && it.parameterCount == 0 && it.declaringClass == type }
            .sortedBy { it.name }

        private fun isSimple(type: Class<*>) =
            type == Int::class.javaPrimitiveType || type == Long::class.javaPrimitiveType || type == String::class.java

        private fun arg(type: Class<*>, n: Int): Any = when (type) {
            Int::class.javaPrimitiveType -> n
            Long::class.javaPrimitiveType -> n.toLong()
            else -> n.toString()
        }
    }
}
