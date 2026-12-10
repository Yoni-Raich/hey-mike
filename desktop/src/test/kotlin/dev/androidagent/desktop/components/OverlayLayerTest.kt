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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The layer's order, motion, focus return, dialog queue and anchors (fix round 1). */
class OverlayLayerTest {
    private val out = MikeMotion.menuOut.toLong()

    @Test
    fun `a select inside a dialog opens above it, takes the keys, and Esc closes only the select`() {
        uiTest(800, 600) {
            var chosen by mutableStateOf(0)
            var selectOpen by mutableStateOf(false)
            var dismissed = 0
            var saved = 0
            setShell {
                DialogFrame("Add a computer", onDismiss = { dismissed++ }, primary = DialogAction("Add", { saved++ })) {
                    Select("Connection", listOf("SSH", "Network", "Phone"), chosen, { chosen = it }, selectOpen, { selectOpen = it }, anchorTag = "sel")
                }
            }
            compose.onNodeWithTag("sel").requestFocus()
            advance(0)
            press(Key.Enter)
            assertTrue("the select opened from the keyboard", selectOpen)
            assertTrue(compose.onNodeWithTag(ComponentTags.menuItem(0)).isFocused())
            press(Key.DirectionDown)
            assertTrue("the menu above the dialog takes the keys", compose.onNodeWithTag(ComponentTags.menuItem(1)).isFocused())
            press(Key.Escape)
            assertFalse("Esc closes the select", selectOpen)
            assertEquals("and not the dialog", 0, dismissed)
            assertTrue("the focus is back on the select's chip", compose.onNodeWithTag("sel").isFocused())

            // Drawn above the scrim: a click reaches its item.
            selectOpen = true
            advance(0)
            compose.onNodeWithTag(ComponentTags.menuItem(2)).performClick()
            advance(0)
            assertEquals(2, chosen)
            assertFalse(selectOpen)

            // An outside click closes the select and does not reach the dialog's button.
            selectOpen = true
            advance(0)
            compose.onNodeWithTag(ComponentTags.dialogPrimary()).performClick()
            advance(0)
            assertFalse(selectOpen)
            assertEquals(0, saved)
            assertEquals(0, dismissed)
        }
    }

