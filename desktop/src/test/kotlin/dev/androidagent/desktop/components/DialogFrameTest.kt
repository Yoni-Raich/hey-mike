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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DialogFrameTest {
    private var primary = 0
    private var secondary = 0
    private var dismissed = 0
    private var open by mutableStateOf(true)
    private var shellClicks = 0

    private fun UiTest.dialog(destructive: Boolean = false) = setShell {
        Box(Modifier.fillMaxSize()) {
            SecondaryButton("Behind", onClick = { shellClicks++ }, modifier = Modifier.testTag("behind"))
            if (open) {
                DialogFrame(
                    title = "Delete chat?",
                    onDismiss = { dismissed++; open = false },
                    primary = DialogAction(if (destructive) "Delete" else "Save", { primary++ }),
                    secondary = DialogAction("Cancel", { secondary++ }),
                    destructive = destructive,
                ) { DialogText("The chat and its messages go.") }
            }
        }
    }

    @Test
    fun `Enter runs the primary action, Esc the dismiss`() {
        uiTest(800, 600) {
            dialog()
            assertTrue(compose.onNodeWithTag(ComponentTags.dialogPrimary()).isFocused())
            press(Key.Enter)
            assertEquals(1, primary)
            assertEquals(0, secondary)
            press(Key.Escape)
            assertEquals(1, dismissed)
        }
    }

    @Test
    fun `a destructive dialog opens with the focus on the secondary action`() {
        uiTest(800, 600) {
            dialog(destructive = true)
            assertTrue(compose.onNodeWithTag(ComponentTags.dialogSecondary()).isFocused())
            press(Key.Enter)
            assertEquals("Enter on the safe button runs the safe button", 1, secondary)
            assertEquals(0, primary)
        }
    }

    @Test
    fun `Tab stays inside the dialog`() {
        uiTest(800, 600) {
            dialog()
            val inside = listOf(ComponentTags.dialogPrimary(), ComponentTags.dialogSecondary())
            val seen = mutableSetOf<String>()
            repeat(5) {
                press(Key.Tab)
                val now = inside.filter { compose.onNodeWithTag(it).isFocused() }
                assertEquals("one dialog button has the focus after Tab ${it + 1}", 1, now.size)
                seen += now
                assertTrue(!compose.onNodeWithTag("behind").isFocused())
            }
            assertEquals("Tab goes round both buttons", inside.toSet(), seen)
            repeat(3) {
                press(Key.Tab, shift = true)
                assertEquals(1, inside.count { tag -> compose.onNodeWithTag(tag).isFocused() })
            }
            // A click on the scrim reaches nothing under it.
            compose.onNodeWithTag("behind").performClick()
            advance(0)
            assertEquals(0, shellClicks)
        }
    }

    @Test
    fun `the dialog has the Dialog role and its title as its name`() {
        uiTest(800, 600) {
            dialog()
            compose.onNode(isDialog())
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Delete chat?"))
            compose.onNodeWithTag(ComponentTags.dialog).assert(isDialog())
        }
    }

    @Test
    fun `tall content scrolls between a fixed title and fixed buttons and never leaves a small window`() {
        uiTest(360, 260) {
            setShell {
                DialogFrame("A long dialog", onDismiss = {}, primary = DialogAction("Done", {})) {
                    repeat(30) { DialogText("Line ${it + 1} of a long explanation.") }
                }
            }
            val dialog = compose.onNodeWithTag(ComponentTags.dialog).getBoundsInRoot()
            assertTrue("inside the window: $dialog", dialog.top.value >= 0f && dialog.bottom.value <= 260f)
            for (tag in listOf(ComponentTags.dialogTitle(), ComponentTags.dialogPrimary())) {
                val part = compose.onNodeWithTag(tag).getBoundsInRoot()
                assertTrue("$tag inside the dialog: $part in $dialog", part.top >= dialog.top && part.bottom <= dialog.bottom)
            }
            val last = compose.onNodeWithText("Line 30 of a long explanation.").getUnclippedBoundsInRoot()
            assertTrue("the content scrolls: the last line is below the dialog", last.top >= dialog.bottom)
        }
    }
}
