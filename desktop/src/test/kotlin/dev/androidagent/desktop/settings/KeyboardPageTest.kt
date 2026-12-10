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


package dev.androidagent.desktop.settings

import androidx.compose.ui.input.key.Key
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.appTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardPageTest {
    @Test
    fun `a rebind changes the chord shown and the key map in the preferences`() = appTest(busy) {
        openSettings(SettingsTab.KEYBOARD)
        assertEquals("Ctrl F", textOf(SettingsTags.chord(Command.FIND)))
        click(SettingsTags.chord(Command.FIND))
        assertEquals(Command.FIND, ui.settingsModel().capturing)
        assertEquals(SettingsStringsEn.pressKeys, textOf(SettingsTags.chord(Command.FIND)))
        press(Key.F, ctrl = true, shift = true)
        assertNull(ui.settingsModel().capturing)
        assertEquals("Ctrl Shift F", textOf(SettingsTags.chord(Command.FIND)))
        assertEquals(Chord(Key.F, ctrl = true, shift = true), ui.keyMap.chord(Command.FIND))
        assertEquals("Ctrl+Shift+F", ui.toPrefs().keyBindings["FIND"])
        advance(600)
        assertEquals("Ctrl+Shift+F", (env.prefs as MemoryPrefsStore).prefs.keyBindings["FIND"])
    }

    @Test
    fun `a chord in use is refused and names the other command`() = appTest(busy) {
        openSettings(SettingsTab.KEYBOARD)
        click(SettingsTags.chord(Command.FIND))
        // A chord the shell itself runs reaches the page while it waits for a key (task W, B10).
        press(Key.K, ctrl = true)
        assertNull("the palette did not open", ui.surface)
        assertEquals(Command.FIND.default, ui.keyMap.chord(Command.FIND))
        assertEquals("Ctrl+K is used by Command palette.", textOf(SettingsTags.keyRefusal(Command.FIND)))
        assertEquals("Ctrl F", textOf(SettingsTags.chord(Command.FIND)))
    }

    @Test
    fun `Ctrl+comma opens the Settings page viewed last`() = appTest(busy) {
        openSettings(SettingsTab.KEYBOARD)
        ui.screen = dev.androidagent.desktop.app.Screen.Main
        advance(0)
        press(Key.Comma, ctrl = true)
        assertEquals(dev.androidagent.desktop.app.Screen.Settings(SettingsTab.KEYBOARD), ui.screen)
    }

    @Test
    fun `Reset all gives the defaults`() = appTest(busy, prefs = UiPrefs(keyBindings = mapOf("FIND" to "Ctrl+Shift+F", "PALETTE" to "Ctrl+Shift+K"))) {
        openSettings(SettingsTab.KEYBOARD)
        assertEquals("Ctrl Shift F", textOf(SettingsTags.chord(Command.FIND)))
        click(SettingsTags.resetKey(Command.PALETTE))
        assertEquals(Command.PALETTE.default, ui.keyMap.chord(Command.PALETTE))
        assertEquals(Chord(Key.F, ctrl = true, shift = true), ui.keyMap.chord(Command.FIND))
        click(SettingsTags.resetAllKeys)
        assertEquals(KeyMap.Default, ui.keyMap)
        assertEquals("Ctrl F", textOf(SettingsTags.chord(Command.FIND)))
        assertTrue(ui.toPrefs().keyBindings.isEmpty())
    }

    @Test
    fun `Esc while waiting for a key leaves the chord as it was`() = appTest(busy) {
        openSettings(SettingsTab.KEYBOARD)
        click(SettingsTags.chord(Command.FIND))
        press(Key.Escape)
        assertNull(ui.settingsModel().capturing)
        assertEquals(KeyMap.Default, ui.keyMap)
        assertEquals("Ctrl F", textOf(SettingsTags.chord(Command.FIND)))
        assertTrue("Settings stays open", ui.screen is Screen.Settings)
        assertFalse(exists(SettingsTags.keyRefusal(Command.FIND)))
    }
}
