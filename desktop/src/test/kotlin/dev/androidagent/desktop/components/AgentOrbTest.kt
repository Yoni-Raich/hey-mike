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

package dev.androidagent.desktop.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.theme.LocalMikeColors

import dev.androidagent.desktop.testing.pixels
import dev.androidagent.desktop.testing.uiTest
import dev.androidagent.desktop.theme.MikeTheme
import dev.androidagent.desktop.theme.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentOrbTest {
    @Test
    fun runningRestartsTheSettledSphereAndIdleStopsIt() {
        uiTest(96, 96) {
            val busy = mutableStateOf(false)
            setContent {
                MikeTheme(ThemeMode.DARK, reducedMotion = false) {
                    AgentOrb(LocalMikeColors.current.accent, Modifier.fillMaxSize(), running = busy.value)
                }
            }
            advance(2000)
            val settled = pixels(png())
            advance(500)
            assertTrue(settled.contentEquals(pixels(png())))
            busy.value = true
            advance(0)
            advance(500)
            assertFalse(settled.contentEquals(pixels(png())))
            busy.value = false
            advance(0)
            advance(2000)
            val stopped = pixels(png())
            advance(500)
            assertTrue(stopped.contentEquals(pixels(png())))
        }
    }

    @Test
    fun reducedMotionKeepsEvenABusySphereStill() {
        uiTest(96, 96) {
            setContent {
                MikeTheme(ThemeMode.LIGHT, reducedMotion = true) {
                    AgentOrb(LocalMikeColors.current.accent, Modifier.fillMaxSize(), running = true)
                }
            }
            val still = pixels(png())
            advance(1000)
            assertTrue(still.contentEquals(pixels(png())))
        }
    }
}
