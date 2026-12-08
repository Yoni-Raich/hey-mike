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


package dev.androidagent.node.local

import dev.androidagent.node.CloseBlankChat
import dev.androidagent.node.CreateChat
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.Draft
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.MarkUnread
import dev.androidagent.node.MovePin
import dev.androidagent.node.PinChat
import dev.androidagent.node.RenameChat
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SetChatFolder
import dev.androidagent.node.SetPermission
import dev.androidagent.node.SetPlanMode
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The chat intents, rows 1–10, 15 and 31 of facts §1 (task 9). [Dispatch] hands each of them to
 * [perform] after the gate's checks and after it found the chat of a `ChatIntent`.
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it:
 * [drafts] is each chat's `ChatState.draft`; [missingFolders] marks the chats whose project folder
 * is gone (`ChatFolder.missing`, the `FOLDER_MISSING` block).
 */
internal class ChatIntents(private val core: NodeCore) {
    /** Each chat's unsent text as `ChatState.draft`; a chat with none reads `Draft()`. */
    val drafts = MutableStateFlow<Map<String, Draft>>(emptyMap())

    /** The chats whose project folder is not on the node any more. */
    val missingFolders = MutableStateFlow<Set<String>>(emptySet())

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() = Unit

    /** Called once by `LocalMikeNode.close`, before the node's scope ends; for example to write a draft at once. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is CreateChat, is CloseBlankChat, is SetChatFolder, is RenameChat, is DeleteChat, is PinChat, is MovePin,
        is MarkSeen, is MarkUnread, is SaveDraft, is SetPlanMode, is SetPermission -> notBuilt(intent)
        else -> notThisGroup(intent)
    }
}
