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

package dev.androidagent.desktop.product

import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.node.RefreshAccount
import org.junit.Assert.fail

/** Helpers of the product tests (plan 2E, task E9). */

internal fun AppTest.has(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

/** Brings the node tagged [tag] into view and clicks it. */
internal fun AppTest.tap(tag: String) {
    bringIntoView(compose.onNodeWithTag(tag))
    compose.onNodeWithTag(tag).performClick()
    advance(0)
}

/** Every text in and under the node tagged [tag], marks of direction left out, joined by a space. */
internal fun AppTest.textUnder(tag: String): String {
    val texts = mutableListOf<String>()
    fun walk(n: SemanticsNode) {
        n.config.getOrNull(SemanticsProperties.Text)?.forEach { texts += it.text }
        n.children.forEach { walk(it) }
    }
    walk(compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode())
    return Bidi.clean(texts.joinToString(" "))
}

/**
 * Settles until [done], for what ends on another thread (the terminal is opened off the UI
 * thread, as the product's control blocks). A real deadline of 10 s; virtual time does not move.
 */
internal fun AppTest.until(what: String, done: () -> Boolean) {
    val deadline = System.nanoTime() + 10_000_000_000L
    while (true) {
        advance(0)
        if (done()) return
        if (System.nanoTime() > deadline) fail("not reached in 10 s: $what")
        Thread.sleep(5)
    }
}

internal fun AppTest.refreshes(): Int = sent().count { it is RefreshAccount }
