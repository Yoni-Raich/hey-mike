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

package dev.androidagent.uilogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RtlTextTest {
    @Test fun anyHebrewLetterMakesItsLineRightToLeft() {
        assertEquals("\u200FYoni Raich (את/ה)\nTop Secret", withRtlLines("Yoni Raich (את/ה)\nTop Secret"))
        assertEquals("plain", withRtlLines("plain"))
        assertEquals("\u200Fשלום", withRtlLines("\u200Fשלום"))
    }

    @Test fun theComposerMarksEachHebrewLineWhereItStarts() {
        assertEquals(listOf(0, 3), rtlLineStarts("הי\nמה נשמע?\nCan you make it do"))
        assertEquals(listOf(6), rtlLineStarts("hello\nYoni (את/ה)"))
        assertEquals(emptyList<Int>(), rtlLineStarts("plain\ntext"))
    }

    @Test fun aListStandsOnTheSideMostOfItsItemsReadFrom() {
        assertTrue(listReadsRtl(listOf("דנה כהן", "Noa Levi (עבודה)", "Team Standup")))
        assertFalse(listReadsRtl(listOf("Open the file", "Search for שלום", "Save it")))
        assertFalse(listReadsRtl(listOf("one", "two")))
    }

    @Test fun aListHalfInHebrewReadsRightToLeftAndNumbersHaveNoSay() {
        assertTrue(listReadsRtl(listOf("שלום", "hello")))
        assertTrue(listReadsRtl(listOf("1234", "שלום", "5678")))
        assertFalse(listReadsRtl(listOf("1234", "5678")))
        assertFalse(listReadsRtl(emptyList()))
    }

    @Test fun aHebrewWordStaysOnTheLineOfItsNumber() {
        val nbsp = "\u00A0"
        assertEquals(
            "בפרק${nbsp}2 של ריצ'ר, עונה${nbsp}1: קובץ",
            bindNumbersToLabels("בפרק 2 של ריצ'ר, עונה 1: קובץ"),
        )
        // Only after an RTL letter: Latin and digits keep their ordinary spaces.
        assertEquals("season 1 and episode 2", bindNumbersToLabels("season 1 and episode 2"))
        assertEquals("שלום world 5", bindNumbersToLabels("שלום world 5"))
    }

    @Test fun codeKeepsItsSpacesWhenNumbersAreBound() {
        val nbsp = "\u00A0"
        assertEquals("עונה${nbsp}1 `run 2` x 3", bindNumbersToLabels("עונה 1 `run 2` x 3"))
        // A word right before a code span, and the span itself.
        assertEquals("עונה `עונה 1`", bindNumbersToLabels("עונה `עונה 1`"))
        val fenced = "```\nעונה 1\n```\nעונה${nbsp}2"
        assertEquals(fenced, bindNumbersToLabels("```\nעונה 1\n```\nעונה 2"))
    }

    @Test fun theLastLineDecidesWhichSideATextEndsOn() {
        assertTrue(endsRtl("Done.\nהכול מוכן"))
        assertTrue(endsRtl("הכול מוכן\n\n"))
        assertFalse(endsRtl("הכול מוכן\nDone."))
        assertFalse(endsRtl(""))
    }
}
