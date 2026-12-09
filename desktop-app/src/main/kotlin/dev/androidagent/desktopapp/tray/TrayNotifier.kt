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

package dev.androidagent.desktopapp.tray

import dev.androidagent.desktop.env.Notification
import dev.androidagent.desktop.env.Notifier

/** Notifications as tray messages (Windows shows them as toasts). */
class TrayNotifier(
    private val port: TrayPort,
    private val clock: () -> Long,
    private val open: (chatId: String?) -> Unit,
) : Notifier {
    private data class Shown(val chatId: String?, val at: Long)

    private val lock = Any()
    private var last: Shown? = null

    /** Nothing is shown until then (the tray's "Pause notifications for 1 hour"). */
    @Volatile
    var pausedUntil: Long? = null

    override fun show(note: Notification) {
        val until = pausedUntil
        val now = clock()
        if (until != null && now < until) return
        if (!port.supported) return
        // A tray that fails must not take the caller's turn down with it.
        val shown = runCatching { port.message(note.title, note.body) }.isSuccess
        if (shown) synchronized(lock) { last = Shown(note.chatId, now) }
    }

    /** Windows cannot take a balloon back; this only forgets the click target when it is that chat. */
    override fun clear(chatId: String) {
        synchronized(lock) { if (last?.chatId == chatId) last = null }
    }

    /** Wired to port.onMessageClick: open(the last chat shown less than 10 minutes ago, else null). */
    fun messageClicked() {
        val now = clock()
        val chat = synchronized(lock) { last?.takeIf { now - it.at < CLICK_WINDOW_MILLIS }?.chatId }
        open(chat)
    }

    private companion object {
        const val CLICK_WINDOW_MILLIS = 10 * 60_000L
    }
}
