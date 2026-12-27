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

package dev.androidagent.node.local

import dev.androidagent.core.EngineKind
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Delivery
import dev.androidagent.node.PanelButtonView
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.Submit
import dev.androidagent.node.conformance.ToolCallingEngine
import dev.androidagent.node.conformance.tool
import dev.androidagent.node.testkit.ScriptedRun
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `show_ui` panels on the node: the card a UI draws, and `AnswerPanel`. */
@OptIn(ExperimentalCoroutinesApi::class)
class PanelsTest : SubmitNodeTest() {
    private val panel = buildJsonObject {
        put("title", "Pick a size")
        put("blocks", buildJsonArray {
            add(buildJsonObject { put("type", "text"); put("text", "Which one fits?") })
            add(buildJsonObject { put("type", "status"); put("label", "Stock"); put("value", "Both") })
        })
        put("buttons", buildJsonArray {
            add(buildJsonObject { put("id", "small"); put("label", "Small") })
            add(buildJsonObject { put("id", "large"); put("label", "Large") })
        })
    }

    /** A chat whose turn shows the panel and waits; the clock does not move far enough for it to time out. */
    private suspend fun TestScope.chatWithPanel(): Pair<LocalNodeHarness, String> {
        val h = harness(wrap = { ToolCallingEngine(it) })
        val chatId = h.chatOn(EngineKind.CODEX, "panel")
        h.script(chatId, ScriptedRun.build { tool("show_ui", panel); reply("Thanks") })
        h.accepted(Submit(id(), chatId, "Ask me", Delivery.SEND))
        repeat(3) { h.advance(1_000) }
        settle(h)
        return h to chatId
    }

    @Test
    fun `show_ui gives NEEDS_PANEL and a card with the title, text and buttons`() = runTest {
        val (h, chatId) = chatWithPanel()

        assertEquals(ChatStatus.NEEDS_PANEL, h.node.state.value.chats.single { it.id == chatId }.status)
        val card = h.chat(chatId).run.panel
        assertNotNull(card)
        assertEquals("Pick a size", card!!.title)
        assertEquals("Which one fits?\nStock: Both", card.text)
        assertEquals(listOf("small" to "Small", "large" to "Large"), card.buttons.map { it.id to it.label })
        assertTrue(card.buttons.all(PanelButtonView::primary))
    }

    /**
     * M7 of the review: a panel that would outlive its turn waited for an approval no intent can
     * give, and filled the pending list. It is refused at once, with a sentence the model can act on.
     */
    @Test
    fun `a panel that would outlive its turn is refused at once, and nothing waits`() = runTest {
        val h = harness(wrap = { ToolCallingEngine(it) })
        val chatId = h.chatOn(EngineKind.CODEX, "pinned")
        val pinned = buildJsonObject {
            panel.forEach { (key, value) -> if (key != "buttons") put(key, value) }
            put("surface", "floating")
            put("lifetime", "pinned")
        }
        h.script(chatId, ScriptedRun.build { tool("show_ui", pinned); reply("Ok") })
        h.accepted(Submit(id(), chatId, "Pin it", Delivery.SEND))
        repeat(3) { h.advance(1_000) }
        settle(h)
        val (result, _) = h.codex.lastToolResult()
        assertFalse(result.text, result.success)
        assertTrue(result.text, result.text.contains("cannot keep panels outside the chat"))
        assertEquals(dev.androidagent.core.SavedPanelVault.Read.Empty, h.platform.savedPanels.read())
        assertNull(h.chat(chatId).run.panel)
    }

    @Test
    fun `AnswerPanel with a button reaches the tool as its result and clears the card`() = runTest {
        val (h, chatId) = chatWithPanel()
        val card = h.chat(chatId).run.panel!!

        assertEquals(RefusalCode.INVALID, h.refusal(AnswerPanel(id(), chatId, card.id, "medium")))
        assertNotNull(h.chat(chatId).run.panel)
        h.accepted(AnswerPanel(id(), chatId, card.id, "large"))
        settle(h)

        val (result, json) = h.codex.lastToolResult()
        assertTrue(result.text, result.success)
        assertEquals("large", json!!["button"]!!.jsonPrimitive.content)
        assertNull(h.chat(chatId).run.panel)
        h.quiet()
        assertTrue(h.chat(chatId).messages.any { it.text == "Thanks" })
        assertFalse(h.node.state.value.chats.single { it.id == chatId }.status == ChatStatus.NEEDS_PANEL)
    }

    @Test
    fun `an answer to a panel that is gone is NOT_FOUND`() = runTest {
        val (h, chatId) = chatWithPanel()
        val card = h.chat(chatId).run.panel!!

        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerPanel(id(), chatId, "panel-made-up", "large")))
        h.accepted(AnswerPanel(id(), chatId, card.id, "small"))
        settle(h)
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerPanel(id(), chatId, card.id, "small")))
        val other = h.chatOn(EngineKind.CODEX, "other")
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerPanel(id(), other, card.id, "small")))
    }

    @Test
    fun `after a restart the chat has no panel and is not live`() = runTest {
        val (h, chatId) = chatWithPanel()
        val card = h.chat(chatId).run.panel!!

        h.restart()
        h.quiet()

        val chat = h.chat(chatId)
        assertNull(chat.run.panel)
        assertFalse(chat.run.active)
        assertFalse(chat.summary!!.status == ChatStatus.NEEDS_PANEL)
        assertTrue(chat.composer.canSubmit)
        assertEquals(RefusalCode.NOT_FOUND, h.refusal(AnswerPanel(id(), chatId, card.id, "small")))
    }
}
