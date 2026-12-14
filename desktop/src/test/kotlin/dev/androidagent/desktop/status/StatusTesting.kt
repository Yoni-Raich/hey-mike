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


package dev.androidagent.desktop.status

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState

/** Whether a node tagged [tag] is on the screen. */
internal fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

/**
 * The text the node tagged [tag] says: its own text, else its children's in order (a button
 * merges its label into itself; a plain row does not), else its content description.
 */
internal fun AppTest.textOf(tag: String): String {
    fun texts(node: SemanticsNode): List<String> =
        node.config.getOrNull(SemanticsProperties.Text)?.map { it.text }
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)
            ?: node.children.flatMap(::texts)
    return texts(compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()).joinToString("")
}

/** The direction the node tagged [tag] laid its first paragraph out in. */
internal fun AppTest.paragraphDirection(tag: String): ResolvedTextDirection {
    val node = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode()
    val results = mutableListOf<TextLayoutResult>()
    node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
    return results.first().getParagraphDirection(0)
}

/** The texts of every control that can be clicked inside the node tagged [tag]. */
internal fun AppTest.buttonsIn(tag: String): List<String> =
    compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag(tag)) or (hasClickAction() and hasTestTag(tag)), useUnmergedTree = false)
        .fetchSemanticsNodes()
        .map { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString("")
                ?: "?"
        }

/** Change the engine [kind] of the node with [change]. */
internal fun AppTest.engine(kind: Engine, change: (EngineState) -> EngineState) {
    node.setState { state -> state.copy(engines = state.engines.map { if (it.kind == kind) change(it) else it }) }
}
