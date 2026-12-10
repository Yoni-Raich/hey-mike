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

package dev.androidagent.desktop.overlays

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.LatinNames
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyMapSheetTest {
    private val busy = { _: CoroutineScope -> SampleNodes.busy() }

    @Test
    fun `it lists every command once`() = appTest(busy) {
        val listed = keyRows.flatMap { it.commands }
        assertEquals(listed.size, listed.toSet().size)
        assertEquals(Command.entries.toSet(), listed.toSet())
        keys(Key.F1)
        assertEquals(Surface.KeyMapSheet, ui.surface)
        assertTrue(node(OverlaysTags.keyMapFilter).isFocused())
        for (row in keyRows) assertTrue(row.commands.first().name, has(OverlaysTags.keyMapRow(row.commands.first().name)))
        for (group in KeyGroup.entries) assertTrue(has(OverlaysTags.keyMapGroup(group.key)))
        assertTrue(node(OverlaysTags.keyMapRow(Command.OPEN_CHAT_1.name)).texts().contains("Ctrl 1…9"))
        assertTrue(node(OverlaysTags.keyMapRow(Command.STOP_BY_ESCAPE.name)).texts().contains("Esc Esc"))
    }

    @Test
    fun `a rebound chord shows as rebound`() = appTest(busy) {
        ui.keyMap = ui.keyMap.rebind(Command.SETTINGS, Chord(Key.F9))
        ui.open(Surface.KeyMapSheet)
        advance(0)
        val settings = node(OverlaysTags.keyMapRow(Command.SETTINGS.name)).texts()
        assertTrue(settings, settings.contains("F9"))
        assertTrue(settings, settings.contains("Changed"))
        val palette = node(OverlaysTags.keyMapRow(Command.PALETTE.name)).texts()
        assertTrue(palette.contains("Ctrl K"))
        assertFalse(palette, palette.contains("Changed"))
        assertTrue(KeyMap.Default.let { keyRows.none { row -> row.rebound(it) } })
    }

    @Test
    fun `the filter matches the command's name in the UI language`() = appTest(busy, language = Language.HEBREW) {
        ui.open(Surface.KeyMapSheet)
        advance(0)
        node(OverlaysTags.keyMapFilter).performTextInput("הגדרות")
        advance(0)
        assertTrue(has(OverlaysTags.keyMapRow(Command.SETTINGS.name)))
        assertFalse(has(OverlaysTags.keyMapRow(Command.PALETTE.name)))
        assertEquals(keyRowsMatching("Settings", OverlaysStringsHe, ui.keyMap), emptyList<KeyRow>())
        assertTrue(keyRowsMatching("Settings", OverlaysStringsEn, ui.keyMap).any { Command.SETTINGS in it.commands })
        // Keys are found by what they show too.
        assertTrue(keyRowsMatching("F1", OverlaysStringsHe, ui.keyMap).any { Command.KEY_MAP in it.commands })
        keyMapView(ui).filter = androidx.compose.ui.text.input.TextFieldValue("zzz")
        advance(0)
        assertTrue(has(OverlaysTags.keyMapEmpty))
    }

    @Test
    fun `the link opens Settings on the Keyboard page, and Esc closes with the focus back`() = appTest(busy) {
        keys(Key.Slash, ctrl = true)
        assertEquals(Surface.KeyMapSheet, ui.surface)
        node(OverlaysTags.keyMapFilter).performTextInput("zoom")
        advance(0)
        keys(Key.Escape)
        assertNull(ui.surface)
        gone()
        assertEquals("the filter is empty next time", "", keyMapView(ui).filter.text)
        ui.open(Surface.KeyMapSheet)
        advance(0)
        node(OverlaysTags.keyMapSettings).performClick()
        advance(0)
        assertNull(ui.surface)
        assertEquals(Screen.Settings(SettingsSection.KEYBOARD), ui.screen)
    }

    @Test
    fun `every command has a name in both languages`() {
        val latin = Regex(LatinNames.all.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) })
        for (command in Command.entries) {
            val en = OverlaysStringsEn.commandName(command)
            val he = OverlaysStringsHe.commandName(command)
            assertTrue(command.name, en.isNotBlank() && he.isNotBlank())
            assertNotEquals(command.name, en, he)
            assertTrue("$command: '$he'", latin.replace(he, "").none { it in 'A'..'Z' || it in 'a'..'z' })
        }
    }
}
