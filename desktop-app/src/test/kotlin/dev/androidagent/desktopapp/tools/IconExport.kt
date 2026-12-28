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


package dev.androidagent.desktopapp.tools

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktopapp.MikeMark
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.imageio.ImageIO

/**
 * The program's icon: the Mike mark in [MARK] at 70 % of the width, centred on a rounded square of [GROUND] whose
 * corner radius is 22 % of the size. The mark is drawn by Compose's path parser and Skia's raster, the ground is
 * sampled in plain arithmetic, and the JDK's PNG writer encodes the result, so the bytes do not depend on the
 * machine's screen or fonts.
 */
object IconExport {
    val SIZES: List<Int> = listOf(16, 20, 24, 32, 40, 48, 64, 256)
    /** The PNG files the window and the tray read from the main resources. */
    val RESOURCE_SIZES: List<Int> = listOf(32, 48, 256)
    val GROUND = Color(0xFF141413)
    val MARK = Color(0xFFF2F2F2)

    /** The icon at [size] × [size] pixels as ARGB, not premultiplied: the mark laid over the ground. */
    fun pixels(size: Int): IntArray {
        val mark = markAlpha(size)
        val out = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            val g = groundCoverage(size, x, y)
            val m = mark[y * size + x] / 255.0
            val alpha = m + g * (1 - m)
            if (alpha <= 0.0) continue
            fun channel(shift: Int): Int {
                val markValue = (MARK_ARGB ushr shift) and 0xFF
                val groundValue = (GROUND_ARGB ushr shift) and 0xFF
                return Math.round((markValue * m + groundValue * g * (1 - m)) / alpha).toInt().coerceIn(0, 255)
            }
            val a = Math.round(alpha * 255).toInt().coerceIn(0, 255)
            out[y * size + x] = (a shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
        }
        return out
    }

    private const val GROUND_ARGB = 0xFF141413.toInt()
    private const val MARK_ARGB = 0xFFF2F2F2.toInt()
    private const val SAMPLES = 8

    /**
     * How much of pixel ([x], [y]) the rounded square covers, from 8 × 8 evenly placed samples. Skia's own
     * anti-aliasing of a small rounded rectangle is not symmetric (at 16 pixels one corner keeps an alpha of 12,
     * another 0), so the ground is sampled here and only the mark is drawn by Skia.
     */
    private fun groundCoverage(size: Int, x: Int, y: Int): Double {
        val s = size.toDouble()
        val r = 0.22 * s
        var inside = 0
        for (j in 0 until SAMPLES) for (i in 0 until SAMPLES) {
            val px = x + (i + 0.5) / SAMPLES
            val py = y + (j + 0.5) / SAMPLES
            val dx = maxOf(r - px, px - (s - r), 0.0)
            val dy = maxOf(r - py, py - (s - r), 0.0)
            if (dx * dx + dy * dy <= r * r) inside++
        }
        return inside.toDouble() / (SAMPLES * SAMPLES)
    }

    /** The mark alone, drawn by Compose's path parser and Skia on a transparent bitmap: its alpha per pixel. */
    private fun markAlpha(size: Int): IntArray {
        val bitmap = ImageBitmap(size, size, ImageBitmapConfig.Argb8888)
        val s = size.toFloat()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(s, s)) {
            val scale = 0.7f * s / MikeMark.WIDTH
            val centre = MikeMark.VIEWPORT / 2
            withTransform({
                translate(s / 2 - centre * scale, s / 2 - centre * scale)
                scale(scale, scale, pivot = Offset.Zero)
                translate(MikeMark.TRANSLATE_X, MikeMark.TRANSLATE_Y)
            }) {
                for (mark in MikeMark.PATHS) {
                    val path = PathParser().parsePathString(mark.data).toPath()
                    path.fillType = if (mark.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero
                    drawPath(path, MARK)
                }
            }
        }
        val pixels = IntArray(size * size)
        bitmap.readPixels(pixels)
        return IntArray(pixels.size) { pixels[it] ushr 24 }
    }

    fun png(size: Int): ByteArray {
        val image = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, size, size, pixels(size), 0, size)
        return ByteArrayOutputStream().also { check(ImageIO.write(image, "png", it)) { "no PNG writer" } }.toByteArray()
    }

    /** An `.ico` holding one PNG entry per size of [SIZES], smallest first. */
    fun ico(): ByteArray {
        val images = SIZES.map { it to png(it) }
        val headerSize = 6 + 16 * images.size
        val buffer = ByteBuffer.allocate(headerSize + images.sumOf { it.second.size }).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putShort(0).putShort(1).putShort(images.size.toShort())
        var offset = headerSize
        for ((size, data) in images) {
            buffer.put((size % 256).toByte()).put((size % 256).toByte()) // 0 means 256
            buffer.put(0).put(0) // no palette, reserved
            buffer.putShort(1).putShort(32) // planes, bits per pixel
            buffer.putInt(data.size).putInt(offset)
            offset += data.size
        }
        images.forEach { buffer.put(it.second) }
        return buffer.array()
    }

    fun export(icoDir: File, pngDir: File) {
        icoDir.mkdirs()
        pngDir.mkdirs()
        File(icoDir, "mike.ico").writeBytes(ico())
        RESOURCE_SIZES.forEach { File(pngDir, "mike-$it.png").writeBytes(png(it)) }
    }
}

/** `exportIcons`: args are the folder of `mike.ico` and the folder of the PNG resources. */
fun main(args: Array<String>) {
    require(args.size == 2) { "usage: IconExport <ico folder> <png folder>" }
    IconExport.export(File(args[0]), File(args[1]))
}
