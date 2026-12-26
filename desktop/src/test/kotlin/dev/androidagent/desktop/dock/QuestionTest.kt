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

package dev.androidagent.desktop.dock

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AnswerApproval
import dev.androidagent.node.AnswerQuestion
import dev.androidagent.node.QuestionCard
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuestionTest {
    private fun AppTest.answers(): List<AnswerQuestion> = sent().filterIsInstance<AnswerQuestion>()

    @Test
    fun `digit 2 sends AnswerQuestion with the second option`() = appTest(busy) {
        open(SampleIds.QUESTION)
        focusCard(DockTags.questionCard)
        press(Key.Two)
        val sent = answers().single()
        assertEquals("מאי", sent.answer)
        assertEquals("question-sample", sent.questionId)
        assertEquals(SampleIds.QUESTION, sent.chatId)
    }

    @Test
    fun `a click on an option sends it at once, once`() = appTest(busy) {
        open(SampleIds.QUESTION)
        compose.onNodeWithTag(DockTags.option(3)).performMouseInput { moveTo(center); press(); release(); press(); release() }
        advance(0)
        assertEquals("יוני", answers().single().answer)
    }

    @Test
    fun `a screen reader hears each option with its number`() = appTest(busy) {
        open(SampleIds.QUESTION)
        compose.onNodeWithTag(DockTags.option(2)).assertContentDescriptionEquals("2. מאי")
        compose.onNodeWithTag(DockTags.otherAnswer).assertContentDescriptionEquals("O. Other answer…")
    }

    @Test
    fun `a digit above the number of options does nothing`() = appTest(busy) {
        open(SampleIds.QUESTION)
        focusCard(DockTags.questionCard)
        press(Key.Four, Key.Nine)
        assertEquals(emptyList<AnswerQuestion>(), answers())
    }

    @Test
    fun `O moves the focus to the composer and sends nothing`() = appTest(busy) {
        open(SampleIds.QUESTION)
        focusCard(DockTags.questionCard)
        press(Key.O)
        compose.onNodeWithTag(ComposerTags.field(0)).assertIsFocused()
        assertEquals(emptyList<Any>(), sent().filter { it is AnswerQuestion || it is AnswerApproval })
    }

    /** A keyboard types the letter between the two, and it goes to whatever has the focus. */
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun `O keeps the focus on the card until the key is let go`() = appTest(busy) {
        open(SampleIds.QUESTION)
        focusCard(DockTags.questionCard)
        compose.onNodeWithTag(DockTags.questionCard).performKeyInput { keyDown(Key.O) }
        advance(0)
        compose.onNodeWithTag(DockTags.questionCard).assertIsFocused()
        compose.onNodeWithTag(DockTags.questionCard).performKeyInput { keyUp(Key.O) }
        advance(0)
        compose.onNodeWithTag(ComposerTags.field(0)).assertIsFocused()
    }

    @Test
    fun `K sends the skip only when offered`() = appTest(busy) {
        // A question offers Skip: the contract's AnswerQuestion declines with a null answer.
        open(SampleIds.QUESTION)
        focusCard(DockTags.questionCard)
        press(Key.K)
        assertNull(answers().single().answer)
        // An approval offers no Skip: K on it sends nothing.
        ui.openChat(SampleIds.APPROVAL)
        advance(0)
        advance(DockCardKeys.ARM_MILLIS + 100)
        focusCard(DockTags.approvalCard)
        press(Key.K)
        assertEquals(1, answers().size)
        assertEquals(emptyList<AnswerApproval>(), sent().filterIsInstance<AnswerApproval>())
    }

    @Test
    fun `a Hebrew question is right-aligned with its numbers on the right`() {
        appTest(busy) {
            open(SampleIds.QUESTION)
            val card = compose.boundsOf(DockTags.questionCard)
            val question = compose.boundsOf(DockTags.questionText)
            assertTrue("question $question in card $card", card.right - question.right < question.left - card.left)
            for (n in 1..3) {
                val number = compose.boundsOf(DockTags.optionNumber(n))
                val text = compose.boundsOf(DockTags.optionText(n))
                assertTrue("number $number, text $text", number.left > text.right - 1f)
            }
        }
    }

    @Test
    fun `a click and a drag over a Hebrew question with an English word and a path do not throw`() = appTest(busy) {
        node.setChat(SampleIds.QUESTION) {
            it.copy(run = it.run.copy(question = QuestionCard("question-mixed", "לעדכן את README ב-C:\\Users\\me\\notes.md עם Gradle 8.9?", listOf("כן, ב-docs/README.md", "לא"))))
        }
        open(SampleIds.QUESTION)
        clickEverywhere(DockTags.questionText)
        assertEquals(emptyList<AnswerQuestion>(), answers())
    }

    @Test
    fun `isolate marks in a question are made safe before they are drawn`() = appTest(busy) {
        node.setChat(SampleIds.QUESTION) {
            it.copy(run = it.run.copy(question = QuestionCard("question-iso", "לעדכן את \u2066README.md\u2069 עכשיו?", listOf("\u2067כן\u2069"))))
        }
        open(SampleIds.QUESTION)
        val shown = compose.textOf(DockTags.questionText)
        assertTrue(shown, shown.none { it in '\u2066'..'\u2069' })
        clickEverywhere(DockTags.questionText)
    }

    /** Clicks, double-clicks and drags over every point of [tag], 6 px apart: Compose 1.8.2 throws on an isolate mark there. */
    private fun UiTest.clickEverywhere(tag: String) {
        val node = compose.onNodeWithTag(tag, useUnmergedTree = true)
        val bounds = compose.boundsOf(tag)
        val width = bounds.width.toInt()
        val y = bounds.height / 2
        for (x in 0 until width step 6) {
            val at = Offset(x.toFloat(), y)
            node.performMouseInput { moveTo(at); press(); release() }
            advance(0)
            node.performMouseInput { moveTo(at); press(); release(); advanceEventTime(40); press(); release() }
            advance(0)
            node.performMouseInput { moveTo(Offset(width - 1f, y)); press(); moveTo(at); release() }
            advance(0)
        }
    }
}
