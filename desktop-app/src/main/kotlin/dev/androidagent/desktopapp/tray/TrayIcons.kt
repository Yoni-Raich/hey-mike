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
import java.awt.BasicStroke
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Line2D
import java.awt.image.BufferedImage

/** What the tray icon says besides "Mike is here". */
sealed interface TrayBadge {
    data object None : TrayBadge
    data object Working : TrayBadge
    data class NeedsYou(val count: Int) : TrayBadge
}

object TrayIcons {
    private const val MARK_WIDTH_SHARE = 0.92f
    private const val WORKING_RADIUS = 0.26f
    private const val NEEDS_RADIUS = 0.34f

    /**
     * The mark in white (dark taskbar) or #141414 (light taskbar) on transparent; the badge as a dot at the bottom end
     * corner: blue #69A7FF / #1F64D6 for Working, amber #F6B86A / #995700 with the count (9+ above 9) for NeedsYou.
     * The mark is drawn by Compose's path parser and Skia, the badge by Java 2D shapes only (no font), so the pixels
     * do not depend on the machine's fonts.
     */
    fun render(sizePx: Int, lightTaskbar: Boolean, badge: TrayBadge): BufferedImage {
        require(sizePx > 0) { "sizePx must be positive" }
        val ink = if (lightTaskbar) 0x141414 else 0xFFFFFF
        val mask = markAlpha(sizePx)
        val image = BufferedImage(sizePx, sizePx, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until sizePx) for (x in 0 until sizePx) {
            val a = mask[y * sizePx + x]
            if (a != 0) image.setRGB(x, y, (a shl 24) or ink)
        }
        if (badge != TrayBadge.None) drawBadge(image, sizePx, lightTaskbar, badge)
        return image
    }

    private fun markAlpha(size: Int): IntArray {
        val bitmap = ImageBitmap(size, size, ImageBitmapConfig.Argb8888)
        val s = size.toFloat()
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(s, s)) {
            val scale = MARK_WIDTH_SHARE * s / MikeMark.WIDTH
            val centre = MikeMark.VIEWPORT / 2
            withTransform({
                translate(s / 2 - centre * scale, s / 2 - centre * scale)
                scale(scale, scale, pivot = Offset.Zero)
                translate(MikeMark.TRANSLATE_X, MikeMark.TRANSLATE_Y)
            }) {
                for (mark in MikeMark.PATHS) {
                    val path = PathParser().parsePathString(mark.data).toPath()
                    path.fillType = if (mark.evenOdd) PathFillType.EvenOdd else PathFillType.NonZero
                    drawPath(path, Color.Black)
                }
            }
        }
        val pixels = IntArray(size * size)
        bitmap.readPixels(pixels)
        return IntArray(pixels.size) { pixels[it] ushr 24 }
    }

    private fun drawBadge(image: BufferedImage, size: Int, light: Boolean, badge: TrayBadge) {
        val s = size.toDouble()
        val radius = s * if (badge is TrayBadge.NeedsYou) NEEDS_RADIUS else WORKING_RADIUS
        val cx = s - radius
        val cy = s - radius
        val fill = when (badge) {
            TrayBadge.Working -> if (light) 0x1F64D6 else 0x69A7FF
            else -> if (light) 0x995700 else 0xF6B86A
        }
        val g = image.createGraphics()
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE)
            g.color = java.awt.Color(fill)
            g.fill(Ellipse2D.Double(cx - radius, cy - radius, 2 * radius, 2 * radius))
            if (badge is TrayBadge.NeedsYou) {
                g.color = java.awt.Color(if (light) 0xFFFFFF else 0x141414)
                drawCount(g, badge.count, cx, cy, radius, s)
            }
        } finally {
            g.dispose()
        }
    }

    /** "1" to "9", or "9+" above 9, as stroked segments centred on ([cx], [cy]). */
    private fun drawCount(g: java.awt.Graphics2D, count: Int, cx: Double, cy: Double, radius: Double, size: Double) {
        val over = count > 9
        val digit = count.coerceIn(0, 9)
        g.stroke = BasicStroke(maxOf(1f, (size / 20.0).toFloat()), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER)
        val h = radius * 1.0       // glyph height
        val w = radius * if (over) 0.55 else 0.7 // glyph width
        val gap = radius * 0.2
        val total = if (over) w + gap + w else w
        val left = cx - total / 2
        val top = cy - h / 2
        drawDigit(g, digit, left, top, w, h)
        if (over) {
            val px = left + w + gap + w / 2
            g.draw(Line2D.Double(px - w / 2, cy, px + w / 2, cy))
            g.draw(Line2D.Double(px, cy - w / 2, px, cy + w / 2))
        }
    }

    // Seven segments: a top, b upper right, c lower right, d bottom, e lower left, f upper left, g middle.
    private val SEGMENTS = intArrayOf(
        0b0111111, 0b0000110, 0b1011011, 0b1001111, 0b1100110,
        0b1101101, 0b1111101, 0b0000111, 0b1111111, 0b1101111,
    )

    private fun drawDigit(g: java.awt.Graphics2D, digit: Int, x: Double, y: Double, w: Double, h: Double) {
        val mask = SEGMENTS[digit]
        val mid = y + h / 2
        val lines = listOf(
            Line2D.Double(x, y, x + w, y),
            Line2D.Double(x + w, y, x + w, mid),
            Line2D.Double(x + w, mid, x + w, y + h),
            Line2D.Double(x, y + h, x + w, y + h),
            Line2D.Double(x, mid, x, y + h),
            Line2D.Double(x, y, x, mid),
            Line2D.Double(x, mid, x + w, mid),
        )
        lines.forEachIndexed { i, line -> if (mask and (1 shl i) != 0) g.draw(line) }
    }
}
