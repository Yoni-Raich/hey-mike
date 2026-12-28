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
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.app.SideTab
import dev.androidagent.desktop.attention.AttentionTags
import dev.androidagent.desktop.attention.Chats
import dev.androidagent.desktop.attention.Chats.set
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.attention.NotificationPlanner
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.RecordingNotifier
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Rules 55, 56 and 57 (DESIGN section 12 and 4.8): time is the injected clock, and the
 * clock alone.
 *
 * - Every walk here runs on the test's virtual time and on the clock the test gives the app
 *   (`appTest(clock = ...)`), never on the wall clock.
 * - Rule 55 walks one chat through status changes at known moments and reads what the polite and
 *   the assertive live region say after each.
 * - Rule 56 puts toasts on the real shell and steps time; the 5 s merge of notifications is the
 *   planner's, driven by the injected clock (the app does not call the planner yet: see the
 *   report of task C3).
 * - Rule 57 draws the whole app at two clocks an hour apart, and at one clock twice.
 */
class TimingRulesTest {
    private fun AppTest.status(chatId: String, status: ChatStatus) {
        node.setChat(chatId) { it.copy(summary = it.summary!!.copy(status = status)) }
        advance(0)
    }

    private fun AppTest.said(tag: String): String =
        compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.ContentDescription)?.joinToString("").orEmpty()

    private fun AppTest.title(chatId: String): String = node.state.value.chats.first { it.id == chatId }.title

    private val en = MikeStrings.English

    @Test
    fun `a status is said at most once per 5 s per chat with the latest one, an approval at once`() = appTest(busyNode) {
        val a = SampleIds.IDLE
        val b = SampleIds.DONE
        fun polite() = said(AttentionTags.polite)
        assertEquals("nothing said at the start", "", polite())

        // t = 0: chat a starts to work. Its 5 s begin; nothing is said yet.
        status(a, ChatStatus.WORKING)
        assertEquals("", polite())
        // t = 2 s: it is done, and another chat changes too: the other chat's change does not move a's 5 s.
        advance(2_000)
        status(a, ChatStatus.DONE)
        status(b, ChatStatus.FAILED)
        advance(2_900)
        assertEquals("t = 4.9 s: still nothing", "", polite())
        advance(200)
        // t = 5.1 s: a's latest status, once. (b's own 5 s end at 7 s.)
        assertTrue("a is done: ${polite()}", polite().contains(title(a)) && polite().endsWith(": ${en.core.done}"))

        // The next change of a waits its own 5 s: at t = 5.2 s it works again, and 4.8 s on the region still says Done.
        advance(100)
        status(a, ChatStatus.WORKING)
        advance(4_800)
        assertTrue("b has spoken by now: ${polite()}", polite().isNotEmpty())
        advance(200)
        assertTrue("a works again: ${polite()}", polite().contains(title(a)) && polite().endsWith(": ${en.core.working}"))

        // An approval is said at once, assertively, and the polite region is not asked.
        val c = SampleIds.WORKING
        assertEquals("", said(AttentionTags.assertive))
        status(c, ChatStatus.NEEDS_APPROVAL)
        assertTrue(said(AttentionTags.assertive).contains(title(c)) && said(AttentionTags.assertive).startsWith(en.attention.approvalNeededIn("").trim().take(8)))
        // A question too.
        status(a, ChatStatus.NEEDS_ANSWER)
        assertTrue(said(AttentionTags.assertive).contains(title(a)))
    }

    @Test
    fun `a toast lasts 5 s on the injected clock and each toast has its own 5 s`() = appTest(busyNode) {
        ui.toast(ToastModel("one", "Copied"))
        advance(0)
        assertTrue("shown", exists(ComponentTags.toast(0)))
        advance(2_000)
        ui.toast(ToastModel("two", "Saved"))
        advance(0)
        advance(2_900)
        assertEquals("t = 4.9 s: both are there", listOf("one", "two"), ui.toasts.map { it.id })
        advance(99)
        assertEquals("t = 4.999 s: the first is still there", listOf("one", "two"), ui.toasts.map { it.id })
        advance(1)
        assertEquals("t = 5 s: the first goes, the second stays", listOf("two"), ui.toasts.map { it.id })
        advance(1_998)
        assertEquals("t = 6.998 s", listOf("two"), ui.toasts.map { it.id })
        advance(2)
        assertEquals("t = 7 s: the second goes", emptyList<String>(), ui.toasts.map { it.id })
        advance(1_000)
        assertFalse("and nothing is drawn", exists(ComponentTags.toast(0)))
    }

    @Test
    fun `two notifications inside 5 s of the injected clock merge, a third after 5 s starts afresh`() {
        val planner = NotificationPlanner(en)
        val notifier = RecordingNotifier()
        val t0 = Chats.T0
        val before = Chats.node(
            Chats.chat("a", ChatStatus.WORKING, title = "Release"),
            Chats.chat("b", ChatStatus.WORKING, title = "Module"),
            Chats.chat("c", ChatStatus.WORKING, title = "Gradle"),
        )
        val first = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        val second = first.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        val third = second.set("c", ChatStatus.QUEUE_HELD)
        planner.deliver(before, first, emptySet(), false, t0, NotificationPrefs(), notifier)
        planner.deliver(first, second, emptySet(), false, t0 + 4_999, NotificationPrefs(), notifier)
        assertEquals("one for a, then one merged note that takes its place", listOf("a", null), notifier.shown.map { it.chatId })
        assertEquals("2 chats need you", notifier.shown.last().title)
        assertEquals(listOf("a"), notifier.cleared)
        // The 5 s are counted from the first event: at exactly 5 s the window is a new one.
        planner.deliver(second, third, emptySet(), false, t0 + 5_000, NotificationPrefs(), notifier)
        assertEquals(listOf("a", null, "c"), notifier.shown.map { it.chatId })
    }

    // ---- Rule 57: every relative time follows the injected clock, and nothing else ----

    /** Every text on the screen, in tree order. */
    private fun AppTest.texts(): List<String> =
        compose.onAllNodes(SemanticsMatcher("has text") { it.config.getOrNull(SemanticsProperties.Text) != null }, useUnmergedTree = true)
            .fetchSemanticsNodes().map { n -> n.config[SemanticsProperties.Text].joinToString("") { it.text } }

    /** The app's texts at [clock], on the surfaces that show a time. */
    private fun textsAt(clock: Long): Map<String, List<String>> {
        val out = linkedMapOf<String, List<String>>()
        // The widest list, so a title is not shortened differently beside a longer or shorter time.
        appTest(busyNode, prefs = UiPrefs(listWidth = UiPrefs.LIST_WIDTHS.last), clock = { clock }) {
            ui.openChat(SampleIds.WORKING)
            advance(0)
            out["list and pane"] = texts()
            ui.side.open = true
            ui.side.tab = SideTab.DETAILS
            advance(0)
            out["details tab"] = texts()
            chord(Key.K, ctrl = true)
            out["palette"] = texts()
        }
        return out
    }

    @Test
    fun `every relative time changes when the injected clock moves and not otherwise`() {
        val now = SampleNodes.NOW
        val hour = 3_600_000L
        val first = textsAt(now)
        val again = textsAt(now)
        val later = textsAt(now + hour)
        for ((surface, shown) in first) {
            assertEquals("$surface: same clock, same words", shown, again.getValue(surface))
        }
        // At least the list, the details tab and the palette show a time: each differs an hour on.
        for (surface in first.keys) {
            assertNotEquals("$surface: an hour later, a relative time reads differently", first.getValue(surface), later.getValue(surface))
        }
        // And only times differ: the texts that changed are the ones with a number of units in them.
        for (surface in first.keys) {
            val before = first.getValue(surface)
            val after = later.getValue(surface)
            assertEquals("$surface: the same number of texts", before.size, after.size)
            val changed = before.zip(after).filter { it.first != it.second }
            assertTrue("$surface: the changed texts hold a digit: $changed", changed.all { (x, y) -> x.any(Char::isDigit) || y.any(Char::isDigit) })
        }
    }

    @Test
    fun `no code reads the wall clock but the default of the environment`() {
        // The pictures cannot change with the wall clock when nothing reads it: only AppEnvironment's default does.
        val root = File("src/main/kotlin")
        val reads = Regex("""System\.currentTimeMillis|System\.nanoTime|Instant\.now|LocalDateTime\.now|LocalDate\.now|ZonedDateTime\.now|OffsetDateTime\.now|LocalTime\.now|Clock\.system|(?<![A-Za-z])Date\(\)""")
        val found = root.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "AppEnvironment.kt" }
            .flatMap { f -> f.readLines().withIndex().filter { reads.containsMatchIn(it.value) && !it.value.trimStart().startsWith("*") && !it.value.trimStart().startsWith("//") }.map { "${f.name}:${it.index + 1}" } }
            .toList()
        assertEquals("a read of the wall clock outside AppEnvironment", emptyList<String>(), found)
        assertTrue("the source folder was found", root.isDirectory)
    }
}
