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

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import dev.androidagent.desktop.testing.pixels
import dev.androidagent.desktop.testing.renderToPng
import dev.androidagent.desktop.text.Language
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class FontsTest {
    @Test
    fun `every font file loads from the classpath`() {
        val families = MikeFonts.files.map { path ->
            val bytes = javaClass.classLoader.getResourceAsStream(path)?.use { it.readAllBytes() }
            assertNotNull("missing $path", bytes)
            val typeface = FontMgr.default.makeFromData(Data.makeFromBytes(bytes!!))
            assertNotNull("not a font: $path", typeface)
            "${typeface!!.familyName} ${typeface.fontStyle.weight}"
        }
        assertEquals(
            listOf("Heebo 400", "Heebo 500", "Heebo 600", "JetBrains Mono NL 400", "JetBrains Mono NL 500"),
            families,
        )
        for (name in listOf("OFL-Heebo.txt", "OFL-JetBrainsMono.txt", "SOURCES.txt")) {
            assertNotNull("missing $name", javaClass.classLoader.getResource("fonts/$name"))
        }
    }

    @Test
    fun `Hebrew and Latin letters come from Heebo`() {
        for (text in listOf("שלום", "Mike", "שלום Mike")) {
            val heebo = picture(text, TextStyle(fontFamily = MikeFonts.heebo, fontSize = 40.sp))
            val platform = picture(text, TextStyle(fontFamily = FontFamily.Default, fontSize = 40.sp))
            assertFalse("'$text' looks the same in Heebo and the platform font", heebo.contentEquals(platform))
        }
    }

    @Test
    fun `weights 400 and 600 differ`() {
        val pictures = listOf(FontWeight.W400, FontWeight.W500, FontWeight.W600).map { weight ->
            picture("Mike שלום", TextStyle(fontFamily = MikeFonts.heebo, fontWeight = weight, fontSize = 40.sp))
        }
        assertFalse("400 and 600 draw the same", pictures[0].contentEquals(pictures[2]))
        assertFalse("400 and 500 draw the same", pictures[0].contentEquals(pictures[1]))
        assertFalse("500 and 600 draw the same", pictures[1].contentEquals(pictures[2]))
        val monoRegular = picture("val x = 1", TextStyle(fontFamily = MikeFonts.mono, fontWeight = FontWeight.W400, fontSize = 40.sp))
        val monoMedium = picture("val x = 1", TextStyle(fontFamily = MikeFonts.mono, fontWeight = FontWeight.W500, fontSize = 40.sp))
        assertFalse("mono 400 and 500 draw the same", monoRegular.contentEquals(monoMedium))
    }

    @Test
    fun `the mono family has equal advance for i and W`() {
        val measurer = TextMeasurer(createFontFamilyResolver(), Density(1f), LayoutDirection.Ltr)
        fun width(text: String, family: FontFamily) =
            measurer.measure(text, TextStyle(fontFamily = family, fontSize = 13.sp)).size.width

        assertEquals(width("iiiiiiiiii", MikeFonts.mono), width("WWWWWWWWWW", MikeFonts.mono))
        assertNotEquals(width("iiiiiiiiii", MikeFonts.heebo), width("WWWWWWWWWW", MikeFonts.heebo))
    }

    @Test
    fun `the type scale is the design's`() {
        // DESIGN §10.2: size / line height / weight; every style takes its direction from its text.
        val table = listOf(
            Triple(MikeType.display, "28/36/600", MikeFonts.heebo),
            Triple(MikeType.titleLg, "20/28/600", MikeFonts.heebo),
            Triple(MikeType.title, "16/24/600", MikeFonts.heebo),
            Triple(MikeType.bodyLg, "15/24/400", MikeFonts.heebo),
            Triple(MikeType.body, "14/20/400", MikeFonts.heebo),
            Triple(MikeType.listTitle, "14/20/500", MikeFonts.heebo),
            Triple(MikeType.label, "13/18/500", MikeFonts.heebo),
            Triple(MikeType.caption, "12/16/400", MikeFonts.heebo),
            Triple(MikeType.overline, "11/16/600", MikeFonts.heebo),
            Triple(MikeType.code, "13/20/400", MikeFonts.mono),
            Triple(MikeType.codeSm, "12/18/400", MikeFonts.mono),
        )
        for ((style, expected, family) in table) {
            assertEquals(expected, "${style.fontSize.value.toInt()}/${style.lineHeight.value.toInt()}/${style.fontWeight!!.weight}")
            assertEquals(expected, family, style.fontFamily)
            assertEquals(expected, TextDirection.Content, style.textDirection)
        }
        assertEquals(0.04f, MikeType.overline.letterSpacing.value, 0.0001f)
        assertEquals("NEEDS YOU", MikeType.overlineText("Needs you", Language.ENGLISH))
        assertEquals("צריך אותך", MikeType.overlineText("צריך אותך", Language.HEBREW))
    }

    private fun picture(text: String, style: TextStyle): IntArray = pixels(
        renderToPng(320, 80) {
            Box(Modifier.fillMaxSize().background(Color.White)) {
                BasicText(text, style = style.copy(color = Color.Black))
            }
        },
    )
}
