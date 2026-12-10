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

package dev.androidagent.desktop.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import kotlin.math.pow
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorsTest {
    /** DESIGN §10.1 (facts §3.1) and the mockup CSS `:root` (facts §3.2), copied by hand. */
    private val designTable = listOf(
        Triple("canvas", "#000000", "#FFFFFF"),
        Triple("sidebar", "#141413", "#F5F4F0"),
        Triple("chrome", "#0F0F0E", "#EBE9E3"),
        Triple("surface", "#202020", "#F4F4F3"),
        Triple("field", "#202020", "#FFFFFF"),
        Triple("raised", "#2B2B2B", "#FFFFFF"),
        Triple("sunken", "#161616", "#F3F3F2"),
        Triple("bubble", "#252525", "#EFEFEE"),
        Triple("hover", "#1F1E1C", "#EBE9E3"),
        Triple("selected", "#252422", "#E3E0D8"),
        Triple("line", "#2A2A2A", "#E2E1DD"),
        Triple("line-strong", "#5C5C5C", "#94938F"),
        Triple("line-focus", "#9A9A9A", "#6B6B6B"),
        Triple("line-raised", "#3D3D3D", "#E2E1DD"),
        Triple("text", "#F2F2F2", "#141414"),
        Triple("text-2", "#AAAAAA", "#4F4F4F"),
        Triple("text-3", "#969696", "#616161"),
        Triple("text-faint", "#6C6A64", "#9A9891"),
        Triple("accent", "#83D9CA", "#0F7A6C"),
        Triple("on-accent", "#003731", "#FFFFFF"),
        Triple("warm", "#E8C9A0", "#8A5A1F"),
        Triple("primary", "#F4F4F4", "#141414"),
        Triple("on-primary", "#111111", "#FFFFFF"),
        Triple("working", "#69A7FF", "#1F64D6"),
        Triple("done", "#83D9CA", "#0F7A6C"),
        Triple("needs", "#F6B86A", "#995700"),
        Triple("failed", "#FFB4AB", "#B3261E"),
        Triple("full", "#F2B34C", "#8A5A00"),
        Triple("working-bg", "#14233A", "#E7EFFC"),
        Triple("needs-bg", "#2E2416", "#FBF0DC"),
        Triple("failed-bg", "#2B1D1B", "#FCE9E7"),
        Triple("done-bg", "#163A34", "#E1F3EF"),
        Triple("focus", "#F2F2F2", "#141414"),
        Triple("scrim", "#000000 60%", "#000000 32%"),
        Triple("tint", "#FFFFFF 7%", "#000000 5%"),
        Triple("disabled-fill", "#444444", "#D6D6D6"),
        Triple("disabled-ink", "#999999", "#6B6B6B"),
        Triple("kw", "#8AB4F8", "#1F64D6"),
        Triple("str", "#A8D5A2", "#2F7D32"),
        Triple("com", "#7D7D7D", "#6B6B6B"),
        Triple("fn", "#E8C9A0", "#8A5A1F"),
        Triple("num", "#F6B86A", "#A35F00"),
    )

    @Test
    fun `every dark and light colour is the design's hex`() {
        val dark = MikeColors.Dark.tokens()
        val light = MikeColors.Light.tokens()
        assertEquals(designTable.map { it.first }, dark.keys.toList())
        assertEquals(designTable.map { it.first }, light.keys.toList())
        for ((name, darkHex, lightHex) in designTable) {
            assertEquals("dark $name", hex(parse(darkHex)), hex(dark.getValue(name)))
            assertEquals("light $name", hex(parse(lightHex)), hex(light.getValue(name)))
        }
    }

    @Test
    fun `every token field is in the token map`() {
        val fields = MikeColors::class.java.declaredFields
            .filter { it.type == Long::class.javaPrimitiveType }
            .map { it.name }
            .toSet()
        val named = MikeColors.Dark.tokens().keys.map(::camel).toSet()
        assertEquals(fields, named)
    }

    @Test
    fun `the shadows are the design's`() {
        // DESIGN §10.3: dark floats by tone, a 1 dp border and one shadow; light by two shadows.
        // The border is `line-raised` (DESIGN §10.1), which stands out on `raised` where `line` does not.
        assertEquals(listOf(MikeShadow(0.dp, 12.dp, 32.dp, parse("#000000 55%"))), MikeColors.Dark.shadows)
        assertEquals(MikeColors.Dark.lineRaised, MikeColors.Dark.raisedBorder)
        assertEquals(
            listOf(MikeShadow(0.dp, 1.dp, 2.dp, parse("#000000 8%")), MikeShadow(0.dp, 8.dp, 24.dp, parse("#000000 12%"))),
            MikeColors.Light.shadows,
        )
        assertEquals(Color.Transparent, MikeColors.Light.raisedBorder)
    }

    @Test
    fun `text on its ground reaches 4,5 to 1`() {
        // The text pairs of DESIGN §10.1's contrast column, which §12 requires to meet WCAG AA.
        val textPairs = listOf(
            "text" to "canvas", "text-2" to "canvas",
            "text-3" to "sidebar", "text-3" to "surface", "text-3" to "raised",
            "accent" to "canvas", "accent" to "sidebar", "on-accent" to "accent",
            "warm" to "sidebar", "on-primary" to "primary",
            "working" to "canvas", "working" to "working-bg",
            "done" to "canvas",
            "needs" to "canvas", "needs" to "needs-bg",
            "failed" to "canvas", "failed" to "failed-bg",
            "full" to "field", "full" to "canvas",
        )
        // Indicators that are not text: 3 to 1 (§12).
        val indicatorPairs = listOf("line-strong" to "canvas", "line-focus" to "field", "focus" to "canvas")
        for (colors in listOf(MikeColors.Dark, MikeColors.Light)) {
            val t = colors.tokens()
            for ((fore, ground) in textPairs) {
                val ratio = contrast(t.getValue(fore), t.getValue(ground))
                assertTrue("${colors.mode} $fore on $ground is $ratio", ratio >= 4.5)
            }
            for ((fore, ground) in indicatorPairs) {
                val ratio = contrast(t.getValue(fore), t.getValue(ground))
                assertTrue("${colors.mode} $fore on $ground is $ratio", ratio >= 3.0)
            }
        }
    }

    @Test
    fun `text, text-2 and text-3 reach 4,5 to 1 on every ground a row or a panel can have`() {
        val grounds = listOf("canvas", "sidebar", "chrome", "surface", "raised", "hover", "selected")
        val failures = mutableListOf<String>()
        for (colors in listOf(MikeColors.Dark, MikeColors.Light)) {
            val t = colors.tokens()
            for (fore in listOf("text", "text-2", "text-3")) {
                for (ground in grounds) {
                    val ratio = contrast(t.getValue(fore), t.getValue(ground))
                    if (ratio < 4.5) failures += "${colors.mode} $fore on $ground is ${"%.2f".format(ratio)}"
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `no token is the same in both themes by accident`() {
        // The design keeps no token equal in both themes.
        val keptEqual = emptySet<String>()
        val dark = MikeColors.Dark.tokens()
        val light = MikeColors.Light.tokens()
        val equal = dark.keys.filter { dark[it] == light[it] }.toSet()
        assertEquals(keptEqual, equal)
    }

    @Test
    fun `the two sets know their mode`() {
        assertEquals(ThemeMode.DARK, MikeColors.Dark.mode)
        assertEquals(ThemeMode.LIGHT, MikeColors.Light.mode)
        assertEquals(MikeColors.Dark, MikeColors.of(ThemeMode.DARK))
        assertEquals(MikeColors.Light, MikeColors.of(ThemeMode.LIGHT))
    }

    private fun camel(name: String): String =
        name.split('-').mapIndexed { i, part -> if (i == 0) part else part.replaceFirstChar(Char::uppercaseChar) }.joinToString("")

    /** `#RRGGBB` or `#RRGGBB NN%`, the alpha rounded to the nearest of 256 steps. */
    private fun parse(value: String): Color {
        val parts = value.split(' ')
        val rgb = parts[0].removePrefix("#").toLong(16)
        val alpha = if (parts.size == 1) 255 else (parts[1].removeSuffix("%").toDouble() * 255 / 100).roundToInt()
        return Color((alpha.toLong() shl 24) or rgb)
    }

    private fun hex(color: Color): String = "#%08X".format(color.toArgb())

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (maxOf(la, lb) + 0.05) / (minOf(la, lb) + 0.05)
    }

    private fun luminance(color: Color): Double {
        fun channel(c: Float): Double = if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
        return 0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
    }
}
