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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Longer than the scroll animation that brings a focused row into view. */
private const val SCROLL_SETTLE = 1000L

class MenuTest {
    private val ran = mutableListOf<String>()
    private var open by mutableStateOf(true)
    private var dismissed = 0

    private fun items() = listOf(
        MenuItem("Alpha", { ran += "Alpha" }),
        MenuItem("Bravo", { ran += "Bravo" }, enabled = false),
        MenuItem("Charlie", { ran += "Charlie" }),
        MenuItem("Delta", { ran += "Delta" }),
    )

    private fun UiTest.menu() = setShell {
        Box(Modifier.fillMaxSize()) {
            SecondaryButton("Open", onClick = { open = true }, modifier = Modifier.offset(40.dp, 40.dp).overlayAnchor("opener"))
            if (open) {
                Anchored("opener", onDismiss = { dismissed++; open = false }) {
                    Menu(items(), onDismiss = { dismissed++; open = false })
                }
            }
        }
    }

    private fun UiTest.focusedItem(): Int? =
        (0..3).firstOrNull { compose.onNodeWithTag(ComponentTags.menuItem(it)).isFocused() }

    @Test
    fun `Down and Up move over enabled items and wrap`() {
        uiTest(800, 600) {
            menu()
            assertEquals(0, focusedItem())
            press(Key.DirectionDown)
            assertEquals("the disabled Bravo is skipped", 2, focusedItem())
            press(Key.DirectionDown)
            assertEquals(3, focusedItem())
            press(Key.DirectionDown)
            assertEquals("wraps to the top", 0, focusedItem())
            press(Key.DirectionUp)
            assertEquals("wraps to the bottom", 3, focusedItem())
            press(Key.DirectionUp)
            assertEquals(2, focusedItem())
            press(Key.MoveHome)
            assertEquals(0, focusedItem())
            press(Key.MoveEnd)
            assertEquals(3, focusedItem())
        }
    }

    @Test
    fun `typing a letter moves to the next item starting with it`() {
        uiTest(800, 600) {
            menu()
            press(Key.D)
            assertEquals(3, focusedItem())
            press(Key.C)
            assertEquals(2, focusedItem())
            press(Key.B)
            assertEquals("a disabled item is not a target", 2, focusedItem())
        }
    }

    @Test
    fun `Enter runs the focused item and closes`() {
        uiTest(800, 600) {
            menu()
            press(Key.DirectionDown)
            press(Key.Enter)
            assertEquals(listOf("Charlie"), ran)
            assertFalse(open)
            assertTrue(dismissed >= 1)
        }
    }

    @Test
    fun `the focus returns to the node that had it before the menu opened`() {
        uiTest(800, 600) {
            open = false
            menu()
            compose.onNodeWithTag("opener").requestFocus()
            advance(0)
            assertTrue(compose.onNodeWithTag("opener").isFocused())
            press(Key.Enter)
            assertTrue("the menu opened", open)
            assertEquals(0, focusedItem())
            press(Key.Escape)
            assertFalse(open)
            assertTrue("the focus went back to the opener", compose.onNodeWithTag("opener").isFocused())
        }
    }

    @Test
    fun `forty items scroll and the focused row is always in view`() {
        uiTest(800, 600) {
            val many = (1..40).map { MenuItem("Item $it", {}) }
            setShell {
                Box(Modifier.fillMaxSize()) {
                    SecondaryButton("Open", onClick = {}, modifier = Modifier.offset(40.dp, 40.dp).overlayAnchor("o"))
                    Anchored("o", onDismiss = {}) { Menu(many, onDismiss = {}, maxHeight = 200.dp) }
                }
            }
            val menu = compose.onNodeWithTag(ComponentTags.menu).getBoundsInRoot()
            assertTrue("capped at 200: ${menu.height}", menu.height.value <= 200.5f)
            for ((key, index) in listOf(Key.MoveEnd to 39, Key.MoveHome to 0, Key.DirectionUp to 39)) {
                press(key)
                // Bringing the focused row into view scrolls with an animation: let it run.
                advance(SCROLL_SETTLE)
                assertTrue(compose.onNodeWithTag(ComponentTags.menuItem(index)).isFocused())
                val row = compose.onNodeWithTag(ComponentTags.menuItem(index)).getBoundsInRoot()
                assertTrue("row $index in view: $row in $menu", row.top.value >= menu.top.value - 0.5f && row.bottom.value <= menu.bottom.value + 0.5f)
            }
        }
        // With no maximum, the window less the layer's margins is the cap.
        uiTest(800, 600) {
            setShell {
                Box(Modifier.fillMaxSize()) {
                    SecondaryButton("Open", onClick = {}, modifier = Modifier.offset(40.dp, 40.dp).overlayAnchor("o"))
                    Anchored("o", onDismiss = {}) { Menu((1..40).map { MenuItem("Item $it", {}) }, onDismiss = {}) }
                }
            }
            val menu = compose.onNodeWithTag(ComponentTags.menu).getBoundsInRoot()
            assertTrue("inside the window: $menu", menu.top.value >= 0f && menu.bottom.value <= 600f)
        }
    }

    @Test
    fun `typing a Hebrew letter moves to the next item starting with it`() {
        uiTest(800, 600) {
            setShell {
                Box(Modifier.fillMaxSize()) {
                    SecondaryButton("Open", onClick = {}, modifier = Modifier.offset(40.dp, 40.dp).overlayAnchor("o"))
                    Anchored("o", onDismiss = {}) {
                        Menu(listOf(MenuItem("אישור", {}), MenuItem("ביטול", {}), MenuItem("גיבוי", {}), MenuItem("בדיקה", {})), onDismiss = {})
                    }
                }
            }
            assertEquals(0, focusedItem())
            typeLetter('ב')
            assertEquals(1, focusedItem())
            typeLetter('ב')
            assertEquals("the next one with the same letter", 3, focusedItem())
            typeLetter('ג')
            assertEquals(2, focusedItem())
        }
    }

    /**
     * A key press that types [letter], as a Hebrew keyboard layout gives it. The test API injects
     * only Latin keys, so the event is built with Compose's own constructor, which is marked
     * internal at 1.8.2 (the harness already opts in to that marker for `hasInvalidations`).
     */
    @OptIn(InternalComposeUiApi::class)
    private fun UiTest.typeLetter(letter: Char) {
        compose.onRoot().performKeyPress(KeyEvent(Key.Unknown, KeyEventType.KeyDown, letter.code))
        advance(0)
    }
}
