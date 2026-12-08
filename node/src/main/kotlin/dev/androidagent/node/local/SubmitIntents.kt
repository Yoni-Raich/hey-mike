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

import dev.androidagent.node.FileRef
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.PostStatusNote
import dev.androidagent.node.StageChatFile
import dev.androidagent.node.StageFiles
import dev.androidagent.node.Submit
import dev.androidagent.node.UnstageFile
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Submit and the staged files, rows 11–14 and 17 of facts §1 (task 10).
 *
 * What this group adds to the state lives here, and `ChatStates` already reads it: [staged] is
 * each chat's `ChatState.staged`, and its size is `ChatFacts.staged` (the composer's
 * `ATTACHMENTS` rule). The built-in commands every chat lists are `BUILT_IN_COMMANDS`
 * (`ChatStates.kt`); a steered message is marked through `RunIntents.onSteered`.
 */
internal class SubmitIntents(private val core: NodeCore) {
    /** The files that go with each chat's next message, in the order staged. */
    val staged = MutableStateFlow<Map<String, List<FileRef>>>(emptyMap())

    /** Called once at start-up, after the node fixed the runs Mike closed under, before the first projection. */
    suspend fun start() = Unit

    /** Called once by `LocalMikeNode.close`, before the node's scope ends. */
    suspend fun close() = Unit

    suspend fun perform(intent: Intent, origin: Origin): IntentResult = when (intent) {
        is Submit, is StageFiles, is StageChatFile, is UnstageFile, is PostStatusNote -> notBuilt(intent)
        else -> notThisGroup(intent)
    }
}
