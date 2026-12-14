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

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleBarTest {
    @Test
    fun `colorRef of 0x0F0F0E is 0x000E0F0F and of 0xEBE9E3 is 0x00E3E9EB`() {
        assertEquals(0x000E0F0F, TitleBar.colorRef(0x0F0F0E))
        assertEquals(0x00E3E9EB, TitleBar.colorRef(0xEBE9E3))
        assertEquals(0x00F2F2F2, TitleBar.colorRef(0xF2F2F2))
        assertEquals(0x00141414, TitleBar.colorRef(0x141414))
        assertEquals(0x00332211, TitleBar.colorRef(0xFF112233.toInt()))
    }

    @Test
    fun `dark mode, then the caption and text colours of DESIGN 10_1`() {
        assertEquals(listOf(20 to 1, 35 to 0x000E0F0F, 36 to 0x00F2F2F2), TitleBar.attributes(dark = true))
        assertEquals(listOf(20 to 0, 35 to 0x00E3E9EB, 36 to 0x00141414), TitleBar.attributes(dark = false))
    }
}
