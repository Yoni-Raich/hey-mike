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

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RecentFolder
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.settings.SettingsTab

class NewChatTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
    private val recipes = "C:\\Users\\me\\projects\\recipe-box"
    private val garden = "C:\\Users\\me\\projects\\garden-planner"
    private val oldSite = "C:\\Users\\me\\projects\\old-site"

    private fun AppTest.openPicker() {
        ui.open(Surface.NewChat)
        advance(0)
        compose.onNodeWithTag(SideTags.newChatPicker).assertIsDisplayed()
    }

    private fun AppTest.enterOn(tag: String) {
        compose.onNodeWithTag(tag).requestFocus()
        advance(0)
        compose.onRoot().performKeyInput { pressKey(Key.Enter) }
        advance(0)
    }

    private fun AppTest.created(): List<CreateChat> = sent().filterIsInstance<CreateChat>()

    @Test
    fun `Enter on a recent folder sends CreateChat with that folder and the default engine`() = appTest(busy) {
        openPicker()
        compose.onNodeWithText("recipe-box").assertIsDisplayed()
        compose.onNodeWithText("garden-planner").assertIsDisplayed()
        enterOn(SideTags.place(recipes))
        val sent = created().single()
        assertEquals(recipes, sent.folder)
        assertEquals(node.state.value.settings.defaultEngine, sent.engine)
        // The node made the chat at once: it opens in the focused pane, and the picker closes.
        val made = node.state.value.chats.first { it.blank && it.folder?.path == recipes }.id
        assertEquals(made, ui.focused?.chatId)
        assertNull(ui.surface)
    }

    @Test
    fun `General chat sends CreateChat with no folder`() = appTest(busy) {
        openPicker()
        compose.onNodeWithTag(SideTags.placeGeneral).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.placeGeneral).assertIsSelected()
        compose.onNodeWithTag(SideTags.pickerStart).performClick()
        advance(0)
        val sent = created().single()
        assertNull(sent.folder)
        assertEquals(Engine.CODEX, sent.engine)
    }

    @Test
    fun `a chat started from Settings is the one on the screen`() = appTest(busy) {
        ui.screen = Screen.Settings(SettingsTab.DEVICES)
        advance(0)
        openPicker()
        enterOn(SideTags.place(recipes))
        val made = node.state.value.chats.first { it.blank && it.folder?.path == recipes }.id
        assertEquals(made, ui.focused?.chatId)
        assertEquals(Screen.Main, ui.screen)
    }

    @Test
    fun `the new chat opens when it appears in the state, by the id of the accepted result, and not before`() = appTest(busy) {
        node.onIntent { intent -> if (intent is CreateChat) IntentResult.Accepted(intent.id, "chat-made-later") else null }
        ui.openChat(SampleIds.IDLE)
        openPicker()
        enterOn(SideTags.place(garden))
        assertEquals(1, created().size)
        assertEquals("not before it is in the state", SampleIds.IDLE, ui.focused?.chatId)
        assertEquals(Surface.NewChat, ui.surface)
        node.setChat("chat-made-later") {
            it.copy(
                summary = ChatSummary(
                    id = "chat-made-later", title = "New chat", homeNodeId = "node-sample", engine = Engine.CODEX,
                    createdAt = SampleNodes.NOW, lastActivityAt = SampleNodes.NOW, blank = true, status = ChatStatus.IDLE,
                ),
            )
        }
        advance(0)
        assertEquals("chat-made-later", ui.focused?.chatId)
        assertNull(ui.surface)
    }

    @Test
    fun `a refused CreateChat keeps the picker open and shows the node's message`() = appTest(busy) {
        node.onIntent { intent ->
            if (intent is CreateChat) IntentResult.Refused(intent.id, RefusalCode.NOT_ALLOWED, "That folder cannot be used from here.") else null
        }
        openPicker()
        enterOn(SideTags.place(recipes))
        assertEquals(Surface.NewChat, ui.surface)
        compose.onNodeWithTag(SideTags.pickerRefusal).assertTextEquals("That folder cannot be used from here.")
        compose.onNodeWithTag(SideTags.newChatPicker).assertIsDisplayed()
        assertEquals("said once, in the picker: no toast (task W, A7)", emptyList<String>(), ui.toasts.map { it.text })
    }

    @Test
    fun `a missing folder cannot be chosen`() = appTest(busy) {
        node.setState { it.copy(recentFolders = it.recentFolders + RecentFolder(oldSite, "old-site", SampleNodes.NOW - 60_000 * 30)) }
        openPicker()
        compose.onNodeWithText("old-site").assertIsDisplayed()
        compose.onNodeWithTag(SideTags.place(oldSite)).performClick()
        advance(0)
        compose.onNodeWithTag(SideTags.place(oldSite)).assertIsNotSelected()
        enterOn(SideTags.place(oldSite))
        assertEquals(emptyList<CreateChat>(), created())
        assertEquals(Surface.NewChat, ui.surface)
    }

    @Test
    fun `a picked folder outside the recent list is sent as picked`() = appTest(busy) {
        platform.folder = "D:\\Work\\kitchen plans\\שיפוץ"
        openPicker()
        compose.onNodeWithTag(SideTags.placeChoose).performClick()
        advance(0)
        assertEquals("D:\\Work\\kitchen plans\\שיפוץ", created().single().folder)
        // Cancelled: nothing is sent.
        platform.folder = null
        openPicker()
        compose.onNodeWithTag(SideTags.placeChoose).performClick()
        advance(0)
        assertEquals(1, created().size)
    }

    @Test
    fun `Ctrl+Shift+N sends CreateChat at once with the last engine and folder`() = sideAppTest(busy) {
        openPicker()
        compose.onNodeWithTag(SideTags.pickerEngine).performClick()
        advance(0)
        compose.onNodeWithTag(ComponentTags.menuItem(1, SideTags.pickerEngineMenu)).performClick()
        advance(MikeMotion.menuOut.toLong())
        enterOn(SideTags.place(garden))
        assertEquals(CreateChat(created()[0].id, Engine.CLAUDE, garden), created()[0])
        advance(MikeMotion.menuOut.toLong())
        compose.onRoot().performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
        advance(0)
        assertEquals(2, created().size)
        assertEquals(Engine.CLAUDE, created()[1].engine)
        assertEquals(garden, created()[1].folder)
        assertNull("no picker", ui.surface)
    }

    @Test
    fun `closing a blank chat's pane sends CloseBlankChat, closing a started chat's pane sends nothing`() =
        sideAppTest({ SampleNodes.edgeCases() }) {
            ui.openChat(SampleIds.IDLE)
            ui.openChat(SampleIds.EDGE_BLANK, newPane = true)
            ui.openChat(SampleIds.DONE, newPane = true)
            advance(0)
            ui.closePane(ui.paneOf(SampleIds.DONE))
            advance(0)
            assertEquals(emptyList<CloseBlankChat>(), sent().filterIsInstance<CloseBlankChat>())
            ui.closePane(ui.paneOf(SampleIds.EDGE_BLANK))
            advance(0)
            assertEquals(SampleIds.EDGE_BLANK, lastSent<CloseBlankChat>().chatId)
            assertTrue(node.state.value.chats.none { it.id == SampleIds.EDGE_BLANK })
            assertEquals(1, sent().filterIsInstance<CloseBlankChat>().size)
        }
}
