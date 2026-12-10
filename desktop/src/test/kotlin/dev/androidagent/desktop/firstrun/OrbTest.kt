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

import dev.androidagent.desktop.testing.UiTest
import dev.androidagent.desktop.testing.pixels
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DESIGN §4.5 and §10: the welcome orb turns slowly, then settles; with reduced motion it holds still (task C4). */
class OrbTest {
    @Test
    fun `C4 the orb turns once and settles, and holds still with reduced motion`() {
        uiTest(200, 200) {
            show(reduced = false)
            val start = pixels(png())
            advance(ORB_TURN_MILLIS / 2L)
            assertFalse("the orb moves while it turns", start.contentEquals(pixels(png())))
            advance(ORB_TURN_MILLIS.toLong())
            val settled = pixels(png())
            advance(2_000)
            assertTrue("the orb holds still after its turn", settled.contentEquals(pixels(png())))
        }
        uiTest(200, 200) {
            show(reduced = true)
            val start = pixels(png())
            advance(ORB_TURN_MILLIS / 2L)
            assertTrue("with reduced motion the orb never moves", start.contentEquals(pixels(png())))
        }
    }

    private fun UiTest.show(reduced: Boolean) = setContent {
        MikeTheme(ThemeMode.DARK, Language.ENGLISH, reducedMotion = reduced) { Orb() }
    }
}
