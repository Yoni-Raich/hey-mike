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

package dev.androidagent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SendGrantDirectionMarksTest {

    @Test fun theDirectionMarksAreExactlyTheElevenBidiControls() {
        assertEquals(
            listOf(0x200E, 0x200F, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069),
            SendGrant.DIRECTION_MARKS.map { it.code },
        )
    }

    @Test fun aRecipientMatchesWithAnyDirectionMarkInside() {
        for (mark in SendGrant.DIRECTION_MARKS) {
            assertTrue("U+%04X".format(mark.code), SendGrant.sameRecipient("${mark}Dana${mark} Cohen", "dana cohen"))
        }
    }

    @Test fun aJoinerIsNotADirectionMark() {
        assertFalse(SendGrant.sameRecipient("Da\u200Dna", "Dana"))
    }
}
