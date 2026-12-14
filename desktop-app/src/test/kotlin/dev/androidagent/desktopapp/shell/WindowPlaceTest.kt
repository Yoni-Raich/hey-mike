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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class WindowPlaceTest {
    private val primary = ScreenArea(0, 0, 1920, 1040)
    private val right = ScreenArea(1920, 0, 2560, 1400)
    private val left = ScreenArea(-1600, 100, 1600, 860)

    @Test
    fun `nothing saved, 1280 x 800 centred on the primary screen`() {
        assertEquals(Placement(320, 120, 1280, 800, false), WindowPlace.restore(null, listOf(primary, right), primary))
    }

    @Test
    fun `nothing saved on a 1024 x 700 screen, capped to it`() {
        val small = ScreenArea(0, 0, 1024, 700)
        assertEquals(Placement(0, 0, 1024, 700, false), WindowPlace.restore(null, listOf(small), small))
    }

    @Test
    fun `a saved place on the second screen stays`() {
        val saved = Placement(2200, 300, 1500, 900, false)
        assertEquals(saved, WindowPlace.restore(saved, listOf(primary, right), primary))
    }

    @Test
    fun `a saved place on a screen that is gone is centred on the primary screen with its size`() {
        val saved = Placement(2200, 300, 1500, 900, false)
        assertEquals(Placement(210, 70, 1500, 900, false), WindowPlace.restore(saved, listOf(primary), primary))
    }

    @Test
    fun `a window whose title strip is above every screen is moved`() {
        // The window's body would still cover the primary screen, but its title strip (y - 40 .. y - 8) does not.
        val saved = Placement(100, -40, 1000, 700, false)
        assertEquals(Placement(460, 170, 1000, 700, false), WindowPlace.restore(saved, listOf(primary), primary))
        // A strip that overlaps by less than 64 pixels across is moved too; 64 is enough.
        val edge = Placement(1920 - 63, 100, 1000, 700, false)
        assertEquals(Placement(460, 170, 1000, 700, false), WindowPlace.restore(edge, listOf(primary), primary))
        val enough = Placement(1920 - 64, 100, 1000, 700, false)
        assertEquals(enough, WindowPlace.restore(enough, listOf(primary), primary))
        // A strip only partly inside the screen from top to bottom is moved.
        val low = Placement(100, 1040 - 31, 1000, 700, false)
        assertEquals(Placement(460, 170, 1000, 700, false), WindowPlace.restore(low, listOf(primary), primary))
    }

    @Test
    fun `a size below the minimum is raised to it`() {
        val saved = Placement(100, 100, 200, 100, false)
        assertEquals(
            Placement(100, 100, WindowPlace.MIN_WIDTH, WindowPlace.MIN_HEIGHT, false),
            WindowPlace.restore(saved, listOf(primary), primary),
        )
        // And a size above the largest screen is lowered to it.
        val huge = Placement(0, 0, 9000, 9000, false)
        assertEquals(Placement(0, 0, 2560, 1400, false), WindowPlace.restore(huge, listOf(primary, right), primary))
    }

    @Test
    fun `maximised is kept`() {
        val saved = Placement(2200, 300, 1500, 900, true)
        assertEquals(saved, WindowPlace.restore(saved, listOf(primary, right), primary))
        assertEquals(Placement(210, 70, 1500, 900, true), WindowPlace.restore(saved, listOf(primary), primary))
    }

    @Test
    fun `negative coordinates of a screen left of the primary work`() {
        val saved = Placement(-1500, 200, 1200, 700, false)
        assertEquals(saved, WindowPlace.restore(saved, listOf(left, primary), primary))
        // When that screen is gone, the window comes back to the primary one.
        assertEquals(Placement(360, 170, 1200, 700, false), WindowPlace.restore(saved, listOf(primary), primary))
    }
}

class WindowPlaceStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun file() = File(File(tmp.root, "מקום חלון"), "window.json")

    @Test
    fun `save then load`() {
        val store = WindowPlaceStore(file())
        assertNull(store.load())
        val placement = Placement(-1500, 200, 1200, 700, true)
        store.save(placement)
        assertEquals(placement, WindowPlaceStore(file()).load())
        val next = placement.copy(x = 10, maximized = false)
        store.save(next)
        assertEquals(next, store.load())
    }

    @Test
    fun `a broken file reads null`() {
        val target = file()
        target.parentFile.mkdirs()
        for (text in listOf("", "{", "not json", """{"x":1}""", """{"x":"a","y":0,"width":1,"height":1,"maximized":false}""", "[]")) {
            target.writeText(text)
            assertNull("for \"$text\"", WindowPlaceStore(target).load())
        }
    }

    @Test
    fun `no temporary file is left`() {
        val target = file()
        val store = WindowPlaceStore(target)
        repeat(3) { store.save(Placement(it, it, 800, 600, false)) }
        assertEquals(listOf("window.json"), target.parentFile.list()!!.toList())
    }
}
