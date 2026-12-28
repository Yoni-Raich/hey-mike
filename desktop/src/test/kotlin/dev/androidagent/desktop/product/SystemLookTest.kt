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

package dev.androidagent.desktop.product

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.sp
import dev.androidagent.desktop.firstrun.FirstRunStringsEn
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** The system's look reaches the app (plan 2E, task E9): its text scale and its reduced motion. */
class SystemLookTest {
    private val AppTest.look: FakeSystemLook get() = env.look as FakeSystemLook

    /** The welcome sentence (15 sp, 24 sp lines): its size and the height of its first line, in pixels. */
    private fun AppTest.welcomeLine(): Pair<Float, Float> {
        val results = mutableListOf<TextLayoutResult>()
        val node = compose.onNodeWithText(FirstRunStringsEn.welcomeBody, substring = true).fetchSemanticsNode()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        val layout = results.single()
        assertEquals(15.sp, layout.layoutInput.style.fontSize)
        val px = with(layout.layoutInput.density) { layout.layoutInput.style.fontSize.toPx() }
        return px to (layout.getLineBottom(0) - layout.getLineTop(0))
    }

    @Test
    fun `a system text scale of 1,5 makes a 15 sp text 1,5 times taller`() = appTest({ SampleNodes.firstRun() }) {
        val (size, line) = welcomeLine()
        assertEquals(15f, size, 0.01f)
        look.textScale.value = 1.5f
        advance(0)
        val (bigSize, bigLine) = welcomeLine()
        assertEquals(22.5f, bigSize, 0.01f)
        assertEquals(1.5f, bigLine / line, 0.02f)
    }

    @Test
    fun `reduced motion from the system stops the working arc`() = appTest({ SampleNodes.busy() }) {
        // The chat list, where the working chats' arcs turn (and nothing else moves with motion reduced).
        fun row() = compose.onNodeWithTag(ListTags.chatList).captureToImage().toPixelMap().let { map ->
            IntArray(map.width * map.height) { i -> map[i % map.width, i / map.width].hashCode() }.toList()
        }
        // Motion on: the arc turns, so two moments differ.
        val before = row()
        advance(250)
        assertNotEquals(before, row())
        // The system asks for less motion: LocalReducedMotion is true and the arc stands still.
        look.reducedMotion.value = true
        advance(0)
        val still = row()
        advance(250)
        assertEquals(still, row())
    }
}
