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


package dev.androidagent.desktop.messages

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ChatMessageView
import dev.androidagent.node.MessageRole
import dev.androidagent.node.MessageState
import dev.androidagent.node.RunResult
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityGroupTest {
    private val chatId = SampleIds.IDLE

    @Test
    fun `a finished group is closed and says 4 steps`() = appTest({ SampleNodes.busy() }) {
        steps(4, live = false)
        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).assertTextContains("4 steps")
        assertEquals(0, (1..4).count { exists(MessagesTags.step("s$it")) })

        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).performClick()
        advance(0)
        assertEquals(4, (1..4).count { exists(MessagesTags.step("s$it")) })
        assertTrue("s1" in ui.panes[0].expanded)
    }

    @Test
    fun `a live group shows the newest four and the running line`() = appTest({ SampleNodes.busy() }) {
        steps(6, live = true)
        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).assertTextContains("6 steps")
        assertEquals(listOf(false, false, true, true, true, true), (1..6).map { exists(MessagesTags.step("s$it")) })
        compose.onNodeWithTag(MessagesTags.running).assertIsDisplayed().assertTextContains("Checking the phone", substring = true)
        compose.onNodeWithTag(MessagesTags.earlier("s1")).assertTextContains("2 earlier steps")

        // Opened, it shows them all and counts none.
        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).performClick()
        advance(0)
        assertEquals(6, (1..6).count { exists(MessagesTags.step("s$it")) })
        assertFalse(exists(MessagesTags.earlier("s1")))
    }

    @Test
    fun `an engine's steps read as on the phone`() = appTest({ SampleNodes.busy() }) {
        fun engine(id: String, text: String) = ChatMessageView(id, MessageRole.REMOTE_ACTIVITY, text, SampleNodes.NOW, state = "completed")
        node.setChat(chatId) {
            it.copy(
                messages = listOf(user(1), engine("s1", "Command execution\n\nnpm test\nExit code: 0"), engine("s2", "Command execution\n\nnpm run lint")),
                run = RunView(stage = RunStage.THINKING, runId = "r", status = "Running a command", startedAt = SampleNodes.NOW),
            )
        }
        ui.openChat(chatId)
        advance(0)
        advance(0)
        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).assertTextContains("Working", substring = true)
        compose.onNodeWithTag(MessagesTags.step("s1")).assertTextContains("npm test", substring = true)
        compose.onNodeWithTag(MessagesTags.running).assertTextContains("Running a command")
    }

    @Test
    fun `Ctrl+E toggles the group nearest the view's end`() = appTest({ SampleNodes.busy() }) {
        node.setChat(chatId) {
            it.copy(
                messages = listOf(user(1), tool("a1"), tool("a2"), reply(2), tool("b1"), tool("b2"), reply(3)),
                run = RunView(result = RunResult.COMPLETED),
            )
        }
        ui.openChat(chatId)
        advance(0)
        advance(0)
        compose.onNodeWithTag(MessagesTags.list(0)).performSemanticsAction(SemanticsActions.RequestFocus)
        advance(0)
        ctrlE()
        assertEquals(setOf("b1"), ui.panes[0].expanded.toSet())
        ctrlE()
        assertEquals(emptySet<String>(), ui.panes[0].expanded.toSet())
    }

    @Test
    fun `a click on a step selects it in the side model`() = appTest({ SampleNodes.busy() }) {
        steps(3, live = false)
        ui.side.open = false
        ui.side.tab = SideTab.FILES
        compose.onNodeWithTag(MessagesTags.groupHeader("s1")).performClick()
        advance(0)
        // The group grows as it opens; a step can be clicked once it is inside.
        advance(400)
        compose.onNodeWithTag(MessagesTags.step("s2")).performClick()
        advance(0)
        assertEquals("s2", ui.side.selectedStep)
        assertEquals(SideTab.ACTIVITY, ui.side.tab)
        assertTrue(ui.side.open)
    }

    @Test
    fun `a failed step is marked`() = appTest({ SampleNodes.busy() }) {
        node.setChat(chatId) {
            it.copy(messages = listOf(user(1), tool("s1"), tool("s2").copy(state = MessageState.FAILED)), run = RunView(result = RunResult.COMPLETED))
        }
        ui.openChat(chatId)
        ui.panes[0].expanded += "s1"
        advance(0)
        advance(0)
        compose.onNodeWithTag(MessagesTags.step("s2")).assertIsDisplayed()
        assertFalse(exists(MessagesTags.running))
    }

    private fun AppTest.steps(count: Int, live: Boolean) {
        node.setChat(chatId) {
            it.copy(
                messages = listOf(user(1)) + (1..count).map { n -> tool("s$n") },
                run = if (live) {
                    RunView(stage = RunStage.TOOL, runId = "r", status = "device status", tool = "device_status", startedAt = SampleNodes.NOW)
                } else {
                    RunView(result = RunResult.COMPLETED)
                },
            )
        }
        ui.openChat(chatId)
        advance(0)
        advance(0)
    }

    private fun AppTest.ctrlE() {
        compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.E) } }
        advance(0)
    }

    private fun AppTest.exists(tag: String) = compose.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()

    private fun user(n: Int) = ChatMessageView("u$n", MessageRole.USER, "Ask $n", SampleNodes.NOW)
    private fun reply(n: Int) = ChatMessageView("r$n", MessageRole.ASSISTANT, "Answer $n", SampleNodes.NOW)
    private fun tool(id: String) = ChatMessageView(id, MessageRole.TOOL, "Ran step $id", SampleNodes.NOW)
}
