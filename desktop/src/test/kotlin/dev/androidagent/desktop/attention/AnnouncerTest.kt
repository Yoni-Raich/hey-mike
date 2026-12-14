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

package dev.androidagent.desktop.attention

import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.attention.Chats.T0
import dev.androidagent.desktop.attention.Chats.chat
import dev.androidagent.desktop.attention.Chats.node
import dev.androidagent.desktop.attention.Chats.set
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncerTest {
    private val en = MikeStrings.of(Language.ENGLISH)

    private val start = node(
        chat("a", ChatStatus.IDLE, title = "Release v0.9.0"),
        chat("b", ChatStatus.IDLE, title = "Module question"),
    )

    private fun polite(chatId: String, text: String) = Announcement(chatId, text, assertive = false)

    @Test
    fun `an approval is announced assertively once`() {
        val live = LiveAnnouncer(en)
        assertEquals(emptyList<Announcement>(), live.observe(start, T0))
        val asked = start.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        assertEquals(listOf(Announcement("a", "Approval needed in ${fsi("Release v0.9.0")}", assertive = true)), live.observe(asked, T0 + 1))
        assertEquals(emptyList<Announcement>(), live.observe(asked, T0 + 2))
        assertEquals(emptyList<Announcement>(), live.observe(asked.set("a", ChatStatus.NEEDS_APPROVAL, "git push", since = T0 + 3), T0 + 3))
        assertEquals(emptyList<Announcement>(), live.due(T0 + 60_000))
        // A question is assertive too.
        val question = asked.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        assertEquals(listOf(Announcement("b", "Mike asks in ${fsi("Module question")}", assertive = true)), live.observe(question, T0 + 4))
        // A second approval in the same chat is a new request.
        assertEquals(1, live.observe(question.set("a", ChatStatus.NEEDS_APPROVAL, "git tag v1"), T0 + 5).size)
    }

    @Test
    fun `status changes of one chat inside 5 s are announced once, the latest`() {
        val live = LiveAnnouncer(en)
        live.observe(start, T0)
        val starting = start.set("a", ChatStatus.STARTING)
        val working = start.set("a", ChatStatus.WORKING)
        val done = start.set("a", ChatStatus.DONE)
        assertEquals(emptyList<Announcement>(), live.observe(starting, T0))
        assertEquals(emptyList<Announcement>(), live.observe(working, T0 + 1_000))
        assertEquals(emptyList<Announcement>(), live.observe(done, T0 + 3_000))
        assertEquals(T0 + 5_000, live.nextDueAt)
        assertEquals(emptyList<Announcement>(), live.due(T0 + 4_999))
        assertEquals(listOf(polite("a", "${fsi("Release v0.9.0")}: Done")), live.due(T0 + 5_000))
        assertEquals(emptyList<Announcement>(), live.due(T0 + 20_000))
        assertEquals(null, live.nextDueAt)
    }

    @Test
    fun `two chats are announced independently`() {
        val live = LiveAnnouncer(en)
        live.observe(start, T0)
        val a = start.set("a", ChatStatus.WORKING)
        val ab = a.set("b", ChatStatus.STARTING)
        live.observe(a, T0)
        live.observe(ab, T0 + 2_000)
        assertEquals(listOf(polite("a", "${fsi("Release v0.9.0")}: Working")), live.due(T0 + 5_000))
        assertEquals(listOf(polite("b", "${fsi("Module question")}: Starting…")), live.due(T0 + 7_000))
    }

    @Test
    fun `a status that comes back to what was last said is not said again`() {
        val live = LiveAnnouncer(en)
        live.observe(start, T0)
        live.observe(start.set("a", ChatStatus.WORKING), T0)
        live.observe(start, T0 + 1_000)
        assertEquals(emptyList<Announcement>(), live.due(T0 + 5_000))
    }

    @Test
    fun `an approval takes the place of a status still waiting to be said`() {
        val live = LiveAnnouncer(en)
        live.observe(start, T0)
        live.observe(start.set("a", ChatStatus.WORKING), T0)
        assertEquals(1, live.observe(start.set("a", ChatStatus.NEEDS_APPROVAL, "git push"), T0 + 1_000).size)
        assertEquals(emptyList<Announcement>(), live.due(T0 + 5_000))
        // After the answer, the work goes on and is said.
        live.observe(start.set("a", ChatStatus.WORKING), T0 + 6_000)
        assertEquals(listOf(polite("a", "${fsi("Release v0.9.0")}: Working")), live.due(T0 + 11_000))
    }

    @Test
    fun `helpers, chats new in the state and unknown statuses say nothing`() {
        val live = LiveAnnouncer(en)
        val withHelper = node(chat("p", ChatStatus.WORKING), chat("h", ChatStatus.WORKING, parent = "p"))
        live.observe(withHelper, T0)
        assertEquals(emptyList<Announcement>(), live.observe(withHelper.set("h", ChatStatus.NEEDS_ANSWER, "Calls abroad?"), T0))
        val grown = withHelper.copy(chats = withHelper.chats + chat("n", ChatStatus.NEEDS_APPROVAL))
        assertEquals(emptyList<Announcement>(), live.observe(grown, T0))
        assertEquals(emptyList<Announcement>(), live.observe(grown.set("p", ChatStatus.UNKNOWN), T0))
        assertEquals(emptyList<Announcement>(), live.due(T0 + 60_000))
    }

    @Test
    fun `the window's live regions carry what is said`() = appTest {
        val polite = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite)
        val assertive = SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Assertive)
        compose.onNodeWithTag(AttentionTags.polite, useUnmergedTree = true).assert(polite)
        compose.onNodeWithTag(AttentionTags.assertive, useUnmergedTree = true).assert(assertive)

        node.setChat(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(status = ChatStatus.NEEDS_APPROVAL, statusDetail = "git push")) }
        advance(0)
        val title = node.state.value.chats.single { it.id == SampleIds.IDLE }.title
        assertEquals("Approval needed in ${fsi(title)}", description(AttentionTags.assertive))

        node.setChat(SampleIds.STOPPED) { it.copy(summary = it.summary!!.copy(status = ChatStatus.WORKING)) }
        advance(0)
        advance(5_000)
        val working = node.state.value.chats.single { it.id == SampleIds.STOPPED }.title
        assertTrue(description(AttentionTags.polite), "${fsi(working)}: Working" in description(AttentionTags.polite))

        // X06: a chat the node (or anyone) opens is said, once.
        ui.openChat(SampleIds.DONE)
        advance(0)
        val done = node.state.value.chats.single { it.id == SampleIds.DONE }.title
        assertEquals("Opened ${fsi(done)}", description(AttentionTags.polite))
    }

    private fun dev.androidagent.desktop.testing.AppTest.description(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.joinToString(" ")
}

/** What `OsText.isolated` writes: text for the system keeps a first-strong isolate (it is never drawn by Compose). */
private fun fsi(text: String): String = "\u2068$text\u2069"
