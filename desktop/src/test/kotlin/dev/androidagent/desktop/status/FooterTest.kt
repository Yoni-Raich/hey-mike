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


package dev.androidagent.desktop.status

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.overlays.OverlaysTags
import dev.androidagent.desktop.overlays.RestartToUpdateDialog
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.node.AppUpdate
import dev.androidagent.node.Engine
import dev.androidagent.node.InstallUpdate
import dev.androidagent.node.RefreshUsage
import dev.androidagent.node.SignIn
import dev.androidagent.node.UpdatePhase
import dev.androidagent.node.testkit.SampleNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FooterTest {
    @Test
    fun `in Hebrew the account line reads the engine first and the account in its own direction (task W, A6)`() {
        val node = SampleNodes.busy().state.value
        val hebrew = footerAccount(node, StatusStringsHe, rtl = true).title
        assertEquals("the line starts with a right-to-left mark", '\u200F', hebrew.first())
        assertEquals("Codex · personal", spoken(hebrew))
        assertEquals("\u200F\u202Apersonal\u202C\u200F", hebrew.substringAfter(" · "))
        val english = footerAccount(node, StatusStringsEn).title
        assertEquals("Codex · personal", spoken(english))
        assertFalse(english.any { it in '\u2066'..'\u2069' })
    }

    @Test
    fun `the text is built from the windows the node gives`() = appTest {
        // busy(): Codex's 5-hour window is 82 % used (18 left), its weekly one 41.5 % used
        // (58.5 left, shown 58: the footer never says more is left than there is).
        assertEquals("5 h · 18% left · week 58%", textOf(StatusTags.footerUsage))
        assertTrue(textOf(StatusTags.footerAccount).contains("Codex"))
    }

    @Test
    fun `a missing window is left out, not shown as 0`() = appTest {
        engine(Engine.CODEX) { e -> e.copy(usage = e.usage.map { if (it.name == "weekly") it.copy(usedPercent = null) else it }) }
        advance(0)
        assertEquals("5 h · 18% left", textOf(StatusTags.footerUsage))

        // A window whose length the node does not give has no name: it is left out too.
        engine(Engine.CODEX) { e -> e.copy(usage = e.usage.map { if (it.name == "weekly") it.copy(usedPercent = 41.5) else it.copy(windowMinutes = null) }) }
        advance(0)
        assertEquals("week · 58% left", textOf(StatusTags.footerUsage))
        assertFalse(textOf(StatusTags.footerUsage).contains("0%"))
    }

    @Test
    fun `the refresh button sends RefreshUsage for that engine`() = appTest {
        assertFalse("usage is read: no refresh in the footer", exists(StatusTags.footerRefresh))
        // Claude has no usage in busy(); make it the default engine.
        node.setState { it.copy(settings = it.settings.copy(defaultEngine = Engine.CLAUDE)) }
        advance(0)
        assertEquals("Usage not read yet", textOf(StatusTags.footerUsage))
        compose.onNodeWithTag(StatusTags.footerRefresh).performClick()
        advance(0)
        assertEquals(Engine.CLAUDE, lastSent<RefreshUsage>().engine)
    }

    @Test
    fun `a signed-out default engine says Signed out`() = appTest {
        engine(Engine.CODEX) { it.copy(signIn = SignIn.SignedOut) }
        advance(0)
        assertEquals("Signed out", textOf(StatusTags.footerUsage))
    }

    @Test
    fun `the update pill shows each phase, and READY asks first while a chat works`() = appTest {
        // busy(): 2.5.0 is AVAILABLE; the pill opens About and updates.
        assertEquals("Update 2.5.0 available", textOf(StatusTags.updatePill))
        compose.onNodeWithTag(StatusTags.updatePill).performClick()
        advance(0)
        assertEquals(Screen.Settings(SettingsSection.ABOUT), ui.screen)
        ui.screen = Screen.Main

        node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.DOWNLOADING, progress = 0.4f)) }
        advance(0)
        assertEquals("Downloading update · 40%", textOf(StatusTags.updatePill))

        // READY while chats work: the dialog, and Restart now installs.
        node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.READY, progress = null)) }
        advance(0)
        assertEquals("Update 2.5.0 ready · Restart", textOf(StatusTags.updatePill))
        compose.onNodeWithTag(StatusTags.updatePill).performClick()
        advance(0)
        assertEquals("the one restart dialog, the overlays group's", Surface.Dialog(RestartToUpdateDialog), ui.surface)
        assertTrue("nothing installs before the user says so", sent().none { it is InstallUpdate })
        compose.onNodeWithTag(ComponentTags.dialogPrimary(OverlaysTags.restartDialog)).performClick()
        advance(0)
        assertEquals(1, sent().count { it is InstallUpdate })
        assertNull(ui.surface)

        node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.FAILED)) }
        advance(0)
        assertEquals("Update failed", textOf(StatusTags.updatePill))
        compose.onNodeWithTag(StatusTags.updatePill).performClick()
        advance(0)
        assertEquals(Screen.Settings(SettingsSection.ABOUT), ui.screen)
        ui.screen = Screen.Main

        for (phase in listOf(UpdatePhase.IDLE, UpdatePhase.CHECKING, UpdatePhase.UNKNOWN)) {
            node.setState { it.copy(update = it.update.copy(phase = phase)) }
            advance(0)
            assertFalse("no pill for $phase", exists(StatusTags.updatePill))
        }
    }

    @Test
    fun `READY with no chat working installs at once`() = appTest({ SampleNodes.empty().apply { setState { it.copy(update = AppUpdate(UpdatePhase.READY, version = "2.5.0")) } } }) {
        compose.onNodeWithTag(StatusTags.updatePill).performClick()
        advance(0)
        assertEquals(1, sent().count { it is InstallUpdate })
        assertNull(ui.surface)
    }

    @Test
    fun `the restart dialog closes when the update is no longer ready`() = appTest {
        node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.READY)) }
        advance(0)
        compose.onNodeWithTag(StatusTags.updatePill).performClick()
        advance(0)
        assertTrue(exists(OverlaysTags.restartDialog))
        node.setState { it.copy(update = it.update.copy(phase = UpdatePhase.FAILED)) }
        advance(0)
        assertNull(ui.surface)
        assertTrue(sent().none { it is InstallUpdate })
    }
}
