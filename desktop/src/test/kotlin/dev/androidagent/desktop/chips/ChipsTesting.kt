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

package dev.androidagent.desktop.chips

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.composer.focusField
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.theme.MikeMotion

/** Opens [chatId] in the first pane, lets it settle, and puts the focus in its composer. */
internal fun AppTest.openChat(chatId: String) {
    ui.openChat(chatId)
    advance(0)
    focusField()
}

/** The node tagged [tag], in the merged tree: a surface that is fading out is not in it. */
internal fun AppTest.tagged(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag)

/** True when a node tagged [tag] is on the screen. */
internal fun AppTest.shows(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

/** The node's text, as its semantics carry it (a label's text, or its content description). */
internal fun SemanticsNodeInteraction.textOf(): String {
    val config = fetchSemanticsNode().config
    val texts = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
    val description = config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
    return listOfNotNull(texts, description).joinToString(" ")
}

/** Every text inside the node and its children. */
internal fun SemanticsNodeInteraction.allText(): String {
    fun walk(node: androidx.compose.ui.semantics.SemanticsNode): List<String> {
        val own = node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty() +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() +
            listOfNotNull(node.config.getOrNull(SemanticsProperties.StateDescription))
        return own + node.children.flatMap(::walk)
    }
    return walk(fetchSemanticsNode()).joinToString(" | ")
}

/** True when the node says it is selected. */
internal fun SemanticsNodeInteraction.isSelected(): Boolean = fetchSemanticsNode().config.getOrNull(SemanticsProperties.Selected) == true

/** Presses [key] with Ctrl (and Shift) on the window, as a person would from the focused pane. */
internal fun AppTest.chord(key: Key, shift: Boolean = false) {
    compose.onRoot().performKeyInput {
        withKeyDown(Key.CtrlLeft) {
            if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
        }
    }
    advance(0)
}

/** Presses [key] on the node tagged [tag]. */
internal fun AppTest.pressOn(tag: String, key: Key) {
    tagged(tag).performKeyInput { pressKey(key) }
    advance(0)
}

/** Lets a closing surface leave the picture and the semantics. */
internal fun AppTest.afterMenuOut() = advance(MikeMotion.menuOut.toLong())
