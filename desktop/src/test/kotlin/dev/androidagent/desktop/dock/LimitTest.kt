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

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Formats
import dev.androidagent.node.CancelLimitWait
import dev.androidagent.node.ContinueAfterLimit
import dev.androidagent.node.ContinueAtReset
import dev.androidagent.node.DismissLimit
import dev.androidagent.node.Engine
import dev.androidagent.node.Intent
import dev.androidagent.node.LimitStage
import dev.androidagent.node.SwitchAfterLimit
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitTest {
    private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    @Test
    fun `each option's button sends the intent that option names`() {
        val expected: List<(Intent) -> Boolean> = listOf(
            { it is ContinueAtReset },
            { it is SwitchAfterLimit && it.target.engine == Engine.CODEX && it.target.accountId == "account-work" },
            { it is SwitchAfterLimit && it.target.engine == Engine.CLAUDE },
        )
        expected.forEachIndexed { i, check ->
            appTest(busy) {
                open(SampleIds.LIMIT)
                compose.onNodeWithTag(DockTags.limitOption(i)).performClick()
                advance(0)
                val sent = sent().filter { it is ContinueAtReset || it is SwitchAfterLimit }
                assertEquals("option $i: $sent", 1, sent.size)
                assertTrue("option $i: $sent", check(sent.single()))
            }
        }
        appTest(busy) {
            open(SampleIds.LIMIT)
            assertTrue(compose.textOf(DockTags.limitTitle).startsWith("Codex 5-hour limit reached. Resets at "))
            compose.onNodeWithTag(DockTags.limitClose).performClick()
            advance(0)
            assertEquals(SampleIds.LIMIT, sent().filterIsInstance<DismissLimit>().single().chatId)
        }
    }

    @Test
    fun `after the reset the card says it is over and offers to go on, not to wait`() = appTest(busy) {
        node.setChat(SampleIds.LIMIT) { chat ->
            val limit = chat.limit!!
            chat.copy(limit = limit.copy(stop = limit.stop!!.copy(resetsAt = SampleNodes.NOW - 60_000L)))
        }
        open(SampleIds.LIMIT)
        val time = Formats(env.zone).resetTime(SampleNodes.NOW - 60_000L, env.clock())
        assertEquals("Codex limit reached. It reset at $time.", compose.textOf(DockTags.limitTitle))
        assertEquals("the waiting option is gone", 0, compose.onAllNodes(hasTestTag(DockTags.limitOption(0))).fetchSemanticsNodes().size)
        compose.onNodeWithTag(DockTags.limitNow).assertTextEquals("Continue now").performClick()
        advance(0)
        assertEquals(SampleIds.LIMIT, sent().filterIsInstance<ContinueAfterLimit>().single().chatId)
    }

    @Test
    fun `WAITING shows the time from continueAt on the injected clock and zone, and Don't wait sends CancelLimitWait`() = appTest(busy) {
        open(SampleIds.WAITING_FOR_RESET)
        val at = SampleNodes.NOW + 40 * 60_000L
        val time = Formats(env.zone).resetTime(at, env.clock())
        assertEquals("Continues at $time", compose.textOf(DockTags.limitTitle))
        compose.onNodeWithTag(DockTags.dontWait).performClick()
        advance(0)
        assertEquals(SampleIds.WAITING_FOR_RESET, sent().filterIsInstance<CancelLimitWait>().single().chatId)
    }

    @Test
    fun `SWITCHING and CONTINUING offer no button`() {
        for (chat in listOf(SampleIds.EDGE_LIMIT_SWITCHING, SampleIds.EDGE_LIMIT_CONTINUING)) {
            appTest(edge) {
                open(chat)
                compose.onNodeWithTag(DockTags.limitCard).assertExists()
                val buttons = compose.onAllNodes(button and hasAnyAncestor(hasTestTag(DockTags.limitCard)), useUnmergedTree = true).fetchSemanticsNodes()
                assertEquals(chat, 0, buttons.size)
                assertTrue(chat, compose.textOf(DockTags.limitTitle).isNotBlank())
            }
        }
    }

    @Test
    fun `an unknown stage draws one neutral line and offers nothing`() = appTest(edge) {
        node.setChat(SampleIds.EDGE_LIMIT_SWITCHING) { it.copy(limit = it.limit!!.copy(stop = it.limit!!.stop!!.copy(stage = LimitStage.UNKNOWN))) }
        open(SampleIds.EDGE_LIMIT_SWITCHING)
        assertEquals("This limit is in a state this version does not know.", compose.textOf(DockTags.limitTitle))
        val buttons = compose.onAllNodes(button and hasAnyAncestor(hasTestTag(DockTags.limitCard)), useUnmergedTree = true).fetchSemanticsNodes()
        assertEquals(0, buttons.size)
    }

    @Test
    fun `an option on an engine this build does not offer has no button`() = appTest(busy) {
        node.setChat(SampleIds.LIMIT) {
            val limit = it.limit!!
            it.copy(limit = limit.copy(options = limit.options + limit.options.last().copy(target = limit.options.last().target.copy(engine = Engine.UNKNOWN))))
        }
        open(SampleIds.LIMIT)
        assertEquals(0, compose.onAllNodes(hasTestTag(DockTags.limitOption(3))).fetchSemanticsNodes().size)
    }
}
