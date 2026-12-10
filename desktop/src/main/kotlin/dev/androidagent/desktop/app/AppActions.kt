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

package dev.androidagent.desktop.app

import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.strings
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.MarkSeen
import dev.androidagent.node.StopAll

/**
 * The few actions more than one group needs (the list, the pane menu, the palette, the keys).
 * Each reads the node only through [client] and the screen through [state]; ids come from
 * [env]. Call them on the UI thread.
 */
class AppActions(val client: NodeClient, val state: AppState, val env: AppEnvironment) {
    /** Ask before deleting [chatId]: opens its dialog. The dialog's Delete calls [confirmDeleteChat]. */
    fun deleteChat(chatId: String) {
        state.open(Surface.Dialog(DeleteChatDialog(chatId)))
    }

    /**
     * Delete [chatId] now (ruling 11): `DeleteChat`, then the toast `Chat deleted` once the node
     * took it on. The pane and the surfaces close when the node reports the chat gone
     * ([AppState.chatGone]), not here; a refusal goes to `NodeClient.refusals`.
     */
    fun confirmDeleteChat(chatId: String) {
        closeDialogOf(chatId)
        client.perform(DeleteChat(env.newId(), chatId)) { result ->
            if (result is IntentResult.Accepted) toast(env.strings(state.prefs).core.chatDeleted)
        }
    }

    /** Stop every live run and hold every queue (`StopAll`). The confirmation, when wanted, is the caller's ([StopAllDialog]). */
    fun stopAll() {
        if ((state.surface as? Surface.Dialog)?.kind == StopAllDialog) state.closeSurface()
        client.perform(StopAll(env.newId()))
    }

    /** New chat: the place picker (Ctrl+N). */
    fun newChat() {
        state.open(Surface.NewChat)
    }

    /** Put [text] on the clipboard and show `Copied`. */
    fun copy(text: String) {
        env.platform.copyText(text)
        toast(env.strings(state.prefs).core.copied)
    }

    /** One `MarkSeen` per unread chat (ruling 11), in list order. */
    fun markAllRead() {
        for (chat in client.state.value.chats) {
            if (chat.unread) client.perform(MarkSeen(env.newId(), chat.id))
        }
    }

    private fun toast(text: String) {
        state.toast(ToastModel(id = env.newId(), text = text))
    }

    private fun closeDialogOf(chatId: String) {
        val open = state.surface
        if (open is Surface.Dialog && open.kind.chatId == chatId) state.closeSurface()
    }
}
