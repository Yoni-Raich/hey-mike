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

import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.overlays.RestartToUpdateDialog
import dev.androidagent.node.testkit.SampleNodes
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.CheckForUpdate
import dev.androidagent.node.DownloadUpdate
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.Intent
import dev.androidagent.node.UpdatePhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AboutPageTest {
    private fun AppTest.about(update: AppUpdate) {
        node.setState { it.copy(update = update) }
        openSettings(SettingsTab.ABOUT)
        assertEquals("Mike 0.0.0-sample", textOf(SettingsTags.appVersion))
    }

    private inline fun <reified T : Intent> AppTest.actionSends(text: String) {
        assertEquals(text, textOf(SettingsTags.updateAction))
        click(SettingsTags.updateAction)
        assertTrue("${T::class.simpleName} was sent: ${sent()}", sent().lastOrNull() is T)
    }

    @Test
    fun `IDLE says nothing waits and checks`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.IDLE))
        assertEquals("No update is waiting.", textOf(SettingsTags.updateStatus))
        actionSends<CheckForUpdate>("Check for updates")
    }

    @Test
    fun `CHECKING says so and offers nothing`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.CHECKING))
        assertEquals("Checking for updates…", textOf(SettingsTags.updateStatus))
        assertFalse(exists(SettingsTags.updateAction))
    }

    @Test
    fun `AVAILABLE names the version and downloads`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.AVAILABLE, version = "2.5.0", notesUrl = "https://example.invalid/notes"))
        assertEquals("Version 2.5.0 is available.", textOf(SettingsTags.updateStatus))
        actionSends<DownloadUpdate>("Download")
        click(SettingsTags.releaseNotes)
        assertEquals(listOf("https://example.invalid/notes"), platform.opened)
    }

    @Test
    fun `DOWNLOADING shows the percentage and offers nothing`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.DOWNLOADING, version = "2.5.0", progress = 0.4f))
        assertEquals("Downloading version 2.5.0 · 40%", textOf(SettingsTags.updateStatus))
        assertFalse(exists(SettingsTags.updateAction))
    }

    @Test
    fun `READY restarts to update`() = appTest({ SampleNodes.empty() }) {
        about(AppUpdate(phase = UpdatePhase.READY, version = "2.5.0"))
        assertEquals("Version 2.5.0 is ready to install.", textOf(SettingsTags.updateStatus))
        actionSends<InstallUpdate>("Restart to update")
    }

    @Test
    fun `READY while chats work opens the one restart dialog first`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.READY, version = "2.5.0"))
        click(SettingsTags.updateAction)
        assertEquals("task W, A9", Surface.Dialog(RestartToUpdateDialog), ui.surface)
        assertTrue("nothing installs before the user says so", sent().none { it is InstallUpdate })
        compose.onNodeWithTag(ComponentTags.dialogPrimary(OverlaysTags.restartDialog)).performClick()
        advance(0)
        assertTrue(sent().lastOrNull() is InstallUpdate)
    }

    @Test
    fun `FAILED shows the node's message and tries again`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.FAILED, version = "2.5.0", message = "The download stopped halfway."))
        assertEquals("The update did not finish.", textOf(SettingsTags.updateStatus))
        assertEquals("The download stopped halfway.", textOf(SettingsTags.refusal(SettingsTags.updateStatus)))
        actionSends<CheckForUpdate>("Try again")
    }

    @Test
    fun `UNKNOWN shows the version only`() = appTest(busy) {
        about(AppUpdate(phase = UpdatePhase.UNKNOWN, version = "9.0.0"))
        assertFalse(exists(SettingsTags.updateStatus))
        assertFalse(exists(SettingsTags.updateAction))
        assertTrue(exists(SettingsTags.notices))
    }
}
