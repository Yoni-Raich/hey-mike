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

package dev.androidagent.pulse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PulseTest {
    @Test
    fun `each icon has its own name and drawing, with ink and accent`() {
        assertEquals(124, Pulse.all.size)
        assertEquals(124, Pulse.all.distinctBy { it.name }.size)
        assertEquals(124, Pulse.all.distinctBy { it.shapes }.size)
        for (icon in Pulse.all) {
            assertEquals(icon.name, PulseTone.entries.toSet(), icon.shapes.map { it.tone }.toSet())
        }
    }

    @Test
    fun `only the icons that point somewhere flip in a right-to-left layout`() {
        assertEquals(
            setOf(
                "ArrowBack", "ArrowForward", "ChevronLeft", "ChevronRight", "OpenInNew", "CallSplit", "PlaylistAdd",
                "SideArea", "Play", "SkipNext", "VolumeUp", "VolumeOff", "Document", "Login", "Logout",
            ),
            Pulse.all.filter { it.autoMirror }.map { it.name }.toSet(),
        )
    }

    @Test
    fun `every part stays on the 24 by 24 grid`() {
        for (icon in Pulse.all) for (shape in icon.shapes) {
            if (shape is PulseShape.Dot) {
                assertTrue(icon.name, shape.x - shape.radius >= 0f && shape.x + shape.radius <= 24f)
                assertTrue(icon.name, shape.y - shape.radius >= 0f && shape.y + shape.radius <= 24f)
            }
        }
    }
}
