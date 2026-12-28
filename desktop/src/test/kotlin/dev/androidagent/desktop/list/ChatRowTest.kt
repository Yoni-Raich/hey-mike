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

package dev.androidagent.desktop.list

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

/** The rows of states L06 to L25 (DESIGN §4.1), each by its second line in English. */
class ChatRowTest {
    private val zone = ZoneId.of("Asia/Jerusalem")
    private val now = SampleNodes.NOW
    private val strings = MikeStrings.English
    private val formats = Formats(zone)
    private val chats = SampleNodes.edgeCases().state.value.chats.associateBy { it.id }

    @Test fun phoneLabelAndPinAppearOnTheDesktopRow() = appTest({ _ ->
        SampleNodes.busy().apply {
            setChat(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(
                folder = null, phonePinned = true, phoneProjectId = "one", phoneProjectName = "Work",
            )) }
        }
    }) {
        compose.onNodeWithTag(ListTags.folder(SampleIds.IDLE), useUnmergedTree = true).assertExists()
        val row = compose.onNodeWithTag(ListTags.chatRow(SampleIds.IDLE)).fetchSemanticsNode()
        assertTrue("Pinned on phone" in row.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty())
    }

    @Test fun phonePinIsSeparateFromTheLocalPinButton() {
        val chat = chat(SampleIds.IDLE).copy(folder = null, pinned = false, phonePinned = true, phoneProjectName = "Work")
        val model = row(chat)
        assertTrue(model.phonePinned)
        assertFalse(model.pinned)
        assertEquals("Work", model.folder)
    }

    private fun chat(id: String): ChatSummary = chats.getValue(id)
    private fun row(chat: ChatSummary): RowModel = rowModel(chat, now, strings, formats)
    private fun row(id: String): RowModel = row(chat(id))

    /** The line reads [expected], and [isolated] sits in it inside a left-to-right isolate. */
    private fun assertLine(expected: String, model: RowModel, isolated: String? = null, tone: LineTone? = null) {
        assertEquals(expected, model.line.plain)
        if (isolated != null) assertTrue("'$isolated' is isolated left to right in '${model.line.text}'", Bidi.ltr(isolated, rtl = false) in model.line.text)
        if (tone != null) assertEquals(tone, model.line.tone)
    }

    @Test
    fun `L06 approval says what it wants to run, the command isolated`() {
        assertLine("Wants to run rm -r build/old", row(SampleIds.APPROVAL), isolated = "rm -r build/old", tone = LineTone.NEEDS)
        val design = chat(SampleIds.APPROVAL).copy(statusDetail = "git tag v0.9.0")
        assertLine("Wants to run git tag v0.9.0", row(design), isolated = "git tag v0.9.0")
    }

    @Test
    fun `L07 question asks, the question in its own direction`() {
        val model = row(SampleIds.QUESTION)
        assertLine("Asks: באיזה חודש אתם מתכננים לצאת?", model, tone = LineTone.NEEDS)
        assertTrue(Bidi.auto("באיזה חודש אתם מתכננים לצאת?", rtl = false) in model.line.text)
        assertLine("Asks: Which module should own the cache?", row(chat(SampleIds.QUESTION).copy(statusDetail = "Which module should own the cache?")))
    }

    @Test
    fun `L08 panel waits for the answer`() {
        assertLine("Waiting for your answer", row(SampleIds.PANEL), tone = LineTone.NEEDS)
    }

    @Test
    fun `L09 usage limit names the engine and the reset time`() {
        // Resets 95 minutes after 14:00 in Jerusalem; the time is isolated.
        assertLine("Codex limit reached · resets 15:35", row(SampleIds.LIMIT), isolated = "15:35", tone = LineTone.NEEDS)
    }

    @Test
    fun `a usage limit whose reset has passed says so`() {
        val limit = chat(SampleIds.LIMIT)
        fun later(chat: ChatSummary) = rowModel(chat, limit.resumesAt!! + 60_000, strings, formats)
        assertLine("Codex limit reset at 15:35", later(limit), isolated = "15:35", tone = LineTone.NEEDS)
        assertLine("Usage limit reset at 15:35", later(limit.copy(engine = Engine.UNKNOWN)), tone = LineTone.NEEDS)
    }

    @Test
    fun `L10 stop not confirmed`() {
        assertLine("Stop not confirmed", row(SampleIds.STOP_UNCONFIRMED), tone = LineTone.NEEDS)
    }

    @Test
    fun `L11 held queue counts the messages and offers Resume`() {
        val model = row(SampleIds.QUEUE_HELD)
        assertLine("2 messages held · Resume", model, tone = LineTone.NEEDS)
        assertEquals("Resume", model.line.resume)
    }

    @Test
    fun `L12 unseen failure says why, the node's words isolated`() {
        assertLine(
            "Failed: The engine stopped answering. Try again.", row(SampleIds.FAILED),
            isolated = "The engine stopped answering. Try again.", tone = LineTone.FAILED,
        )
        assertTrue(row(SampleIds.FAILED).bold)
    }

    @Test
    fun `L13 starting`() {
        assertLine("Starting…", row(SampleIds.STARTING), tone = LineTone.WORKING)
    }

    @Test
    fun `L14 working names the step in the words of the run line`() {
        assertLine("Reading the screen", row(chat(SampleIds.WORKING).copy(statusDetail = "read_ui")), tone = LineTone.WORKING)
        // A step the node words in Hebrew keeps its own direction.
        assertLine("מריץ את הבדיקות של הטופס", row(SampleIds.WORKING))
    }

    @Test
    fun `L15 a run with no step yet is thinking`() {
        assertLine("Thinking", row(chat(SampleIds.WORKING).copy(statusDetail = null)), tone = LineTone.WORKING)
    }

    @Test
    fun `L16 stopping`() {
        assertLine("Stopping…", row(SampleIds.STOPPING), tone = LineTone.NEEDS)
    }

    @Test
    fun `L17 waiting for a reset says when it continues`() {
        val model = row(SampleIds.WAITING_FOR_RESET)
        assertLine("Continues at 14:40", model, isolated = "14:40", tone = LineTone.WORKING)
        assertEquals("no running time while it waits", "", model.trailing)
    }

    @Test
    fun `L18 done and unread says how long ago, the title heavier`() {
        val model = row(SampleIds.DONE)
        assertLine("Done · 45 min", model, tone = LineTone.DONE)
        assertTrue(model.bold)
    }

    @Test
    fun `L19 stopped`() {
        assertLine("Stopped", row(SampleIds.STOPPED), tone = LineTone.QUIET)
    }

    @Test
    fun `L20 a seen failure says Failed, then the preview`() {
        val seen = chat(SampleIds.FAILED).copy(unread = false, needsYou = false, preview = "The booking site refused the request.")
        val model = row(seen)
        assertLine("Failed · The booking site refused the request.", model, tone = LineTone.QUIET)
        assertEquals("Failed", model.line.lead)
        assertFalse(model.bold)
    }

    @Test
    fun `L21 idle shows the preview`() {
        val idle = chat(SampleIds.IDLE)
        assertLine(idle.preview!!, row(idle), tone = LineTone.QUIET)
    }

    @Test
    fun `L22 a parent row counts its helpers, and a helper's question rolls up`() {
        assertLine("A subagent asks: Do you make calls abroad? · 2 subagents", row(SampleIds.HELPERS), tone = LineTone.NEEDS)
        val running = chat(SampleIds.WORKING).copy(statusDetail = "copy_file", helperCount = 2)
        assertLine("Copying a file · 2 subagents", row(running))
    }

    @Test
    fun `L23 a missing folder is marked`() {
        val model = row(SampleIds.FOLDER_MISSING)
        assertTrue(model.folderMissing)
        assertEquals("old-site", model.folder)
        assertFalse(row(SampleIds.APPROVAL).folderMissing)
        assertNull("a general chat has no folder chip", row(SampleIds.DONE).folder)
    }

    @Test
    fun `L24 a long title is shortened in the middle, keeping its head and its end`() {
        val title = chat(SampleIds.EDGE_LONG_TITLE).title
        assertTrue(title.length > 40)
        val shown = fitMiddle(title) { it.length <= 30 }
        assertEquals(30, shown.length)
        assertTrue('…' in shown)
        assertTrue(title.startsWith(shown.substringBefore('…')))
        assertTrue(title.endsWith(shown.substringAfter('…')))
        assertEquals("a title that fits is whole", "Short", fitMiddle("Short") { it.length <= 30 })
    }

    @Test
    fun `L25 a chat the agent has not named shows the start of its request`() {
        assertEquals("What is a good name for a cat that likes boxes?", row(SampleIds.EDGE_TITLE_PENDING).title)
        assertEquals("New chat · not started", row(SampleIds.EDGE_BLANK).line.plain)
    }

    @Test
    fun `the time is the run's while it goes and the last activity's otherwise`() {
        assertEquals("1:00", row(SampleIds.WORKING).trailing)
        assertEquals("2 min", row(SampleIds.APPROVAL).trailing)
        assertEquals("11:00", row(SampleIds.IDLE).trailing)
        assertEquals("Yesterday", row(SampleIds.EDGE_YESTERDAY).trailing)
        assertEquals("5 Nov", row(SampleIds.EDGE_FORTY_DAYS).trailing)
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() {
        val unknown = chat(SampleIds.IDLE).copy(status = ChatStatus.UNKNOWN, preview = "Last words.")
        assertLine("Last words.", row(unknown), tone = LineTone.QUIET)
        val limit = chat(SampleIds.LIMIT).copy(engine = Engine.UNKNOWN)
        assertLine("Usage limit reached · resets 15:35", row(limit), tone = LineTone.NEEDS)
        assertLine("Usage limit reached", row(limit.copy(resumesAt = null)))
        // A detail the UI has never seen is shown isolated, as data.
        assertLine("Wants to run §¿?x", row(chat(SampleIds.APPROVAL).copy(statusDetail = "§¿?x")))
        // Another engine shows its name from the contract.
        assertLine("Antigravity limit reached · resets 15:35", row(chat(SampleIds.LIMIT).copy(engine = Engine.ANTIGRAVITY)))
    }

    @Test
    fun `an unread done chat has a heavier title and says unread to a screen reader`() = appTest({ SampleNodes.busy() }) {
        val row = compose.onNodeWithTag(ListTags.chatRow(SampleIds.DONE))
        assertEquals("Unread", row.fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(FontWeight.SemiBold, titleWeight(SampleIds.DONE))
        val read = compose.onNodeWithTag(ListTags.chatRow(SampleIds.STOPPED)).fetchSemanticsNode()
        assertNull(read.config.getOrNull(SemanticsProperties.StateDescription))
        assertEquals(FontWeight.Medium, titleWeight(SampleIds.STOPPED))
    }

    @Test
    fun `status UNKNOWN shows a plain dot and the preview`() = appTest({ scope ->
        SampleNodes.busy().apply {
            setChat(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(status = ChatStatus.UNKNOWN, preview = "Last words.")) }
        }
    }) {
        val line = compose.onNodeWithTag(ListTags.line(SampleIds.IDLE), useUnmergedTree = true).fetchSemanticsNode()
        assertEquals("Last words.", Bidi.clean(line.config[SemanticsProperties.Text].joinToString("")))
        val row = compose.onNodeWithTag(ListTags.chatRow(SampleIds.IDLE)).fetchSemanticsNode()
        val described = row.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        assertTrue("the glyph names the status: $described", "Unknown status" in described)
    }

    @Test
    fun `C4 a long command in a line is shortened in the middle before layout, not cut at its end`() = appTest(
        { SampleNodes.busy() },
    ) {
        val shown = lineShown(SampleIds.APPROVAL_OTHER)
        assertTrue("the words before the command stay: $shown", shown.startsWith(MikeStrings.English.list.wantsToRun("").trim()))
        assertTrue("the command keeps its head: $shown", "Turn on" in shown)
        assertTrue("the command keeps its end: $shown", shown.endsWith("07:00"))
        assertEquals("one ellipsis, in the command: $shown", 1, shown.count { it == '…' })
    }

    @Test
    fun `C4 a long question in a line is cut at its own end before layout, and the helper count stays`() = appTest(
        { SampleNodes.busy() },
    ) {
        // At the least width the question may keep only a word; the count after it is whole all the same.
        val least = lineShown(SampleIds.HELPERS)
        assertTrue("the helper count stays: $least", least.endsWith(MikeStrings.English.list.helpers(2)))
        ui.list.width = 360
        advance(0)
        val shown = lineShown(SampleIds.HELPERS)
        assertTrue("the question keeps its head: $shown", "Do you" in shown)
        assertTrue("the question is cut inside itself: $shown", "…" in shown && !shown.contains("abroad?"))
        assertTrue("the helper count stays: $shown", shown.endsWith(MikeStrings.English.list.helpers(2)))
    }

    /** The second line of [chatId]'s row as drawn, marks left out; fails when its layout spills past its box (the end ellipsis). */
    private fun dev.androidagent.desktop.testing.AppTest.lineShown(chatId: String): String {
        val node = compose.onNodeWithTag(ListTags.line(chatId), useUnmergedTree = true).fetchSemanticsNode()
        val shown = Bidi.clean(node.config[SemanticsProperties.Text].joinToString(""))
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        assertFalse("the line is cut by the end ellipsis: $shown", results.first().hasVisualOverflow)
        return shown
    }

    private fun dev.androidagent.desktop.testing.AppTest.titleWeight(chatId: String): FontWeight? {
        val node = compose.onNodeWithTag(ListTags.title(chatId), useUnmergedTree = true).fetchSemanticsNode()
        val results = mutableListOf<TextLayoutResult>()
        node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(results)
        return results.first().layoutInput.style.fontWeight
    }
}
