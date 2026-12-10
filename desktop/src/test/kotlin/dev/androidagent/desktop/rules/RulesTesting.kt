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
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.dock.DockCardKeys
import dev.androidagent.desktop.list.ListTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.node.ChatState
import dev.androidagent.node.testkit.ScriptedNode

/** The chat as the node holds it now (a read through `setChat` that changes nothing). */
internal fun ScriptedNode.chatNow(id: String): ChatState {
    var out: ChatState? = null
    setChat(id) { it.also { chat -> out = chat } }
    return out!!
}

/** True when a node with [tag] is on the screen. */
internal fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

internal fun AppTest.node(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag)

/** Opens [chatId] in the first pane and waits until a card's keys are armed. */
internal fun AppTest.openChat(chatId: String) {
    ui.openChat(chatId)
    advance(0)
    advance(DockCardKeys.ARM_MILLIS + 100)
}

/** The id of the list section [chatId]'s row sits under: the last header above it. Null when its row is not drawn. */
internal fun AppTest.sectionOf(chatId: String): String? {
    val row = compose.onAllNodesWithTag(ListTags.chatRow(chatId), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull() ?: return null
    val top = row.positionInRoot.y
    return SECTIONS.mapNotNull { id ->
        compose.onAllNodesWithTag(ListTags.section(id), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { id to it.positionInRoot.y }
    }.filter { it.second <= top }.maxByOrNull { it.second }?.first
}

private val SECTIONS = listOf("needsYou", "working", "pinned", "today", "yesterday", "thisWeek", "earlier")

/** True when text containing [text] is drawn inside the node tagged [tag]. */
internal fun AppTest.drawnIn(tag: String, text: String): Boolean =
    compose.onAllNodes(hasText(text, substring = true) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

/** Presses [key] on the whole window (the root), with the modifiers asked for, and settles. */
internal fun AppTest.rootKey(key: Key, ctrl: Boolean = false, shift: Boolean = false, alt: Boolean = false) {
    compose.onRoot().performKeyInput {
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
    advance(0)
}

/** For a failure message: the tops of the section headers and of [chatId]'s row. */
internal fun AppTest.sectionDump(chatId: String): String {
    val row = compose.onAllNodesWithTag(ListTags.chatRow(chatId), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.positionInRoot
    val heads = SECTIONS.mapNotNull { id ->
        compose.onAllNodesWithTag(ListTags.section(id), useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()?.let { "$id=${it.positionInRoot.y}" }
    }
    return "row=$row headers=$heads"
}
