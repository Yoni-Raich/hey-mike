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

class EmbeddedRunsTest {
    private val isolates = '\u2066'..'\u2069'

    @Test fun aLeftToRightRunIsEmbeddedAndClosedWithTheMarkOfItsLine() {
        assertEquals("\u200F\u202A~/.codex\u202C\u200F", embedLtr("~/.codex", rtlLine = true))
        assertEquals("\u200E\u202A~/.codex\u202C\u200E", embedLtr("~/.codex", rtlLine = false))
    }

    @Test fun aRunOfItsOwnDirectionTakesItFromItsFirstStrongLetter() {
        assertEquals("\u200E\u202Bבאיזה חודש?\u202C\u200E", embedOwn("באיזה חודש?", rtlLine = false))
        assertEquals("\u200F\u202AFix the build\u202C\u200F", embedOwn("Fix the build", rtlLine = true))
        assertEquals("\u200E\u202A12:30\u202C\u200E", embedOwn("12:30", rtlLine = false))
        assertEquals("\u200F\u202B(שלום) world\u202C\u200F", embedOwn("(שלום) world", rtlLine = true))
    }

    @Test fun theLeadAndTheTailHaveAFixedLength() {
        for (rtl in listOf(true, false)) {
            for (text in listOf("", "a", "שלום", "C:\\x")) {
                assertEquals(EMBED_LEAD + text.length + EMBED_TAIL, embedLtr(text, rtl).length)
                assertEquals(EMBED_LEAD + text.length + EMBED_TAIL, embedOwn(text, rtl).length)
                assertEquals(text, embedOwn(text, rtl).substring(EMBED_LEAD, EMBED_LEAD + text.length))
            }
        }
    }

    @Test fun noRunEverHoldsAnIsolate() {
        val text = "a \u2066b\u2069 \u2068שלום\u2069 \u2067c\u2069"
        assertFalse(embedLtr(text, true).any { it in isolates })
        assertFalse(embedOwn(text, false).any { it in isolates })
    }

    @Test fun isolatesBecomeTheEmbeddingOfTheSameDirectionAndTheLengthStays() {
        val text = "x \u2066a\u2069 \u2067b\u2069 \u2068שלום\u2069 \u2068abc\u2069"
        val safe = isolatesToEmbeddings(text)
        assertEquals(text.length, safe.length)
        assertEquals("x \u202Aa\u202C \u202Bb\u202C \u202Bשלום\u202C \u202Aabc\u202C", safe)
        assertEquals("plain", isolatesToEmbeddings("plain"))
    }

    @Test fun copiedTextLosesEveryMarkAndKeepsEverythingElse() {
        val marked = "\u200F\u202Aa\u00A0b\u202C\u200E \u2066c\u2069\u2060\u061C \u202Bd\u202C\u202D\u202E"
        assertEquals("a b c d", withoutDirectionMarks(marked))
        assertEquals("שלום, world 1/2", withoutDirectionMarks("שלום, world 1/2"))
    }

    @Test fun theFirstStrongLetterDecides() {
        assertTrue(firstStrongIsRtl("12 שלום abc"))
        assertFalse(firstStrongIsRtl("12 abc שלום"))
        assertFalse(firstStrongIsRtl("12:30"))
        assertTrue(firstStrongIsRtl("مرحبا"))
    }
}
