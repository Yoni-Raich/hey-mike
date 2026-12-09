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

package dev.androidagent.desktop.overlays

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.theme.MikeMotion

/** The node tagged [tag], in the merged tree: a surface that is fading out is not in it. */
internal fun AppTest.node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag)

/** True when a node tagged [tag] is on the screen. */
internal fun AppTest.has(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

/** Every text, description and state inside the node and its children, joined. */
internal fun SemanticsNodeInteraction.texts(): String {
    fun walk(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(node.config.getOrNull(SemanticsProperties.StateDescription)) +
            node.children.flatMap(::walk)
    return walk(fetchSemanticsNode()).joinToString(" | ")
}

/** Presses [key] on the window, with Ctrl and Shift when asked, then settles. */
internal fun AppTest.keys(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
    compose.onRoot().performKeyInput {
        fun go(held: List<Key>) {
            if (held.isEmpty()) pressKey(key) else withKeyDown(held.first()) { go(held.drop(1)) }
        }
        go(listOfNotNull(Key.CtrlLeft.takeIf { ctrl }, Key.ShiftLeft.takeIf { shift }))
    }
    advance(0)
}

/** Presses [key] (with Ctrl when asked) on the palette's field, then settles. */
internal fun AppTest.paletteKey(key: Key, ctrl: Boolean = false) {
    node(OverlaysTags.paletteInput).performKeyInput {
        if (ctrl) withKeyDown(Key.CtrlLeft) { pressKey(key) } else pressKey(key)
    }
    advance(0)
}

/** Types [text] into the palette's field at its caret, then settles. */
internal fun AppTest.typeInPalette(text: String) {
    node(OverlaysTags.paletteInput).performTextInput(text)
    advance(0)
}

/** Lets a closing surface leave the picture and the semantics. */
internal fun AppTest.gone() = advance(MikeMotion.menuOut.toLong())
