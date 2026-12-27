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


package dev.androidagent.desktop.side

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityTabTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private val messages = listOf(
        message("u1", MessageRole.USER, "Look at the repository"),
        message("t1", MessageRole.TOOL, "Ran git status\nOn branch main\nnothing to commit"),
        message("a1", MessageRole.ASSISTANT, "It is clean."),
        message("t2", MessageRole.TOOL, "Read notes.md"),
        message("u2", MessageRole.USER, "Now run the tests"),
        message("t3", MessageRole.TOOL, "Ran ./gradlew test", state = MessageState.FAILED),
        message("n1", MessageRole.NOTE, "A note"),
        message("t4", MessageRole.TOOL, "Changed Form.kt"),
    )

    private fun AppTest.showActivity(chatId: String = SampleIds.IDLE) {
        ui.openChat(chatId)
        ui.side.open = true
        ui.side.tab = SideTab.ACTIVITY
        advance(0)
    }

    @Test
    fun `the steps are the chat's step messages, newest turn first`() = appTest(busy) {
        val turns = activityTurns(messages)
        assertEquals(listOf(listOf("t3", "t4"), listOf("t1", "t2")), turns.map { turn -> turn.steps.map { it.id } })
        assertEquals(listOf("Now run the tests", "Look at the repository"), turns.map { it.ask })

        node.setChat(SampleIds.IDLE) { it.copy(messages = messages) }
        showActivity()
        val tops = listOf("t3", "t4", "t1", "t2").map { bounds(SideTags.step(it)).top }
        assertEquals("drawn newest turn first, in order within a turn", tops.sorted(), tops)
        compose.onNodeWithTag(SideTags.step("a1")).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.step("n1")).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.step("u1")).assertDoesNotExist()
        // One line each: the first line of the text.
        compose.onNodeWithText("Ran git status").assertExists()
        compose.onNodeWithText("On branch main", substring = true).assertDoesNotExist()
    }

    @Test
    fun `selecting a step shows its whole text, left-to-right also`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(messages = messages) }
        showActivity()
        compose.onNodeWithTag(SideTags.stepDetail).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.step("t2")).performClick()
        advance(0)
        assertEquals("t2", ui.side.selectedStep)
        compose.onNodeWithTag(SideTags.step("t1")).performClick()
        advance(0)
        assertEquals("t1", ui.side.selectedStep)
        compose.onNodeWithTag(SideTags.stepDetail).assertIsDisplayed()
        compose.onNodeWithText("Ran git status\nOn branch main\nnothing to commit").assertIsDisplayed()
        // Left to right: the text starts at the box's left edge, though the window is mirrored.
        val box = bounds(SideTags.stepOutput)
        val text = bounds(SideTags.stepText)
        assertTrue("the text is narrower than its box", text.right < box.right - 20.dp)
        assertTrue("the text sits at the left: $text in $box", text.left - box.left < box.right - text.right)
        // Clicking the selected step again closes it.
        compose.onNodeWithTag(SideTags.step("t1")).performClick()
        advance(0)
        assertEquals(null, ui.side.selectedStep)
        compose.onNodeWithTag(SideTags.stepDetail).assertDoesNotExist()
    }

    @Test
    fun `Copy copies exactly the step's text`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(messages = messages) }
        showActivity()
        compose.onNodeWithTag(SideTags.step("t1")).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.stepCopy).performClick()
        advance(0)
        assertEquals(listOf("Ran git status\nOn branch main\nnothing to commit"), platform.copied)
    }

    @Test
    fun `a step selected from a message group (side model set from outside) is shown and scrolled to`() = appTest(busy) {
        val many = (1..40).flatMap { listOf(message("u$it", MessageRole.USER, "Ask $it"), message("t$it", MessageRole.TOOL, "Step $it")) }
        node.setChat(SampleIds.IDLE) { it.copy(messages = many) }
        showActivity()
        compose.onNodeWithTag(SideTags.step("t40")).assertIsDisplayed()
        // The oldest step is far below; a message group selects it.
        ui.side.selectedStep = "t1"
        advance(0)
        compose.onNodeWithTag(SideTags.step("t1")).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.stepDetail).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.stepText, useUnmergedTree = true).assertTextEquals("Step 1")
    }

    @Test
    fun `an engine's step is worded as in the chat, and its detail is its output alone`() = appTest(busy) {
        val step = message("e1", MessageRole.REMOTE_ACTIVITY, "Command execution\n\nnpm test\nExit code: 0", state = "completed")
        node.setChat(SampleIds.IDLE) { it.copy(messages = listOf(message("u1", MessageRole.USER, "Test it"), step)) }
        showActivity()
        compose.onNodeWithTag(SideTags.step("e1")).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.stepCopy).performClick()
        advance(0)
        assertTrue(platform.copied.single(), "npm test" in platform.copied.single())
        assertTrue("the engine's own title is left out", "Command execution" !in platform.copied.single())
    }

    @Test
    fun `no chat or no steps says Nothing yet`() = appTest(busy) {
        ui.side.open = true
        advance(0)
        compose.onNodeWithText("Nothing yet").assertIsDisplayed()
        node.setChat(SampleIds.IDLE) { it.copy(messages = listOf(message("u1", MessageRole.USER, "Hello"))) }
        showActivity()
        compose.onNodeWithText("Nothing yet").assertIsDisplayed()
    }
}
