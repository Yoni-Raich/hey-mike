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

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.CheckStop
import dev.androidagent.node.ForceStop
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StopCardTest {
    @Test
    fun `Check again sends CheckStop, Force end sends ForceStop, each once`() {
        for ((tag, kind) in listOf(DockTags.checkAgain to CheckStop::class, DockTags.forceEnd to ForceStop::class)) {
            appTest(busy) {
                open(SampleIds.STOP_UNCONFIRMED)
                assertTrue(compose.textOf(DockTags.stopText).startsWith("Mike sent Stop but could not confirm it."))
                compose.onNodeWithTag(tag).performMouseInput { moveTo(center); press(); release(); press(); release() }
                advance(0)
                val sent = sent().filter { it is CheckStop || it is ForceStop }
                assertEquals(tag, 1, sent.size)
                assertTrue(tag, kind.isInstance(sent.single()))
                assertEquals(SampleIds.STOP_UNCONFIRMED, (sent.single() as dev.androidagent.node.ChatIntent).chatId)
            }
        }
    }

    @Test
    fun `after Force end the card is gone`() = appTest(busy) {
        open(SampleIds.STOP_UNCONFIRMED)
        compose.onNodeWithTag(DockTags.forceEnd).performMouseInput { moveTo(center); press(); release() }
        advance(0)
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(DockTags.stopCard), useUnmergedTree = true).fetchSemanticsNodes().size)
    }
}
