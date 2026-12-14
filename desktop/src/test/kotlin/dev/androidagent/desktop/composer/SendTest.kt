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

package dev.androidagent.desktop.composer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.requestFocus
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.ChatState
import dev.androidagent.node.Draft
import dev.androidagent.node.UiRequest
import dev.androidagent.node.Delivery
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    private fun ScriptedNode.chatNow(id: String): ChatState {
        var out: ChatState? = null
        setChat(id) { it.also { chat -> out = chat } }
        return out!!
    }

    @Test
    fun `Enter sends Submit with the text, a fresh id and delivery from the composer state, and the field is empty at once`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("Plan the week")
        press(Key.Enter)
        assertEquals("the field clears at the press", "", text())
        advance(0)
        val submit = lastSent<Submit>()
        assertEquals("Plan the week", submit.text)
        assertEquals(SampleIds.IDLE, submit.chatId)
        assertEquals(node.chatNow(SampleIds.IDLE).composer.delivery, submit.delivery)
        assertEquals(Delivery.SEND, submit.delivery)
        assertTrue("a fresh id", sent().count { it.id == submit.id } == 1)
    }

    @Test
    fun `Shift+Enter adds a line and sends nothing`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("first")
        press(Key.Enter, shift = true)
        advance(0)
        type("second")
        assertEquals("first\nsecond", text())
        assertTrue(sent().none { it is Submit })
    }

    @Test
    fun `with the preference, Enter adds a line and Ctrl+Enter sends`() = appTest(busy, prefs = UiPrefs(sendWithCtrlEnter = true)) {
        open(SampleIds.IDLE)
        type("line one")
        press(Key.Enter)
        advance(0)
        assertEquals("line one\n", text())
        assertTrue(sent().none { it is Submit })
        type("line two")
        press(Key.Enter, ctrl = true)
        advance(0)
        assertEquals("line one\nline two", lastSent<Submit>().text)
        assertEquals("", text())
    }

    @Test
    fun `an empty or blank text sends nothing`() = appTest(busy) {
        open(SampleIds.IDLE)
        focusField()
        press(Key.Enter)
        advance(0)
        type("   ")
        press(Key.Enter)
        advance(0)
        assertTrue(sent().none { it is Submit })
        assertEquals("   ", text())
    }

    @Test
    fun `canSubmit false sends nothing and keeps the text`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(composer = it.composer.copy(canSubmit = false)) }
        open(SampleIds.IDLE)
        type("keep me")
        press(Key.Enter)
        advance(0)
        assertTrue(sent().none { it is Submit })
        assertEquals("keep me", text())
    }

    @Test
    fun `a refusal shows the node's message for 6 s and restores the text`() = appTest(busy) {
        node.onIntent { if (it is Submit) IntentResult.Refused(it.id, RefusalCode.BUSY, "The chat is busy.") else null }
        open(SampleIds.IDLE)
        type("Try this")
        press(Key.Enter)
        advance(0)
        advance(0)
        assertEquals("the text comes back", "Try this", text())
        compose.onNodeWithTag(ComposerTags.refusal(0)).assertTextContains("The chat is busy.", substring = true)
        advance(REFUSAL_MILLIS - 100)
        compose.onNodeWithTag(ComposerTags.refusal(0)).assertExists()
        advance(200)
        compose.onNodeWithTag(ComposerTags.refusal(0)).assertDoesNotExist()
        assertNull(ui.panes[0].refusal)
    }

    @Test
    fun `a refusal does not restore when the user typed after the press`() = appTest(busy) {
        val gate = CompletableDeferred<Unit>()
        node.onIntent {
            if (it is Submit) {
                gate.await()
                IntentResult.Refused(it.id, RefusalCode.BUSY, "No.")
            } else {
                null
            }
        }
        open(SampleIds.IDLE)
        type("old text")
        press(Key.Enter)
        advance(0)
        type("new")
        gate.complete(Unit)
        advance(0)
        advance(0)
        assertEquals("new", text())
    }

    @Test
    fun `the turn is what it was at the key press`() = appTest(busy) {
        val gate = CompletableDeferred<Unit>()
        node.onIntent { if (it is Submit) { gate.await(); null } else null }
        open(SampleIds.IDLE)
        type("as pressed")
        press(Key.Enter)
        // The node changes between the press and the result.
        node.setChat(SampleIds.IDLE) { it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.STEER, Delivery.QUEUE))) }
        advance(0)
        gate.complete(Unit)
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals(1, submits.size)
        assertEquals("as pressed", submits.single().text)
        assertEquals(Delivery.SEND, submits.single().delivery)
    }

    @Test
    fun `two Enters send two Submits with different ids, in order`() = appTest(busy) {
        open(SampleIds.IDLE)
        type("one")
        press(Key.Enter)
        type("two")
        press(Key.Enter)
        advance(0)
        val submits = sent().filterIsInstance<Submit>()
        assertEquals(listOf("one", "two"), submits.map { it.text })
        assertNotEquals(submits[0].id, submits[1].id)
    }

    @Test
    fun `when answersRequest the button says Answer and still sends Submit`() = appTest(busy) {
        open(SampleIds.QUESTION)
        assertTrue(node.chatNow(SampleIds.QUESTION).composer.answersRequest)
        compose.onNodeWithTag(ComposerTags.send(0)).assertContentDescriptionEquals("Answer")
        type("The second one")
        press(Key.Enter)
        advance(0)
        assertEquals("The second one", lastSent<Submit>().text)
    }

    @Test
    fun `Up in an empty field recalls the last user message, and does nothing in a field with text`() = appTest(busy) {
        open(SampleIds.IDLE)
        val last = node.chatNow(SampleIds.IDLE).messages.last { it.role == MessageRole.USER }.text
        focusField()
        press(Key.DirectionUp)
        advance(0)
        assertEquals(last, text())
        ui.panes[0].composer = androidx.compose.ui.text.input.TextFieldValue("mine")
        advance(0)
        press(Key.DirectionUp)
        advance(0)
        assertEquals("mine", text())
    }

    @Test
    fun `a SeedDraft of this chat fills the field and is acknowledged`() = appTest(busy) {
        open(SampleIds.IDLE)
        node.request(UiRequest.SeedDraft("seed-1", SampleIds.IDLE, "Seeded by the node"))
        advance(0)
        advance(0)
        assertEquals("Seeded by the node", text())
        assertTrue(ui.seedDrafts.isEmpty())
        assertEquals("seed-1", lastSent<AcknowledgeRequest>().requestId)
    }

    @Test
    fun `the node's draft fills the field when the pane opens`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) { it.copy(draft = Draft("Kept from before", 3)) }
        open(SampleIds.IDLE)
        assertEquals("Kept from before", text())
    }

    @Test
    fun `opening a chat puts the focus in its field, and Ctrl+L brings it back`() = appTest(busy) {
        open(SampleIds.IDLE)
        assertTrue("the field has the focus after the chat opened", field().isFocused())
        ui.focusedPane = 0
        compose.onNodeWithTag(ComposerTags.attach(0)).requestFocus()
        advance(0)
        assertTrue(!field().isFocused())
        ui.offer(Command.FOCUS_COMPOSER)
        advance(0)
        assertTrue(field().isFocused())
    }
}
