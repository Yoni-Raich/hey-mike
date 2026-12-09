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

package dev.androidagent.desktop.chips

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.Engine
import dev.androidagent.node.EffortOption
import dev.androidagent.node.ModelView
import dev.androidagent.node.PendingPickView
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelMenuTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    @Test
    fun `it lists the catalog's models by engine and no engine but Codex and Claude`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        chord(Key.M)
        assertEquals("Ctrl+M opens it", Surface.ModelMenu(0), ui.surface)
        assertTrue(shows(ChipsTags.modelMenu))
        assertTrue(shows(ChipsTags.engineRow("codex")))
        assertTrue(shows(ChipsTags.engineRow("claude")))
        assertFalse("busy() has an Antigravity engine; it is not offered", shows(ChipsTags.engineRow("antigravity")))
        assertTrue(shows(ChipsTags.modelRow("codex-standard")))
        assertTrue(shows(ChipsTags.modelRow("codex-fast")))
        assertFalse(shows(ChipsTags.modelRow("claude-standard")))
        tagged(ChipsTags.engineRow("claude")).performClick()
        advance(0)
        assertTrue(shows(ChipsTags.modelRow("claude-standard")))
        assertTrue(shows(ChipsTags.modelRow("claude-deep")))
        assertFalse(shows(ChipsTags.modelRow("codex-standard")))
        assertTrue("viewing an engine sends nothing", sent().none { it is PickModel })
        chord(Key.M)
        assertNull("Ctrl+M again closes it", ui.surface)
    }

    @Test
    fun `choosing a model sends PickModel with its engine and id, choosing an effort sends PickEffort`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        tagged(ChipsTags.modelRow("codex-fast")).performClick()
        advance(0)
        val pick = lastSent<PickModel>()
        assertEquals(PickModel(pick.id, SampleIds.IDLE, Engine.CODEX, "codex-fast"), pick)
        assertTrue("the menu stays open for the effort", shows(ChipsTags.modelMenu))
        assertTrue(tagged(ChipsTags.modelRow("codex-fast")).isSelected())
        assertTrue(shows(ChipsTags.effort("low")))
        assertTrue(shows(ChipsTags.effort("medium")))
        assertFalse("codex-fast offers only low and medium", shows(ChipsTags.effort("high")))
        tagged(ChipsTags.effort("medium")).performClick()
        advance(0)
        val effort = lastSent<PickEffort>()
        assertEquals(PickEffort(effort.id, SampleIds.IDLE, "medium"), effort)
        assertNull("an effort ends the pick", ui.surface)
        tagged(ChipsTags.modelChip(0)).allText().let { assertTrue(it, it.contains("Codex fast · Medium")) }
        // Picking a Claude model from a Codex chat sends Claude as the engine.
        ui.open(Surface.ModelMenu(0))
        advance(0)
        tagged(ChipsTags.engineRow("claude")).performClick()
        advance(0)
        tagged(ChipsTags.modelRow("claude-deep")).performClick()
        advance(0)
        assertEquals(Engine.CLAUDE, lastSent<PickModel>().engine)
        assertEquals("claude-deep", lastSent<PickModel>().model)
    }

    @Test
    fun `a model with no efforts shows no effort row`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-standard")) }
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertTrue(tagged(ChipsTags.modelRow("claude-standard")).isSelected())
        assertFalse(shows(ChipsTags.efforts))
        node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(model = "claude-deep")) }
        advance(0)
        assertTrue(shows(ChipsTags.efforts))
        assertTrue(shows(ChipsTags.effort("xhigh")))
        assertTrue(tagged(ChipsTags.effort("xhigh")).allText().contains("Extra High"))
    }

    @Test
    fun `while a run is live the header and the switch note are shown`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertFalse(shows(ChipsTags.nextMessageNote))
        assertFalse(shows(ChipsTags.switchNote))
        ui.closeSurface()
        afterMenuOut()
        // chat-working runs, and holds a pending pick of Claude that waits for the turn and the queue.
        openChat(SampleIds.WORKING)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        tagged(ChipsTags.nextMessageNote).allText().let {
            assertTrue(it, it.contains("For your next message"))
            assertTrue(it, it.contains("The running turn keeps its model."))
        }
        assertTrue(tagged(ChipsTags.switchNote).allText().contains("Switches after the running turn and the queued messages"))
        // Viewing Codex, the chat's own engine, there is no switch to speak of.
        tagged(ChipsTags.engineRow("codex")).performClick()
        advance(0)
        assertFalse(shows(ChipsTags.switchNote))
        assertTrue(shows(ChipsTags.nextMessageNote))
    }

    @Test
    fun `a pending pick shows as → Claude on the chip and as chosen in the menu`() = appTest(busy) {
        openChat(SampleIds.WORKING)
        tagged(ChipsTags.modelChip(0)).allText().let { assertTrue(it, it.contains("→ Claude")) }
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertTrue(tagged(ChipsTags.engineRow("claude")).isSelected())
        assertFalse(tagged(ChipsTags.engineRow("codex")).isSelected())
        assertTrue(tagged(ChipsTags.modelRow("claude-standard")).isSelected())
    }

    @Test
    fun `an engine that is not installed is listed, greyed, with Not installed, and cannot be picked`() = appTest(busy) {
        // The engines of firstRun(): both missing and signed out; Codex's runtime is made ready here so the chat has one engine to pick.
        val firstRun = SampleNodes.firstRun().state.value.engines
        node.setState { state ->
            state.copy(engines = firstRun.map { if (it.kind == Engine.CODEX) state.engines.first { e -> e.kind == Engine.CODEX } else it })
        }
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        val claude = tagged(ChipsTags.engineRow("claude"))
        assertTrue(claude.allText(), claude.allText().contains("Not installed"))
        claude.performClick()
        advance(0)
        assertTrue("it explains instead of listing models", shows(ChipsTags.engineExplain))
        assertTrue(tagged(ChipsTags.engineExplain).allText().contains("Claude is not installed on this computer"))
        assertFalse(shows(ChipsTags.modelRow("claude-standard")))
        assertTrue("nothing was picked", sent().none { it is PickModel })
        // Preparing and signed out say why as well. (Claude's: a chat whose own engine is signed out
        // shows the signed-out card in the composer's place, chips and menu with it; task W, A13.)
        node.setState { state ->
            state.copy(engines = state.engines.map { if (it.kind == Engine.CLAUDE) it.copy(runtime = RuntimeView(RuntimeStage.PREPARING, progress = 0.4f)) else it })
        }
        advance(0)
        assertTrue(tagged(ChipsTags.engineRow("claude")).allText().contains("Preparing 40%"))
        node.setState { state ->
            state.copy(engines = state.engines.map { if (it.kind == Engine.CLAUDE) it.copy(runtime = RuntimeView(RuntimeStage.READY), signIn = SignIn.SignedOut) else it })
        }
        advance(0)
        assertTrue(tagged(ChipsTags.engineRow("claude")).allText().contains("Signed out"))
    }

    @Test
    fun `a pending pick that lands while the menu is open moves the mark and keeps the menu open`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertTrue(tagged(ChipsTags.engineRow("codex")).isSelected())
        // Another device picks Claude deep for this chat.
        node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(pending = PendingPickView(Engine.CLAUDE, "claude-deep", waitsForIdle = true))) }
        advance(0)
        assertTrue(shows(ChipsTags.modelMenu))
        assertEquals(Surface.ModelMenu(0), ui.surface)
        assertTrue(tagged(ChipsTags.engineRow("claude")).isSelected())
        assertFalse(tagged(ChipsTags.engineRow("codex")).isSelected())
        assertTrue(tagged(ChipsTags.modelRow("claude-deep")).isSelected())
        // And it applies.
        node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(engine = Engine.CLAUDE, model = "claude-deep", pending = null)) }
        advance(0)
        assertTrue(shows(ChipsTags.modelMenu))
        assertTrue(tagged(ChipsTags.modelRow("claude-deep")).isSelected())
    }

    @Test
    fun `the keyboard moves within and between the columns, and Enter picks`() = appTest(busy) {
        fun key(k: Key) {
            compose.onRoot().performKeyInput { pressKey(k) }
            advance(0)
        }
        openChat(SampleIds.IDLE)
        chord(Key.M)
        key(Key.DirectionDown)
        assertTrue("the first arrow lands on the chosen model (the default)", tagged(ChipsTags.defaultModelRow).isFocused())
        key(Key.DirectionDown)
        assertTrue(tagged(ChipsTags.modelRow("codex-standard")).isFocused())
        key(Key.Enter)
        assertEquals("codex-standard", lastSent<PickModel>().model)
        key(Key.DirectionDown)
        key(Key.DirectionDown)
        assertTrue("the efforts are one stop, on the chosen one", tagged(ChipsTags.effort("low")).isFocused() || tagged(ChipsTags.effort("high")).isFocused())
        key(Key.MoveHome)
        key(Key.DirectionLeft)
        assertTrue("Left goes to the engines", tagged(ChipsTags.engineRow("codex")).isFocused())
        key(Key.DirectionDown)
        key(Key.Enter)
        assertTrue(shows(ChipsTags.modelRow("claude-deep")))
        key(Key.DirectionRight)
        assertTrue(tagged(ChipsTags.defaultModelRow).isFocused())
        assertEquals("viewing Claude picked nothing", 1, sent().count { it is PickModel })
    }

    @Test
    fun `in Hebrew Right goes to the engines, which are on the right`() = appTest(busy, language = dev.androidagent.desktop.text.Language.HEBREW) {
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        advance(0)
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        advance(0)
        assertTrue(tagged(ChipsTags.engineRow("codex")).isFocused())
    }

    @Test
    fun `the menu closes when its chat is gone`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertTrue(shows(ChipsTags.modelMenu))
        node.removeChat(SampleIds.IDLE)
        advance(0)
        afterMenuOut()
        assertNull(ui.surface)
        assertFalse(shows(ChipsTags.modelMenu))
        assertTrue("no intent for a thing that is gone", sent().none { it is PickModel || it is PickEffort })
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() = appTest(busy) {
        openChat(SampleIds.IDLE)
        node.setChat(SampleIds.IDLE) {
            it.copy(
                selection = it.selection.copy(
                    engine = Engine.UNKNOWN,
                    catalog = it.selection.catalog + ModelView("mystery", Engine.UNKNOWN, efforts = listOf(EffortOption("turbo"))),
                ),
            )
        }
        node.setState { state ->
            state.copy(engines = state.engines.map { if (it.kind == Engine.CLAUDE) it.copy(runtime = RuntimeView(RuntimeStage.UNKNOWN), signIn = SignIn.Unrecognized) else it })
        }
        advance(0)
        tagged(ChipsTags.modelChip(0)).allText().let { assertTrue(it, it.contains("Other engine")) }
        ui.open(Surface.ModelMenu(0))
        advance(0)
        assertFalse("an unknown engine is not offered", shows(ChipsTags.engineRow("unknown")))
        assertFalse(shows(ChipsTags.modelRow("mystery")))
        assertTrue(tagged(ChipsTags.engineRow("claude")).allText().contains("Not available"))
        assertEquals("an unknown effort value reads as it is", "Turbo", effortLabel("turbo", ChipsStringsEn))
        assertEquals("Extra High", effortLabel("xhigh", ChipsStringsEn))
    }
}
