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

import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.NotificationPrefs
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState

/** What a tray menu item does. Plan 2E draws the menu; [TrayActions] runs an item in the window. */
enum class TrayAction { OPEN, NEW_CHAT, STOP_ALL, PAUSE_NOTIFICATIONS, RESUME_NOTIFICATIONS, SETTINGS, QUIT }

/** One line of the tray menu. Every label is final text for the system: one line, in the interface's direction. */
sealed interface TrayItem {
    /** A command. */
    data class Action(val action: TrayAction, val label: String) : TrayItem

    /** A chat that needs the user: a click opens it. [label] is `<title> — <what it needs>`. */
    data class Chat(val chatId: String, val label: String) : TrayItem

    /** A line that names the lines under it; not clickable. */
    data class Header(val label: String) : TrayItem

    data object Separator : TrayItem
}

/**
 * The tray icon's state and menu (DESIGN §7), as a model with no Compose: plan 2E shows it.
 *
 * - [needYou] and [working] count the chats whose parent is null, from `needsYou` and
 *   `inProgress` (as the window title does). The icon's dot: amber with [needYou] when it is
 *   more than 0, else blue when [working] is, else none (amber wins).
 * - [tooltip]: `Mike`, `Mike — 2 need you`, `Mike — 3 working`, `Mike — 2 need you · 3 working`.
 * - [items]: `Open Mike`; the chats that need the user, oldest request first (`statusSince`),
 *   under `Needs you`; `Working · 3` when chats work; `New chat`; `Stop all…` only when
 *   something works (a helper too) (it opens the confirmation in the window); `Pause
 *   notifications for 1 hour`, or `Resume notifications` while [notifications] are paused at
 *   [now]; `Settings`; `Quit Mike`.
 */
class TrayModel(node: NodeState, strings: MikeStrings, now: Long = 0L, notifications: NotificationPrefs = NotificationPrefs()) {
    val needYou: Int = needYouCount(node)
    val working: Int = workingCount(node)

    val tooltip: String = run {
        val parts = listOfNotNull(
            strings.core.needYou(needYou).takeIf { needYou > 0 },
            strings.attention.working(working).takeIf { working > 0 },
        )
        if (parts.isEmpty()) strings.core.appName else OsText.line("${strings.core.appName} — ${parts.joinToString(" · ")}", strings)
    }

    val items: List<TrayItem> = buildList {
        fun line(text: String) = OsText.line(text, strings)
        val words = strings.attention
        val core = strings.core
        add(TrayItem.Action(TrayAction.OPEN, line(words.openMike)))
        add(TrayItem.Separator)
        val needy = node.chats
            .filter { it.topLevel && it.needsYou }
            .sortedWith(compareBy<ChatSummary> { it.statusSince ?: it.lastActivityAt }.thenBy { it.id })
        if (needy.isNotEmpty()) {
            add(TrayItem.Header(line(core.needsYou)))
            for (chat in needy) {
                val title = OsText.isolated(chatTitle(chat.title, strings, LABEL_TITLE_MAX), LABEL_TITLE_MAX)!!
                add(TrayItem.Chat(chat.id, line("$title — ${needWord(chat, strings)}")))
            }
        }
        if (working > 0) add(TrayItem.Header(line(words.workingHeader(working))))
        if (needy.isNotEmpty() || working > 0) add(TrayItem.Separator)
        add(TrayItem.Action(TrayAction.NEW_CHAT, line(core.newChat)))
        // Any run, a helper's too: Stop all stops them all.
        if (node.chats.any { it.inProgress }) add(TrayItem.Action(TrayAction.STOP_ALL, line(core.stopAll + "…")))
        if (notifications.paused(now)) {
            add(TrayItem.Action(TrayAction.RESUME_NOTIFICATIONS, line(words.resumeNotifications)))
        } else {
            add(TrayItem.Action(TrayAction.PAUSE_NOTIFICATIONS, line(words.pauseNotifications)))
        }
        add(TrayItem.Action(TrayAction.SETTINGS, line(core.settings)))
        add(TrayItem.Action(TrayAction.QUIT, line(words.quitMike)))
    }

    private companion object {
        const val LABEL_TITLE_MAX = 48

        /** What a chat in the menu needs, in the words of the status glyphs (DESIGN §12). */
        fun needWord(chat: ChatSummary, strings: MikeStrings): String {
            val core = strings.core
            return when (chat.status) {
                ChatStatus.NEEDS_APPROVAL -> core.glyphNeedsApproval
                ChatStatus.NEEDS_ANSWER -> core.glyphQuestionWaiting
                ChatStatus.NEEDS_PANEL -> core.glyphPanelWaiting
                ChatStatus.LIMIT_REACHED -> core.glyphLimitReached
                ChatStatus.STOP_UNCONFIRMED -> core.stopNotConfirmed
                ChatStatus.QUEUE_HELD -> core.glyphQueueHeld
                ChatStatus.FAILED -> core.failed
                else -> core.needsYou
            }
        }
    }
}

/**
 * The notice the first time the window closes to the tray (DESIGN §7: `Mike is still running in
 * the tray`). The "shown once" preference is [shown]; [closedToTray] sets it. The window keeps
 * it in the preferences with [closedToTray] of an `AppState` (`UiPrefs.trayNoticeShown`).
 */
class TrayNotice(private val strings: MikeStrings, shown: Boolean = false) {
    /** The notice has been shown; keep it across starts. */
    @Volatile
    var shown: Boolean = shown
        private set

    /** Call when the window closes to the tray: the notice the first time, null every time after. */
    @Synchronized
    fun closedToTray(): Notification? {
        if (shown) return null
        shown = true
        // The system already names the app above the title; the sentence is the whole notice.
        return Notification(null, OsText.line(strings.attention.stillRunningInTray, strings), "")
    }
}

/**
 * The window closed to the tray: the notice the first time ever, kept in the preferences
 * (`UiPrefs.trayNoticeShown`, which the window saves), null every time after. UI thread only.
 */
fun closedToTray(ui: AppState, strings: MikeStrings): Notification? {
    if (ui.prefs.trayNoticeShown) return null
    ui.prefs = ui.prefs.copy(trayNoticeShown = true)
    return TrayNotice(strings).closedToTray()
}
