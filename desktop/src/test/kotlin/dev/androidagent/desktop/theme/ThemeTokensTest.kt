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
import java.io.File
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** The phone and the desktop share one table of colours: docs/release-1.0/DESIGN.md. */
class ThemeTokensTest {
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { it.resolve("settings.gradle.kts").isFile }

    @Test fun theDarkColoursAreTheOnesOfThePhone() {
        val rows = root.resolve("docs/release-1.0/DESIGN.md").readText().substringAfter("### Colour").substringAfter("| --- |").substringAfter("\n")
            .lineSequence().map { it.trim() }.takeWhile { it.startsWith("|") }
            .map { row -> row.trim('|').split('|').map { it.trim() } }.toList()
        assertTrue(rows.size > 20)
        val dark = MikeColors.Dark.javaClass.methods.filter { it.parameterCount == 0 }.associateBy { it.name.removePrefix("get").substringBefore('-').lowercase() }
        rows.forEach { (name, value) ->
            val token = Color((dark.getValue(name.replace("-", "")).invoke(MikeColors.Dark) as Long).toULong())
            assertEquals(name, value, "%06X".format(token.toArgb() and 0xFFFFFF))
        }
    }

    @Test fun noScreenWritesItsOwnColourOrCorner() {
        val literal = Regex("""Color\(0x|rgb\(0x|RoundedCornerShape\(\s*(?:\w+ = )?[\d.]+""")
        val found = root.resolve("desktop/src/main/kotlin").walkTopDown().filter { it.extension == "kt" && it.parentFile.name != "theme" }
            .flatMap { file -> file.readLines().mapIndexedNotNull { n, line -> literal.find(line)?.let { "${file.name}:${n + 1} ${it.value}" } } }.toList()
        assertEquals(emptyList<String>(), found)
    }
}
