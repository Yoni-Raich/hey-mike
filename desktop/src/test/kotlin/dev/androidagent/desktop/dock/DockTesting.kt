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

package dev.androidagent.desktop.dock

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope

/** The busy sample, answering by itself on [scope] is not wanted here: a card stays until a test changes it. */
val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }
val edge: (CoroutineScope) -> ScriptedNode = { SampleNodes.edgeCases() }

fun ComposeUiTest.boundsOf(tag: String): Rect = onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

/** The text a node shows, as its semantics give it: its own, else its children's, in order. */
fun ComposeUiTest.textOf(tag: String): String = textIn(onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())

private fun textIn(node: SemanticsNode): String =
    node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: node.children.joinToString("") { textIn(it) }

/** Open [chatId] in the first pane and wait until its keys are armed. */
fun AppTest.open(chatId: String) {
    ui.openChat(chatId)
    advance(0)
    advance(DockCardKeys.ARM_MILLIS + 100)
}

/** A press on the card at its start corner, inside its padding: the card takes the focus, nothing is answered. */
fun UiTest.focusCard(tag: String) {
    compose.onNodeWithTag(tag, useUnmergedTree = true).performMouseInput { moveTo(Offset(4f, 4f)); press(); release() }
    advance(0)
}

fun UiTest.press(key: Key) = press(listOf(key))

fun UiTest.press(first: Key, second: Key) = press(listOf(first, second))

fun UiTest.press(first: Key, second: Key, third: Key) = press(listOf(first, second, third))

fun UiTest.press(keys: List<Key>) {
    compose.onRoot().performKeyInput { keys.forEach { pressKey(it) } }
    advance(0)
}

/** The node refuses every intent [which] picks, with BUSY. */
fun ScriptedNode.refuse(which: (Intent) -> Boolean) {
    onIntent { if (which(it)) IntentResult.Refused(it.id, RefusalCode.BUSY, "Busy, try again.") else null }
}
