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

package dev.androidagent.desktop.attention

import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/** One thing to say in a live region: [assertive] interrupts (approvals, questions), else it waits its turn (run status). */
data class Announcement(val chatId: String?, val text: String, val assertive: Boolean)

/**
 * What the live regions say (DESIGN §12), as plain logic: the [Announcer] composable feeds it
 * every state and puts what it returns in the regions.
 *
 * - Assertive, at once: a chat starts to need an approval or an answer (`Approval needed in
 *   <title>`, `Mike asks in <title>`); a new approval or question in the same chat is said again,
 *   the same one is not.
 * - Polite, at most once per 5 s per chat: the first status change of a chat opens its 5 s; at
 *   their end the latest status is said once ([due] by the clock, or [take] by a caller that
 *   timed the 5 s itself). A status that came back to what was last said is not said. An
 *   approval or question in that chat takes the place of a status still waiting.
 * - Only chats whose parent is null; the first state, and a chat new in the state, are the
 *   starting point, not news; `IDLE` and an unknown status are not said.
 *
 * Its calls run one at a time (its own lock).
 */
class LiveAnnouncer(private val strings: MikeStrings) {
    private var known: Set<String>? = null
    private val said = HashMap<String, ChatStatus>()
    private val asked = HashMap<String, String?>()
    private val pending = LinkedHashMap<String, Pending>()

    /** Take in [node] at [now]; returns what to say at once (assertive). */
    @Synchronized
    fun observe(node: NodeState, now: Long): List<Announcement> {
        val chats = node.chats.filter { it.topLevel }
        val before = known
        known = chats.mapTo(HashSet()) { it.id }
        val out = mutableListOf<Announcement>()
        for (chat in chats) {
            val key = askKey(chat)
            if (before == null || chat.id !in before) {
                said[chat.id] = chat.status
                asked[chat.id] = key
                continue
            }
            if (key != null) {
                if (key != asked[chat.id]) out += Announcement(chat.id, OsText.line(askText(chat), strings), assertive = true)
                asked[chat.id] = key
                said[chat.id] = chat.status
                pending.remove(chat.id)
                continue
            }
            asked[chat.id] = null
            val waiting = pending[chat.id]
            when {
                waiting != null -> waiting.latest = chat
                chat.status != said[chat.id] -> pending[chat.id] = Pending(now + POLITE_MILLIS, chat)
            }
        }
        val present = known.orEmpty()
        said.keys.retainAll(present)
        asked.keys.retainAll(present)
        pending.keys.retainAll(present)
        return out
    }

    /** The polite announcements whose 5 s have passed at [now], oldest first. */
    @Synchronized
    fun due(now: Long): List<Announcement> {
        val ready = pending.filterValues { it.dueAt <= now }.keys.toList()
        return ready.mapNotNull { flush(it) }
    }

    /** The chats whose polite announcement is waiting. */
    @Synchronized
    fun waiting(): Set<String> = pending.keys.toSet()

    /** The polite announcement of [chatId] now, whatever the time; null when none waits or it would say nothing new. */
    @Synchronized
    fun take(chatId: String): Announcement? = if (chatId in pending) flush(chatId) else null

    /** When the next polite announcement is due, or null when none waits. */
    val nextDueAt: Long? @Synchronized get() = pending.values.minOfOrNull { it.dueAt }

    /** What to say when [chatId] was opened in the focused pane (X06); null for a chat not in [node]. */
    fun opened(node: NodeState, chatId: String): Announcement? {
        val chat = node.chats.firstOrNull { it.id == chatId } ?: return null
        return Announcement(chatId, OsText.line(strings.attention.opened(title(chat)), strings), assertive = false)
    }

    private fun flush(chatId: String): Announcement? {
        val chat = pending.remove(chatId)?.latest ?: return null
        if (chat.status == said[chatId]) return null
        said[chatId] = chat.status
        val word = statusWord(chat.status) ?: return null
        return Announcement(chatId, OsText.line(strings.attention.statusOf(title(chat), word), strings), assertive = false)
    }

    private fun askText(chat: ChatSummary): String =
        if (chat.status == ChatStatus.NEEDS_APPROVAL) strings.attention.approvalNeededIn(title(chat)) else strings.attention.asksIn(title(chat))

    private fun title(chat: ChatSummary): String = OsText.isolated(chatTitle(chat.title, strings, TITLE_MAX), TITLE_MAX)!!

    private fun statusWord(status: ChatStatus): String? {
        val core = strings.core
        return when (status) {
            ChatStatus.STARTING -> core.starting
            ChatStatus.WORKING -> core.working
            ChatStatus.STOPPING -> core.stopping
            ChatStatus.WAITING_FOR_RESET -> core.glyphWaitingForReset
            ChatStatus.DONE -> core.done
            ChatStatus.STOPPED -> core.stopped
            ChatStatus.FAILED -> core.failed
            ChatStatus.NEEDS_PANEL -> core.glyphPanelWaiting
            ChatStatus.LIMIT_REACHED -> core.glyphLimitReached
            ChatStatus.STOP_UNCONFIRMED -> core.stopNotConfirmed
            ChatStatus.QUEUE_HELD -> core.glyphQueueHeld
            // Said assertively, or nothing to say.
            ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.IDLE, ChatStatus.UNKNOWN -> null
        }
    }

    private class Pending(val dueAt: Long, var latest: ChatSummary)

    private companion object {
        const val POLITE_MILLIS = 5_000L
        const val TITLE_MAX = 64

        /** An approval or a question, told apart from the next one. */
        fun askKey(chat: ChatSummary): String? = when (chat.status) {
            ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER -> if (chat.needsYou) "${chat.status}:${chat.statusDetail.orEmpty()}" else null
            else -> null
        }
    }
}
