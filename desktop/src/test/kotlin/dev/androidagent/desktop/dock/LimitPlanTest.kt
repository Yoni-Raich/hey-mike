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

package dev.androidagent.desktop.dock

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.Engine
import dev.androidagent.node.LimitPlanView
import dev.androidagent.node.SaveLimitPlan
import dev.androidagent.node.SwitchTarget
import dev.androidagent.node.testkit.SampleIds
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The ways on from a limit that the phone has too: go on at once, and what to do at the next limit. */
class LimitPlanTest {
    private val work = SwitchTarget(Engine.CODEX, "account-work")
    private val claude = SwitchTarget(Engine.CLAUDE)
    private val save = ComponentTags.dialogPrimary(DockTags.limitPlan)

    private fun option(target: SwitchTarget) = DockTags.limitPlanOption(target.engine.name, target.accountId)

    private fun AppTest.click(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        advance(0)
    }

    @Test
    fun `a stopped and a waiting chat can go on at once`() {
        for (chat in listOf(SampleIds.LIMIT, SampleIds.WAITING_FOR_RESET)) appTest(busy) {
            open(chat)
            click(DockTags.limitNow)
            assertEquals(chat, sent().filterIsInstance<ContinueAfterLimit>().single().chatId)
        }
    }

    @Test
    fun `the plan saves the chosen ways in their order and the wait, once`() = appTest(busy) {
        open(SampleIds.LIMIT)
        click(DockTags.limitOpenPlan)
        compose.onNodeWithTag(DockTags.limitPlanWait).assertIsOff()
        click(option(work))
        click(option(claude))
        compose.onNodeWithText("1. Codex · work", substring = true, useUnmergedTree = true).assertExists()
        compose.onNodeWithContentDescription("Move Claude up").performClick()
        advance(0)
        click(DockTags.limitPlanWait)
        assertTrue("nothing is sent before Save", sent().none { it is SaveLimitPlan })
        click(save)
        val sent = sent().filterIsInstance<SaveLimitPlan>().single()
        assertEquals(SampleIds.LIMIT, sent.chatId)
        assertEquals(LimitPlanView(continueAtReset = true, switchTo = listOf(claude, work)), sent.plan)
        assertEquals("the dialog closed", null, ui.surface)
        assertEquals("the chat still stands at its limit", sent.plan, runBlocking { node.chat(SampleIds.LIMIT).first() }.limit?.plan)
    }

    @Test
    fun `an open plan shows what is saved and turns off`() = appTest(busy) {
        ui.open(Surface.Dialog(LimitPlanDialog(SampleIds.WAITING_FOR_RESET)))
        advance(0)
        compose.onNodeWithTag(DockTags.limitPlanWait).assertIsOn()
        click(DockTags.limitPlanOff)
        assertEquals(LimitPlanView(), sent().filterIsInstance<SaveLimitPlan>().single().plan)
    }

    @Test
    fun `Esc closes the plan and sends nothing`() = appTest(busy) {
        ui.open(Surface.Dialog(LimitPlanDialog(SampleIds.LIMIT)))
        advance(0)
        click(option(work))
        compose.onNodeWithTag(save).performKeyInput { pressKey(Key.Escape) }
        advance(0)
        assertEquals(null, ui.surface)
        assertTrue(sent().none { it is SaveLimitPlan })
    }

    @Test
    fun `an account that is gone is not saved`() = appTest(busy) {
        node.setChat(SampleIds.LIMIT) {
            val limit = it.limit!!
            it.copy(limit = limit.copy(plan = LimitPlanView(switchTo = listOf(work, claude)), options = limit.options.filter { option -> option.target != work }))
        }
        ui.open(Surface.Dialog(LimitPlanDialog(SampleIds.LIMIT)))
        advance(0)
        click(save)
        assertEquals(listOf(claude), sent().filterIsInstance<SaveLimitPlan>().single().plan.switchTo)
    }

    @Test
    fun `with nowhere to move to the plan says what to add`() = appTest(busy) {
        node.setChat(SampleIds.LIMIT) { it.copy(limit = it.limit!!.copy(options = it.limit!!.options.filter { option -> option.current })) }
        ui.open(Surface.Dialog(LimitPlanDialog(SampleIds.LIMIT)))
        advance(0)
        compose.onNodeWithText("Add another Codex account", substring = true, useUnmergedTree = true).assertExists()
    }
}
