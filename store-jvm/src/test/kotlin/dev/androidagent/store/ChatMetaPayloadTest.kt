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

package dev.androidagent.store

import dev.androidagent.core.ChatMeta
import dev.androidagent.core.EngineKind
import dev.androidagent.core.PendingPick
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ChatMetaPayloadTest {
    @Test fun aWholePayloadReadsAsWritten() {
        val meta = ChatMeta(pinned = true, pinOrder = 2, planMode = true, folder = "/work",
            pendingPick = PendingPick(EngineKind.CLAUDE, "m", "high"), seenUntil = 9, permission = "p")
        assertEquals(meta, readChatMeta(Json.encodeToString(ChatMeta.serializer(), meta)))
        assertEquals(ChatMeta(), readChatMeta("{}"))
    }

    @Test fun anUnreadablePendingPickLosesOnlyThePick() {
        assertEquals(ChatMeta(folder = "/work", pinned = true, seenUntil = 4),
            readChatMeta("""{"folder":"/work","pinned":true,"seenUntil":4,"pendingPick":{"engine":"GEMINI"}}"""))
    }

    @Test fun eachBadFieldFallsBackAloneAndUnknownFieldsAreIgnored() {
        assertEquals(ChatMeta(planMode = true, permission = "p"),
            readChatMeta("""{"pinned":"yes","pinOrder":"x","planMode":true,"folder":7,"permission":"p","future":[1]}"""))
        assertEquals(ChatMeta(folder = null, pinOrder = 3), readChatMeta("""{"pinned":null,"pinOrder":3,"folder":{"a":1}}"""))
    }

    @Test fun aPayloadThatIsNotAJsonObjectReadsAsDefaults() {
        listOf("not json", "", "[1,2]", "\"text\"", "null", "42", """{"pinned":""").forEach {
            assertEquals(it, ChatMeta(), readChatMeta(it))
        }
    }
}
