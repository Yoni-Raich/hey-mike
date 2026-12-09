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

package dev.androidagent.desktopapp.tray

import dev.androidagent.desktop.env.Notification
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrayNotifierTest {
    private val port = FakeTrayPort()
    private var now = 1_000_000L
    private val opened = mutableListOf<String?>()
    private val notifier = TrayNotifier(port, { now }) { opened += it }

    private val minute = 60_000L

    @Test
    fun `show passes title and body to the port`() {
        notifier.show(Notification("c1", "Fix the build", "Done."))
        notifier.show(Notification(null, "Mike is still running", ""))
        assertEquals(
            listOf(FakeTrayPort.Message("Fix the build", "Done."), FakeTrayPort.Message("Mike is still running", "")),
            port.messages,
        )
    }

    @Test
    fun `while paused nothing is shown, after the pause it is`() {
        notifier.pausedUntil = now + 60 * minute
        notifier.show(Notification("c1", "a", "b"))
        now += 59 * minute
        notifier.show(Notification("c1", "a", "b"))
        assertEquals(emptyList<FakeTrayPort.Message>(), port.messages)
        now += 1 * minute
        notifier.show(Notification("c1", "after", "b"))
        assertEquals(listOf(FakeTrayPort.Message("after", "b")), port.messages)
    }

    @Test
    fun `an unsupported tray shows nothing and never throws`() {
        val unsupported = FakeTrayPort(supported = false)
        val quiet = TrayNotifier(unsupported, { now }) { opened += it }
        quiet.show(Notification("c1", "a", "b"))
        quiet.clear("c1")
        quiet.messageClicked()
        assertEquals(emptyList<FakeTrayPort.Message>(), unsupported.messages)
        assertEquals(listOf<String?>(null), opened)
    }

    @Test
    fun `a click opens the chat of the last notification`() {
        notifier.show(Notification("c1", "a", "b"))
        now += 2 * minute
        notifier.show(Notification("c2", "a", "b"))
        now += 9 * minute
        notifier.messageClicked()
        assertEquals(listOf<String?>("c2"), opened)
    }

    @Test
    fun `a click 11 minutes later opens no chat`() {
        notifier.show(Notification("c1", "a", "b"))
        now += 11 * minute
        notifier.messageClicked()
        assertEquals(listOf<String?>(null), opened)
    }

    @Test
    fun `clear of that chat makes a click open no chat, clear of another chat changes nothing`() {
        notifier.show(Notification("c1", "a", "b"))
        notifier.clear("c2")
        notifier.messageClicked()
        notifier.clear("c1")
        notifier.messageClicked()
        assertEquals(listOf<String?>("c1", null), opened)
    }

    @Test
    fun `a notification about the app (chatId null) opens no chat`() {
        notifier.show(Notification("c1", "a", "b"))
        notifier.show(Notification(null, "Mike is still running", ""))
        notifier.messageClicked()
        assertEquals(listOf<String?>(null), opened)
        assertNull(notifier.pausedUntil)
    }
}
