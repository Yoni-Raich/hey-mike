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

package dev.androidagent.desktop.rules

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.composer.ComposerTags
import dev.androidagent.desktop.composer.focusField
import dev.androidagent.desktop.composer.press
import dev.androidagent.desktop.composer.type
import dev.androidagent.desktop.dock.DockTags
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.messages.MessagesTags
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.ComposerState
import dev.androidagent.node.Delivery
import dev.androidagent.node.DeliveryForce
import dev.androidagent.node.Submit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Steer and Queue across the whole app (facts section 2.2, rules 13 to 18). */
class SteerQueueRulesTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    @Test
    fun `the switch is visible for the whole life of a run and gone after`() = appTest {
        openChat(SampleIds.IDLE)
        assertFalse("no switch before a run", exists(ComposerTags.switch(0)))
        type("Go on")
        press(Key.Enter)
        advance(0)
        var sawLive = false
        var sawEnd = false
        repeat(150) { tick ->
            val live = node.chatNow(SampleIds.IDLE).run.active
            if (live) {
                sawLive = true
                assertTrue("the switch is drawn while the run lives (${tick * 100} ms)", exists(ComposerTags.switch(0)))
            } else {
                sawEnd = sawEnd || sawLive
                assertFalse("the switch is gone after the run (${tick * 100} ms)", exists(ComposerTags.switch(0)))
            }
            advance(100)
        }
        assertTrue("the run was live at some time", sawLive)
        assertTrue("and then it ended", sawEnd)
    }

    @Test
    fun `the note follows the choice`() = appTest(busy) {
        openChat(SampleIds.WORKING)
        node(ComposerTags.note(0)).assertTextEquals("Joins the running turn")
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Steer")
        node(ComposerTags.queue(0)).performClick()
        advance(0)
        node(ComposerTags.note(0)).assertTextEquals("Runs after this turn")
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Queue")
        node(ComposerTags.steer(0)).performClick()
        advance(0)
        node(ComposerTags.note(0)).assertTextEquals("Joins the running turn")
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Steer")
    }

    @Test
    fun `Ctrl+Enter sends the other choice once`() {
        appTest(busy) {
            openChat(SampleIds.WORKING)
            type("queued once")
            press(Key.Enter, ctrl = true)
            advance(0)
            assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
            node(ComposerTags.steer(0)).assertIsSelected()
            type("steered after")
            press(Key.Enter)
            advance(0)
            assertEquals("the choice did not stay on Queue", Delivery.STEER, lastSent<Submit>().delivery)
            assertEquals(2, sent().count { it is Submit })
        }
        // With "send with Ctrl+Enter": Ctrl+Enter sends the choice, Ctrl+Shift+Enter the other one.
        appTest(busy, prefs = UiPrefs(sendWithCtrlEnter = true)) {
            openChat(SampleIds.WORKING)
            type("other choice")
            press(Key.Enter, ctrl = true, shift = true)
            advance(0)
            assertEquals(Delivery.QUEUE, lastSent<Submit>().delivery)
            type("this choice")
            press(Key.Enter, ctrl = true)
            advance(0)
            assertEquals(Delivery.STEER, lastSent<Submit>().delivery)
        }
    }

    @Test
    fun `each forced reason shows its text and Submit carries QUEUE`() = appTest(busy) {
        val reasons = mapOf(
            DeliveryForce.ATTACHMENTS to "Files go in a turn of their own",
            DeliveryForce.RUN_STARTING to "Queued until the run has started",
            DeliveryForce.ENGINE_CANNOT_STEER to "This engine cannot take messages while it works",
            DeliveryForce.STOPPING to "Steer is off while stopping",
            DeliveryForce.UNKNOWN to "Runs after this turn",
        )
        openChat(SampleIds.WORKING)
        for ((force, text) in reasons) {
            node.setChat(SampleIds.WORKING) {
                it.copy(composer = ComposerState(delivery = Delivery.QUEUE, choices = setOf(Delivery.QUEUE), forced = force, canStop = force != DeliveryForce.STOPPING))
            }
            advance(0)
            node(ComposerTags.note(0)).assertTextEquals(text)
            node(ComposerTags.steer(0)).assertIsNotEnabled()
            node(ComposerTags.queue(0)).assertIsEnabled().assertIsSelected()
            val before = sent().count { it is Submit }
            type("for $force")
            press(Key.Enter)
            advance(0)
            assertEquals("one more Submit for $force", before + 1, sent().count { it is Submit })
            assertEquals("Submit carries QUEUE for $force", Delivery.QUEUE, lastSent<Submit>().delivery)
        }
    }

    @Test
    fun `a steered message shows the Steered tag in the list, a queued one shows only under Up next`() = appTest(busy) {
        openChat(SampleIds.WORKING)
        val chat = node.chatNow(SampleIds.WORKING)
        val steered = chat.messages.filter { it.steered }
        assertTrue("the sample has a steered message", steered.isNotEmpty())
        for (message in steered) {
            assertTrue("the Steered tag of ${message.id}", exists(MessagesTags.steered(message.id)))
            assertTrue("it says Steered", drawnIn(MessagesTags.steered(message.id), "Steered"))
        }
        val plain = chat.messages.filter { it.role == dev.androidagent.node.MessageRole.USER && !it.steered }
        for (message in plain) assertFalse("no tag on ${message.id}", exists(MessagesTags.steered(message.id)))
        // The queued item is drawn once, under Up next, and is not a message of the list.
        val queued = chat.queued.first()
        assertTrue(chat.messages.none { it.text == queued.text })
        val everywhere = compose.onAllNodes(hasText(queued.text, substring = true), useUnmergedTree = true).fetchSemanticsNodes().size
        val underUpNext = compose.onAllNodes(hasText(queued.text, substring = true) and hasAnyAncestor(hasTestTag(DockTags.queue)), useUnmergedTree = true)
            .fetchSemanticsNodes().size
        assertTrue("drawn under Up next", underUpNext >= 1)
        assertEquals("and nowhere else", everywhere, underUpNext)
        assertFalse(exists(MessagesTags.steered(queued.id)))
    }

    @Test
    fun `the presets of the fake for starting, running, stopping and idle each draw as the design says`() = appTest(busy) {
        // Starting: Stop on, only Queue, with its reason.
        openChat(SampleIds.STARTING)
        node(ComposerTags.stop(0)).assertIsEnabled()
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        node(ComposerTags.queue(0)).assertIsSelected()
        node(ComposerTags.note(0)).assertTextEquals("Queued until the run has started")
        // Running: Steer and Queue, Steer chosen.
        openChat(SampleIds.WORKING)
        node(ComposerTags.stop(0)).assertIsEnabled()
        node(ComposerTags.steer(0)).assertIsSelected()
        node(ComposerTags.queue(0)).assertIsNotSelected().assertIsEnabled()
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Steer")
        node(ComposerTags.note(0)).assertTextEquals("Joins the running turn")
        // Stopping: Stop off, Steer off, Queue on, with its reason.
        openChat(SampleIds.STOPPING)
        node(ComposerTags.stop(0)).assertIsNotEnabled()
        node(ComposerTags.steer(0)).assertIsNotEnabled()
        node(ComposerTags.queue(0)).assertIsEnabled().assertIsSelected()
        node(ComposerTags.note(0)).assertTextEquals("Steer is off while stopping")
        // Idle: Send, no switch, no Stop.
        openChat(SampleIds.IDLE)
        assertFalse(exists(ComposerTags.switch(0)))
        assertFalse(exists(ComposerTags.stop(0)))
        node(ComposerTags.send(0)).assertContentDescriptionEquals("Send")
        focusField()
    }
}
