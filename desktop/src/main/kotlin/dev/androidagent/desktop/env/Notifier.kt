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

package dev.androidagent.desktop.env

/**
 * Shows system notifications (DESIGN §7). What a notification says and when is decided by the
 * app's own logic; showing one is plan 2E. A test uses `RecordingNotifier`.
 */
interface Notifier {
    fun show(note: Notification)

    /** Take away the notifications of [chatId], for example when the user opens it. */
    fun clear(chatId: String)
}

/** One notification: about [chatId], or about the app when null. Texts are final, in the interface language. */
data class Notification(val chatId: String?, val title: String, val body: String)
