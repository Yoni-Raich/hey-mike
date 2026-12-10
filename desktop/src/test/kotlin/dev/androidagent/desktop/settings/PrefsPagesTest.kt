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

import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.env.ShowWork
import dev.androidagent.desktop.env.ThemeChoice
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.testing.bringIntoView
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.SetDefaultPermission
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefsPagesTest {
    private fun dev.androidagent.desktop.testing.AppTest.selected(tag: String): Boolean =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrElse(SemanticsProperties.Selected) { false }

    private fun dev.androidagent.desktop.testing.AppTest.pick(select: String, menu: String, index: Int) {
        click(select)
        click(ComponentTags.menuItem(index, menu))
        settle()
    }

    @Test
    fun `each control of General and Chats writes its preference and the store is saved`() = appTest(busy) {
        openSettings(SettingsTab.GENERAL)
        pick(SettingsTags.textSize, SettingsTags.textSizeMenu, TEXT_SIZES.indexOf(120))
        assertEquals(1.2f, ui.prefs.zoom, 0.001f)
        click(ComponentTags.segment(1, SettingsTags.theme))
        assertEquals(ThemeChoice.DARK, ui.prefs.theme)
        click(ComponentTags.segment(3, SettingsTags.messageSize))
        assertEquals(17, ui.prefs.messageTextSize)
        click(ComponentTags.segment(1, SettingsTags.closeButton))
        assertFalse(ui.prefs.closeToTray)
        click(SettingsTags.startWithWindows)
        assertTrue(ui.prefs.startWithWindows)
        click(SettingsTags.notifyNeedsYou)
        click(SettingsTags.notifyFinished)
        click(SettingsTags.notifyFailed)
        assertEquals(dev.androidagent.desktop.env.NotificationPrefs(needsYou = false, finished = false, failed = false), ui.prefs.notifications)
        pick(SettingsTags.language, SettingsTags.languageMenu, 1)
        assertEquals(Language.ENGLISH, ui.prefs.language)

        click(SettingsTags.navItem(SettingsTab.CHATS))
        click(ComponentTags.segment(1, SettingsTags.enterDoes))
        assertFalse(ui.prefs.enterSteers)
        click(ComponentTags.segment(1, SettingsTags.sendWith))
        assertTrue(ui.prefs.sendWithCtrlEnter)
        click(ComponentTags.segment(2, SettingsTags.showWork))
        assertEquals(ShowWork.ANSWERS_ONLY, ui.prefs.showWork)

        advance(600)
        val saved = (env.prefs as MemoryPrefsStore).prefs
        assertEquals(ui.toPrefs(), saved)
        assertEquals(1.2f, saved.zoom, 0.001f)
        assertEquals(ShowWork.ANSWERS_ONLY, saved.showWork)
    }

    @Test
    fun `language and theme change the open page at once`() = appTest(busy) {
        openSettings(SettingsTab.GENERAL)
        fun corner(): Int {
            val image = compose.onRoot().captureToImage().toAwtImage()
            return image.getRGB(image.width - 4, image.height - 4) and 0xFFFFFF
        }
        assertEquals("dark canvas", 0x000000, corner())
        click(ComponentTags.segment(2, SettingsTags.theme))
        assertEquals("light canvas", 0xFFFFFF, corner())

        pick(SettingsTags.language, SettingsTags.languageMenu, 2)
        assertEquals(Language.HEBREW, ui.prefs.language)
        assertTrue(compose.onAllNodesWithText(SettingsStringsHe.general).fetchSemanticsNodes().isNotEmpty())
        val nav = compose.onNodeWithTag(SettingsTags.nav).fetchSemanticsNode().boundsInRoot
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("the page list moved to the right: $nav", nav.left > root.width / 2)
    }

    @Test
    fun `text size 200 percent relays out the page without cutting a control off`() =
        appTest(busy, prefs = UiPrefs(zoom = 2f)) {
            openSettings(SettingsTab.GENERAL)
            val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
            for (tab in SettingsTab.entries) {
                click(SettingsTags.navItem(tab))
                val controls = SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and hasAnyAncestor(hasTestTag(SettingsTags.page(tab)))
                val count = compose.onAllNodes(controls).fetchSemanticsNodes().size
                assertTrue("$tab has controls", count > 0 || tab == SettingsTab.PRIVACY)
                for (i in 0 until count) {
                    val control = compose.onAllNodes(controls)[i]
                    bringIntoView(control)
                    control.assertIsDisplayed()
                    val bounds = control.fetchSemanticsNode().boundsInRoot
                    assertTrue("$tab control $i is inside the window: $bounds", bounds.left >= -1f && bounds.right <= root.right + 1f)
                }
            }
        }

    @Test
    fun `default permission sends SetDefaultPermission and shows the node's value, not the clicked one, until the state arrives`() =
        appTest({ SampleNodes.busy().apply { onIntent { if (it is SetDefaultPermission) IntentResult.Accepted(it.id) else null } } }) {
            openSettings(SettingsTab.CHATS)
            assertTrue(selected(ComponentTags.segment(0, SettingsTags.defaultPermission)))
            click(ComponentTags.segment(1, SettingsTags.defaultPermission))
            assertEquals(PermissionLevel.FULL, lastSent<SetDefaultPermission>().level)
            assertTrue("still the node's value", selected(ComponentTags.segment(0, SettingsTags.defaultPermission)))
            assertFalse(selected(ComponentTags.segment(1, SettingsTags.defaultPermission)))
            node.setState { it.copy(settings = it.settings.copy(defaultPermission = PermissionLevel.FULL)) }
            advance(0)
            advance(0)
            assertTrue(selected(ComponentTags.segment(1, SettingsTags.defaultPermission)))
        }
}
