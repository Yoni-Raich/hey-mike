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

package dev.androidagent.desktop.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayTest {
    private fun UiTest.anchorAndSurface(x: Int, y: Int, language: Language = Language.ENGLISH) =
        setShell(language) {
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.offset(x.dp, y.dp).size(80.dp, 32.dp).overlayAnchor("anchor"))
                Anchored("anchor", onDismiss = {}) { Box(Modifier.size(200.dp, 120.dp).testTag("surface")) }
            }
        }

    @Test
    fun `an anchored surface opens below its anchor and inside the window`() {
        uiTest(800, 600) {
            anchorAndSurface(100, 100)
            val anchor = compose.onNodeWithTag("anchor").getBoundsInRoot()
            val surface = compose.onNodeWithTag("surface").getBoundsInRoot()
            assertTrue("below: $surface under $anchor", surface.top >= anchor.bottom)
            assertEquals("start edges", anchor.left.value, surface.left.value, 0.5f)
        }
        // The anchor at the bottom edge: the surface opens above it.
        uiTest(800, 600) {
            anchorAndSurface(100, 560)
            val anchor = compose.onNodeWithTag("anchor").getBoundsInRoot()
            val surface = compose.onNodeWithTag("surface").getBoundsInRoot()
            assertTrue("above: $surface over $anchor", surface.bottom <= anchor.top)
        }
        // The anchor at the right edge: the surface moves left to stay inside.
        uiTest(800, 600) {
            anchorAndSurface(716, 100)
            val surface = compose.onNodeWithTag("surface").getBoundsInRoot()
            assertTrue("inside: $surface", surface.right.value <= 800f && surface.left.value >= 0f)
        }
    }

    @Test
    fun `in a right-to-left window it aligns to the anchor's right edge`() {
        uiTest(800, 600) {
            anchorAndSurface(100, 100, Language.HEBREW)
            val anchor = compose.onNodeWithTag("anchor").getBoundsInRoot()
            val surface = compose.onNodeWithTag("surface").getBoundsInRoot()
            assertEquals("end edges", anchor.right.value, surface.right.value, 0.5f)
            assertTrue(surface.top >= anchor.bottom)
        }
    }

    @Test
    fun `a click outside calls onDismiss and does not reach what is under it`() {
        uiTest(800, 600) {
            var dismissed = 0
            var under = 0
            var open by mutableStateOf(true)
            setShell {
                Box(Modifier.fillMaxSize()) {
                    SecondaryButton("Under", onClick = { under++ }, modifier = Modifier.offset(400.dp, 400.dp).testTag("under"))
                    Box(Modifier.offset(20.dp, 20.dp).size(80.dp, 32.dp).overlayAnchor("anchor"))
                    if (open) Anchored("anchor", onDismiss = { dismissed++; open = false }) { Box(Modifier.size(100.dp)) }
                }
            }
            compose.onNodeWithTag("under").performClick()
            advance(0)
            assertEquals(1, dismissed)
            assertEquals(0, under)
            // Closed now: the same click reaches the button.
            compose.onNodeWithTag("under").performClick()
            advance(0)
            assertEquals(1, under)
        }
    }

    @Test
    fun `Esc calls onDismiss`() {
        uiTest(800, 600) {
            var dismissed = 0
            setShell {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.offset(20.dp, 20.dp).size(80.dp, 32.dp).overlayAnchor("anchor"))
                    Anchored("anchor", onDismiss = { dismissed++ }) { Box(Modifier.size(100.dp)) }
                }
            }
            press(Key.Escape)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun `the surface is in the same root as the shell`() {
        uiTest(800, 600) {
            anchorAndSurface(100, 100)
            compose.onNodeWithTag("surface").getBoundsInRoot()
            compose.onAllNodes(isRoot()).assertCountEquals(1)
        }
    }
}
