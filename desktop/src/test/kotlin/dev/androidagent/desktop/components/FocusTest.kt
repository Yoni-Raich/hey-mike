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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.MikeColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusTest {
    /** The ring is 2 dp of `focus` drawn 2 dp outside the control: the pixel 3 dp left of its middle. */
    private fun UiTest.ringShown(tag: String): Boolean {
        val b = compose.onNodeWithTag(tag).getBoundsInRoot()
        val r = Rect(b.left.value, b.top.value, b.right.value, b.bottom.value)
        val p = picture(png())
        return p[(r.left - 3).toInt(), r.center.y.toInt()] == MikeColors.Dark.focus.toArgb()
    }

    @Test
    fun `the ring shows for keyboard focus and not after a mouse click`() {
        uiTest(400, 120) {
            setShell {
                Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    SecondaryButton("First", onClick = {}, modifier = Modifier.testTag("first"))
                    SecondaryButton("Second", onClick = {}, modifier = Modifier.testTag("second"))
                }
            }
            assertFalse("no focus, no ring", ringShown("first"))
            press(Key.Tab)
            assertTrue(compose.onNodeWithTag("first").isFocused())
            assertTrue("keyboard focus shows the ring", ringShown("first"))

            compose.onNodeWithTag("second").performMouseInput { click() }
            advance(0)
            assertTrue("a click focuses the button", compose.onNodeWithTag("second").isFocused())
            assertFalse("no ring after a mouse click", ringShown("second"))
            assertFalse(ringShown("first"))

            press(Key.Tab, shift = true)
            assertTrue(compose.onNodeWithTag("first").isFocused())
            assertTrue("the keyboard brings the ring back", ringShown("first"))
            assertEquals(false, ringShown("second"))
        }
    }
}
