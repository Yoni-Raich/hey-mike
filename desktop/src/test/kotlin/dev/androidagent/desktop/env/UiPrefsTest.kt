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

package dev.androidagent.desktop.env

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UiPrefsTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun file(): File = temp.root.resolve("ui-prefs.json")

    @Test
    fun `defaults when there is no file`() {
        val file = file()
        assertEquals(UiPrefs(), FileUiPrefsStore(file).load())
        assertFalse("loading writes nothing", file.exists())
    }

    @Test
    fun `a file with an unknown key, a missing key and the old language key loads`() {
        val file = file()
        file.writeText("""{"language":"HEBREW","listWidth":340,"fromANewerVersion":{"a":[1,2]},"theme":"PURPLE"}""")
        val prefs = FileUiPrefsStore(file).load()
        assertEquals(340, prefs.listWidth)
        assertEquals("an unknown value is the default", UiPrefs().theme, prefs.theme)
        assertEquals(UiPrefs().sideWidth, prefs.sideWidth)
        assertEquals(UiPrefs().enterSteers, prefs.enterSteers)
    }

    @Test
    fun `a broken file gives defaults and is kept beside as broken`() {
        val file = file()
        file.writeText("""{"language":"HEBREW",""")
        val store = FileUiPrefsStore(file)
        assertEquals(UiPrefs(), store.load())
        val kept = File(file.path + ".broken")
        assertTrue(kept.exists())
        assertEquals("""{"language":"HEBREW",""", kept.readText())
        assertFalse(file.exists())

        // A second broken file takes the place of the first one kept.
        file.writeText("[]")
        assertEquals(UiPrefs(), store.load())
        assertEquals("[]", kept.readText())
    }

    @Test
    fun `save then load is equal`() {
        val file = file()
        val prefs = UiPrefs(
            theme = ThemeChoice.LIGHT, zoom = 1.25f, messageTextSize = 17,
            enterSteers = false, sendWithCtrlEnter = true, showWork = ShowWork.SUMMARY, closeToTray = false,
            notifications = NotificationPrefs(needsYou = true, finished = false, failed = true),
            groupByProject = true, showHelpers = true, listWidth = 320, sideWidth = 400, sideOpen = false,
            listVisible = false, openPanes = listOf("a", "b"), focusedPane = 1,
            keyBindings = mapOf("PALETTE" to "Ctrl+G"),
        )
        val store = FileUiPrefsStore(file)
        store.save(prefs)
        assertEquals(prefs, store.load())
        assertEquals(prefs, FileUiPrefsStore(file).load())
        assertEquals("no temporary file is left", listOf(file.name), temp.root.list()!!.toList())
    }

    @Test
    fun `the folder may have spaces and Hebrew letters`() {
        val file = temp.root.resolve("Mike הגדרות").resolve("a folder").resolve("ui prefs.json")
        val prefs = UiPrefs(openPanes = listOf("צ'אט"), listWidth = 340)
        FileUiPrefsStore(file).save(prefs)
        assertTrue(file.exists())
        assertEquals(prefs, FileUiPrefsStore(file).load())
    }

    @Test
    fun `values out of range are brought back into range`() {
        val file = file()
        file.writeText("""{"zoom":9.0,"listWidth":5,"sideWidth":9999,"messageTextSize":40,"openPanes":["a","a","b","c","d"],"focusedPane":-3}""")
        val prefs = FileUiPrefsStore(file).load()
        assertEquals(2.0f, prefs.zoom)
        assertEquals(320, prefs.listWidth)
        assertEquals(560, prefs.sideWidth)
        assertEquals(17, prefs.messageTextSize)
        assertEquals(listOf("a", "b", "c"), prefs.openPanes)
        assertEquals(0, prefs.focusedPane)
    }

    @Test
    fun `the list width of a version without the rail grows to the new least width`() {
        val file = file()
        file.writeText("""{"listWidth":288}""")
        assertEquals(320, FileUiPrefsStore(file).load().listWidth)
    }

    @Test
    fun `a failed save leaves the old file whole and no temporary file`() {
        val file = file()
        val store = FileUiPrefsStore(file)
        store.save(UiPrefs(listWidth = 300))
        val before = file.readText()
        // A folder with a file in it cannot be replaced by a file: the rename fails.
        val blocked = temp.root.resolve("blocked.json").apply { mkdirs(); resolve("inside").writeText("x") }
        try {
            FileUiPrefsStore(blocked).save(UiPrefs(listWidth = 340))
            fail("the save should fail")
        } catch (_: IOException) {
        }
        assertEquals(before, file.readText())
        assertEquals(setOf(file.name, blocked.name), temp.root.list()!!.toSet())
    }
}
