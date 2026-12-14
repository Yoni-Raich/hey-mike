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
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.NodePhase
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhaseScreensTest {
    @Test
    fun `STARTING shows each engine's stage`() = appTest({ SampleNodes.starting() }) {
        assertTrue(exists(StatusTags.nodePhaseScreen))
        assertTrue(compose.onAllNodes(hasText("Starting Mike…")).fetchSemanticsNodes().isNotEmpty())
        // starting(): Codex is PREPARING at 0.4, Claude READY.
        fun stage(engine: String, text: String) = compose.onAllNodes(hasText(text) and hasAnyAncestor(hasTestTag(StatusTags.phaseEngine(engine)))).fetchSemanticsNodes().isNotEmpty()
        assertTrue(stage("CODEX", "Codex"))
        assertTrue(stage("CODEX", "Preparing · 40%"))
        assertTrue(stage("CLAUDE", "Claude"))
        assertTrue(stage("CLAUDE", "Ready"))
        assertFalse("the list is hidden", exists(StatusTags.listFooter))
    }

    @Test
    fun `FAILED shows the problem text left-to-right and Copy details copies it`() = appTest({ SampleNodes.failed() }, language = Language.HEBREW) {
        val problem = node.state.value.problem!!
        assertTrue(compose.onAllNodes(hasText("לא ניתן היה להפעיל את Mike")).fetchSemanticsNodes().isNotEmpty())
        assertEquals(problem, textOf(StatusTags.phaseProblem))
        assertEquals("the node's English stays left to right in a Hebrew window", ResolvedTextDirection.Ltr, paragraphDirection(StatusTags.phaseProblem))
        compose.onNodeWithTag(StatusTags.phaseCopy).performClick()
        advance(0)
        assertEquals(listOf(problem), platform.copied)
    }

    @Test
    fun `UNKNOWN shows the neutral line and no button`() = appTest({ SampleNodes.failed().apply { setState { it.copy(phase = NodePhase.UNKNOWN) } } }) {
        assertTrue(exists(StatusTags.nodePhaseScreen))
        assertTrue(compose.onAllNodes(hasText("Mike is in a state this version does not know")).fetchSemanticsNodes().isNotEmpty())
        assertEquals(emptyList<String>(), buttonsIn(StatusTags.nodePhaseScreen))
        assertFalse("the problem of another phase is not shown", exists(StatusTags.phaseProblem))
    }

    @Test
    fun `the no-chat screen counts chats with needsYou whose parent is null, and its link opens the oldest`() = appTest {
        assertTrue(ui.panes.isEmpty())
        assertTrue(exists(StatusTags.noChatScreen))
        val chats = node.state.value.chats
        val needy = chats.filter { it.needsYou && it.parentChatId == null }
        // busy() has a helper that needs the user: it is counted on its parent, not again.
        assertNotEquals(needy.size, chats.count { it.needsYou })
        assertEquals("${needy.size} chats need you.", textOf(StatusTags.noChatNeedsLink))
        // The oldest need first, as in the list's Needs you section.
        val oldest = needy.minBy { it.statusSince ?: it.lastActivityAt }
        compose.onNodeWithTag(StatusTags.noChatNeedsLink).performClick()
        advance(0)
        assertEquals(listOf(oldest.id), ui.panes.map { it.chatId })
    }

    @Test
    fun `the no-chat screen with nobody waiting has no link, and New chat opens the picker`() = appTest({ SampleNodes.empty() }) {
        assertTrue(exists(StatusTags.noChatScreen))
        assertFalse(exists(StatusTags.noChatNeedsLink))
        compose.onNodeWithTag(StatusTags.noChatNewChat).performClick()
        advance(0)
        assertEquals(dev.androidagent.desktop.app.Surface.NewChat, ui.surface)
    }
}
