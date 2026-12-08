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


package dev.androidagent.desktopapp

import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method

class ProductStringsTest {
    private val en = ProductStrings.of(Language.ENGLISH)
    private val he = ProductStrings.of(Language.HEBREW)

    /** Every member of the interface, found by reflection so a new member is checked too. */
    private val members: List<Method> = ProductStrings::class.java.methods
        .filter { it.declaringClass == ProductStrings::class.java && it.returnType == String::class.java }
        .sortedBy { it.name }

    /** Each text a member gives: properties once, functions with 0, 1, 2 and 11, or with "x". */
    private fun texts(strings: ProductStrings, member: Method): List<String> = when {
        member.parameterCount == 0 -> listOf(member.invoke(strings) as String)
        member.parameterTypes.single() == Int::class.javaPrimitiveType -> listOf(0, 1, 2, 11).map { member.invoke(strings, it) as String }
        member.parameterTypes.single() == String::class.java -> listOf(member.invoke(strings, "x") as String)
        else -> error("no sample argument for ${member.name}")
    }

    private fun all(strings: ProductStrings): List<Pair<String, String>> =
        members.flatMap { member -> texts(strings, member).map { member.name to it } }

    @Test
    fun `no member is blank in either language`() {
        assertEquals("the members of the table", 15, members.size)
        for (strings in listOf(en, he)) {
            for ((name, text) in all(strings)) assertFalse("$name is blank", text.isBlank())
        }
    }

    @Test
    fun `Hebrew differs from English except Mike`() {
        val english = all(en)
        val hebrew = all(he)
        for ((e, h) in english.zip(hebrew)) {
            assertNotEquals("${e.first} is not translated", e.second, h.second)
            // The name stays in Latin letters in both.
            if ("Mike" in e.second) assertTrue("${h.first} keeps Mike", "Mike" in h.second)
        }
    }

    @Test
    fun `no text holds a forbidden word`() {
        val forbidden = listOf("cancelled", "canceled", "reverted", "undone", "בוטל", "שוחזר", "הוחזר")
        for ((name, text) in all(en) + all(he)) {
            for (word in forbidden) assertFalse("$name holds $word", text.contains(word, ignoreCase = true))
        }
    }

    @Test
    fun `a reason is isolated left to right`() {
        val reason = """C:\Users\someone\AppData\Local\HeyMike"""
        for (strings in listOf(en, he)) {
            assertTrue(strings.rootProblem(reason).endsWith(Bidi.ltr(reason)))
        }
        assertEquals("Mike could not use its folder. " + Bidi.ltr(reason), en.rootProblem(reason))
        assertEquals("Working · 3", en.trayWorking(3))
        assertEquals("עובד · 3", he.trayWorking(3))
    }
}
