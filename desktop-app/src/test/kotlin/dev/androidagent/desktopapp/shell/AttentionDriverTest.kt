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


package dev.androidagent.desktopapp.shell

import dev.androidagent.desktop.attention.NotificationPlanner
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AttentionDriverTest {
    private class RecordingNotifier : Notifier {
        val shown = mutableListOf<Notification>()
        val cleared = mutableListOf<String>()
        override fun show(note: Notification) {
            shown += note
        }
        override fun clear(chatId: String) {
            cleared += chatId
        }
    }

    private val notifier = RecordingNotifier()
    private var visible: Set<String> = emptySet()
    private var front = false
    private var prefs = NotificationPrefs()
    private var now = SampleNodes.NOW

    private val before: NodeState = SampleNodes.busy().state.value
    private val quiet: ChatSummary = before.chats.first { it.parentChatId == null && !it.needsYou && !it.inProgress }
    private val asking: NodeState = with(quiet) {
        before.change(id) { copy(status = ChatStatus.NEEDS_APPROVAL, needsYou = true, statusDetail = "npm test", statusSince = now) }
    }

    private fun NodeState.change(id: String, edit: ChatSummary.() -> ChatSummary) =
        copy(chats = chats.map { if (it.id == id) it.edit() else it })

    private val driver = AttentionDriver(
        NotificationPlanner(MikeStrings.of(Language.ENGLISH)),
        notifier,
        visibleChats = { visible },
        inFront = { front },
        prefs = { prefs },
        clock = { now },
    )

    @Test fun `an approval in a chat not shown gives one notification`() {
        driver.onState(before)
        now += 1_000
        driver.onState(asking)
        assertEquals(1, notifier.shown.size)
        assertEquals(quiet.id, notifier.shown.single().chatId)
    }

    @Test fun `the same chat visible while Mike is in front gives none`() {
        visible = setOf(quiet.id)
        front = true
        driver.onState(before)
        driver.onState(asking)
        assertTrue(notifier.shown.isEmpty())
    }

    @Test fun `the same chat visible while Mike is behind gives one`() {
        visible = setOf(quiet.id)
        front = false
        driver.onState(before)
        driver.onState(asking)
        assertEquals(1, notifier.shown.size)
    }

    @Test fun `with notifications off none`() {
        prefs = NotificationPrefs(needsYou = false, finished = false, failed = false)
        driver.onState(before)
        driver.onState(asking)
        assertTrue(notifier.shown.isEmpty())
    }

    @Test fun `while paused none`() {
        prefs = prefs.copy(pausedUntil = now + 3_600_000L)
        driver.onState(before)
        driver.onState(asking)
        assertTrue(notifier.shown.isEmpty())
        // The pause ends: the next need is told again.
        prefs = prefs.copy(pausedUntil = null)
        now += 60_000
        driver.onState(asking.change(quiet.id) { copy(statusDetail = "npm run build") })
        assertEquals(1, notifier.shown.size)
    }

    @Test fun `a pause that has run out lets notifications through`() {
        // The tray's pause, kept in the preferences: silent up to its end, shown from its end on.
        prefs = prefs.copy(pausedUntil = now + 60_000)
        driver.onState(before)
        now += 59_999
        driver.onState(asking)
        assertTrue(notifier.shown.isEmpty())
        now += 1
        driver.onState(asking.change(quiet.id) { copy(statusDetail = "npm run build") })
        assertEquals(1, notifier.shown.size)
    }

    @Test fun `the first state seen gives none`() {
        driver.onState(asking)
        driver.onState(asking)
        assertTrue(notifier.shown.isEmpty())
        assertTrue(notifier.cleared.isEmpty())
    }

    @Test fun `a chat that no longer needs the user is cleared`() {
        driver.onState(before)
        driver.onState(asking)
        now += 10_000
        driver.onState(asking.change(quiet.id) { copy(status = ChatStatus.IDLE, needsYou = false, statusDetail = null) })
        assertEquals(listOf(quiet.id), notifier.cleared)
    }
}
