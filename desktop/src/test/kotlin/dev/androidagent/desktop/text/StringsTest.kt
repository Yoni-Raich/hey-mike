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
    private val english = texts(MikeStrings.English)

    @Test
    fun `every group of MikeStrings is walked`() {
        val groups = english.keys.map { it.substringBefore('.') }.toSet()
        assertTrue("core", "core" in groups)
        assertTrue("shell", "shell" in groups)
        // Every group is a member, even while it has no text yet: core, shell and the thirteen screen groups.
        val members = MikeStrings::class.java.methods.filter { it.name.startsWith("get") && it.parameterCount == 0 && it.declaringClass == MikeStrings::class.java }
        assertEquals(15, members.size)
        assertTrue("no texts found", english.size > 50)
    }

    @Test
    fun `the interface holds no Hebrew or Arabic letter`() {
        // The owner's ruling: an English interface; only text from a chat reads right to left, by its own letters.
        for ((key, text) in english) {
            assertTrue("$key: '$text'", text.none { Character.UnicodeBlock.of(it) in rtlBlocks })
        }
    }

    @Test
    fun `no member is blank`() {
        for ((key, text) in english) {
            assertTrue("$key is blank", text.isNotBlank())
        }
    }

    @Test
    fun `no text holds a forbidden word`() {
        for ((key, text) in english) {
            assertTrue("$key: '$text'", forbidden(text) == null)
        }
    }

    @Test
    fun `the forbidden-word rule catches what it must`() {
        assertEquals("cancelled", forbidden("Run cancelled"))
        assertEquals("Reverted", forbidden("Reverted 2 files"))
        assertEquals("undone", forbidden("Your changes were undone."))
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
        val outsideTheSentence = text.replace("Steps that already ran are not undone.", "")
        return Regex("(?i)undone").find(outsideTheSentence)?.value
    }

    companion object {
        private val rtlBlocks = setOf(
            Character.UnicodeBlock.HEBREW,
            Character.UnicodeBlock.ARABIC,
            Character.UnicodeBlock.ALPHABETIC_PRESENTATION_FORMS,
            Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
            Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
        )
        private val numbers = listOf(0, 1, 2, 3, 11)

        /** Every text of every group of [strings], by `group.member(arguments)`. */
        fun texts(strings: MikeStrings): Map<String, String> {
            val result = linkedMapOf<String, String>()
            for (getter in getters(strings.javaClass)) {
                val group = getter.invoke(strings)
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
