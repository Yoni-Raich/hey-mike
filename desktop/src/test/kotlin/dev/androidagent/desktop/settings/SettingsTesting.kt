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


package dev.androidagent.desktop.settings

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.withKeyDown
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope

/** The busy sample, not live: nothing happens by itself. */
internal val busy: (CoroutineScope) -> ScriptedNode = { SampleNodes.busy() }

/** Settings on [tab], drawn. */
internal fun AppTest.openSettings(tab: SettingsTab) {
    ui.screen = Screen.Settings(tab)
    advance(0)
    advance(0)
}

/** Scrolls the node tagged [tag] into view and clicks it. */
internal fun AppTest.click(tag: String) {
    scrollTo(tag)
    compose.onNodeWithTag(tag).performClick()
    advance(0)
    advance(0)
}

/** Scrolls the node tagged [tag] into view; see [bringIntoView]. */
internal fun AppTest.scrollTo(tag: String) = bringIntoView(compose.onNodeWithTag(tag))

/**
 * Scrolls [node] to the middle of the scrolling containers it lies in, with their ScrollBy
 * action, and lets the scroll's animation run out. (`performScrollTo` waits for that animation
 * on a clock this harness does not move, and never returns.)
 */
internal fun AppTest.bringIntoView(node: SemanticsNodeInteraction) {
    val target = node.fetchSemanticsNode()
    val size = target.size
    val at = target.positionInRoot
    val cx = at.x + size.width / 2f
    val cy = at.y + size.height / 2f
    val vertical = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNodes()
        .filter { cx in it.boundsInRoot.left..it.boundsInRoot.right && it.boundsInRoot.height > 0f }
    for (scroller in vertical) {
        val box = scroller.boundsInRoot
        if (cy in box.top..box.bottom && size.height <= box.height) continue
        val dy = cy - box.center.y
        compose.onNode(SemanticsMatcher("scroller ${scroller.id}") { it.id == scroller.id }).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
        advance(SCROLL_MILLIS)
    }
    val moved = node.fetchSemanticsNode()
    val mx = moved.positionInRoot.x + moved.size.width / 2f
    val my = moved.positionInRoot.y + moved.size.height / 2f
    val horizontal = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange)).fetchSemanticsNodes()
        .filter { my in it.boundsInRoot.top..it.boundsInRoot.bottom && it.boundsInRoot.width > 0f }
    for (scroller in horizontal) {
        val box = scroller.boundsInRoot
        if (mx in box.left..box.right) continue
        val rtl = scroller.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange)?.reverseScrolling == true
        val dx = (mx - box.center.x) * (if (rtl) -1 else 1)
        compose.onNode(SemanticsMatcher("scroller ${scroller.id}") { it.id == scroller.id }).performSemanticsAction(SemanticsActions.ScrollBy) { it(dx, 0f) }
        advance(SCROLL_MILLIS)
    }
    advance(0)
}

private const val SCROLL_MILLIS = 1_000L

internal fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

/**
 * The text of the node tagged [tag]: a field's text when it holds one, else every text in it and
 * under it (unmerged tree), in order, joined by a space.
 */
internal fun AppTest.textOf(tag: String): String {
    val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    fun editable(n: SemanticsNode): String? =
        n.config.getOrNull(SemanticsProperties.EditableText)?.text ?: n.children.firstNotNullOfOrNull { editable(it) }
    editable(node)?.let { return it }
    val texts = mutableListOf<String>()
    fun walk(n: SemanticsNode) {
        n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
        n.children.forEach { walk(it) }
    }
    walk(node)
    return texts.joinToString(" ")
}

/** Presses [key] with the modifiers given. */
@OptIn(ExperimentalTestApi::class)
internal fun AppTest.press(key: Key, ctrl: Boolean = false, shift: Boolean = false) {
    compose.onRoot().performKeyInput {
        fun go() = if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
        if (ctrl) withKeyDown(Key.CtrlLeft) { go() } else go()
    }
    advance(0)
    advance(0)
}

/** Waits out a menu or a dialog leaving. */
internal fun AppTest.settle() {
    advance(MikeMotion.menuOut.toLong() + 50)
    advance(0)
}
