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
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AnswerPanel
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelTest {
    @Test
    fun `each button sends AnswerPanel with its value, the primary one is marked`() {
        for (button in listOf("light", "dark")) {
            appTest(busy) {
                open(SampleIds.PANEL)
                assertEquals("Which theme should the app use?", compose.textOf(DockTags.panelText))
                // Dark is the panel's primary button; Light is not.
                assertEquals(1, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(DockTags.panelPrimary("dark"))).fetchSemanticsNodes().size)
                assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasTestTag(DockTags.panelPrimary("light"))).fetchSemanticsNodes().size)
                val tag = if (button == "dark") DockTags.panelPrimary(button) else DockTags.panelButton(button)
                compose.onNodeWithTag(tag).performClick()
                advance(0)
                val sent = sent().filterIsInstance<AnswerPanel>().single()
                assertEquals(button, sent.buttonId)
                assertEquals("panel-sample", sent.panelId)
                assertTrue(sent.values.isEmpty())
            }
        }
    }
}
