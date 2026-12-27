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

package dev.androidagent.uilogic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HoldGestureTest {
    @Test fun `up locks`() {
        assertEquals("a resting finger", HoldProgress(), holdProgress(0f, -LOCK_FROM_DP, rtl = false))
        assertNull(holdProgress(0f, -72f, rtl = false).move)
        assertEquals(0.5f, holdProgress(0f, -72f, rtl = false).lock)
        assertEquals(HoldMove.LOCK, holdProgress(-60f, -LOCK_DP, rtl = false).move)
    }

    @Test fun `over the field deletes, in both directions of reading`() {
        assertEquals(HoldMove.CANCEL, holdProgress(-CANCEL_DP, -20f, rtl = false).move)
        assertEquals(HoldMove.CANCEL, holdProgress(CANCEL_DP, -20f, rtl = true).move)
        assertEquals(HoldProgress(), holdProgress(300f, 0f, rtl = false))
        assertEquals(HoldProgress(), holdProgress(-300f, 0f, rtl = true))
    }

    @Test fun `down does nothing`() = assertEquals(HoldProgress(), holdProgress(0f, 400f, rtl = false))
}
