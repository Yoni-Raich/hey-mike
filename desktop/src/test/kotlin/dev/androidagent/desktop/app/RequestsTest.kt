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


package dev.androidagent.desktop.app

import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.UiRequest
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RequestsTest {
    private val busy: (kotlinx.coroutines.CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.request(request: UiRequest) {
        node.request(request)
        advance(0)
        advance(0)
    }

    private fun AppTest.acknowledged(id: String) {
        assertTrue("$id is acknowledged", sent().filterIsInstance<AcknowledgeRequest>().any { it.requestId == id })
        assertEquals("pending requests", emptyList<UiRequest>(), node.pendingRequests)
    }

    @Test
    fun `OpenChat opens and acknowledges`() = appTest(busy) {
        ui.screen = Screen.Settings(SettingsSection.ABOUT)
        request(UiRequest.OpenChat("r1", SampleIds.DONE))
        assertEquals(SampleIds.DONE, ui.focused?.chatId)
        assertEquals(Screen.Main, ui.screen)
        acknowledged("r1")
    }

    @Test
    fun `OpenSettings accounts opens Engines and accounts`() = appTest(busy) {
        request(UiRequest.OpenSettings("r2", "accounts"))
        assertEquals(Screen.Settings(SettingsSection.ENGINES), ui.screen)
        acknowledged("r2")
    }

    @Test
    fun `OpenSettings nonsense opens General`() = appTest(busy) {
        request(UiRequest.OpenSettings("r3", "nonsense"))
        assertEquals(Screen.Settings(SettingsSection.GENERAL), ui.screen)
        acknowledged("r3")
    }

    @Test
    fun `a Notice becomes a toast for 5 s`() = appTest(busy) {
        ui.openChat(SampleIds.DONE)
        request(UiRequest.Notice("r4", "The queued turn could not start."))
        assertEquals(listOf("The queued turn could not start."), ui.toasts.map { it.text })
        compose.onNodeWithText("The queued turn could not start.").assertExists()
        acknowledged("r4")
        advance(MikeMotion.toast.toLong() - 100)
        assertEquals(1, ui.toasts.size)
        advance(200)
        assertEquals(0, ui.toasts.size)
        advance(MikeMotion.menuOut.toLong())
        assertEquals(0, compose.onAllNodesWithTag(ComponentTags.toast(0)).fetchSemanticsNodes().size)
    }

    @Test
    fun `a request for a chat that is gone is acknowledged and nothing opens`() = appTest(busy) {
        request(UiRequest.OpenChat("r5", "chat-that-is-gone"))
        assertEquals(emptyList<PaneModel>(), ui.panes.toList())
        acknowledged("r5")
        request(UiRequest.Notice("r6", "About a chat that is gone.", chatId = "chat-that-is-gone"))
        assertEquals(0, ui.toasts.size)
        acknowledged("r6")
        request(UiRequest.SeedDraft("r7", "chat-that-is-gone", "hello"))
        acknowledged("r7")
        request(UiRequest.Unrecognized("r8"))
        acknowledged("r8")
    }

    @Test
    fun `a SeedDraft for a chat that exists waits for the composer`() = appTest(busy) {
        request(UiRequest.SeedDraft("r9", SampleIds.IDLE, "Draft from the node"))
        assertEquals(listOf("r9"), ui.seedDrafts.map { it.id })
        assertTrue(sent().none { it is AcknowledgeRequest })
    }

    @Test
    fun `a refused chat intent lands on its pane`() = appTest(busy) {
        ui.openChat(SampleIds.DONE)
        advance(0)
        node.onIntent { intent ->
            if (intent is ChatIntent) dev.androidagent.node.IntentResult.Refused(intent.id, dev.androidagent.node.RefusalCode.BUSY, "No.") else null
        }
        client.perform(dev.androidagent.node.MarkSeen(client.newId(), SampleIds.DONE))
        advance(0)
        advance(0)
        assertEquals("No.", ui.panes[0].refusal?.message)
    }
}
