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

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.env.FileUiPrefsStore
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.tray.FakeTrayPort
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CloseRulesTest {
    private val on = UiPrefs(closeToTray = true)
    private val off = UiPrefs(closeToTray = false)

    @Test fun `close to tray on with a tray hides, with the notice when it was not shown yet`() {
        assertEquals(CloseAction.HIDE_WITH_NOTICE, CloseRules.onClose(on, traySupported = true, noticeShown = false))
        assertEquals(CloseAction.HIDE, CloseRules.onClose(on, traySupported = true, noticeShown = true))
    }

    @Test fun `close to tray on without a tray quits`() {
        assertEquals(CloseAction.QUIT, CloseRules.onClose(on, traySupported = false, noticeShown = false))
        assertEquals(CloseAction.QUIT, CloseRules.onClose(on, traySupported = false, noticeShown = true))
    }

    @Test fun `close to tray off with a tray quits`() {
        assertEquals(CloseAction.QUIT, CloseRules.onClose(off, traySupported = true, noticeShown = false))
        assertEquals(CloseAction.QUIT, CloseRules.onClose(off, traySupported = true, noticeShown = true))
    }

    @Test fun `close to tray off without a tray quits`() {
        assertEquals(CloseAction.QUIT, CloseRules.onClose(off, traySupported = false, noticeShown = false))
    }

    @Test fun `the notice is shown once, and the flag outlives the start`() {
        val root = TestRoots.make()
        val store = FileUiPrefsStore(File(File(root, "desktop"), "ui-prefs.json"))
        val port = FakeTrayPort()
        val events = mutableListOf<String>()
        val ui = AppState(on)
        fun button(state: AppState) = CloseButton(state, { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" })

        button(ui).onClose { events += "quit" }
        assertEquals(listOf("hide"), events)
        assertEquals(1, port.messages.size)
        assertEquals("Mike is still running in the tray", port.messages.single().title)
        assertEquals("", port.messages.single().body)
        // The one home of the flag: the UI's preferences, saved with them.
        assertTrue(ui.prefs.trayNoticeShown)

        // The same start, and a later one reading the saved preferences: no notice again.
        button(ui).onClose { events += "quit" }
        store.save(ui.toPrefs())
        val later = AppState(store.load())
        button(later).onClose { events += "quit" }
        assertEquals(listOf("hide", "hide", "hide"), events)
        assertEquals(1, port.messages.size)
    }

    @Test fun `a quit by the close button shows no notice and sets no flag`() {
        val port = FakeTrayPort(supported = false)
        val events = mutableListOf<String>()
        val ui = AppState(on)
        CloseButton(ui, { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" }).onClose { events += "quit" }
        assertEquals(listOf("quit"), events)
        assertTrue(port.messages.isEmpty())
        assertFalse(ui.prefs.trayNoticeShown)
    }

    @Test fun `a tray whose icon is not there yet quits`() {
        val port = FakeTrayPort(supported = true)
        val events = mutableListOf<String>()
        val ui = AppState(on)
        CloseButton(ui, { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" }, trayShown = { false })
            .onClose { events += "quit" }
        assertEquals(listOf("quit"), events)
        assertTrue(port.messages.isEmpty())
        assertFalse(ui.prefs.trayNoticeShown)
    }
}
