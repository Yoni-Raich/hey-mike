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

package dev.androidagent.desktop.testing

import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.File
import javax.imageio.ImageIO

/** A decoded picture, for asserts on where something was drawn. */
class Picture(val width: Int, val height: Int, val argb: IntArray) {
    operator fun get(x: Int, y: Int): Int = argb[y * width + x]

    /** The smallest box holding every pixel that is not [ground], or null for a blank picture. */
    fun inkBounds(ground: Int): IntRect? {
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (y in 0 until height) for (x in 0 until width) {
            if (this[x, y] != ground) {
                if (x < left) left = x
                if (x > right) right = x
                if (y < top) top = y
                if (y > bottom) bottom = y
            }
        }
        return if (right < 0) null else IntRect(left, top, right + 1, bottom + 1)
    }

    /** How many pixels are exactly [colour]. */
    fun count(colour: Int): Int = argb.count { it == colour }
}

data class IntRect(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width: Int get() = right - left
    val height: Int get() = bottom - top
}

fun picture(png: ByteArray): Picture {
    val image: BufferedImage = ImageIO.read(ByteArrayInputStream(png))
    val argb = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
    return Picture(image.width, image.height, argb)
}

/** The pixels of a PNG, for comparing two pictures. */
fun pixels(png: ByteArray): IntArray = picture(png).argb

/** Keeps a picture under `build/pictures/` for a person to look at; tests never compare to it. */
fun keepPicture(name: String, png: ByteArray) {
    val dir = File("build/pictures")
    dir.mkdirs()
    File(dir, "$name.png").writeBytes(png)
}
