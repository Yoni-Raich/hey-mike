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
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.desktop.firstrun.FirstRunStringsEn
import dev.androidagent.desktop.firstrun.FirstRunTags
import dev.androidagent.desktop.settings.SettingsTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.RecordingAppControl
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.node.Consent
import dev.androidagent.node.Engine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.SignIn
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Claude's sign-in in a terminal (plan 2E, task E9): the card of first run's Engines step and of
 * Settings → Engines and accounts, for a Claude that is found and signed out.
 */
class ClaudeTerminalTest {
    private val claude = Engine.CLAUDE
    private val en = FirstRunStringsEn

    /** Both engines found and signed out; first run on its Engines step. */
    private fun AppTest.onEngines() {
        node.setState { it.copy(consent = Consent(accepted = true, acceptedAt = SampleNodes.NOW, textVersion = 1)) }
        ui.screen = Screen.FirstRun(FirstRunStep.ENGINES)
        advance(0)
        assertTrue(has(FirstRunTags.engines))
    }

    private fun AppTest.openTerminal() {
        tap(FirstRunTags.openTerminal(claude))
        until("the wait is shown") { has(FirstRunTags.terminalWaiting(claude)) }
    }

    private fun terminal(opens: Boolean = true) = RecordingAppControl(terminalEngines = setOf(claude), terminalOpens = opens)

    @Test
    fun `a signed-out Claude card offers the terminal button only when the control can`() {
        appTest({ SampleNodes.signedOut() }, control = RecordingAppControl()) {
            onEngines()
            assertFalse(has(FirstRunTags.openTerminal(claude)))
            assertTrue(has(FirstRunTags.checkAgain(claude)))
        }
        appTest({ SampleNodes.signedOut() }, control = terminal()) {
            onEngines()
            assertEquals(en.openTerminalToSignIn, textUnder(FirstRunTags.openTerminal(claude)))
            assertTrue("beside Check again", has(FirstRunTags.checkAgain(claude)))
            // Signed in: no terminal.
            node.setState { s -> s.copy(engines = s.engines.map { if (it.kind == claude) it.copy(signIn = SignIn.SignedIn("personal")) else it }) }
            advance(0)
            assertFalse(has(FirstRunTags.openTerminal(claude)))
        }
    }

    @Test
    fun `a click opens the terminal and RefreshAccount(CLAUDE) is sent every 5 s`() {
        val control = terminal()
        appTest({ SampleNodes.signedOut() }, control = control) {
            onEngines()
            openTerminal()
            assertEquals(listOf(claude), control.terminalsOpened.toList())
            assertEquals(en.finishInTerminal, textUnder(FirstRunTags.terminalWaiting(claude)))
            assertEquals(0, refreshes())
            advance(4_999)
            assertEquals(0, refreshes())
            advance(1)
            assertEquals(1, refreshes())
            assertEquals(claude, sent().filterIsInstance<RefreshAccount>().single().engine)
            advance(5_000)
            assertEquals(2, refreshes())
            advance(15_000)
            assertEquals(5, refreshes())
        }
    }

    @Test
    fun `the poll ends when Claude reads signed in`() = appTest({ SampleNodes.signedOut() }, control = terminal()) {
        onEngines()
        openTerminal()
        advance(5_000)
        assertEquals(1, refreshes())
        node.setState { s -> s.copy(engines = s.engines.map { if (it.kind == claude) it.copy(signIn = SignIn.SignedIn("personal")) else it }) }
        advance(0)
        assertFalse(has(FirstRunTags.terminalWaiting(claude)))
        assertTrue(has(FirstRunTags.signedIn(claude)))
        advance(60_000)
        assertEquals(1, refreshes())
    }

    @Test
    fun `the poll ends after 10 minutes`() = appTest({ SampleNodes.signedOut() }, control = terminal()) {
        onEngines()
        openTerminal()
        repeat(10) { advance(60_000) }
        assertEquals(120, refreshes())
        assertFalse(has(FirstRunTags.terminalWaiting(claude)))
        advance(60_000)
        assertEquals(120, refreshes())
        // The button is there again.
        assertTrue(has(FirstRunTags.openTerminal(claude)))
    }

    @Test
    fun `a failed open shows the sentence and starts no poll`() {
        val control = terminal(opens = false)
        appTest({ SampleNodes.signedOut() }, control = control) {
            onEngines()
            tap(FirstRunTags.openTerminal(claude))
            until("the failure is shown") { has(FirstRunTags.terminalFailed(claude)) }
            assertEquals(en.terminalFailed, textUnder(FirstRunTags.terminalFailed(claude)))
            assertEquals(listOf(claude), control.terminalsOpened.toList())
            assertFalse(has(FirstRunTags.terminalWaiting(claude)))
            advance(30_000)
            assertEquals(0, refreshes())
        }
    }

    @Test
    fun `the poll stops when the card leaves the screen`() = appTest({ SampleNodes.signedOut() }, control = terminal()) {
        onEngines()
        openTerminal()
        tap(FirstRunTags.skip)
        assertTrue(has(FirstRunTags.place))
        advance(30_000)
        assertEquals(0, refreshes())
    }

    @Test
    fun `the same works on the Settings card`() {
        val control = terminal()
        appTest({ SampleNodes.signedOut() }, control = control) {
            ui.screen = Screen.Settings(SettingsSection.ENGINES)
            advance(0)
            assertTrue(has(SettingsTags.openTerminal(claude)))
            assertTrue("beside Check again", has(SettingsTags.checkAgain(claude)))
            assertFalse("the terminal takes Sign in's place", has(SettingsTags.signIn(claude)))
            tap(SettingsTags.openTerminal(claude))
            until("the wait is shown") { has(SettingsTags.terminalWaiting(claude)) }
            assertEquals(en.finishInTerminal, textUnder(SettingsTags.terminalWaiting(claude)))
            advance(5_000)
            assertEquals(1, refreshes())
            // Leaving the page ends the wait.
            ui.screen = Screen.Settings(SettingsSection.GENERAL)
            advance(0)
            advance(30_000)
            assertEquals(1, refreshes())
        }
        appTest({ SampleNodes.signedOut() }, control = terminal(opens = false)) {
            ui.screen = Screen.Settings(SettingsSection.ENGINES)
            advance(0)
            tap(SettingsTags.openTerminal(claude))
            until("the failure is shown") { has(SettingsTags.terminalFailed(claude)) }
            assertEquals(en.terminalFailed, textUnder(SettingsTags.terminalFailed(claude)))
            advance(30_000)
            assertEquals(0, refreshes())
        }
        appTest({ SampleNodes.signedOut() }, control = RecordingAppControl()) {
            ui.screen = Screen.Settings(SettingsSection.ENGINES)
            advance(0)
            assertFalse(has(SettingsTags.openTerminal(claude)))
            assertTrue("Sign in as before", has(SettingsTags.signIn(claude)))
        }
    }

    @Test
    fun `Codex has no terminal button`() {
        val control = RecordingAppControl(terminalEngines = setOf(Engine.CODEX, claude))
        appTest({ SampleNodes.signedOut() }, control = control) {
            onEngines()
            assertFalse(has(FirstRunTags.openTerminal(Engine.CODEX)))
            assertTrue(has(FirstRunTags.signIn(Engine.CODEX)))
            ui.screen = Screen.Settings(SettingsSection.ENGINES)
            advance(0)
            assertFalse(has(SettingsTags.openTerminal(Engine.CODEX)))
            assertTrue(has(SettingsTags.signIn(Engine.CODEX)))
        }
    }
}
