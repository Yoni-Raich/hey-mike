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


package dev.androidagent.desktop.pane

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import dev.androidagent.desktop.text.CoreStringsEn
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.ChatFolder
import dev.androidagent.node.Engine
import dev.androidagent.node.HelperView
import dev.androidagent.node.ModelSelection
import dev.androidagent.node.RunStage
import dev.androidagent.node.RunView
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class HeaderTest {
    private val longPath = "C:\\Users\\me\\projects\\clients\\northwind\\archive-2026\\worktrees\\hey-mike-a11y-rebind\\recipe-box"

    private fun PaneTest.pathText(): String {
        val node = compose.onNodeWithTag(PaneTags.path(0), useUnmergedTree = true).fetchSemanticsNode()
        return node.config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""
    }

    private fun PaneTest.pathLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithTag(PaneTags.path(0), useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(results)
        return results.single()
    }

    private fun folderChat(language: Language) = paneTest(language = language, widthPx = 640) {
        node.setChat(SampleIds.WORKING) { it.copy(summary = it.summary!!.copy(folder = ChatFolder(longPath, "recipe-box"))) }
        ui.openChat(SampleIds.WORKING)
        advance(0)
        val drawn = pathText()
        // Wrapped left to right by `Bidi.ltr`: the line's mark and LRE before it, PDF and the line's mark after it.
        assertTrue("wrapped left to right: $drawn", drawn[1] == '\u202A' && drawn[drawn.length - 2] == '\u202C')
        assertTrue("no isolate: $drawn", drawn.none { it in '\u2066'..'\u2069' })
        val shown = drawn.substring(2, drawn.length - 2)
        assertTrue("shortened in the middle: $shown", "…" in shown && shown.length < longPath.length)
        assertTrue("keeps the drive: $shown", shown.startsWith("C:\\Users"))
        assertTrue("keeps the folder's name: $shown", shown.endsWith("recipe-box"))
        // Drawn left to right: the drive stands left of the folder's name, in either window.
        val layout = pathLayout()
        val first = drawn.indexOf('C')
        val last = drawn.lastIndexOf('x')
        assertEquals(ResolvedTextDirection.Ltr, layout.getBidiRunDirection(first))
        assertTrue("C is left of the end", layout.getBoundingBox(first).left < layout.getBoundingBox(last).left)
    }

    @Test
    fun `a folder chat shows its path left-to-right and shortened in the middle, also in a Hebrew window`() {
        folderChat(Language.ENGLISH)
        folderChat(Language.HEBREW)
    }

    @Test
    fun `a general chat says General chat`() = paneTest {
        ui.openChat(SampleIds.QUESTION)
        advance(0)
        val place = hasAnyAncestor(hasTestTag(PaneTags.place(0)))
        compose.onAllNodes(place and hasText("General chat"), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(place and hasText("Claude"), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithTag(PaneTags.path(0), useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun `the place line shows the model and effort of the next message`() = paneTest {
        node.setChat(SampleIds.IDLE) { it.copy(selection = it.selection.copy(model = "codex-standard", effort = "high")) }
        ui.openChat(SampleIds.IDLE)
        advance(0)
        val place = hasAnyAncestor(hasTestTag(PaneTags.place(0)))
        compose.onAllNodes(place and hasText("Codex"), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(place and hasText("Codex standard · High"), useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun `the pill text for each run stage`() = paneTest {
        fun pill(chatId: String): String? {
            ui.openChat(chatId)
            advance(0)
            val nodes = compose.onAllNodesWithTag(PaneTags.pill(0)).fetchSemanticsNodes()
            return nodes.singleOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text }
        }
        assertEquals("Working · 1:00", pill(SampleIds.WORKING))
        assertEquals("Starting…", pill(SampleIds.STARTING))
        assertEquals("Stopping…", pill(SampleIds.STOPPING))
        assertEquals("Waiting for approval", pill(SampleIds.APPROVAL))
        assertEquals("Asks you", pill(SampleIds.QUESTION))
        assertEquals("Waiting for your answer", pill(SampleIds.PANEL))
        assertEquals("Stop not confirmed", pill(SampleIds.STOP_UNCONFIRMED))
        assertNull("no pill when no run is live", pill(SampleIds.IDLE))
        assertNull("no pill for a failed run", pill(SampleIds.FAILED))
    }

    @Test
    fun `the pill's time moves with the injected clock and not with the wall clock`() = paneTest {
        ui.openChat(SampleIds.WORKING)
        advance(0)
        compose.onNodeWithTag(PaneTags.pill(0)).assertTextEquals("Working · 1:00")
        now += 65_000
        advance(1_000)
        compose.onNodeWithTag(PaneTags.pill(0)).assertTextEquals("Working · 2:05")
        // Time passes on the test's clocks, but the injected clock stands: the pill stands too.
        advance(10_000)
        compose.onNodeWithTag(PaneTags.pill(0)).assertTextEquals("Working · 2:05")
    }

    @Test
    fun `a stage this build does not know shows a neutral pill`() = paneTest {
        node.setChat(SampleIds.WORKING) { it.copy(run = it.run.copy(stage = RunStage.UNKNOWN)) }
        ui.openChat(SampleIds.WORKING)
        advance(0)
        compose.onNodeWithTag(PaneTags.pill(0)).assertTextEquals("In progress")
        val pill = runPill(RunView(stage = RunStage.UNKNOWN, startedAt = 0), SampleNodes.NOW, CoreStringsEn, PaneStringsEn, Formats(Language.ENGLISH, ZoneId.of("UTC")))
        assertNotNull(pill)
        assertEquals(PillTone.NEUTRAL, pill!!.tone)
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() {
        val s = PaneStringsEn
        assertEquals("Unknown engine", engineName(Engine.UNKNOWN, s))
        assertEquals("Antigravity", engineName(Engine.ANTIGRAVITY, s))
        assertEquals("ultra", effortName("ultra", s))
        assertEquals("Unknown", helperStatusText("hibernating", CoreStringsEn, s))
        assertFalse(PaneActions.helperStoppable(HelperView("h", "c", "t", "task", status = "hibernating")))
        assertNull("an idle stage is not live", runPill(RunView(stage = RunStage.IDLE), 0, CoreStringsEn, s, Formats(Language.ENGLISH, ZoneId.of("UTC"))))
        // And on the screen: an unknown engine, an unknown effort, an unknown helper status, an unknown stage.
        paneTest {
            node.setChat(SampleIds.HELPERS) {
                it.copy(
                    summary = it.summary!!.copy(engine = Engine.UNKNOWN),
                    selection = ModelSelection(engine = Engine.UNKNOWN, model = "mystery-model", effort = "ultra"),
                    run = it.run.copy(stage = RunStage.UNKNOWN),
                    helpers = it.helpers.map { h -> h.copy(status = "hibernating") },
                )
            }
            ui.openChat(SampleIds.HELPERS)
            advance(0)
            val place = hasAnyAncestor(hasTestTag(PaneTags.place(0)))
            compose.onAllNodes(place and hasText("Unknown engine"), useUnmergedTree = true).assertCountEquals(1)
            compose.onAllNodes(place and hasText("mystery-model · ultra"), useUnmergedTree = true).assertCountEquals(1)
            compose.onNodeWithTag(PaneTags.pill(0)).assertTextEquals("In progress")
            compose.onAllNodesWithTag(PaneTags.helper("helper-a")).assertCountEquals(1)
            compose.onAllNodesWithTag(PaneTags.helperStop("helper-a")).assertCountEquals(0)
        }
    }
}
