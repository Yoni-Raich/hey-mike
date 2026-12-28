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

package dev.androidagent.desktop.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.performSemanticsAction

/**
 * Scrolls [node] to the middle of the scrolling containers it lies in, with their ScrollBy
 * action, and lets the scroll's animation run out. Use it, never `performScrollTo`, to reach a
 * row far down a long page: `performScrollTo` waits for that animation on a clock this harness
 * does not move, and never returns (it hung a settings run for 39 minutes; task B11).
 */
fun UiTest.bringIntoView(node: SemanticsNodeInteraction) {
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
