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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.FileRef
import dev.androidagent.node.FileRoot
import dev.androidagent.node.RunStage
import dev.androidagent.node.SendQueuedNow
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeliveryTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.node(tag: String) = compose.onNodeWithTag(tag)

    private fun AppTest.note(text: String) = node(ComposerTags.note(0)).assertTextEquals(text)

    private fun AppTest.forced(force: DeliveryForce) {
        node.setChat(SampleIds.WORKING) {
            it.copy(composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = force))
        }
        advance(0)
    }

    @Test
    fun `running - the switch shows, Steer chosen, the note says Joins the running turn`() = appTest(busy) {
        open(SampleIds.WORKING)
        node(ComposerTags.switch(0)).assertExists()
        node(ComposerTags.steer(0)).assertIsSelected()
        node(ComposerTags.queue(0)).assertIsNotSelected()
        note("Joins the running turn")
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Steer")
        type("Also check the tests")
        press(Key.Enter)
        advance(0)
        assertEquals(Delivery.STEER, lastSent<Submit>().delivery)
    }

    @Test
    fun `choosing Queue sends Submit with QUEUE and the note changes`() = appTest(busy) {
        open(SampleIds.WORKING)
        node(ComposerTags.queue(0)).performClick()
        advance(0)
        node(ComposerTags.queue(0)).assertIsSelected()
        note("Runs after this turn")
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Queue")
        type("Then tidy up")
        press(Key.Enter)
        advance(0)
        assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
    }

    @Test
    fun `Ctrl+Enter sends the other choice once and the switch stays`() = appTest(busy) {
        open(SampleIds.WORKING)
        type("once queued")
        // The hint shows while Ctrl is held (task W, B1).
        field().performKeyInput { keyDown(Key.CtrlLeft) }
        advance(0)
        node(ComposerTags.hint(0)).assertExists()
        field().performKeyInput { keyUp(Key.CtrlLeft) }
        advance(0)
        press(Key.Enter, ctrl = true)
        advance(0)
        assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
        node(ComposerTags.steer(0)).assertIsSelected()
        type("then steered")
        press(Key.Enter)
        advance(0)
        assertEquals(Delivery.STEER, lastSent<Submit>().delivery)
    }

    @Test
    fun `starting - only Queue with its reason`() = appTest(busy) {
        open(SampleIds.STARTING)
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        node(ComposerTags.queue(0)).assertIsSelected()
        note("Queued until the run has started")
        type("after it starts")
        press(Key.Enter)
        advance(0)
        assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
    }

    @Test
    fun `stopping - Steer disabled, Queue on`() = appTest(busy) {
        open(SampleIds.STOPPING)
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        node(ComposerTags.queue(0)).assertIsEnabled().assertIsSelected()
        note("Steer is off while stopping")
        node(ComposerTags.stop(0)).assertIsNotEnabled()
    }

    @Test
    fun `files staged - Queue forced with Files go in a turn of their own`() = appTest(busy) {
        val file = FileRef(SampleIds.WORKING, FileRoot.CHAT, "uploads/test-run.log", "test-run.log", 48_000)
        node.setChat(SampleIds.WORKING) {
            it.copy(staged = listOf(file), composer = it.composer.copy(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = DeliveryForce.ATTACHMENTS))
        }
        open(SampleIds.WORKING)
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        node(ComposerTags.queue(0)).assertIsSelected()
        note("Files go in a turn of their own")
        node(ComposerTags.steer(0)).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Files go in a turn of their own"))
    }

    @Test
    fun `ENGINE_CANNOT_STEER and an unknown reason each show their text`() = appTest(busy) {
        open(SampleIds.WORKING)
        forced(DeliveryForce.ENGINE_CANNOT_STEER)
        note("This engine cannot take messages while it works")
        forced(DeliveryForce.UNKNOWN)
        note("Runs after this turn")
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        type("still queued")
        press(Key.Enter)
        advance(0)
        assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
    }

    @Test
    fun `the switch is drawn from choices and forced only - a chat whose run view says idle but whose choices hold STEER and QUEUE shows the switch`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) {
            it.copy(
                run = it.run.copy(stage = RunStage.IDLE),
                composer = ComposerState(delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.QUEUE)),
            )
        }
        open(SampleIds.IDLE)
        node(ComposerTags.switch(0)).assertExists()
        node(ComposerTags.steer(0)).assertIsSelected()
        // And the other way round: a run view that says working, with choices of Send only, shows no switch.
        node.setChat(SampleIds.IDLE) { it.copy(run = it.run.copy(stage = RunStage.TOOL), composer = ComposerState()) }
        advance(0)
        node(ComposerTags.switch(0)).assertDoesNotExist()
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Send")
    }

    @Test
    fun `Ctrl+Enter in an empty field with a queue sends SendQueuedNow for the oldest`() = appTest(busy) {
        open(SampleIds.QUEUE_HELD)
        focusField()
        press(Key.Enter, ctrl = true)
        advance(0)
        val now = lastSent<SendQueuedNow>()
        assertEquals(SampleIds.QUEUE_HELD, now.chatId)
        assertEquals("${SampleIds.QUEUE_HELD}-q1", now.itemId)
        assertTrue(sent().none { it is Submit })
    }

    @Test
    fun `the choice goes back to the preference when the run ends`() = appTest(busy) {
        open(SampleIds.WORKING)
        node(ComposerTags.queue(0)).performClick()
        advance(0)
        assertEquals(Delivery.QUEUE, ui.panes[0].delivery)
        node.setChat(SampleIds.WORKING) { it.copy(composer = ComposerState()) }
        advance(0)
        assertNull(ui.panes[0].delivery)
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(busy) {
        node.setChat(SampleIds.IDLE) {
            it.copy(composer = ComposerState(delivery = Delivery.UNKNOWN, choices = setOf(Delivery.UNKNOWN), forced = null))
        }
        open(SampleIds.IDLE)
        node(ComposerTags.switch(0)).assertDoesNotExist()
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Send")
        type("plain")
        press(Key.Enter)
        advance(0)
        assertEquals("an unknown delivery lets the node choose", Delivery.AUTO, lastSent<Submit>().delivery)
        val view = deliveryView(ComposerState(delivery = Delivery.UNKNOWN, choices = setOf(Delivery.UNKNOWN), forced = DeliveryForce.UNKNOWN), null, true)
        assertEquals(Delivery.AUTO, view.primary)
        assertTrue(view.switch && !view.steerEnabled && !view.queueEnabled)
    }
}
