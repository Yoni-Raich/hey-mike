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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.testing.renderToPng
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MikeThemeTest {
    @Test
    fun `Hebrew sets a right-to-left layout`() {
        for (language in Language.entries) uiTest(400, 100) {
            var direction: LayoutDirection? = null
            setContent {
                MikeTheme(ThemeMode.DARK, language) {
                    direction = LocalLayoutDirection.current
                    Row(Modifier.fillMaxSize()) {
                        Box(Modifier.size(40.dp).testTag("first"))
                        Box(Modifier.size(40.dp).testTag("second"))
                    }
                }
            }

            val first = compose.onNodeWithTag("first").getBoundsInRoot()
            val second = compose.onNodeWithTag("second").getBoundsInRoot()
            if (language.rtl) {
                assertEquals(LayoutDirection.Rtl, direction)
                assertEquals(400f, first.right.value, 0.5f)
                assertTrue("first should be right of second", first.left > second.left)
            } else {
                assertEquals(LayoutDirection.Ltr, direction)
                assertEquals(0f, first.left.value, 0.5f)
                assertTrue("first should be left of second", first.left < second.left)
            }
        }
    }

    @Test
    fun `scale 2 doubles a 100 dp box in the picture`() {
        for ((scale, side) in listOf(1f to 100, 2f to 200, 0.8f to 80)) {
            val png = renderToPng(300, 300) {
                MikeTheme(ThemeMode.LIGHT, Language.ENGLISH, scale = scale) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        Box(Modifier.size(100.dp).background(Color.Red))
                    }
                }
            }
            val red = picture(png).inkBounds(Color.White.toArgb())!!
            assertEquals("scale $scale", side, red.width)
            assertEquals("scale $scale", side, red.height)
        }
    }

    @Test
    fun `scale keeps to 0,8 to 2`() {
        for ((asked, used) in listOf(0.5f to 0.8f, 3f to 2f, 1.25f to 1.25f)) {
            var density = 0f
            uiTest(10, 10, density = 1.5f) {
                setContent {
                    MikeTheme(ThemeMode.DARK, Language.ENGLISH, scale = asked) { density = LocalDensity.current.density }
                }
            }
            assertEquals(1.5f * used, density, 0.001f)
        }
    }

    @Test
    fun `a Material surface inside the theme has the design's ground colour`() {
        for (mode in ThemeMode.entries) {
            val colors = MikeColors.of(mode)
            val surface = picture(
                renderToPng(40, 40) { MikeTheme(mode, Language.ENGLISH) { Surface(Modifier.fillMaxSize()) {} } },
            )
            assertEquals("$mode surface", colors.surface.toArgb(), surface[20, 20])
            val background = picture(
                renderToPng(40, 40) {
                    MikeTheme(mode, Language.ENGLISH) {
                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background))
                    }
                },
            )
            assertEquals("$mode background", colors.canvas.toArgb(), background[20, 20])
        }
    }

    @Test
    fun `the theme provides the tokens, the strings and reduced motion`() {
        for (mode in ThemeMode.entries) for (language in Language.entries) for (reduced in listOf(false, true)) {
            uiTest(10, 10) {
                setContent {
                    MikeTheme(mode, language, reducedMotion = reduced) {
                        assertEquals(MikeColors.of(mode), LocalMikeColors.current)
                        assertEquals(language, LocalStrings.current.language)
                        assertEquals(reduced, LocalReducedMotion.current)
                        assertEquals(MikeColors.of(mode).text, MaterialTheme.colorScheme.onBackground)
                    }
                }
            }
        }
    }

    @Test
    fun `a stray Material text takes Heebo and the theme's text colour`() {
        val inTheme = picture(
            renderToPng(200, 40) { MikeTheme(ThemeMode.DARK, Language.ENGLISH) { Surface(Modifier.fillMaxSize()) { Text("Mike") } } },
        )
        assertTrue(inTheme.count(MikeColors.Dark.text.toArgb()) > 0)
    }

    @Test
    fun `a mirrored icon flips in a right-to-left layout and a fixed one does not`() {
        fun draw(icon: ImageVector, direction: LayoutDirection) = picture(
            renderToPng(24, 24) {
                MikeTheme(ThemeMode.LIGHT, Language.ENGLISH) {
                    CompositionLocalProvider(LocalLayoutDirection provides direction) {
                        Box(Modifier.fillMaxSize().background(Color.White)) {
                            Icon(icon, contentDescription = null, tint = Color.Black, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            },
        )
        fun mirror(p: dev.androidagent.desktop.testing.Picture) = IntArray(p.argb.size) { i -> p[p.width - 1 - i % p.width, i / p.width] }

        for (icon in MikeIcons.all.values) {
            val ltr = draw(icon, LayoutDirection.Ltr)
            val rtl = draw(icon, LayoutDirection.Rtl)
            if (icon in MikeIcons.mirrored) {
                assertTrue("${icon.name} does not flip", mirror(ltr).contentEquals(rtl.argb))
            } else {
                assertTrue("${icon.name} flips", ltr.argb.contentEquals(rtl.argb))
            }
        }
    }

    @Test
    fun `the directional icons are the mirrored ones`() {
        val mirrored = MikeIcons.all.filterValues { it in MikeIcons.mirrored }.keys
        // DESIGN §5.10: back, forward, chevrons, send to the side, queue list-plus mirror; Stop
        // square, bolt, send arrow, clock and check do not.
        assertEquals(setOf("back", "forward", "chevronStart", "chevronEnd", "sideArea", "queue"), mirrored)
        for (fixed in listOf("stop", "steer", "send", "clock", "check")) assertTrue(fixed, fixed in MikeIcons.all)
        assertFalse(MikeIcons.all.values.any { it.autoMirror && it !in MikeIcons.mirrored })
    }
}
