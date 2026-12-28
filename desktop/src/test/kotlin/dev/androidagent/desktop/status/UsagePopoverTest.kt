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


package dev.androidagent.desktop.status

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.Engine
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.SwitchCodexAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsagePopoverTest {
    private fun AppTest.openPopover() {
        compose.onNodeWithTag(StatusTags.footerAccount).performClick()
        advance(0)
        assertEquals(Surface.UsagePopover, ui.surface)
        assertTrue(exists(StatusTags.usagePopover))
    }

    @Test
    fun `it lists Codex and Claude and never another engine`() = appTest {
        // busy() has a third engine, Antigravity, whose sign-in failed (ruling 12: never offered).
        assertTrue(node.state.value.engines.any { it.kind == Engine.ANTIGRAVITY })
        openPopover()
        assertTrue(exists(StatusTags.usageEngine(Engine.CODEX.name)))
        assertTrue(exists(StatusTags.usageEngine(Engine.CLAUDE.name)))
        assertFalse(exists(StatusTags.usageEngine(Engine.ANTIGRAVITY.name)))
        assertFalse(exists(StatusTags.usageEngine(Engine.UNKNOWN.name)))
        assertEquals(0, compose.onAllNodes(hasText("Antigravity", substring = true, ignoreCase = true) and hasAnyAncestor(hasTestTag(StatusTags.usagePopover))).fetchSemanticsNodes().size)
        // Codex's windows, with what is left.
        assertTrue(compose.onAllNodes(hasText("5 h · 18% left") and hasAnyAncestor(hasTestTag(StatusTags.usageEngine("CODEX")))).fetchSemanticsNodes().isNotEmpty())
        // Each block refreshes its own engine.
        compose.onNodeWithTag(StatusTags.usageRefresh(Engine.CLAUDE.name)).performClick()
        advance(0)
        assertEquals(Engine.CLAUDE, lastSent<RefreshUsage>().engine)
    }

    @Test
    fun `choosing the other account sends SwitchCodexAccount with its id and closes`() = appTest {
        openPopover()
        compose.onNodeWithTag(StatusTags.usageAccount("account-work")).performClick()
        advance(0)
        assertEquals("account-work", lastSent<SwitchCodexAccount>().accountId)
        assertNull(ui.surface)
    }

    @Test
    fun `the active account cannot be chosen again`() = appTest {
        openPopover()
        compose.onNodeWithTag(StatusTags.usageAccount("account-personal")).performClick()
        advance(0)
        assertTrue(sent().none { it is SwitchCodexAccount })
        assertEquals("the popover stays open", Surface.UsagePopover, ui.surface)

        // While a switch is under way no account can be chosen.
        node.setState { it.copy(codexAccounts = it.codexAccounts.copy(switching = true)) }
        advance(0)
        compose.onNodeWithTag(StatusTags.usageAccount("account-work")).performClick()
        advance(0)
        assertTrue(sent().none { it is SwitchCodexAccount })
    }
}
