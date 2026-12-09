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

package dev.androidagent.desktop.firstrun

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.DpRect
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.node.Consent
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.NodeState
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertTrue

/** Helpers of the first-run tests. */
internal fun AppTest.on(tag: String): SemanticsNodeInteraction = compose.onNodeWithTag(tag)

internal fun AppTest.exists(tag: String): Boolean = compose.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()

internal fun AppTest.click(tag: String) {
    compose.onNodeWithTag(tag).performClick()
    advance(0)
}

/** [tag] is on the screen; fails with the tag's name otherwise. */
internal fun AppTest.shows(tag: String) = assertTrue("$tag is not shown", exists(tag))

internal fun AppTest.bounds(tag: String): DpRect = compose.onNodeWithTag(tag, useUnmergedTree = true).getBoundsInRoot()

/** The node's consent is accepted and the window shows the engines step, with [change] applied to the node first. */
internal fun AppTest.onEngines(change: (NodeState) -> NodeState = { it }) {
    node.setState { change(it).copy(consent = Consent(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
    ui.screen = Screen.FirstRun
    ui.firstRunScreen.step = FirstRunStep.ENGINES
    advance(0)
    shows(FirstRunTags.engines)
}

/** The node's consent is accepted and the window shows the place step. */
internal fun AppTest.onPlace(change: (NodeState) -> NodeState = { it }) {
    node.setState { change(it).copy(consent = Consent(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
    ui.screen = Screen.FirstRun
    ui.firstRunScreen.step = FirstRunStep.PLACE
    advance(0)
    shows(FirstRunTags.place)
}

/** [kind]'s engine with [change] applied. */
internal fun NodeState.engine(kind: Engine, change: (EngineState) -> EngineState): NodeState =
    copy(engines = engines.map { if (it.kind == kind) change(it) else it })

/** A node with a test tag that starts with [prefix]. */
internal fun tagStartsWith(prefix: String) = SemanticsMatcher("test tag starts with $prefix") {
    it.config.getOrElseNullable(SemanticsProperties.TestTag) { null }?.startsWith(prefix) == true
}
