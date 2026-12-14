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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import dev.androidagent.desktop.text.CoreStringsEn
import dev.androidagent.desktop.text.CoreStringsHe
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tooltips, toasts, reasons and glyph names (fix round 1). */
class TooltipTest {
    private val delay = MikeMotion.tooltipDelay.toLong()

    private fun UiTest.twoButtons() = setShell {
        Row(Modifier.padding(40.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            IconButton(dev.androidagent.desktop.theme.MikeIcons.close, "Close", onClick = {}, modifier = Modifier.testTag("a"))
            IconButton(dev.androidagent.desktop.theme.MikeIcons.copy, "Copy", onClick = {}, modifier = Modifier.testTag("b"))
        }
    }

    private fun UiTest.tooltipSays(text: String): Boolean =
        compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.TestTag, ComponentTags.tooltip)).fetchSemanticsNodes().isNotEmpty() &&
            compose.onAllNodes(androidx.compose.ui.test.hasText(text), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `a tooltip shows after the delay on hover and not before`() {
        uiTest(400, 200) {
            twoButtons()
            compose.onNodeWithTag("a").performMouseInput { moveTo(center) }
            advance(delay - 50)
            assertTrue("not before the delay", !tooltipSays("Close"))
            advance(100)
            assertTrue("after the delay", tooltipSays("Close"))
        }
    }

    @Test
    fun `keyboard focus shows the tooltip too`() {
        uiTest(400, 200) {
            twoButtons()
            press(Key.Tab)
            assertTrue(compose.onNodeWithTag("a").isFocused())
            advance(delay + 50)
            assertTrue(tooltipSays("Close"))
        }
    }

    @Test
    fun `moving to the next control while a tooltip shows shows the next one without the delay`() {
        uiTest(400, 200) {
            twoButtons()
            compose.onNodeWithTag("a").performMouseInput { moveTo(center) }
            advance(delay + 50)
            assertTrue(tooltipSays("Close"))
            compose.onNodeWithTag("b").performMouseInput { moveTo(center) }
            advance(50)
            assertTrue("the next tooltip at once", tooltipSays("Copy"))
        }
    }

    @Test
    fun `a disabled segment with a reason is reached by the keyboard and says the reason`() {
        uiTest(400, 200) {
            val reason = "Codex cannot steer this run"
            setShell {
                SegmentedControl(listOf(Choice("Steer", enabled = false, reason = reason), Choice("Queue")), 1, {})
            }
            press(Key.Tab)
            val steer = compose.onNodeWithTag(ComponentTags.segment(0))
            assertTrue("the keyboard stops on it", steer.isFocused())
            steer.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, reason))
                .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
            advance(delay + 50)
            assertTrue("the reason is its tooltip", tooltipSays(reason))
        }
    }

    @Test
    fun `a toast expires after MikeMotion toast and not before`() {
        uiTest(400, 300) {
            val expired = mutableListOf<String>()
            var toasts by mutableStateOf(listOf(ToastModel("1", "Copied")))
            setShell {
                ToastStack(toasts, onAction = {}, modifier = Modifier.fillMaxSize(), onExpire = { expired += it.id; toasts = toasts - it })
            }
            compose.onNodeWithText("Copied").assertExists()
            advance(MikeMotion.toast - 20L)
            assertEquals("not before", emptyList<String>(), expired)
            advance(40)
            assertEquals(listOf("1"), expired)
        }
    }

    @Test
    fun `every chat status has a glyph name in both languages`() {
        for (status in ChatStatus.entries) {
            val en = glyphName(status, CoreStringsEn)
            val he = glyphName(status, CoreStringsHe)
            assertTrue("$status has no English name", en.isNotBlank())
            assertTrue("$status has no Hebrew name", he.isNotBlank())
            assertNotEquals("$status: the Hebrew name is the English one", en, he)
        }
        assertEquals(CoreStringsEn.glyphUnknown, glyphName(ChatStatus.UNKNOWN, CoreStringsEn))
        assertEquals(CoreStringsHe.glyphUnknown, glyphName(ChatStatus.UNKNOWN, CoreStringsHe))
    }

    @Test
    fun `a drawn glyph exposes its name`() {
        uiTest(100, 100) {
            setContent { MikeTheme(ThemeMode.DARK, Language.HEBREW) { StatusGlyph(ChatStatus.QUEUE_HELD, Modifier.testTag("g")) } }
            compose.onNodeWithTag("g").assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(CoreStringsHe.glyphQueueHeld)))
        }
    }
}
