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
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.Engine
import dev.androidagent.node.NodePhase
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The neutral branches of every contract value this group reads (`NodePhase`, `UpdatePhase`, `RuntimeStage`, `Engine`, `SignIn`). */
class StatusUnknownTest {
    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() {
        // NodePhase.UNKNOWN: see PhaseScreensTest. Here the rest.
        appTest({ SampleNodes.starting().apply { setState { s -> s.copy(engines = s.engines.map { it.copy(runtime = RuntimeView(stage = RuntimeStage.UNKNOWN)) }) } } }) {
            val row = StatusTags.phaseEngine(Engine.CODEX.name)
            assertTrue(compose.onAllNodes(hasText("State not known") and hasAnyAncestor(hasTestTag(row))).fetchSemanticsNodes().isNotEmpty())
            assertEquals(emptyList<String>(), buttonsIn(StatusTags.nodePhaseScreen))
        }
        appTest {
            node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.UNKNOWN)) }
            advance(0)
            assertFalse(exists(StatusTags.updatePill))

            // An engine this build does not know, as the default and as a chat's engine.
            node.setState { it.copy(settings = it.settings.copy(defaultEngine = Engine.UNKNOWN)) }
            node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(engine = Engine.UNKNOWN), summary = it.summary?.copy(engine = Engine.UNKNOWN)) }
            advance(0)
            assertEquals("Engine not known", textOf(StatusTags.footerAccount))
            assertFalse("no usage for an engine not known", exists(StatusTags.footerRefresh))
            ui.openChat(SampleIds.IDLE)
            advance(0)
            assertEquals("This chat's engine is not known to this version of Mike.", textOf(StatusTags.noticeText(SampleIds.IDLE)))
            assertEquals(emptyList<String>(), buttonsIn(StatusTags.engineNotice(SampleIds.IDLE)))
        }
        appTest({ SampleNodes.failed().apply { setState { it.copy(phase = NodePhase.UNKNOWN) } } }) {
            assertEquals(emptyList<String>(), buttonsIn(StatusTags.nodePhaseScreen))
        }
    }
}
