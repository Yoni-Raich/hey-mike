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

import dev.androidagent.core.ChatContext
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.node.Compact
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MessageRole
import dev.androidagent.node.PermissionLevel
import dev.androidagent.node.RefusalCode
import dev.androidagent.uilogic.compactedNote
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * `Compact` (row 16; facts §4.19), as the phone's `AgentViewModel.compact` does it.
 *
 * A chat with a live run is `BUSY`; one that has no thread yet is `NOT_READY`; a second `Compact`
 * while one runs is accepted and changes nothing. Else the chat is marked in [compacting] with
 * the time it began (its composer is blocked with `COMPACTING`, so a `Submit` is `NOT_READY`),
 * and in the node's scope the node opens the chat's thread again on its engine, with the chat's
 * level, and asks the engine to compact it. A note says what happened, or why it failed, and then
 * the mark is cleared: a UI that sees the mark gone sees the note.
 *
 * State: [compacting] is written by the handler (in the gate) and by the compaction's own job,
 * each with an atomic `update`.
 */
internal class Compaction(private val core: NodeCore, private val compacting: MutableStateFlow<Map<String, Long>>) {
    suspend fun compact(intent: Compact): IntentResult {
        val chatId = intent.chatId
        if (core.runs.stateOf(chatId) != null) return IntentResult.Refused(intent.id, RefusalCode.BUSY, "The chat is running.")
        if (chatId in compacting.value) return IntentResult.Accepted(intent.id)
        val session = core.platform.sessions.getSession(chatId)
            ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_FOUND, "This chat does not exist.")
        val thread = session.engineThreadId
            ?: return IntentResult.Refused(intent.id, RefusalCode.NOT_READY, "There is nothing to compact yet. Send a message first.")
        val began = core.clock()
        compacting.update { it + (chatId to began) }
        core.scope.launch { run(session, thread, began) }
        return IntentResult.Accepted(intent.id)
    }

    private suspend fun run(session: ChatSession, thread: String, began: Long) {
        val chatId = session.id
        try {
            val note = try {
                val full = core.permissionOf(chatId) == PermissionLevel.FULL
                val workspace = core.platform.sessions.workspace(chatId)
                val opened = core.router.openSession(ChatContext(chatId, session.engine, full), workspace, thread, session.model, core.tools.definitions)
                check(opened == thread) { REOPEN_FAILED }
                compactedNote(core.router.compact(thread), core.clock() - began)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                "Compaction failed: ${failureOf(e)}"
            }
            core.platform.sessions.append(ChatMessage(UUID.randomUUID().toString(), chatId, MessageRole.NOTE, note, core.clock()))
        } finally {
            withContext(NonCancellable) { compacting.update { it - chatId } }
        }
    }

    /** The failure as one short sentence for the user; a text that could hold a path or a trace is not shown. */
    private fun failureOf(e: Throwable): String {
        val said = sentence(e.message)?.takeIf { it.length <= 160 && File.separatorChar !in it && '/' !in it && '\\' !in it }
        return said ?: NOT_CONFIRMED
    }

    private companion object {
        const val REOPEN_FAILED = "The saved chat could not be opened again. Send a message to resume it first."
        const val NOT_CONFIRMED = "The engine did not confirm it."
    }
}
