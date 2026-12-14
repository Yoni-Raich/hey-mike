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

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelTest {
    @Test
    fun `C4 an English title cut in a Hebrew window keeps its head and puts the ellipsis at its own end`() = uiTest(400, 200) {
        setShell(Language.HEBREW) {
            Column {
                Label("Plan the vegetable beds for the whole spring", MikeType.title, LocalMikeColors.current.text, Modifier.width(120.dp).testTag("en"))
                Label("GPT-5.5 · גבוה", MikeType.label, LocalMikeColors.current.text, Modifier.fillMaxWidth().testTag("mixed"))
            }
        }
        val cut = layout("en")
        // On the desktop a line cut by its `…` shows as overflow past the one line it may take.
        assertTrue("the title is cut", cut.hasVisualOverflow)
        assertEquals(ResolvedTextDirection.Ltr, cut.getParagraphDirection(0))
        // The head of the title is in the left half of its box: the ellipsis is after it, at the right.
        assertTrue("the head shows at the left: ${cut.getBoundingBox(0)}", cut.getBoundingBox(0).left < cut.size.width / 2f)
        // A label of both directions still reads in the window's direction (model, then effort).
        assertEquals(ResolvedTextDirection.Rtl, layout("mixed").getParagraphDirection(0))
    }

    private fun UiTest.layout(tag: String): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.first()
    }
}
