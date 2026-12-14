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

import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.env.Notifier
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.node.NodeState
import java.time.ZoneId

/** What one step of the [NotificationPlanner] asks of the system: notifications to show, and the chats whose notifications should go. */
data class NotificationPlan(val show: List<Notification>, val clear: List<String>)

/**
 * What a notification says and when (DESIGN §7, ruling 14), as plain logic with no Compose and
 * no I/O: given the state before and after, which chats are on screen and whether Mike is in
 * front, what to tell the system.
 *
 * - One notification when a chat starts to need the user (approval, question, panel, limit, stop
 *   not confirmed, held queue; a new approval or question in the same chat is a new need), and
 *   when a run ends as done or failed. Only chats whose parent is null: a helper's need shows on
 *   its parent. A chat that is not in the state before is not an event: the first state is the
 *   starting point, not news.
 * - None for a chat that is visible while Mike is in front; none for a kind the user switched
 *   off ([NotificationPrefs]); none while notifications are paused (`NotificationPrefs.paused`,
 *   the tray's `Pause notifications for 1 hour`): what happens then is noted, so it is cleared
 *   as usual, but never shown, not even when the pause ends.
 * - Events of several chats within 5 s of the first become one notification about the app
 *   (`3 chats need you`, `chatId` null, its body the chats' titles), which takes the place of a
 *   single one shown earlier in those 5 s. Two events of one chat within 5 s: the later takes
 *   the place of the earlier.
 * - The title is the chat's title; the body one line by kind. Text from the node is cleaned to
 *   one line, cut (a command or any other detail at 80 characters), and isolated ([OsText]); a
 *   body never holds a file's content, only the node's short `statusDetail` or the first line of
 *   the reply. No buttons (ruling 4 of §14): a click opens [Notification.chatId].
 * - A notification is cleared when its chat no longer needs the user (or no longer holds the
 *   unread outcome it told of), is on screen with Mike in front, or is gone.
 *
 * It remembers what it told the system, for the 5 s merge and the clearing, so one planner
 * serves one window for its whole life; feed it every state in order. Its steps run one at a
 * time (the planner's own lock). [zone] is `AppEnvironment.zone`; without it a limit's reset time
 * is left out rather than shown in the wrong zone.
 */
class NotificationPlanner(private val strings: MikeStrings, private val zone: ZoneId? = null) {
    private val noted = LinkedHashMap<String, Noted>()
    private val singles = HashSet<String>()
    private val window = LinkedHashMap<String, Event>()
    private var windowStart: Long? = null

    /** The notifications to show for the step from [before] to [after] at [now] (`AppEnvironment.clock`). See the class comment. */
    fun plan(
        before: NodeState,
        after: NodeState,
        visibleChats: Set<String>,
        inFront: Boolean,
        now: Long,
        prefs: NotificationPrefs = NotificationPrefs(),
    ): List<Notification> = step(before, after, visibleChats, inFront, now, prefs).show

    /** [plan], with the chats whose notifications should be cleared. */
    @Synchronized
    fun step(
        before: NodeState,
        after: NodeState,
        visibleChats: Set<String>,
        inFront: Boolean,
        now: Long,
        prefs: NotificationPrefs = NotificationPrefs(),
    ): NotificationPlan {
        val old = before.chats.associateBy { it.id }
        val events = after.chats.mapNotNull { chat ->
            val previous = old[chat.id] ?: return@mapNotNull null
            event(previous, chat)
        }.filter { it.allowed(prefs) && !(inFront && it.chat.id in visibleChats) }

        val clear = mutableListOf<String>()
        val show = mutableListOf<Notification>()
        if (events.isNotEmpty() && prefs.paused(now)) {
            for (event in events) noted[event.chat.id] = Noted(event.kind, event.key)
        } else if (events.isNotEmpty()) {
            val start = windowStart
            if (start == null || now - start >= MERGE_MILLIS || now < start) {
                windowStart = now
                window.clear()
            }
            for (event in events) {
                window[event.chat.id] = event
                noted[event.chat.id] = Noted(event.kind, event.key)
            }
            if (window.size == 1) {
                val event = window.values.single()
                show += single(event, now)
                singles += event.chat.id
            } else {
                show += merged(window.values.toList())
                for (id in window.keys) if (singles.remove(id)) clear += id
            }
        }

        val current = after.chats.associateBy { it.id }
        val fresh = events.mapTo(HashSet()) { it.chat.id }
        val each = noted.entries.iterator()
        while (each.hasNext()) {
            val (id, note) = each.next()
            if (id in fresh) continue
            val chat = current[id]
            val obsolete = chat == null || (inFront && id in visibleChats) || !note.stillTrue(chat)
            if (obsolete) {
                each.remove()
                singles.remove(id)
                if (id !in clear) clear += id
            }
        }
        return NotificationPlan(show, clear)
    }

    /** [step], then tell [notifier]: the clears first, then the notifications. Returns the step. */
    fun deliver(
        before: NodeState,
        after: NodeState,
        visibleChats: Set<String>,
        inFront: Boolean,
        now: Long,
        prefs: NotificationPrefs,
        notifier: Notifier,
    ): NotificationPlan {
        val plan = step(before, after, visibleChats, inFront, now, prefs)
        plan.clear.forEach(notifier::clear)
        plan.show.forEach(notifier::show)
        return plan
    }

