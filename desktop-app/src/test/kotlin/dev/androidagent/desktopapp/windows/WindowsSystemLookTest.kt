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
package dev.androidagent.desktopapp.windows

import dev.androidagent.desktop.text.Language
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WindowsSystemLookTest {
    private val registry = MemoryRegistry()

    private fun TestScope.look(
        animations: () -> Boolean = { true },
        language: () -> Int = { 0x0409 },
    ) = WindowsSystemLook(registry, backgroundScope, animations, language, POLL)

    @Test
    fun `AppsUseLightTheme 0 is dark, 1 is light, missing is light`() = runTest {
        registry.putInt(THEMES, "AppsUseLightTheme", 0)
        assertTrue(look().dark.value)
        registry.putInt(THEMES, "AppsUseLightTheme", 1)
        assertFalse(look().dark.value)
        registry.remove(THEMES, "AppsUseLightTheme")
        assertFalse(look().dark.value)
    }

    @Test
    fun `SystemUsesLightTheme 1 is a light taskbar, missing is dark`() = runTest {
        registry.putInt(THEMES, "SystemUsesLightTheme", 1)
        assertTrue(look().lightTaskbar.value)
        registry.putInt(THEMES, "SystemUsesLightTheme", 0)
        assertFalse(look().lightTaskbar.value)
        registry.remove(THEMES, "SystemUsesLightTheme")
        assertFalse(look().lightTaskbar.value)
    }

    @Test
    fun `TextScaleFactor 150 is 1_5, 300 is 2_25, missing is 1`() = runTest {
        registry.putInt(ACCESSIBILITY, "TextScaleFactor", 150)
        assertEquals(1.5f, look().textScale.value, 0f)
        registry.putInt(ACCESSIBILITY, "TextScaleFactor", 300)
        assertEquals(2.25f, look().textScale.value, 0f)
        registry.putInt(ACCESSIBILITY, "TextScaleFactor", 50)
        assertEquals(1f, look().textScale.value, 0f)
        registry.remove(ACCESSIBILITY, "TextScaleFactor")
        assertEquals(1f, look().textScale.value, 0f)
    }

    @Test
    fun `animations off is reduced motion`() = runTest {
        assertTrue(look(animations = { false }).reducedMotion.value)
        assertFalse(look(animations = { true }).reducedMotion.value)
    }

    @Test
    fun `0x040D is Hebrew, 0x0409 and 0x0419 are English`() = runTest {
        assertEquals(Language.HEBREW, look(language = { 0x040D }).language)
        assertEquals(Language.ENGLISH, look(language = { 0x0409 }).language)
        assertEquals(Language.ENGLISH, look(language = { 0x0419 }).language)
        assertEquals(Language.ENGLISH, look(language = { throw IllegalStateException("no") }).language)
    }

    @Test
    fun `a theme change in the registry reaches dark within one poll`() = runTest {
        registry.putInt(THEMES, "AppsUseLightTheme", 1)
        var animations = true
        val look = look(animations = { animations })
        assertFalse(look.dark.value)
        registry.putInt(THEMES, "AppsUseLightTheme", 0)
        registry.putInt(ACCESSIBILITY, "TextScaleFactor", 125)
        registry.putInt(THEMES, "SystemUsesLightTheme", 1)
        animations = false
        advanceTimeBy(POLL - 1)
        runCurrent()
        assertFalse(look.dark.value)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(look.dark.value)
        assertEquals(1.25f, look.textScale.value, 0f)
        assertTrue(look.lightTaskbar.value)
        assertTrue(look.reducedMotion.value)
    }

    @Test
    fun `a read that throws keeps the last value`() = runTest {
        registry.putInt(THEMES, "AppsUseLightTheme", 0)
        registry.putInt(THEMES, "SystemUsesLightTheme", 1)
        registry.putInt(ACCESSIBILITY, "TextScaleFactor", 150)
        var animationsFail = false
        val look = look(animations = { if (animationsFail) throw IllegalStateException("no") else false })
        registry.failing = true
        animationsFail = true
        advanceTimeBy(POLL * 3 + 1)
        runCurrent()
        assertTrue(look.dark.value)
        assertTrue(look.lightTaskbar.value)
        assertEquals(1.5f, look.textScale.value, 0f)
        assertTrue(look.reducedMotion.value)
        registry.failing = false
        registry.putInt(THEMES, "AppsUseLightTheme", 1)
        advanceTimeBy(POLL + 1)
        runCurrent()
        assertFalse(look.dark.value)
    }

    @Test
    fun `a registry that cannot be read at construction gives the defaults`() = runTest {
        registry.failing = true
        val look = look(animations = { throw IllegalStateException("no") })
        assertFalse(look.dark.value)
        assertFalse(look.lightTaskbar.value)
        assertEquals(1f, look.textScale.value, 0f)
        assertFalse(look.reducedMotion.value)
    }

    @Test
    fun `close stops the polling`() = runTest {
        registry.putInt(THEMES, "AppsUseLightTheme", 1)
        val look = look()
        look.close()
        registry.putInt(THEMES, "AppsUseLightTheme", 0)
        advanceTimeBy(POLL * 2)
        runCurrent()
        assertFalse(look.dark.value)
    }

    private companion object {
        const val POLL = 2_000L
        const val THEMES = "Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize"
        const val ACCESSIBILITY = "Software\\Microsoft\\Accessibility"
    }
}
