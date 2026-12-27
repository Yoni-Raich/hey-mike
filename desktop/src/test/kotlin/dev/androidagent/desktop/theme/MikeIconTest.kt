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
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.testing.renderToPng
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MikeIconTest {
    private fun draw(mode: ThemeMode, onFill: Boolean, tint: (MikeColors) -> Color) = picture(
        renderToPng(96, 96) {
            MikeTheme(mode) {
                val colors = LocalMikeColors.current
                Box(Modifier.fillMaxSize().background(if (onFill) colors.primary else colors.canvas)) {
                    MikeIcon(MikeIcons.menu, contentDescription = null, tint = tint(colors), onFill = onFill, modifier = Modifier.size(96.dp))
                }
            }
        },
    )

    @Test
    fun `an ordinary icon has accent dots and a coloured one is all in its colour`() {
        for (mode in ThemeMode.entries) {
            val colors = MikeColors.of(mode)
            for (tint in listOf(colors.text, colors.text2)) {
                val icon = draw(mode, onFill = false) { tint }
                assertTrue("$mode ink", icon.count(tint.toArgb()) > 0)
                assertTrue("$mode accent", icon.count(colors.accent.toArgb()) > 0)
            }
            for (tint in listOf(colors.text3, colors.failed, colors.needs)) {
                val icon = draw(mode, onFill = false) { tint }
                assertTrue("$mode ink", icon.count(tint.toArgb()) > 0)
                assertEquals("$mode accent", 0, icon.count(colors.accent.toArgb()))
            }
        }
    }

    @Test
    fun `on the primary fill the dots are another shade that shows`() {
        for (mode in ThemeMode.entries) {
            val colors = MikeColors.of(mode)
            val icon = draw(mode, onFill = true) { it.onPrimary }
            assertTrue("$mode ink", icon.count(colors.onPrimary.toArgb()) > 0)
            assertTrue("$mode dots", icon.count(colors.accentOnPrimary.toArgb()) > 0)
            assertNotEquals(colors.primary, colors.accentOnPrimary)
        }
    }

    @Test
    fun `no Material icon is left in the desktop sources`() {
        val left = listOf("src/main", "src/test", "../desktop-app/src").flatMap { File(it).walkTopDown().filter { file -> file.extension == "kt" } }
            .filter { file -> file.name != "MikeIconTest.kt" && "androidx.compose.material.icons" in file.readText() }
        assertEquals(emptyList<File>(), left)
        assertTrue(File("src/main").isDirectory && File("../desktop-app/src").isDirectory)
    }
}
