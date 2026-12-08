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

package dev.androidagent.desktop.gallery

import dev.androidagent.desktop.gallery.cases.ThemeCases
import dev.androidagent.desktop.testing.picture
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.ThemeMode
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryTest {
    @Test
    fun `case ids are unique and well formed`() {
        val ids = Gallery.all.map { it.id }
        assertTrue("the gallery has no case", ids.isNotEmpty())
        assertEquals("ids used twice", emptyList<String>(), ids.groupBy { it }.filterValues { it.size > 1 }.keys.toList())
        val form = Regex("^[a-z]+/[a-z0-9-]+$")
        assertEquals("ids not of the form <group>/<kebab-name>", emptyList<String>(), ids.filterNot { form.matches(it) })
    }

    @Test
    fun `every case names at least one thing to look at`() {
        val bad = Gallery.all.filter { case -> case.look.isEmpty() || case.look.any { it.isBlank() } }.map { it.id }
        assertEquals("cases with no look line, or a blank one", emptyList<String>(), bad)
    }

    @Test
    fun `every state id a case names exists in the inventory`() {
        // The theme cases name no state: they show the tokens, not a screen of the design.
        val known = Inventory.owner.keys + Inventory.leftOut.keys
        val unknown = Gallery.all.flatMap { case -> case.states.filterNot { it in known }.map { "${case.id}: $it" } }
        assertEquals(emptyList<String>(), unknown)
    }

    @Test
    fun `the inventory has 179 ids, each with an owner or a reason for being left out, never both`() {
        // Facts section 1, row by row: the prefix and the last number of each table.
        val expected = listOf(
            "W" to 11, "L" to 37, "P" to 32, "K" to 24, "C" to 20, "M" to 7, "S" to 3, "N" to 4,
            "F" to 10, "G" to 12, "Q" to 3, "X" to 6, "O" to 5, "T" to 4, "R" to 1,
        ).flatMap { (prefix, last) -> (1..last).map { "%s%02d".format(prefix, it) } }.toSet()
        assertEquals(179, expected.size)

        val owned = Inventory.owner.keys
        val left = Inventory.leftOut.keys
        assertEquals("ids both owned and left out", emptySet<String>(), owned intersect left)
        assertEquals("ids in neither, or not in the facts", expected, owned + left)
        assertEquals(179, Inventory.owner.size + Inventory.leftOut.size)
        assertTrue("a left-out id with no reason", Inventory.leftOut.values.none { it.isBlank() })
        assertTrue("an owner that is not a group name", Inventory.owner.values.all { Regex("^[a-z]+$").matches(it) })
    }

    @Test
    fun `a group that has cases covers every id it owns`() {
        val byGroup = Gallery.all.groupBy { it.group }
        val missing = byGroup.flatMap { (group, cases) ->
            val shown = cases.flatMap { it.states }.toSet()
            Inventory.owner.filterValues { it == group }.keys.filterNot { it in shown }.map { "$group: $it" }
        }
        assertEquals("owned ids no case of their group shows", emptyList<String>(), missing.sorted())
    }

    @Test
    fun `every case renders in dark English wide and in light Hebrew narrow`() {
        val failures = mutableListOf<String>()
        for (case in Gallery.all) {
            for (shot in listOf(case.shot(ThemeMode.DARK, Language.ENGLISH, wide = true), case.shot(ThemeMode.LIGHT, Language.HEBREW, wide = false))) {
                val image = picture(renderShot(case, shot))
                if (image.width != shot.widthPx || image.height != shot.heightPx) {
                    failures += "${case.id} ${shot.file}: ${image.width}x${image.height}, asked ${shot.widthPx}x${shot.heightPx}"
                }
                val colours = image.argb.toSet().size
                if (colours <= 2) failures += "${case.id} ${shot.file}: only $colours colours"
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `two renders of one case are equal`() {
        for (case in ThemeCases.all) {
            val shot = case.shot(ThemeMode.LIGHT, Language.HEBREW, wide = true)
            assertArrayEquals(case.id, renderShot(case, shot), renderShot(case, shot))
        }
    }

    @Test
    fun `a case that throws or draws nothing is reported by its id`() {
        val throwing = ScreenCase("test/throws", emptyList(), listOf("nothing")) { error("boom") }
        val empty = ScreenCase("test/empty", emptyList(), listOf("nothing")) {}
        val good = ThemeCases.all.first()
        val out = Files.createTempDirectory("screens").toFile()
        try {
            val result = renderAll(listOf(good, throwing, empty), out)
            assertEquals(8, result.pictures)
            assertEquals(result.failures.joinToString("\n"), 16, result.failures.size)
            assertTrue(result.failures.all { it.startsWith("test/throws ") || it.startsWith("test/empty ") })
            assertEquals(8, result.failures.count { it.startsWith("test/throws ") && "boom" in it })
            assertEquals(8, result.failures.count { it.startsWith("test/empty ") && "draws nothing" in it })
            assertTrue(File(out, "manifest.json").isFile)
        } finally {
            out.deleteRecursively()
        }
    }
}
