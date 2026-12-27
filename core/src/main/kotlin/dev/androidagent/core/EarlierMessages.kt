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

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * One finished turn as the engine's own thread holds it: what the user said
 * last in it, what was answered last, and the [point] the engine can go on from.
 */
data class EngineTurn(val point: String, val user: String, val reply: String) {
    companion object {
        /** The turns of a history whose messages are themselves points, oldest first; a turn without a reply is not one. */
        fun of(messages: List<Said>): List<EngineTurn> = buildList {
            var user = ""
            var last: Said? = null
            for (message in messages) {
                if (message.role == "assistant") { last = message; continue }
                last?.let { add(EngineTurn(it.id, user, it.text)) }
                last = null
                user = message.text
            }
            last?.let { add(EngineTurn(it.id, user, it.text)) }
        }
    }

    data class Said(val id: String, val role: String, val text: String)
}

/**
 * Goes back to an earlier message of a chat, or on from it in a new chat.
 *
 * A turn that ends now leaves its [TurnPoint]. Chats from before that, and
 * ones brought in from a computer, have none: their points are looked up once,
 * in the engine's own history, when the user goes back.
 */
class EarlierMessages(private val sessions: SessionStore, private val engine: AgentEngine) {
    /** A new chat, and what its composer starts with: words, pictures in the new chat's folder, and files the agent reads at their paths. */
    data class Continued(val copy: ChatCopy, val draft: String, val pictures: List<String>, val files: List<String>)

    /**
     * A new chat from [messageId] of [sessionId]: after a reply with that
     * reply, and before one of the user's own messages, whose words wait in
     * the composer. The first chat stays as it is, also while it runs.
     */
    suspend fun continueFrom(sessionId: String, messageId: String): Continued {
        val message = sessions.messages(sessionId).first().firstOrNull { it.id == messageId } ?: error("This message is no longer in the chat.")
        val own = message.role == "user"
        findPoint(sessionId, messageId, inclusive = !own)
        val title = nextTitle(sessions.getSession(sessionId)?.title.orEmpty(), sessions.sessions.value.map { it.title })
        val copy = sessions.copySession(sessionId, messageId, inclusive = !own, title = title)
        if (!own) return Continued(copy, "", emptyList(), emptyList())
        val from = sessions.workspace(sessionId)
        val to = sessions.workspace(copy.session.id)
        val prompt = PromptFiles.read(message.text)
        return Continued(copy, prompt.words, message.attachmentPaths.filterNot(VoiceNotes::isRecording).map { ChatFolderCopy.moved(it, from, to) },
            prompt.files.map { ChatFolderCopy.moved(it, from, to) })
    }

    /**
     * Make sure the engine can go on from just before [messageId], or from it
     * when [inclusive]: look the place up in the engine's history when no
     * finished turn left one there. When it is not found either, the chat goes
     * on from what is known and the rest is given as text. Fails when the
     * history cannot be reached now, so nothing is cut for a lost connection.
     */
    suspend fun findPoint(sessionId: String, messageId: String, inclusive: Boolean) {
        val session = sessions.getSession(sessionId) ?: return
        val all = sessions.messages(sessionId).first().filter(ChatBranch::said)
        val index = all.indexOfFirst { it.id == messageId }
        val kept = if (index < 0) return else index + if (inclusive) 1 else 0
        val end = ends(all).lastOrNull { it < kept } ?: return
        val known = sessions.turnPoints(sessionId).filter { it.engine == session.engine }.map { it.messageId }.toSet()
        if (all.subList(end, kept).any { it.id in known }) return
        val thread = session.engineThreadId ?: session.fork?.threads?.firstOrNull() ?: return
        val turns = withTimeoutOrNull(HISTORY_WAIT_MILLIS) { engine.earlierTurns(sessions.workspace(sessionId), thread) }
            ?: error("The engine did not answer in time. Try again.")
        val (message, point) = locate(all, kept, turns) ?: return
        sessions.saveTurnPoint(TurnPoint(message, session.engine, thread, point))
    }

    companion object {
        /** How long the engine may take to give its history; a chat must not wait on one that hangs. */
        const val HISTORY_WAIT_MILLIS = 20_000L

        /** Where turns end in [said]: the last reply before the user speaks again. */
        private fun ends(said: List<ChatMessage>): List<Int> = said.indices.filter { i ->
            said[i].role == "assistant" && said.drop(i + 1).firstOrNull { it.role != "tool" }?.role != "assistant"
        }

        /**
         * The latest turn that ends within the first [kept] of [said] and is
         * one certain turn of [turns]: same last question, same last reply,
         * and only once. The engine may hold more than the user typed before
         * the question, so that is matched at its end.
         */
        internal fun locate(said: List<ChatMessage>, kept: Int, turns: List<EngineTurn>): Pair<String, String>? =
            ends(said).filter { it < kept }.asReversed().firstNotNullOfOrNull { end ->
                val reply = said[end].text.trim()
                val asked = said.subList(0, end).lastOrNull { it.role == "user" }
                val user = asked?.text?.trim().orEmpty()
                // A message the model heard has words in the chat only later, and none in the engine's history.
                val spoken = asked != null && VoiceNotes.of(asked) != null
                if (reply.isEmpty()) null
                else turns.filter { it.reply.trim() == reply && it.user.trim().let { at -> at.endsWith(user) || spoken && at.endsWith(VoiceNotes.UNWRITTEN) } }.singleOrNull()?.let { said[end].id to it.point }
            }

        /** "Trip" becomes "Trip (2)", and "Trip (2)" becomes "Trip (3)". */
        internal fun nextTitle(title: String, taken: Collection<String>): String {
            val name = title.replace(Regex(""" \(\d+\)$"""), "").ifBlank { "New chat" }
            return generateSequence(2) { it + 1 }.map { "$name ($it)" }.first { it !in taken }
        }
    }
}
