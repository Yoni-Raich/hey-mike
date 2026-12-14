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

package dev.androidagent.desktop.composer

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.testing.AppTest

/** The field of the composer of pane [pane]. */
internal fun AppTest.field(pane: Int = 0): SemanticsNodeInteraction = compose.onNodeWithTag(ComposerTags.field(pane))

/** Opens [chatId] in the first pane and lets it settle. */
internal fun AppTest.open(chatId: String) {
    ui.openChat(chatId)
    advance(0)
}

/** Focuses the field when it has not the focus (a click would move the caret) and types [text] at the caret (test keys type no text). */
internal fun AppTest.type(text: String, pane: Int = 0) {
    if (!field(pane).isFocused()) {
        field(pane).performClick()
        advance(0)
    }
    field(pane).performTextInput(text)
    advance(0)
}

/** Presses [key] in the field with the modifiers asked for. Does not settle: assert "at once" first, then `advance(0)`. */
internal fun AppTest.press(key: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false, pane: Int = 0) {
    field(pane).performKeyInput {
        val held = buildList {
            if (ctrl) add(Key.CtrlLeft)
            if (shift) add(Key.ShiftLeft)
            if (alt) add(Key.AltLeft)
        }
        fun go(rest: List<Key>) {
            if (rest.isEmpty()) pressKey(key) else withKeyDown(rest.first()) { go(rest.drop(1)) }
        }
        go(held)
    }
}

/** The text of the composer of pane [pane]. */
internal fun AppTest.text(pane: Int = 0): String = ui.panes[pane].composer.text

/** Gives the field the focus. */
internal fun AppTest.focusField(pane: Int = 0) {
    if (!field(pane).isFocused()) {
        field(pane).performClick()
        advance(0)
    }
}
