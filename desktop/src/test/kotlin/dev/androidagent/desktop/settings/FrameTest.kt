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

import dev.androidagent.desktop.composer.ComposerTags
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.components.isFocused
import dev.androidagent.desktop.env.ThemeChoice
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.UiRequest
import dev.androidagent.node.testkit.SampleIds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameTest {
    @Test
    fun `C4 in a narrow window the chosen page is scrolled into the strip, in both languages`() {
        for (language in dev.androidagent.desktop.text.Language.entries) {
            appTest(busy, language = language, widthPx = 640) {
                openSettings(SettingsTab.ABOUT)
                val strip = compose.onNodeWithTag(SettingsTags.nav).fetchSemanticsNode().boundsInRoot
                val chosen = compose.onNodeWithTag(SettingsTags.navItem(SettingsTab.ABOUT)).fetchSemanticsNode().boundsInRoot
                assertTrue("$language: About ($chosen) shows whole in the strip ($strip)", chosen.left >= strip.left && chosen.right <= strip.right)
            }
        }
    }

    @Test
    fun `each tab shows its page and the choice survives leaving and coming back`() = appTest(busy) {
        openSettings(SettingsTab.GENERAL)
        for (tab in SettingsTab.entries) {
            click(SettingsTags.navItem(tab))
            assertEquals(Screen.Settings(tab), ui.screen)
            compose.onNodeWithTag(SettingsTags.page(tab)).assertIsDisplayed()
            for (other in SettingsTab.entries - tab) assertFalse("$other is not drawn on $tab", exists(SettingsTags.page(other)))
        }
        // A choice made on a page is there after another page, and after leaving Settings.
        click(SettingsTags.navItem(SettingsTab.GENERAL))
        click(ComponentTags.segment(2, SettingsTags.theme))
        click(SettingsTags.navItem(SettingsTab.KEYBOARD))
        click(SettingsTags.navItem(SettingsTab.GENERAL))
        assertEquals(ThemeChoice.LIGHT, ui.prefs.theme)
        assertTrue(compose.onNodeWithTag(ComponentTags.segment(2, SettingsTags.theme)).fetchSemanticsNode().config.contains(androidx.compose.ui.semantics.SemanticsProperties.Selected))
        click(SettingsTags.navItem(SettingsTab.KEYBOARD))
        press(Key.Escape)
        assertEquals(Screen.Main, ui.screen)
        // The page last seen is kept, and the shell's Ctrl+, opens it (task W, B10).
        assertEquals(SettingsTab.KEYBOARD, ui.settingsModel().lastPage)
        press(Key.Comma, ctrl = true)
        assertEquals(Screen.Settings(SettingsSection.KEYBOARD), ui.screen)
        compose.onNodeWithTag(SettingsTags.page(SettingsTab.KEYBOARD)).assertIsDisplayed()
        assertEquals(ThemeChoice.LIGHT, ui.prefs.theme)
    }

    @Test
    fun `OpenSettings from the node lands on the mapped page`() = appTest(busy) {
        val mapped = listOf(
            "general" to SettingsTab.GENERAL,
            "engines" to SettingsTab.ENGINES,
            "accounts" to SettingsTab.ENGINES,
            "memory" to SettingsTab.MEMORY,
            "devices" to SettingsTab.DEVICES,
            "about" to SettingsTab.ABOUT,
            "advanced" to SettingsTab.GENERAL,
            "nonsense" to SettingsTab.GENERAL,
        )
        mapped.forEachIndexed { i, (page, tab) ->
            ui.screen = Screen.Main
            advance(0)
            node.request(UiRequest.OpenSettings("open-$i", page))
            advance(0)
            advance(0)
            advance(0)
            assertEquals(page, Screen.Settings(tab), ui.screen)
            compose.onNodeWithTag(SettingsTags.page(tab)).assertIsDisplayed()
            assertTrue(page, compose.onNodeWithTag(SettingsTags.navItem(tab)).fetchSemanticsNode().config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Selected) { false })
        }
    }

    @Test
    fun `Esc returns to the main screen with the focus where it was`() = appTest(busy) {
        ui.openChat(SampleIds.DONE)
        ui.openChat(SampleIds.IDLE, newPane = true)
        advance(0)
        advance(0)
        // Opening a chat puts the focus in its composer (focus rule 2; task W).
        assertTrue(compose.onNodeWithTag(ComposerTags.field(1)).isFocused())
        press(Key.Comma, ctrl = true)
        compose.onNodeWithTag(SettingsTags.settingsScreen).assertIsDisplayed()
        press(Key.Escape)
        assertEquals(Screen.Main, ui.screen)
        advance(0)
        assertTrue("the second pane has the focus again", compose.onNodeWithTag(ComposerTags.field(1)).isFocused())

        // The back arrow does the same.
        press(Key.Comma, ctrl = true)
        click(SettingsTags.back)
        assertEquals(Screen.Main, ui.screen)
        advance(0)
        assertTrue(compose.onNodeWithTag(ComposerTags.field(1)).isFocused())
    }
}
