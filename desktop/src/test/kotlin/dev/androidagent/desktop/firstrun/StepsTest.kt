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

package dev.androidagent.desktop.firstrun

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.ShellTags
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.testing.AppTest
import dev.androidagent.desktop.testing.MemoryPrefsStore
import dev.androidagent.desktop.testing.appTest
import dev.androidagent.desktop.testing.lastSent
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.node.AcceptConsent
import dev.androidagent.node.CreateChat
import dev.androidagent.node.testkit.SampleNodes
import dev.androidagent.node.testkit.ScriptedNode
import kotlinx.coroutines.CoroutineScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StepsTest {
    private val firstRun: (CoroutineScope) -> ScriptedNode = { SampleNodes.firstRun() }

    private fun AppTest.tickAll() = (0..2).forEach { click(FirstRunTags.tick(it)) }

    @Test
    fun `the steps go 1 to 4 and Back returns without losing ticks`() = appTest(firstRun) {
        shows(FirstRunTags.welcome)
        click(FirstRunTags.getStarted)
        shows(FirstRunTags.consent)
        click(FirstRunTags.tick(0))
        click(FirstRunTags.tick(1))
        click(FirstRunTags.back)
        shows(FirstRunTags.welcome)
        click(FirstRunTags.getStarted)
        on(FirstRunTags.tick(0)).assertIsOn()
        on(FirstRunTags.tick(1)).assertIsOn()
        on(FirstRunTags.tick(2)).assertIsOff()
        click(FirstRunTags.tick(2))
        click(FirstRunTags.agree)
        shows(FirstRunTags.engines)
        click(FirstRunTags.back)
        shows(FirstRunTags.consent)
        (0..2).forEach { on(FirstRunTags.tick(it)).assertIsOn() }
        // The consent is accepted already: I agree moves on and sends nothing more.
        click(FirstRunTags.agree)
        shows(FirstRunTags.engines)
        assertEquals(1, sent().filterIsInstance<AcceptConsent>().size)
        click(FirstRunTags.skip)
        shows(FirstRunTags.place)
        click(FirstRunTags.back)
        shows(FirstRunTags.engines)
    }

    @Test
    fun `the language choice changes the texts of the open step at once and is saved`() = appTest(firstRun) {
        compose.onNodeWithText(FirstRunStringsEn.welcomeTitle).assertExists()
        click(FirstRunTags.language)
        compose.onNodeWithTag(ComponentTags.menuItem(2, FirstRunTags.languageMenu)).performClick()
        advance(0)
        compose.onNodeWithText(FirstRunStringsHe.welcomeTitle).assertExists()
        compose.onNodeWithText(FirstRunStringsHe.getStarted).assertExists()
        advance(MikeMotion.menuOut.toLong())
        assertFalse(exists(FirstRunTags.languageMenu))
        assertEquals(Language.HEBREW, ui.prefs.language)
        advance(1_000)
        assertEquals(Language.HEBREW, (env.prefs as MemoryPrefsStore).prefs.language)
        // System again: the system's language, English in this test.
        click(FirstRunTags.language)
        shows(FirstRunTags.languageMenu)
        compose.onNodeWithTag(ComponentTags.menuItem(0, FirstRunTags.languageMenu)).performClick()
        advance(0)
        compose.onNodeWithText(FirstRunStringsEn.welcomeTitle).assertExists()
        assertNull(ui.prefs.language)
        advance(1_000)
        assertNull((env.prefs as MemoryPrefsStore).prefs.language)
    }

    @Test
    fun `in Hebrew the step line runs right to left and Back's arrow points right`() {
        var english = 0f
        appTest(firstRun, density = 2f) {
            click(FirstRunTags.getStarted)
            assertTrue(bounds(FirstRunTags.stepDot(0)).left < bounds(FirstRunTags.stepDot(1)).left)
            english = arrowInkCentre(rtl = false)
        }
        appTest(firstRun, language = Language.HEBREW, density = 2f) {
            click(FirstRunTags.getStarted)
            val dots = (0..3).map { bounds(FirstRunTags.stepDot(it)).left }
            assertEquals("the first step is rightmost", dots.sortedDescending(), dots)
            val hebrew = arrowInkCentre(rtl = true)
            // The arrow's ink leans to its head: left of the icon's middle in English, right of it in Hebrew.
            assertTrue("English arrow: $english", english < -0.5f)
            assertTrue("Hebrew arrow: $hebrew", hebrew > 0.5f)
        }
    }

    /**
     * Where the ink of Back's icon lies, in pixels from the icon's middle (negative: left). The
     * icon sits at the button's start edge, inside its padding: left in English, right in Hebrew.
     */
    private fun AppTest.arrowInkCentre(rtl: Boolean): Float {
        val pixels = compose.onNodeWithTag(FirstRunTags.back).captureToImage().toPixelMap()
        val scale = 2f
        val pad = (MikeDimens.buttonPadding.value * scale).toInt()
        val icon = (MikeDimens.iconRow.value * scale).toInt()
        val from = if (rtl) pixels.width - pad - icon else pad
        var mass = 0f
        var moment = 0f
        for (x in from until from + icon) {
            for (y in 0 until pixels.height) {
                val ink = pixels[x, y].red
                mass += ink
                moment += ink * (x - from + 0.5f)
            }
        }
        assertTrue("no ink where the arrow should be", mass > 0f)
        return moment / mass - icon / 2f
    }

    @Test
    fun `first run ends only when consent is accepted and the place step is done or skipped`() {
        appTest(firstRun) {
            click(FirstRunTags.getStarted)
            tickAll()
            assertEquals("nothing is accepted yet: first run, on the consent step (task W, B7)", Screen.FirstRun(FirstRunStep.CONSENT), ui.screen)
            click(FirstRunTags.agree)
            assertTrue(node.state.value.consent.accepted)
            shows(FirstRunTags.engines)
            assertFalse(exists(ShellTags.chatArea))
            click(FirstRunTags.skip)
            shows(FirstRunTags.place)
            assertFalse(exists(ShellTags.chatArea))
            click(FirstRunTags.general)
            click(FirstRunTags.start)
            assertNull(lastSent<CreateChat>().folder)
            advance(0)
            assertFalse(exists(FirstRunTags.firstRun))
            shows(ShellTags.chatArea)
            assertEquals(node.state.value.chats.single().id, ui.focused?.chatId)
        }
        appTest(firstRun) {
            click(FirstRunTags.getStarted)
            tickAll()
            click(FirstRunTags.agree)
            click(FirstRunTags.skip)
            shows(FirstRunTags.place)
            click(FirstRunTags.skip)
            assertFalse(exists(FirstRunTags.firstRun))
            shows(ShellTags.chatArea)
            assertTrue(sent().none { it is CreateChat })
        }
    }
}
