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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The sections of the chat list, from section 4.1 of the product design. */
class ChatSummaryTest {
    private val needsYou = setOf(
        ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL,
        ChatStatus.LIMIT_REACHED, ChatStatus.STOP_UNCONFIRMED, ChatStatus.QUEUE_HELD,
    )
    private val inProgress = setOf(ChatStatus.STARTING, ChatStatus.WORKING, ChatStatus.STOPPING, ChatStatus.WAITING_FOR_RESET)

    @Test fun needsYou() {
        for (status in ChatStatus.entries) {
            for (unread in listOf(false, true)) {
                val expected = status in needsYou || (status == ChatStatus.FAILED && unread)
                assertEquals("$status unread=$unread", expected, status.needsYou(unread))
            }
        }
        assertEquals(true, ChatStatus.FAILED.needsYou(unread = true))
        assertEquals(false, ChatStatus.FAILED.needsYou(unread = false))
        assertEquals(false, ChatStatus.UNKNOWN.needsYou(unread = true))
    }

    @Test fun inProgress() {
        for (status in ChatStatus.entries) {
            assertEquals("$status", status in inProgress, status.inProgress)
        }
        assertEquals(false, ChatStatus.UNKNOWN.inProgress)
    }

    @Test fun noStatusIsBoth() {
        for (status in ChatStatus.entries) {
            for (unread in listOf(false, true)) {
                assertFalse("$status unread=$unread", status.needsYou(unread) && status.inProgress)
            }
        }
    }

    /** The reader takes the sections from the node, so a status it does not know keeps the chat in "Needs you". */
    @Test fun theSectionsAreStoredAndTravel() {
        val text = """{"id":"c","title":"t","homeNodeId":"n","engine":"CODEX","createdAt":0,"lastActivityAt":0,
            |"status":"SOME_NEW_STATUS","needsYou":true,"inProgress":false}""".trimMargin()
        val summary = ContractJson.decodeFromString(ChatSummary.serializer(), text)
        assertEquals(ChatStatus.UNKNOWN, summary.status)
        assertTrue(summary.needsYou)
        assertFalse(summary.inProgress)

        val working = ChatSummary(
            id = "c", title = "t", homeNodeId = "n", engine = Engine.CODEX, createdAt = 0, lastActivityAt = 0,
            status = ChatStatus.WORKING, inProgress = true,
        )
        assertEquals(working, ContractJson.decodeFromString(ChatSummary.serializer(), ContractJson.encodeToString(ChatSummary.serializer(), working)))
    }
}
