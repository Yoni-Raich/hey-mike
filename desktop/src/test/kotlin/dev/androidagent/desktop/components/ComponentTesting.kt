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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode

/** [content] inside the theme and the overlay layer, on the canvas, filling the window. */
fun UiTest.setShell(language: Language = Language.ENGLISH, mode: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
    setContent {
        MikeTheme(mode, language) {
            OverlayHost {
                Box(Modifier.fillMaxSize().background(LocalMikeColors.current.canvas)) { content() }
            }
        }
    }
}

/** One key pressed and released on whatever has the focus, then settled. */
fun UiTest.press(key: Key, shift: Boolean = false) {
    compose.onRoot().performKeyInput {
        if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
    }
    advance(0)
}

/** True when the node has the focus. */
fun SemanticsNodeInteraction.isFocused(): Boolean =
    fetchSemanticsNode().config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Focused) { null } == true
