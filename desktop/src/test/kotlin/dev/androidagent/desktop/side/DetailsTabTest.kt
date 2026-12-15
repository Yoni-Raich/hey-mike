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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.FileChange
import dev.androidagent.node.HelperStatus
import dev.androidagent.node.MessageRole
import dev.androidagent.node.NodeKind
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.StopChat
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailsTabTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.showDetails(chatId: String) {
        ui.openChat(chatId)
        ui.side.open = true
        ui.side.tab = SideTab.DETAILS
        advance(0)
    }

    @Test
    fun `it shows the node name, the thread id and the chat id, each copyable`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(engineThreadId = "thread-7f3a") }
        showDetails(SampleIds.IDLE)
        compose.onNodeWithText("This computer · Desk").assertIsDisplayed()
        compose.onNodeWithText("thread-7f3a", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithText(SampleIds.IDLE, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.copyNodeName).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.copyThreadId).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.copyChatId).performClick()
        advance(0)
        assertEquals(listOf("Desk", "thread-7f3a", SampleIds.IDLE), platform.copied)
    }

    @Test
    fun `a helper's Stop sends StopChat with the helper's id and is absent for a finished helper`() = appTest(busy) {
        showDetails(SampleIds.HELPERS)
        compose.onNodeWithTag(SideTags.helper("helper-a")).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.helperStop("helper-a")).performClick()
        advance(0)
        assertEquals(SampleIds.HELPER_A, lastSent<StopChat>().chatId)
        node.setChat(SampleIds.HELPERS) { chat ->
            chat.copy(helpers = chat.helpers.map { if (it.id == "helper-a") it.copy(status = HelperStatus.COMPLETED, active = false) else it })
        }
        advance(0)
        compose.onNodeWithTag(SideTags.helper("helper-a")).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.helperStop("helper-a")).assertDoesNotExist()
        compose.onNodeWithTag(SideTags.helperStop("helper-b")).assertIsDisplayed()
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(busy) {
        val en = MikeStrings.English
        assertNull(changeMark(FileChange.UNKNOWN))
        assertEquals(en.side.statusUnknown, helperStatusText("a status from a newer node", en))
        assertEquals(en.side.engineUnknown, engineName(Engine.UNKNOWN, en))
        assertEquals("Antigravity", engineName(Engine.ANTIGRAVITY, en))
        assertEquals(en.side.notReady, engineReason(EngineState(Engine.CODEX, runtime = RuntimeView(stage = RuntimeStage.UNKNOWN)), en))
        assertEquals(en.side.notReady, engineReason(EngineState(Engine.CODEX, runtime = RuntimeView(stage = RuntimeStage.READY), signIn = SignIn.Unrecognized), en))
        assertNull(engineReason(EngineState(Engine.CODEX, runtime = RuntimeView(stage = RuntimeStage.READY), signIn = SignIn.SignedIn("me")), en))
        assertEquals(en.side.notInstalled, engineReason(null, en))
        assertEquals("Desk", nodeLine(NodeKind.UNKNOWN, local = true, name = "Desk", en))
        assertEquals("This computer · Desk", nodeLine(NodeKind.DESKTOP, local = true, name = "Desk", en))
        assertEquals("xhigh2", en.side.effort("xhigh2"))
        assertEquals("Extra High", en.side.effort("xhigh"))
        assertTrue(activityTurns(listOf(message("x", "a-role-from-later", "?"))).isEmpty())

        // Drawn: an engine no picker offers, a helper status no build knows, a message state no build knows.
        node.setChat(SampleIds.HELPERS) { chat ->
            chat.copy(
                selection = chat.selection.copy(engine = Engine.UNKNOWN),
                helpers = chat.helpers.map { it.copy(status = "paused-by-later-build", active = true) },
                messages = chat.messages + message("odd", MessageRole.TOOL, "A step in a later state", state = "later-state"),
            )
        }
        showDetails(SampleIds.HELPERS)
        compose.onNode(
            hasText(en.side.engineUnknown) and hasAnyAncestor(hasTestTag(SideTags.details)),
        ).assertIsDisplayed()
        compose.onNodeWithTag(SideTags.helperStop("helper-a")).assertDoesNotExist()
        ui.side.tab = SideTab.ACTIVITY
        advance(0)
        assertNotNull(compose.onNodeWithTag(SideTags.step("odd")).assertIsDisplayed())
    }
}
