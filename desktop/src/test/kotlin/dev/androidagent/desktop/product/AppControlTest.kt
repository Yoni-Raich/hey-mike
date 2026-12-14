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

import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.settings.SettingsTags
import dev.androidagent.desktop.testing.FakePlatform
import dev.androidagent.desktop.testing.FakeSystemLook
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.RecordingNotifier
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.Consent
import dev.androidagent.node.Engine
import dev.androidagent.node.testkit.SampleNodes
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The product's seam (plan 2E, task E9): what the UI gets when no product is around it. */
class AppControlTest {
    @Test
    fun `the environment's default control does nothing and offers nothing`() {
        val env = AppEnvironment(
            platform = FakePlatform(), look = FakeSystemLook(), notifier = RecordingNotifier(),
            prefs = MemoryPrefsStore(), tempDir = File("unused"),
        )
        val none = env.control
        assertSame(AppControl.None, none)
        none.quit()
        none.openLogsFolder()
        assertNull(none.logsFolder)
        assertNull(runBlocking { none.writeDiagnostics() })
        for (engine in Engine.entries) {
            assertFalse(none.canSignInInTerminal(engine))
            assertFalse(none.signInInTerminal(engine))
        }

        // In the window: no terminal on Claude's cards, and Advanced shows no logs folder.
        appTest({ SampleNodes.signedOut() }) {
            assertSame(AppControl.None, this.env.control)
            node.setState { it.copy(consent = Consent(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
            ui.screen = Screen.FirstRun(FirstRunStep.ENGINES)
            advance(0)
            assertTrue(has(FirstRunTags.checkAgain(Engine.CLAUDE)))
            assertFalse(has(FirstRunTags.openTerminal(Engine.CLAUDE)))
            ui.screen = Screen.Settings(SettingsSection.ADVANCED)
            advance(0)
            advance(0)
            assertEquals("—", textUnder(SettingsTags.logsPath))
            assertFalse(has(SettingsTags.openLogs))
        }
    }
}
