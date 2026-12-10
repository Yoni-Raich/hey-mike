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

import dev.androidagent.desktop.attention.Chats.T0
import dev.androidagent.desktop.attention.Chats.chat
import dev.androidagent.desktop.attention.Chats.node
import dev.androidagent.desktop.attention.Chats.set
import dev.androidagent.desktop.attention.Chats.with
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.testing.RecordingNotifier
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState
import dev.androidagent.uilogic.RLM
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPlannerTest {
    private val en = MikeStrings.of(Language.ENGLISH)
    private val he = MikeStrings.of(Language.HEBREW)
    private val planner = NotificationPlanner(en)

    private val before = node(
        chat("a", ChatStatus.WORKING, title = "Release v0.9.0"),
        chat("b", ChatStatus.WORKING, title = "Module question"),
        chat("c", ChatStatus.WORKING, title = "Gradle sync"),
        chat("d", ChatStatus.IDLE, title = "Book club"),
    )

    private fun NotificationPlanner.at(
        old: NodeState,
        new: NodeState,
        now: Long = T0,
        visible: Set<String> = emptySet(),
        inFront: Boolean = false,
        prefs: NotificationPrefs = NotificationPrefs(),
    ) = plan(old, new, visible, inFront, now, prefs)

    /** The one notification of a fresh planner: no earlier event to merge with. */
    private fun single(old: NodeState, new: NodeState): Notification = NotificationPlanner(en).at(old, new).single()

    @Test
    fun `a chat that starts to need approval gives one notification with its title`() {
        val after = before.set("a", ChatStatus.NEEDS_APPROVAL, detail = "git tag v0.9.0")
        val notes = planner.at(before, after)
        assertEquals(listOf(Notification("a", "Release v0.9.0", "Needs approval: ${fsi("git tag v0.9.0")}")), notes)
    }

    @Test
    fun `one per kind of need - approval`() {
        assertEquals("Needs approval: ${fsi("rm -rf build")}", single(before, before.set("a", ChatStatus.NEEDS_APPROVAL, "rm -rf build")).body)
        assertEquals("Needs approval", NotificationPlanner(en).at(before, before.set("a", ChatStatus.NEEDS_APPROVAL)).single().body)
    }

    @Test
    fun `one per kind of need - question`() {
        val note = single(before, before.set("b", ChatStatus.NEEDS_ANSWER, "Which module should own the cache?"))
        assertEquals(Notification("b", "Module question", "Asks: ${fsi("Which module should own the cache?")}"), note)
    }

    @Test
    fun `one per kind of need - panel`() {
        assertEquals(Notification("a", "Release v0.9.0", "A panel waits for you"), single(before, before.set("a", ChatStatus.NEEDS_PANEL, "Pick a theme")))
    }

    @Test
    fun `one per kind of need - limit`() {
        val planner = NotificationPlanner(en, ZoneId.of("UTC"))
        val resets = T0 + 3_600_000
        val after = before.set("a", ChatStatus.LIMIT_REACHED).with("a") { it.copy(resumesAt = resets) }
        val time = java.time.Instant.ofEpochMilli(resets).atZone(ZoneId.of("UTC"))
        val clock = "%02d:%02d".format(time.hour, time.minute)
        assertEquals("Codex limit reached · resets $clock", planner.at(before, after).single().body)
        // No zone given: no time, rather than a time in the wrong zone.
        assertEquals("Codex limit reached", NotificationPlanner(en).at(before, after).single().body)
        // An engine this version does not know: the plain words.
        val unknown = before.with("a") { it.copy(engine = Engine.UNKNOWN) }
        assertEquals("Usage limit reached", NotificationPlanner(en).at(unknown, unknown.set("a", ChatStatus.LIMIT_REACHED)).single().body)
    }

    @Test
    fun `one per kind of need - stop not confirmed`() {
        assertEquals("Stop not confirmed", single(before, before.set("a", ChatStatus.STOP_UNCONFIRMED)).body)
    }

    @Test
    fun `one per kind of need - held queue`() {
        val after = before.set("a", ChatStatus.QUEUE_HELD).with("a") { it.copy(queuedCount = 2) }
        assertEquals("2 messages held", single(before, after).body)
    }

    @Test
    fun `one for done and for failed`() {
        val done = before.set("a", ChatStatus.DONE).with("a") { it.copy(preview = "Tagged v0.9.0 and pushed it.") }
        assertEquals(Notification("a", "Release v0.9.0", "Done: ${fsi("Tagged v0.9.0 and pushed it.")}"), single(before, done))
        val failed = before.set("c", ChatStatus.FAILED, "Gradle: Unresolved reference: ModelChip")
        assertEquals(Notification("c", "Gradle sync", "Failed: ${fsi("Gradle: Unresolved reference: ModelChip")}"), single(before, failed))
    }

    @Test
    fun `nothing for a chat that is visible while Mike is in front, and one when Mike is not in front`() {
        val after = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        assertEquals(emptyList<Notification>(), NotificationPlanner(en).at(before, after, visible = setOf("a"), inFront = true))
        assertEquals(1, NotificationPlanner(en).at(before, after, visible = setOf("a"), inFront = false).size)
        // In front, but another chat is on screen.
        assertEquals(1, NotificationPlanner(en).at(before, after, visible = setOf("b"), inFront = true).size)
    }

    @Test
    fun `nothing when notifications are off`() {
        val after = before
            .set("a", ChatStatus.NEEDS_APPROVAL, "git push")
            .set("b", ChatStatus.DONE)
            .set("c", ChatStatus.FAILED, "boom")
        val off = NotificationPrefs(needsYou = false, finished = false, failed = false)
        assertEquals(emptyList<Notification>(), NotificationPlanner(en).at(before, after, prefs = off))
        // Each switch alone.
        assertEquals(listOf("b"), NotificationPlanner(en).at(before, after.set("c", ChatStatus.WORKING), prefs = NotificationPrefs(needsYou = false)).map { it.chatId })
        assertEquals(listOf("a"), NotificationPlanner(en).at(before, after.set("c", ChatStatus.WORKING), prefs = NotificationPrefs(finished = false)).map { it.chatId })
        assertEquals(listOf("c"), NotificationPlanner(en).at(before, after.set("a", ChatStatus.WORKING), prefs = NotificationPrefs(finished = false)).map { it.chatId })
        assertEquals(listOf("b"), NotificationPlanner(en).at(before, after.set("a", ChatStatus.WORKING), prefs = NotificationPrefs(failed = false)).map { it.chatId })
    }

    @Test
    fun `three chats within 5 s give one merged notification, two events 6 s apart give two`() {
        val three = before
            .set("a", ChatStatus.NEEDS_APPROVAL, "git push")
            .set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
            .set("c", ChatStatus.QUEUE_HELD)
        val merged = NotificationPlanner(en).at(before, three)
        assertEquals(1, merged.size)
        assertEquals(null, merged.single().chatId)
        assertEquals("3 chats need you", merged.single().title)
        assertEquals(listOf("Release v0.9.0", "Module question", "Gradle sync").joinToString(", ") { fsi(it) }, merged.single().body)

        // The same three, one at a time within 5 s: the last notification is the merged one.
        val inTurn = NotificationPlanner(en)
        val one = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        val two = one.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        assertEquals(listOf("a"), inTurn.at(before, one, now = T0).map { it.chatId })
        assertEquals(listOf<String?>(null), inTurn.at(one, two, now = T0 + 2_000).map { it.chatId })
        assertEquals(listOf("3 chats need you"), inTurn.at(two, three, now = T0 + 4_900).map { it.title })

        val apart = NotificationPlanner(en)
        val first = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        val second = first.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        assertEquals(listOf("a"), apart.at(before, first, now = T0).map { it.chatId })
        assertEquals(listOf("b"), apart.at(first, second, now = T0 + 6_000).map { it.chatId })
    }

    @Test
    fun `events in a row within 5 s end in one merged notification that takes the place of the first`() {
        val planner = NotificationPlanner(en)
        val notifier = RecordingNotifier()
        val first = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        val second = first.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        val third = second.set("c", ChatStatus.DONE)
        planner.deliver(before, first, emptySet(), false, T0, NotificationPrefs(), notifier)
        planner.deliver(first, second, emptySet(), false, T0 + 2_000, NotificationPrefs(), notifier)
        planner.deliver(second, third, emptySet(), false, T0 + 4_000, NotificationPrefs(), notifier)
        assertEquals(listOf("a", null, null), notifier.shown.map { it.chatId })
        assertEquals("2 chats need you", notifier.shown[1].title)
        assertEquals("2 chats need you · 1 chat is done", notifier.shown[2].title)
        // The single of the first chat goes when the merged one takes its place.
        assertEquals(listOf("a"), notifier.cleared)
        // A fourth event 5 s after the first starts afresh.
        val fourth = third.set("d", ChatStatus.NEEDS_PANEL)
        assertEquals(listOf("d"), planner.at(third, fourth, now = T0 + 5_000).map { it.chatId })
    }

    @Test
    fun `no change of need gives nothing`() {
        val starting = before.set("a", ChatStatus.STARTING)
        assertEquals(emptyList<Notification>(), planner.at(starting, starting.set("a", ChatStatus.WORKING, "Reading the notes")))
        val working = starting.set("a", ChatStatus.WORKING, "Reading the notes")
        assertEquals(emptyList<Notification>(), planner.at(working, working.set("a", ChatStatus.WORKING, "Running the tests", since = T0 + 1)))
        assertEquals(emptyList<Notification>(), planner.at(working, working.set("a", ChatStatus.STOPPING)))
        assertEquals(emptyList<Notification>(), planner.at(working, working.set("a", ChatStatus.STOPPED)))
        assertEquals(emptyList<Notification>(), planner.at(working, working.set("a", ChatStatus.IDLE)))
        // A need whose time alone changes is the same need.
        val asked = before.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        assertEquals(emptyList<Notification>(), NotificationPlanner(en).at(asked, asked.set("b", ChatStatus.NEEDS_ANSWER, "Which module?", since = T0 + 9)))
    }

    @Test
    fun `a long command is cut at 80`() {
        val command = "git tag -a v0.9.0 -m \"Hey Mike 0.9.0\" && git push origin v0.9.0 && ./gradlew :app:assembleProdRelease --no-daemon --stacktrace"
        assertTrue(command.length > 100)
        val body = single(before, before.set("a", ChatStatus.NEEDS_APPROVAL, command)).body
        val shown = body.substringAfter('⁨').substringBefore('⁩')
        assertEquals(80, shown.length)
        assertEquals(command.take(79) + "…", shown)
    }

    @Test
    fun `a chat that no longer needs you asks for its notification to be cleared`() {
        val planner = NotificationPlanner(en)
        val notifier = RecordingNotifier()
        val asked = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push")
        planner.deliver(before, asked, emptySet(), false, T0, NotificationPrefs(), notifier)
        assertEquals(emptyList<String>(), notifier.cleared)
        val answered = asked.set("a", ChatStatus.WORKING)
        val plan = planner.deliver(asked, answered, emptySet(), false, T0 + 60_000, NotificationPrefs(), notifier)
        assertEquals(listOf("a"), plan.clear)
        assertEquals(listOf("a"), notifier.cleared)
        assertEquals(1, notifier.shown.size)
        // Asked once only.
        assertEquals(emptyList<String>(), planner.step(answered, answered, emptySet(), false, T0 + 61_000).clear)
    }

    @Test
    fun `a notification is cleared when its chat is on screen in front, or is gone`() {
        val planner = NotificationPlanner(en)
        val done = before.set("a", ChatStatus.DONE).set("b", ChatStatus.FAILED, "boom")
        planner.step(before, done, emptySet(), false, T0)
        assertEquals(listOf("a"), planner.step(done, done, setOf("a"), true, T0 + 60_000).clear)
        val gone = done.copy(chats = done.chats.filter { it.id != "b" })
        assertEquals(listOf("b"), planner.step(done, gone, emptySet(), false, T0 + 61_000).clear)
    }

    @Test
    fun `the same state twice gives nothing the second time`() {
        val after = before.set("a", ChatStatus.NEEDS_APPROVAL, "git push").set("b", ChatStatus.DONE)
        val planner = NotificationPlanner(en)
        assertEquals(1, planner.at(before, after).size)
        assertEquals(emptyList<Notification>(), planner.at(after, after, now = T0 + 1_000))
        assertEquals(emptyList<Notification>(), planner.at(after, after, now = T0 + 60_000))
    }

    @Test
    fun `helpers give nothing of their own, and a chat new in the state gives nothing`() {
        val withHelper = node(chat("p", ChatStatus.WORKING), chat("h", ChatStatus.WORKING, parent = "p"))
        assertEquals(emptyList<Notification>(), planner.at(withHelper, withHelper.set("h", ChatStatus.NEEDS_ANSWER, "Calls abroad?")))
        val grown = before.copy(chats = before.chats + chat("new", ChatStatus.NEEDS_APPROVAL, detail = "git push"))
        assertEquals(emptyList<Notification>(), NotificationPlanner(en).at(before, grown))
    }

    @Test
    fun `every enum's UNKNOWN and an unknown string draws the neutral branch`() {
        // An unknown status: no notification, and nothing to clear later.
        val unknown = before.set("a", ChatStatus.UNKNOWN, "something new")
        val planner = NotificationPlanner(en)
        assertEquals(emptyList<Notification>(), planner.at(before, unknown))
        assertEquals(emptyList<String>(), planner.step(unknown, before, emptySet(), false, T0 + 60_000).clear)
        // An unknown engine in a limit: the plain words (see the limit test); an unknown preview is text, shown cut.
        val strange = before.set("a", ChatStatus.DONE).with("a") { it.copy(preview = "\u0007bell\u001B[31m") }
        val body = NotificationPlanner(en).at(before, strange).single().body
        assertTrue(body, body.none { Character.isISOControl(it) })
    }

    @Test
    fun `text from the node reaches the system on one line, cut, with no control or direction characters of its own`() {
        val title = "Line one\nLine two\r\n\tand more‮ evil⁦ open"
        val after = before.with("a") { it.copy(title = title) }.set("a", ChatStatus.NEEDS_ANSWER, "Why?\n```\nfile content\n```")
        val note = NotificationPlanner(en).at(before.with("a") { it.copy(title = title) }, after).single()
        assertEquals("Line one Line two and more evil open", note.title)
        for (text in listOf(note.title, note.body)) {
            assertTrue(text, text.none { Character.isISOControl(it) || it == ' ' || it == ' ' })
            assertFalse(text, text.contains('‮'))
        }
        // The body's only isolate is the one Mike put around the node's words.
        assertEquals(1, note.body.count { it == '⁨' })
        assertEquals(1, note.body.count { it == '⁩' })
        val long = before.with("a") { it.copy(title = "x".repeat(300)) }
        val cut = NotificationPlanner(en).at(long, long.set("a", ChatStatus.STOP_UNCONFIRMED)).single()
        assertTrue(cut.title.length <= 64)
        assertTrue(cut.title.endsWith("…"))
        // A blank title says New chat.
        val blank = before.with("a") { it.copy(title = " \n ") }
        assertEquals("New chat", NotificationPlanner(en).at(blank, blank.set("a", ChatStatus.STOP_UNCONFIRMED)).single().title)
    }

    @Test
    fun `in Hebrew a body reads right to left, and a title with a Hebrew letter does too`() {
        val hebrew = before.with("a") { it.copy(title = "בדיקת מזג האוויר ל-Tel Aviv") }.with("b") { it.copy(title = "Tel Aviv ל-בדיקה") }
        val after = hebrew.set("a", ChatStatus.NEEDS_APPROVAL, "curl weather.example").set("b", ChatStatus.FAILED, "boom")
        val planner = NotificationPlanner(he)
        val a = planner.at(hebrew, after, now = T0).single { it.chatId == null }
        assertEquals("${RLM}צ'אט אחד צריך אותך · צ'אט אחד נכשל", a.title)
        assertTrue(a.body, a.body.startsWith(RLM))

        val one = NotificationPlanner(he).at(hebrew, hebrew.set("a", ChatStatus.NEEDS_APPROVAL, "curl weather.example")).single()
        assertEquals("${RLM}בדיקת מזג האוויר ל-Tel Aviv", one.title)
        assertEquals("${RLM}ממתין לאישור: ${fsi("curl weather.example")}", one.body)
        val latin = NotificationPlanner(he).at(hebrew, hebrew.set("c", ChatStatus.STOP_UNCONFIRMED)).single()
        assertEquals("Gradle sync", latin.title)
        assertEquals("${RLM}העצירה לא אושרה", latin.body)
        val mixed = NotificationPlanner(en).at(hebrew, hebrew.set("b", ChatStatus.STOP_UNCONFIRMED)).single()
        assertEquals("${RLM}Tel Aviv ל-בדיקה", mixed.title)
    }

    @Test
    fun `nothing is shown while notifications are paused, and what happened meanwhile is never shown later`() {
        val paused = NotificationPrefs(pausedUntil = T0 + 60_000)
        val after = before.set("a", ChatStatus.NEEDS_APPROVAL, detail = "git tag v0.9.0")
        assertEquals(emptyList<Notification>(), planner.at(before, after, now = T0, prefs = paused))
        // The pause has ended: the same state is no news.
        assertEquals(emptyList<Notification>(), planner.at(after, after, now = T0 + 61_000, prefs = paused))
        // A new event after the pause is shown.
        val later = after.set("b", ChatStatus.NEEDS_ANSWER, "Which module?")
        assertEquals(listOf("b"), planner.at(after, later, now = T0 + 62_000, prefs = paused).map { it.chatId })
    }
}

/** What `OsText.isolated` writes: text for the system keeps a first-strong isolate (it is never drawn by Compose). */
private fun fsi(text: String): String = "\u2068$text\u2069"
