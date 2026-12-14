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

import java.awt.AWTException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrayIconSlotTest {
    private val added = mutableListOf<String>()
    private val lines = mutableListOf<String>()
    private var failures = mutableListOf<Throwable>()
    private val slot = TrayIconSlot<String> { lines += it }

    private fun add(icon: String) {
        failures.removeFirstOrNull()?.let { throw it }
        added += icon
    }

    @Test
    fun `an icon Windows is not ready for is reported as not shown, with one line and no throw`() {
        failures = mutableListOf(AWTException("The system tray is not available"))
        assertFalse(slot.attach({ "icon-1" }, ::add))
        assertFalse(slot.shown)
        assertNull(slot.icon)
        assertEquals(1, lines.size)
        assertTrue(lines.single(), lines.single().none { it == '\\' || it == '/' })
    }

    @Test
    fun `the next attach tries again and then the icon is shown`() {
        failures = mutableListOf(IllegalArgumentException("adding twice"))
        assertFalse(slot.attach({ "icon-1" }, ::add))
        assertTrue(slot.attach({ "icon-2" }, ::add))
        assertTrue(slot.shown)
        assertEquals(listOf("icon-2"), added)
        assertEquals("icon-2", slot.icon)
    }

    @Test
    fun `a shown icon is not added again`() {
        assertTrue(slot.attach({ "icon-1" }, ::add))
        assertTrue(slot.attach({ "icon-2" }, ::add))
        assertEquals(listOf("icon-1"), added)
    }

    @Test
    fun `take empties the slot and says which icon was there`() {
        slot.attach({ "icon-1" }, ::add)
        assertEquals("icon-1", slot.take())
        assertFalse(slot.shown)
        assertNull(slot.take())
    }
}