    private fun event(before: ChatSummary, after: ChatSummary): Event? {
        if (!after.topLevel) return null
        val need = needKey(after)
        if (need != null) return if (need != needKey(before)) Event(after, Kind.NEED, need) else null
        return when (after.status) {
            ChatStatus.DONE -> Event(after, Kind.DONE, OUTCOME).takeIf { before.status != ChatStatus.DONE }
            ChatStatus.FAILED -> Event(after, Kind.FAILED, OUTCOME).takeIf { before.status != ChatStatus.FAILED }
            else -> null
        }
    }

    private fun single(event: Event, now: Long): Notification {
        val chat = event.chat
        val title = OsText.own(chatTitle(chat.title, strings, TITLE_MAX))
        return Notification(chat.id, title, OsText.line(body(chat, now), strings))
    }

    private fun body(chat: ChatSummary, now: Long): String {
        val words = strings.attention
        val core = strings.core
        val detail = OsText.isolated(chat.statusDetail, DETAIL_MAX)
        return when (chat.status) {
            ChatStatus.NEEDS_APPROVAL -> detail?.let(words::approvalBody) ?: core.glyphNeedsApproval
            ChatStatus.NEEDS_ANSWER -> detail?.let(words::questionBody) ?: core.asksYou
            ChatStatus.NEEDS_PANEL -> words.panelBody
            ChatStatus.LIMIT_REACHED -> {
                val limit = engineName(chat.engine)?.let(words::limitBody) ?: core.glyphLimitReached
                val resets = chat.resumesAt?.let { at -> zone?.let { Formats(strings.language, it).resetTime(at, now) } }
                if (resets != null) "$limit · ${words.resets(resets)}" else limit
            }
            ChatStatus.STOP_UNCONFIRMED -> core.stopNotConfirmed
            ChatStatus.QUEUE_HELD -> if (chat.queuedCount > 0) words.messagesHeld(chat.queuedCount) else core.glyphQueueHeld
            ChatStatus.DONE -> OsText.isolated(chat.preview, DETAIL_MAX)?.let(words::doneBody) ?: core.done
            ChatStatus.FAILED -> detail?.let(words::failedBody) ?: core.failed
            // Never reached: only the statuses above make an event. The neutral words, for safety.
            else -> core.glyphUnknown
        }
    }

    private fun merged(events: List<Event>): Notification {
        val words = strings.attention
        val needs = events.count { it.kind == Kind.NEED }
        val done = events.count { it.kind == Kind.DONE }
        val failed = events.count { it.kind == Kind.FAILED }
        val title = listOfNotNull(
            words.chatsNeedYou(needs).takeIf { needs > 0 },
            words.chatsDone(done).takeIf { done > 0 },
            words.chatsFailed(failed).takeIf { failed > 0 },
        ).joinToString(" · ")
        val body = StringBuilder()
        for (event in events) {
            val name = OsText.isolated(chatTitle(event.chat.title, strings, MERGED_TITLE_MAX), MERGED_TITLE_MAX)!!
            val next = if (body.isEmpty()) name else ", $name"
            if (body.length + next.length > MERGED_BODY_MAX) {
                body.append(", …")
                break
            }
            body.append(next)
        }
        return Notification(null, OsText.line(title, strings), OsText.line(body.toString(), strings))
    }

    private enum class Kind { NEED, DONE, FAILED }

    private class Event(val chat: ChatSummary, val kind: Kind, val key: String) {
        fun allowed(prefs: NotificationPrefs): Boolean = when (kind) {
            Kind.NEED -> prefs.needsYou
            Kind.DONE -> prefs.finished
            Kind.FAILED -> prefs.failed
        }
    }

    /** What a chat's notification told of: still true while the need is the same, or the outcome is still there and unread. */
    private class Noted(val kind: Kind, val key: String) {
        fun stillTrue(chat: ChatSummary): Boolean = when (kind) {
            Kind.NEED -> needKey(chat) == key
            Kind.DONE -> chat.status == ChatStatus.DONE && chat.unread
            Kind.FAILED -> chat.status == ChatStatus.FAILED && chat.unread
        }
    }

    private companion object {
        const val MERGE_MILLIS = 5_000L
        const val TITLE_MAX = 64
        const val DETAIL_MAX = 80
        const val MERGED_TITLE_MAX = 40
        const val MERGED_BODY_MAX = 160
        const val OUTCOME = "outcome"

        val NEEDS = setOf(
            ChatStatus.NEEDS_APPROVAL, ChatStatus.NEEDS_ANSWER, ChatStatus.NEEDS_PANEL,
            ChatStatus.LIMIT_REACHED, ChatStatus.STOP_UNCONFIRMED, ChatStatus.QUEUE_HELD,
        )

        /** One need, told apart from the next: the kind and what it is about. Null when the chat does not need the user in one of the six ways. */
        fun needKey(chat: ChatSummary): String? =
            if (chat.topLevel && chat.needsYou && chat.status in NEEDS) "${chat.status}:${chat.statusDetail.orEmpty()}" else null
    }
}

/** An engine's name in Latin letters, for a sentence; null for one this interface does not name (ruling 12). */
internal fun engineName(engine: Engine): String? = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    else -> null
}
