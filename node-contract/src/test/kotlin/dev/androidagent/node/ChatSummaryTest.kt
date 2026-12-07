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

package dev.androidagent.node

import dev.androidagent.core.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The sections of the chat list, from section 4.1 of the product design. */
class ChatSummaryTest {
    private fun summary(status: ChatStatus, unread: Boolean = false) = ChatSummary(
        id = "c", title = "t", homeNodeId = "n", engine = EngineKind.CODEX, createdAt = 0, lastActivityAt = 0,
        status = status, unread = unread,
    )

    private val needsYou = setOf(
        ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL,
        ChatStatus.LIMIT_REACHED, ChatStatus.STOP_UNCONFIRMED, ChatStatus.QUEUE_HELD,
    )
    private val working = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING, ChatStatus.WAITING_FOR_RESET)

    @Test fun needsYou() {
        for (status in ChatStatus.entries) {
            for (unread in listOf(false, true)) {
                val expected = status in needsYou || (status == ChatStatus.FAILED && unread)
                assertEquals("$status unread=$unread", expected, summary(status, unread).needsYou)
            }
        }
        assertEquals(true, summary(ChatStatus.FAILED, unread = true).needsYou)
        assertEquals(false, summary(ChatStatus.FAILED, unread = false).needsYou)
    }

    @Test fun working() {
        for (status in ChatStatus.entries) {
            for (unread in listOf(false, true)) {
                assertEquals("$status unread=$unread", status in working, summary(status, unread).working)
            }
        }
    }

    @Test fun noStatusIsBoth() {
        for (status in ChatStatus.entries) {
            for (unread in listOf(false, true)) {
                val chat = summary(status, unread)
                assertFalse("$status unread=$unread", chat.needsYou && chat.working)
            }
        }
    }
}
