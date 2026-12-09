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

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Text selection in a reply. Compose 1.8.2 throws `Directionality #22 is not defined` when a click
 * lands in text holding an isolate mark (U+2066 to U+2069); the renderer keeps them out (see
 * `Inline.kt`). These tests click, double-click and drag over every part of mixed lines.
 */
class SelectionTest {
    private val mixed = "בדקתי את ./src/main/App.kt עם Gradle ומצאתי 3 שגיאות ב-`build.gradle.kts` וב-C:\\work\\notes.md."

    /** Clicks, double-clicks and drags from the start of the line to every point of [tag], 4 px apart. */
    private fun UiTest.clickEverywhere(tag: String) {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true)
        val bounds = compose.boundsOf(tag)
        val width = bounds.width.toInt()
        val lines = (bounds.height / 24f).toInt().coerceAtLeast(1)
        for (line in 0 until lines) {
            val y = 12f + line * 24f
            for (x in 0 until width step 4) {
                val at = Offset(x.toFloat(), y)
                node.performMouseInput { moveTo(at); press(); release() }
                advance(0)
                node.performMouseInput { moveTo(at); press(); release(); advanceEventTime(40); press(); release() }
                advance(0)
                node.performMouseInput { moveTo(Offset(width - 1f, 12f)); press(); moveTo(at); release() }
                advance(0)
            }
        }
    }

    @Test
    fun `a click and a drag anywhere over a Hebrew line with an English word, a number and a path do not throw`() = uiTest(800, 400) {
        showReply(Language.HEBREW) { MarkdownText(mixed) }
        clickEverywhere(MarkdownTags.block("0"))
    }

    @Test
    fun `isolate marks that arrive in a reply are made safe to click`() = uiTest(800, 400) {
        showReply { MarkdownText("הקובץ ${Bidi.ltr("./gradlew :core:test")} נכשל ${Bidi.auto("שלום")} פעמיים") }
        val drawn = compose.layoutOf(MarkdownTags.block("0")).layoutInput.text.text
        assertFalse("no isolate is drawn: $drawn", drawn.any { it in '\u2066'..'\u2069' })
        clickEverywhere(MarkdownTags.block("0"))
    }

    @Test
    fun `copied text has no invisible marks in it`() {
        val clipboard = RecordingClipboard()
        uiTest(800, 400) {
            showReply(Language.HEBREW, clipboard) { MarkdownText("$mixed\n\n- פריט 1\n- Team Standup") }
            val tag = MarkdownTags.block("0")
            val drawn = compose.layoutOf(tag).layoutInput.text.text
            assertTrue("the drawn line holds the renderer's marks", drawn.any { it == Marks.LRE || it == '\u200F' || it == '\u00A0' })
            val node = compose.onNodeWithTag(tag, useUnmergedTree = true)
            val width = compose.boundsOf(tag).width
            val height = compose.boundsOf(tag).height
            // Select the whole paragraph, from its first line's right end (its start) to its last line's left end.
            node.performMouseInput { moveTo(Offset(width - 1f, 4f)); press(); moveTo(Offset(width / 2, height / 2)); moveTo(Offset(1f, height - 4f)); release() }
            advance(0)
            node.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
            advance(0)
        }
        val copied = clipboard.texts.lastOrNull()
        assertTrue("something was copied", copied != null)
        assertFalse("no invisible marks: ${copied!!.map { "%04x".format(it.code) }}", INVISIBLE.containsMatchIn(copied))
        assertEquals("בדקתי את ./src/main/App.kt עם Gradle ומצאתי 3 שגיאות ב-build.gradle.kts וב-C:\\work\\notes.md.", copied)
    }

    @Test
    fun `the clipboard cleaner takes out every mark and keeps everything else`() {
        val marked = "\u202A./gradlew\u202C\u200F עונה\u00A01 \u2066x\u2069 \u200Eשלום\u061C"
        assertEquals("./gradlew עונה 1 x שלום", Marks.clean(marked))
        assertEquals("plain text, kept", Marks.clean("plain text, kept"))
    }

    @Test
    fun `a code block's Copy puts the code on the clipboard`() {
        val clipboard = RecordingClipboard()
        uiTest {
            showReply(clipboard = clipboard) { MarkdownText("```kotlin\nval x = 1\n```") }
            compose.onNodeWithTag(MarkdownTags.codeCopy, useUnmergedTree = true).performMouseInput { moveTo(center); press(); release() }
            advance(0)
        }
        assertEquals(listOf("val x = 1"), clipboard.texts)
    }
}