    private fun UiTest.surface(reduced: Boolean, open: () -> Boolean, close: () -> Unit, onClick: () -> Unit) = setContent {
        MikeTheme(ThemeMode.DARK, Language.ENGLISH, reducedMotion = reduced) {
            OverlayHost {
                Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) {
                    Box(Modifier.offset(20.dp, 20.dp).size(40.dp, 20.dp).overlayAnchor("a"))
                    if (open()) {
                        Anchored("a", onDismiss = close) {
                            Box(Modifier.size(100.dp, 60.dp).background(Color.Red).testTag("s").clickable(onClick = onClick))
                        }
                    }
                }
            }
        }
    }

    /** The pixel in the middle of the surface, which sits at (20, 44) to (120, 104). */
    private fun UiTest.middle(): Int = picture(png())[70, 74]

    @Test
    fun `a surface fades in and out with the design's durations, and takes no click while it leaves`() {
        uiTest(400, 300) {
            var open by mutableStateOf(false)
            var clicks = 0
            surface(reduced = false, open = { open }, close = { open = false }, onClick = { clicks++ })
            val ground = MikeColors.Dark.canvas.toArgb()
            val red = Color.Red.toArgb()
            open = true
            advance(0)
            advance(MikeMotion.menuIn / 2L)
            val half = middle()
            assertNotEquals("half-way it is partly shown", ground, half)
            assertNotEquals("half-way it is not yet whole", red, half)
            advance(MikeMotion.menuIn.toLong())
            assertEquals("whole after its duration", red, middle())

            open = false
            advance(0)
            compose.onRoot().performMouseInput { click(Offset(70f, 74f)) }
            advance(0)
            assertEquals("a click on a leaving surface does nothing", 0, clicks)
            advance(out)
            assertEquals("gone after its duration", ground, middle())
        }
    }

    @Test
    fun `under reduced motion a surface opens and closes at once`() {
        uiTest(400, 300) {
            var open by mutableStateOf(false)
            surface(reduced = true, open = { open }, close = { open = false }, onClick = {})
            open = true
            advance(0)
            assertEquals(Color.Red.toArgb(), middle())
            open = false
            advance(0)
            assertEquals(MikeColors.Dark.canvas.toArgb(), middle())
        }
    }

    @Test
    fun `a plain focusable without the ring gets the focus back`() {
        uiTest(800, 600) {
            var open by mutableStateOf(false)
            setShell {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.offset(40.dp, 40.dp).size(60.dp, 30.dp).overlayAnchor("plain").focusable())
                    if (open) Anchored("plain", onDismiss = { open = false }) { Menu(listOf(MenuItem("One", {})), onDismiss = { open = false }) }
                }
            }
            compose.onNodeWithTag("plain").requestFocus()
            advance(0)
            open = true
            advance(0)
            assertTrue(compose.onNodeWithTag(ComponentTags.menuItem(0)).isFocused())
            press(Key.Escape)
            assertTrue(compose.onNodeWithTag("plain").isFocused())
        }
    }

    @Test
    fun `a node removed while the menu was open leaves the focus on the shell's first control`() {
        uiTest(800, 600) {
            var open by mutableStateOf(false)
            var gone by mutableStateOf(false)
            setShell {
                Column {
                    SecondaryButton("First", onClick = {}, modifier = Modifier.testTag("first"))
                    if (!gone) SecondaryButton("Opener", onClick = { open = true }, modifier = Modifier.overlayAnchor("opener"))
                    if (open) Anchored("opener", onDismiss = { open = false }) { Menu(listOf(MenuItem("One", {})), onDismiss = { open = false }) }
                }
            }
            compose.onNodeWithTag("opener").requestFocus()
            advance(0)
            press(Key.Enter)
            assertTrue(open)
            gone = true
            advance(0)
            // The anchor left: the menu was dismissed through onDismiss, and the focus went to the fallback.
            assertFalse("the menu closed when its anchor left", open)
            advance(out)
            assertTrue("the shell's first control has the focus", compose.onNodeWithTag("first").isFocused())
        }
    }

    @Test
    fun `a second dialog waits, then shows after the first closes`() {
        uiTest(800, 600) {
            var first by mutableStateOf(true)
            var second by mutableStateOf(true)
            setShell {
                if (first) DialogFrame("First dialog", onDismiss = { first = false }, primary = DialogAction("One", {})) {}
                if (second) DialogFrame("Second dialog", onDismiss = { second = false }, primary = DialogAction("Two", {})) {}
            }
            compose.onNodeWithText("First dialog").assertExists()
            compose.onNodeWithText("Second dialog").assertDoesNotExist()
            press(Key.Escape)
            assertFalse(first)
            assertTrue("Esc closed only the first", second)
            advance(out)
            compose.onNodeWithText("First dialog").assertDoesNotExist()
            compose.onNodeWithText("Second dialog").assertExists()
            assertTrue(compose.onNodeWithTag(ComponentTags.dialogPrimary()).isFocused())
        }
    }

    @Test
    fun `the focus returns to the shell control after a dialog opened from a menu`() {
        uiTest(800, 600) {
            var menu by mutableStateOf(false)
            var dialog by mutableStateOf(false)
            setShell {
                Box(Modifier.fillMaxSize()) {
                    SecondaryButton("More", onClick = { menu = true }, modifier = Modifier.offset(40.dp, 40.dp).overlayAnchor("more"))
                    if (menu) Anchored("more", onDismiss = { menu = false }) { Menu(listOf(MenuItem("Delete", { dialog = true })), onDismiss = { menu = false }) }
                    if (dialog) DialogFrame("Delete?", onDismiss = { dialog = false }, primary = DialogAction("Delete", { dialog = false })) {}
                }
            }
            compose.onNodeWithTag("more").requestFocus()
            advance(0)
            press(Key.Enter)
            assertTrue(menu)
            press(Key.Enter)
            assertFalse(menu)
            assertTrue(dialog)
            advance(out)
            assertTrue("the dialog took the focus", compose.onNodeWithTag(ComponentTags.dialogPrimary()).isFocused())
            press(Key.Escape)
            assertFalse(dialog)
            advance(out)
            assertTrue("back on the control that opened the menu", compose.onNodeWithTag("more").isFocused())
        }
    }

    @Test
    fun `two anchors with one tag is an error that names the tag`() {
        val error = runCatching {
            uiTest(400, 300) {
                setShell {
                    Column {
                        Box(Modifier.size(10.dp).overlayAnchor("twice"))
                        Box(Modifier.size(10.dp).overlayAnchor("twice"))
                    }
                }
            }
        }.exceptionOrNull()
        val messages = generateSequence(error) { it.cause }.mapNotNull { it.message }.toList()
        assertTrue("no error naming the tag: $messages", messages.any { "'twice'" in it })
    }
}
