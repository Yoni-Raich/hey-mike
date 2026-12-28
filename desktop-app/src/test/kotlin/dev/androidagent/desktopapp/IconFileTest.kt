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


package dev.androidagent.desktopapp

import dev.androidagent.desktopapp.tools.IconExport
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/** The committed `icons/mike.ico` (tests run in the module folder) and the export that writes it. */
class IconFileTest {
    private class Entry(val width: Int, val height: Int, val bits: Int, val png: ByteArray)

    private fun entries(ico: ByteArray): List<Entry> {
        val buffer = ByteBuffer.wrap(ico).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("reserved", 0, buffer.short.toInt())
        assertEquals("type icon", 1, buffer.short.toInt())
        val count = buffer.short.toInt()
        return List(count) {
            val width = buffer.get().toInt() and 0xFF
            val height = buffer.get().toInt() and 0xFF
            buffer.get(); buffer.get()
            buffer.short
            val bits = buffer.short.toInt()
            val size = buffer.int
            val offset = buffer.int
            Entry(if (width == 0) 256 else width, if (height == 0) 256 else height, bits, ico.copyOfRange(offset, offset + size))
        }
    }

    private val committed: ByteArray get() = File("icons/mike.ico").readBytes()

    @Test
    fun `the ico holds 16, 20, 24, 32, 40, 48, 64 and 256, each a PNG with alpha`() {
        val entries = entries(committed)
        assertEquals(listOf(16, 20, 24, 32, 40, 48, 64, 256), entries.map { it.width })
        val signature = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10)
        for (entry in entries) {
            assertEquals(entry.width, entry.height)
            assertEquals(32, entry.bits)
            assertArrayEquals("PNG signature at ${entry.width}", signature, entry.png.copyOfRange(0, 8))
            val ihdr = ByteBuffer.wrap(entry.png, 8, 25)
            assertEquals(13, ihdr.int)
            assertEquals("IHDR", String(entry.png, 12, 4, Charsets.US_ASCII))
            ihdr.int // the chunk type just read
            assertEquals(entry.width, ihdr.int)
            assertEquals(entry.width, ihdr.int)
            assertEquals("8 bits per channel", 8, entry.png[24].toInt())
            assertEquals("colour type RGBA at ${entry.width}", 6, entry.png[25].toInt())
        }
    }

    @Test
    fun `its corners are transparent and its centre is the ground colour`() {
        for (entry in entries(committed)) {
            val image = ImageIO.read(ByteArrayInputStream(entry.png))
            val last = entry.width - 1
            for ((x, y) in listOf(0 to 0, last to 0, 0 to last, last to last)) {
                assertEquals("alpha at ($x, $y) of ${entry.width}", 0, image.getRGB(x, y) ushr 24)
            }
            // Below 24 pixels the centre pixel reaches the eyes; the ground shows between them from 24 up.
            if (entry.width >= 24) {
                val centre = entry.width / 2
                assertEquals("centre of ${entry.width}", 0xFF141413.toInt(), image.getRGB(centre, centre))
            }
        }
    }

    @Test
    fun `a second export gives the same bytes`() {
        val first = IconExport.ico()
        val second = IconExport.ico()
        assertArrayEquals(first, second)
        assertTrue(first.isNotEmpty())
        // The PNG resources come from the same drawing.
        for (size in IconExport.RESOURCE_SIZES) {
            assertArrayEquals(IconExport.png(size), IconExport.png(size))
        }
    }
}
