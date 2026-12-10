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

package dev.androidagent.desktop.rules

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.DpRect
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope

/** Helpers the whole-app rule tests of phase C share. */
internal val busyNode: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
internal val edgeNode: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

/** A key pressed and released on the root, with the modifiers held, then settled. */
internal fun UiTest.chord(key: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false) {
    compose.onRoot().performKeyInput {
        fun press() = pressKey(key)
        fun withAlt() = if (alt) withKeyDown(Key.AltLeft) { press() } else press()
        fun withShift() = if (shift) withKeyDown(Key.ShiftLeft) { withAlt() } else withAlt()
        if (ctrl) withKeyDown(Key.CtrlLeft) { withShift() } else withShift()
    }
    advance(0)
}

internal fun UiTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

internal fun UiTest.focused(tag: String): Boolean = compose.onNodeWithTag(tag, useUnmergedTree = true).isFocused()

internal fun UiTest.bounds(tag: String): DpRect = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

/** The ids that follow [prefix] in the tags of every node on the screen whose tag starts with it. */
internal fun UiTest.tagsWith(prefix: String): List<String> =
    compose.onAllNodes(SemanticsMatcher("tag starts with $prefix") { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith(prefix) == true }, useUnmergedTree = true)
        .fetchSemanticsNodes().mapNotNull { it.config.getOrNull(SemanticsProperties.TestTag) }

internal fun AppTest.sentOf(type: Class<*>) = sent().filter { type.isInstance(it) }
