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

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.gallery.cases.ThemeCases
import dev.androidagent.desktop.testing.picture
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
        val expected = factIds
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
    fun `no group is without cases`() {
        // Phase C: every screen task is merged, so no owner waits and no cases object is empty.
        assertEquals("owners still pending", emptySet<String>(), Inventory.pending)
        val empty = Gallery.groups.filter { it.all.isEmpty() }.map { it.javaClass.simpleName }
        assertEquals("cases objects with no case", emptyList<String>(), empty)
        val owners = Inventory.owner.values.toSet()
        val withCases = Gallery.all.map { it.group }.toSet()
        assertEquals("owners with no case", emptyList<String>(), (owners - withCases).sorted())
    }

    @Test
    fun `every one of the 179 ids is shown by a case or named in leftOut`() {
        val shown = Gallery.all.flatMap { it.states }.toSet()
        val missing = factIds.filterNot { it in shown || it in Inventory.leftOut }.sorted()
        assertEquals("ids neither shown by a case nor left out", emptyList<String>(), missing)
        val leftButShown = Inventory.leftOut.keys.filter { it in shown }.sorted()
        assertEquals("ids left out that a case still names", emptyList<String>(), leftButShown)
    }

    @Test
    fun `every case belongs to an owner of the inventory, theme or markdown`() {
        // A mistyped group (chip/ for chips/) would otherwise leave its owner with no case.
        val groups = Inventory.owner.values.toSet() + Inventory.groupsWithoutIds
        val stray = Gallery.all.filterNot { it.group in groups }.map { it.id }
        assertEquals("cases of no known group", emptyList<String>(), stray)
    }

    @Test
    fun `an owner has cases exactly when it is out of pending`() {
        val owners = Inventory.owner.values.toSet()
        assertEquals("pending names that are not owners", emptySet<String>(), Inventory.pending - owners)
        val withCases = Gallery.all.map { it.group }.toSet()
        val pendingWithCases = Inventory.pending.filter { it in withCases }
        assertEquals("groups with cases still in Inventory.pending: delete their line there", emptyList<String>(), pendingWithCases)
        val doneWithout = (owners - Inventory.pending).filterNot { it in withCases }.sorted()
        assertEquals("owners out of Inventory.pending with no case in Gallery.all", emptyList<String>(), doneWithout)
    }

    @Test
    fun `every cases object of the gallery is in Gallery groups`() {
        val root = File(ThemeCases::class.java.protectionDomain.codeSource.location.toURI())
        val dir = File(root, ThemeCases::class.java.packageName.replace('.', '/'))
        assertTrue("the compiled cases are not in a folder: $dir", dir.isDirectory)
        val names = dir.listFiles().orEmpty().map { it.name }
            .filter { it.endsWith("Cases.class") && '$' !in it }.map { it.removeSuffix(".class") }.sorted()
        assertTrue("the scan found no cases object, not even ThemeCases: $names", "ThemeCases" in names)
        val problems = names.mapNotNull { name ->
            val type = Class.forName("${ThemeCases::class.java.packageName}.$name")
            val instance = runCatching { type.getField("INSTANCE").get(null) }.getOrNull()
                ?: return@mapNotNull "$name is not an object"
            val cases = runCatching { type.getMethod("getAll").invoke(instance) as List<*> }.getOrNull()
                ?: return@mapNotNull "$name has no `val all: List<ScreenCase>`"
            if (Gallery.groups.none { it === instance }) "$name is not in Gallery.groups: add its line to Gallery.kt" else null
        }
        assertEquals(emptyList<String>(), problems)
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
    fun `every case renders in dark wide and in light narrow`() {
        val failures = mutableListOf<String>()
        for (case in Gallery.all) {
            for (shot in listOf(case.shot(ThemeMode.DARK, wide = true), case.shot(ThemeMode.LIGHT, wide = false))) {
                val image = try {
                    picture(renderShot(case, shot))
                } catch (e: Throwable) {
                    failures += "${case.id} ${shot.file}: ${e.javaClass.simpleName}: ${e.message}"
                    continue
                }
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
            val shot = case.shot(ThemeMode.LIGHT, wide = true)
            assertArrayEquals(case.id, renderShot(case, shot), renderShot(case, shot))
        }
    }

    private companion object {
        /** Facts section 1, row by row: the prefix and the last number of each table. */
        val factIds: Set<String> = listOf(
            "W" to 11, "L" to 37, "P" to 32, "K" to 24, "C" to 20, "M" to 7, "S" to 3, "N" to 4,
            "F" to 10, "G" to 12, "Q" to 3, "X" to 6, "O" to 5, "T" to 4, "R" to 1,
        ).flatMap { (prefix, last) -> (1..last).map { "%s%02d".format(prefix, it) } }.toSet()
    }

    @Test
    fun `two extra sizes of the same pixel size are refused`() {
        val error = runCatching {
            ScreenCase("test/twice", emptyList(), listOf("x"), extraSizes = listOf(DpSize(800.dp, 600.dp), DpSize(800.dp, 600.dp))) {}
        }.exceptionOrNull()
        assertTrue("no error", error is IllegalArgumentException)
        assertTrue(error!!.message, "test/twice" in error.message!! && "800x600" in error.message!!)
    }

    @Test
    fun `a render of some groups keeps the other groups on disk`() {
        val out = Files.createTempDirectory("screens").toFile()
        try {
            val stray = File(out, "other/old-case").apply { mkdirs() }
            File(stray, "dark-wide.png").writeBytes(byteArrayOf(1))
            File(out, "theme/gone/dark-wide.png").apply { parentFile.mkdirs() }.writeBytes(byteArrayOf(1))
            val result = renderAll(listOf(ThemeCases.all.first()), out, whole = false)
            assertEquals(4, result.pictures)
            assertEquals(
                setOf("dark-wide.png", "dark-narrow.png", "light-wide.png", "light-narrow.png"),
                File(out, "theme/colours").listFiles()!!.map { it.name }.toSet(),
            )
            assertTrue("the other group was removed", File(stray, "dark-wide.png").isFile)
            assertTrue("the rendered group was not emptied first", !File(out, "theme/gone").exists())
            val top = File(out, "index.html").readText()
            assertTrue(top, "other" in top && "theme/index.html" in top)

            renderAll(listOf(ThemeCases.all.first()), out, whole = true)
            assertTrue("a whole render keeps an old group", !File(out, "other").exists())
        } finally {
            out.deleteRecursively()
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
            // Each case has two themes and two widths.
            assertEquals(4, result.pictures)
            assertEquals(result.failures.joinToString("\n"), 8, result.failures.size)
            assertTrue(result.failures.all { it.startsWith("test/throws ") || it.startsWith("test/empty ") })
            assertEquals(4, result.failures.count { it.startsWith("test/throws ") && "boom" in it })
            assertEquals(4, result.failures.count { it.startsWith("test/empty ") && "draws nothing" in it })
            assertTrue(File(out, "manifest.json").isFile)
        } finally {
            out.deleteRecursively()
        }
    }
}
