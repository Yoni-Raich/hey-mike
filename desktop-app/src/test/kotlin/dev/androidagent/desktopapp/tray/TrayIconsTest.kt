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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.image.BufferedImage

class TrayIconsTest {
    private fun argb(image: BufferedImage, x: Int, y: Int): Int = image.getRGB(x, y)
    private fun alpha(p: Int) = p ushr 24
    private fun rgb(p: Int) = p and 0xFFFFFF

    private fun pixels(image: BufferedImage, xs: IntRange = 0 until image.width, ys: IntRange = 0 until image.height) =
        ys.flatMap { y -> xs.map { x -> argb(image, x, y) } }

    private fun same(a: BufferedImage, b: BufferedImage): Boolean =
        a.width == b.width && a.height == b.height && pixels(a) == pixels(b)

    private fun isBlue(p: Int, light: Boolean): Boolean =
        alpha(p) > 200 && rgb(p) == (if (light) 0x1F64D6 else 0x69A7FF)

    private fun isAmber(p: Int, light: Boolean): Boolean =
        alpha(p) > 200 && rgb(p) == (if (light) 0x995700 else 0xF6B86A)

    @Test
    fun `each of 16, 20, 24, 32 and 48 gives that size`() {
        for (size in listOf(16, 20, 24, 32, 48)) {
            val image = TrayIcons.render(size, lightTaskbar = false, badge = TrayBadge.None)
            assertEquals(size, image.width)
            assertEquals(size, image.height)
        }
    }

    @Test
    fun `corners are transparent`() {
        for (size in listOf(16, 20, 24, 32, 48)) for (badge in listOf(TrayBadge.None, TrayBadge.Working, TrayBadge.NeedsYou(3))) {
            val image = TrayIcons.render(size, false, badge)
            val last = size - 1
            for ((x, y) in listOf(0 to 0, last to 0, 0 to last, last to last)) {
                assertEquals("size $size $badge corner $x,$y", 0, alpha(argb(image, x, y)))
            }
        }
    }

    @Test
    fun `a dark-taskbar icon has white pixels and no dark ones, a light-taskbar icon the reverse`() {
        for (size in listOf(16, 32, 48)) {
            val dark = pixels(TrayIcons.render(size, lightTaskbar = false, badge = TrayBadge.None)).filter { alpha(it) > 0 }
            assertTrue(dark.isNotEmpty())
            assertTrue("every drawn pixel is white", dark.all { rgb(it) == 0xFFFFFF })
            assertTrue("some pixel is solid", dark.any { alpha(it) == 255 })

            val light = pixels(TrayIcons.render(size, lightTaskbar = true, badge = TrayBadge.None)).filter { alpha(it) > 0 }
            assertTrue(light.isNotEmpty())
            assertTrue("every drawn pixel is #141414", light.all { rgb(it) == 0x141414 })
            assertTrue(light.any { alpha(it) == 255 })
        }
    }

    @Test
    fun `Working has blue pixels in the bottom end quarter and None has none`() {
        for (light in listOf(false, true)) for (size in listOf(16, 32, 48)) {
            val half = size / 2
            val quarter = { image: BufferedImage -> pixels(image, half until size, half until size) }
            assertTrue("working, light=$light, size=$size", quarter(TrayIcons.render(size, light, TrayBadge.Working)).any { isBlue(it, light) })
            assertFalse(quarter(TrayIcons.render(size, light, TrayBadge.None)).any { isBlue(it, light) })
        }
    }

    @Test
    fun `NeedsYou has amber pixels there`() {
        for (light in listOf(false, true)) for (size in listOf(16, 32, 48)) {
            val half = size / 2
            val quarter = pixels(TrayIcons.render(size, light, TrayBadge.NeedsYou(2)), half until size, half until size)
            assertTrue("light=$light, size=$size", quarter.any { isAmber(it, light) })
        }
    }

    @Test
    fun `NeedsYou(12) and NeedsYou(9) differ, NeedsYou(12) and NeedsYou(30) are equal`() {
        for (size in listOf(24, 32, 48)) {
            val nine = TrayIcons.render(size, false, TrayBadge.NeedsYou(9))
            val twelve = TrayIcons.render(size, false, TrayBadge.NeedsYou(12))
            val thirty = TrayIcons.render(size, false, TrayBadge.NeedsYou(30))
            assertFalse("size $size", same(nine, twelve))
            assertTrue("size $size", same(twelve, thirty))
        }
    }

    @Test
    fun `two renders are equal`() {
        for (badge in listOf(TrayBadge.None, TrayBadge.Working, TrayBadge.NeedsYou(4))) {
            assertTrue(same(TrayIcons.render(32, false, badge), TrayIcons.render(32, false, badge)))
        }
    }
}
