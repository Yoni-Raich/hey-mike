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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.chips.ChipsTags
import dev.androidagent.desktop.chips.allText
import dev.androidagent.desktop.chips.openChat
import dev.androidagent.desktop.chips.shows
import dev.androidagent.desktop.chips.tagged
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.Engine
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.PickModel
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The model, engine, permission and plan choices, end to end on the whole app (task C2; rules 37
 * to 40 of `2d-facts.md`): what the menus say while a run is live, what the chip shows until the
 * node applies a pick, and the keys.
 */
class ModelRulesTest {
    private val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

    private fun AppTest.chord(key: Key, shift: Boolean = false) {
        compose.onRoot().performKeyInput {
            withKeyDown(Key.CtrlLeft) { if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key) }
        }
        advance(0)
    }

    private fun AppTest.menuGone() = advance(MikeMotion.menuOut.toLong())

    @Test
    fun `the running-turn header and the switch note are shown while a run is live`() = appTest(busy) {
        // A chat with no run: neither note.
        openChat(SampleIds.IDLE)
        chord(Key.M)
        assertEquals(Surface.ModelMenu(0), ui.surface)
        assertFalse(shows(ChipsTags.nextMessageNote))
        assertFalse(shows(ChipsTags.switchNote))
        chord(Key.M)
        menuGone()
        // A live run: the header, and choosing another engine says when it takes effect.
        openChat(SampleIds.APPROVAL)
        assertTrue(runBlocking { node.chat(SampleIds.APPROVAL).first() }.composer.canStop)
        chord(Key.M)
        val header = tagged(ChipsTags.nextMessageNote).allText()
        assertTrue(header, "For your next message" in header && "The running turn keeps its model." in header)
        assertFalse("no switch to speak of while viewing the chat's own engine", shows(ChipsTags.switchNote))
        tagged(ChipsTags.engineRow("claude")).performClick()
        advance(0)
        assertTrue(tagged(ChipsTags.switchNote).allText().contains("Switches after the running turn and the queued messages"))
        assertTrue("viewing sends nothing", sent().none { it is PickModel })
        // The run ends: both notes go with it, in the same open menu.
        node.setChat(SampleIds.APPROVAL) { it.copy(run = RunView(stage = RunStage.IDLE), composer = it.composer.copy(canStop = false)) }
        advance(0)
        assertFalse(shows(ChipsTags.nextMessageNote))
        assertFalse(shows(ChipsTags.switchNote))
    }

    @Test
    fun `the chip shows → Claude until the state applies the pick, then the new engine`() = appTest(busy) {
        openChat(SampleIds.APPROVAL)
        val before = tagged(ChipsTags.modelChip(0)).allText()
        assertFalse(before, "→" in before)
        // Pick a Claude model while the run is live: the node holds it until the run is free.
        chord(Key.M)
        tagged(ChipsTags.engineRow("claude")).performClick()
        advance(0)
        tagged(ChipsTags.modelRow("claude-deep")).performClick()
        advance(0)
        val pick = lastSent<PickModel>()
        assertEquals(Engine.CLAUDE, pick.engine)
        assertEquals("claude-deep", pick.model)
        val pending = runBlocking { node.chat(SampleIds.APPROVAL).first() }.selection.pending
        assertEquals(PendingPickView(Engine.CLAUDE, "claude-deep", waitsForIdle = true), pending?.copy(effort = null))
        val chip = tagged(ChipsTags.modelChip(0)).allText()
        assertTrue("the chip says where it is going: $chip", "→ Claude" in chip)
        // The state applies the pick: the arrow is gone and the chip is the new engine's.
        node.setChat(SampleIds.APPROVAL) {
            it.copy(selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-deep", pending = null), run = RunView(stage = RunStage.IDLE), composer = it.composer.copy(canStop = false))
        }
        advance(0)
        val after = tagged(ChipsTags.modelChip(0)).allText()
        assertFalse(after, "→" in after)
        assertTrue(after, "Claude" in after)
    }

    @Test
    fun `the permission menu has two choices and no shortcut`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        tagged(ChipsTags.permissionChip(0)).performClick()
        advance(0)
        assertEquals(Surface.PermissionMenu(0), ui.surface)
        assertTrue(shows(ChipsTags.permissionMenu))
        assertTrue(shows(ChipsTags.permissionAsk))
        assertTrue(shows(ChipsTags.permissionFull))
        val items = compose.onAllNodes(hasAnyAncestor(hasTestTag(ChipsTags.permissionMenu)) and SemanticsMatcher.keyIsDefined(SemanticsProperties.Role)).fetchSemanticsNodes().size
        assertEquals("two choices", 2, items)
        val said = tagged(ChipsTags.permissionMenu).allText()
        assertFalse("no key is named in it: $said", Regex("""Ctrl|Alt|Shift|⌘|⌥|⇧""").containsMatchIn(said))
        // No key opens or picks it: Ctrl+Shift+P is the plan's, and leaves the menu as it is.
        ui.closeSurface()
        menuGone()
        chord(Key.P, shift = true)
        assertNull(ui.surface)
        assertTrue(sent().none { it is SetPermission })
    }

    @Test
    fun `Ctrl+Shift+P toggles plan mode`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        fun planState() = tagged(ChipsTags.planChip(0)).fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
        fun planNow() = runBlocking { node.chat(SampleIds.IDLE).first() }.planMode
        assertFalse(planNow())
        val off = planState()
        chord(Key.P, shift = true)
        assertTrue(lastSent<SetPlanMode>().on)
        assertTrue("the node applied it", planNow())
        assertNotEquals("the chip follows the state", off, planState())
        chord(Key.P, shift = true)
        assertFalse(lastSent<SetPlanMode>().on)
        assertFalse(planNow())
        assertEquals(off, planState())
        // The same key with text in the composer still toggles: it is a chord, not a letter.
        ui.panes[0].composer = androidx.compose.ui.text.input.TextFieldValue("note")
        advance(0)
        chord(Key.P, shift = true)
        assertTrue(planNow())
        assertEquals("note", ui.panes[0].composer.text)
        assertEquals(3, sent().count { it is SetPlanMode })
    }
}
