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

package dev.androidagent.desktop.product

import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.settings.SettingsStringsEn
import dev.androidagent.desktop.settings.SettingsStringsHe
import dev.androidagent.desktop.settings.SettingsTags
import dev.androidagent.desktop.settings.settingsPages
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.RecordingAppControl
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.node.WithdrawConsent
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Settings → Advanced (plan 2E, task E9): logs, the diagnostics file, first run again. */
class AdvancedPageTest {
    private val busy: (CoroutineScope) -> dev.androidagent.node.testkit.ScriptedNode = { SampleNodes.busy() }
    private val en = SettingsStringsEn
    private val logs = """C:\Users\מיכל לוי\AppData\Local\HeyMike\logs"""
    private val bundle = """C:\Users\מיכל לוי\AppData\Local\HeyMike\diagnostics\mike-diagnostics.zip"""

    private fun AppTest.openAdvanced() {
        ui.screen = Screen.Settings(SettingsSection.ADVANCED)
        advance(0)
        advance(0)
        assertTrue(has(SettingsTags.page(SettingsSection.ADVANCED)))
    }

    @Test
    fun `Advanced is listed after About`() = appTest(busy) {
        assertEquals(SettingsSection.ADVANCED, settingsPages.last().tab)
        assertEquals(SettingsSection.ABOUT, settingsPages[settingsPages.size - 2].tab)
        ui.screen = Screen.Settings(SettingsSection.GENERAL)
        advance(0)
        val about = compose.onNodeWithTag(SettingsTags.navItem(SettingsSection.ABOUT)).getBoundsInRoot()
        val advanced = compose.onNodeWithTag(SettingsTags.navItem(SettingsSection.ADVANCED)).getBoundsInRoot()
        assertTrue("under About", advanced.top >= about.bottom)
        assertEquals(en.advanced, textUnder(SettingsTags.navItem(SettingsSection.ADVANCED)))
        tap(SettingsTags.navItem(SettingsSection.ADVANCED))
        assertTrue(has(SettingsTags.page(SettingsSection.ADVANCED)))
    }

    @Test
    fun `Open folder calls the control`() {
        val control = RecordingAppControl(logsFolder = logs)
        appTest(busy, control = control) {
            openAdvanced()
            assertEquals(logs, textUnder(SettingsTags.logsPath))
            tap(SettingsTags.openLogs)
            assertEquals(1, control.logsOpened)
        }
    }

    @Test
    fun `Make the file shows the saved path, and Show in folder shows it`() {
        val control = RecordingAppControl(diagnostics = bundle)
        appTest(busy, control = control) {
            openAdvanced()
            tap(SettingsTags.makeDiagnostics)
            advance(0)
            assertEquals(1, control.diagnosticsWritten)
            val toast = ui.toasts.single()
            assertEquals(en.diagnosticsSaved(bundle), toast.text)
            assertTrue(toast.text.contains(bundle))
            assertEquals(en.showInFolder, toast.action)
            assertFalse(has(SettingsTags.diagnosticsFailed))
            compose.onNodeWithText(en.showInFolder, substring = true).performClick()
            advance(0)
            assertEquals(listOf(bundle), platform.shown)
            assertTrue(ui.toasts.isEmpty())
        }
    }

    @Test
    fun `a failed bundle shows the sentence`() {
        val control = RecordingAppControl(diagnostics = null)
        appTest(busy, control = control) {
            openAdvanced()
            tap(SettingsTags.makeDiagnostics)
            advance(0)
            assertEquals(1, control.diagnosticsWritten)
            assertEquals(en.diagnosticsFailed, textUnder(SettingsTags.diagnosticsFailed))
            assertTrue(ui.toasts.isEmpty())
        }
    }

    @Test
    fun `Show again opens first run at step one and consent is not withdrawn`() = appTest(busy, control = RecordingAppControl()) {
        assertTrue(node.state.value.consent.accepted)
        openAdvanced()
        tap(SettingsTags.showFirstRun)
        assertEquals(Screen.FirstRun(FirstRunStep.WELCOME), ui.screen)
        assertTrue(has(FirstRunTags.welcome))
        assertTrue(sent().none { it is WithdrawConsent })
        assertTrue(node.state.value.consent.accepted)
    }

    @Test
    fun `with no logs folder there is no button`() = appTest(busy, control = RecordingAppControl(logsFolder = null)) {
        openAdvanced()
        assertEquals("—", textUnder(SettingsTags.logsPath))
        assertFalse(has(SettingsTags.openLogs))
    }

    @Test
    fun `the page in Hebrew holds no forbidden word`() =
        appTest(busy, language = Language.HEBREW, control = RecordingAppControl(logsFolder = logs, diagnostics = null)) {
            openAdvanced()
            tap(SettingsTags.makeDiagnostics)
            advance(0)
            val text = textUnder(SettingsTags.page(SettingsSection.ADVANCED))
            val he = SettingsStringsHe
            for (expected in listOf(he.logsTitle, he.openFolder, he.diagnosticsTitle, he.makeDiagnostics, he.firstRunSteps, he.showAgain, logs)) {
                assertTrue("'$expected' in '$text'", text.contains(expected))
            }
            assertTrue(text.contains(he.diagnosticsFailed.removePrefix("\u200F")))
            assertNull(Regex("בוטל|שוחזר|הוחזר|(?i)cancell?ed|reverted|undone").find(text)?.value)
        }
}
