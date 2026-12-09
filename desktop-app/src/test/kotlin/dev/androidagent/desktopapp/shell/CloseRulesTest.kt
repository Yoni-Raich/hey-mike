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
        val file = File(File(root, "desktop"), "tray-notice-shown")
        val port = FakeTrayPort()
        val events = mutableListOf<String>()
        fun button() = CloseButton(FileTrayNoticeFlag(file), { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" })

        button().onClose(on) { events += "quit" }
        assertEquals(listOf("hide"), events)
        assertEquals(1, port.messages.size)
        assertEquals("Mike is still running in the tray", port.messages.single().title)
        assertEquals("", port.messages.single().body)
        assertTrue(file.isFile)

        // The same start, and a later one reading the same file: no notice again.
        button().onClose(on) { events += "quit" }
        val later = button()
        later.onClose(on) { events += "quit" }
        assertEquals(listOf("hide", "hide", "hide"), events)
        assertEquals(1, port.messages.size)
        // Nothing but the flag in the folder: the temporary file was moved.
        assertEquals(listOf("tray-notice-shown"), file.parentFile.list()!!.toList())
    }

    @Test fun `a quit by the close button shows no notice and sets no flag`() {
        val root = TestRoots.make()
        val file = File(File(root, "desktop"), "tray-notice-shown")
        val port = FakeTrayPort(supported = false)
        val events = mutableListOf<String>()
        CloseButton(FileTrayNoticeFlag(file), { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" }).onClose(on) { events += "quit" }
        assertEquals(listOf("quit"), events)
        assertTrue(port.messages.isEmpty())
        assertFalse(file.exists())
    }

    @Test fun `a tray whose icon is not there yet quits`() {
        val root = TestRoots.make()
        val file = File(File(root, "desktop"), "tray-notice-shown")
        val port = FakeTrayPort(supported = true)
        val events = mutableListOf<String>()
        CloseButton(FileTrayNoticeFlag(file), { MikeStrings.of(Language.ENGLISH) }, port, hide = { events += "hide" }, trayShown = { false })
            .onClose(on) { events += "quit" }
        assertEquals(listOf("quit"), events)
        assertTrue(port.messages.isEmpty())
    }

    @Test fun `a flag that cannot be read counts as not shown`() {
        val root = TestRoots.make()
        // A folder where the file should be: neither readable as the flag nor writable over.
        val file = File(File(root, "desktop"), "tray-notice-shown").apply { mkdirs() }
        File(file, "inside").writeText("x") // not empty, so no move may replace it on any system
        val flag = FileTrayNoticeFlag(file)
        assertFalse(flag.isShown())
        flag.markShown() // logged, does not throw
        assertFalse(flag.isShown())
    }
}
