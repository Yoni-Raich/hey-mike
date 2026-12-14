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
import dev.androidagent.node.AcknowledgeRequest
import dev.androidagent.node.ChatIntent
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.UiRequest

/**
 * What the shell does with the node's requests (`NodeClient.requests`) and refusals
 * (`NodeClient.refusals`); `MikeApp` collects both and calls [handle] and [refused] on the UI
 * thread.
 *
 * - `OpenChat` shows the chat (Settings and the drawer close).
 * - `OpenSettings` opens the page of ruling 13 (`SettingsSection.fromRequest`).
 * - `Notice` becomes a toast with the node's words, shown as they are; it goes after 5 s.
 * - `SeedDraft` is left to the composer: it waits in `AppState.seedDrafts`, and the composer
 *   that shows it acknowledges it.
 * - `Unrecognized` is only acknowledged.
 *
 * Each is acknowledged with `AcknowledgeRequest` once shown. A request about a chat that does
 * not exist is acknowledged and dropped.
 */
class Requests(private val client: NodeClient, private val ui: AppState, private val env: AppEnvironment) {
    fun handle(request: UiRequest) {
        when (request) {
            is UiRequest.OpenChat -> {
                if (exists(request.chatId)) {
                    ui.screen = Screen.Main
                    ui.drawerOpen = false
                    ui.openChat(request.chatId)
                }
                acknowledge(request)
            }
            is UiRequest.OpenSettings -> {
                ui.screen = Screen.Settings(SettingsSection.fromRequest(request.page))
                acknowledge(request)
            }
            is UiRequest.Notice -> {
                val about = request.chatId
                if (about == null || exists(about)) ui.toast(ToastModel(env.newId(), request.message))
                acknowledge(request)
            }
            is UiRequest.SeedDraft -> {
                if (exists(request.chatId)) {
                    // Sent again with the same id: the newer one takes its place.
                    val at = ui.seedDrafts.indexOfFirst { it.id == request.id }
                    if (at >= 0) ui.seedDrafts[at] = request else ui.seedDrafts += request
                } else {
                    acknowledge(request)
                }
            }
            is UiRequest.Unrecognized -> acknowledge(request)
        }
    }

    /**
     * A refused intent, shown once (task W, A7). Nothing more when the surface that sent it shows
     * the reason itself and is still open ([AppState.showsOwnRefusal]: the picker, first run, a
     * blank chat's folder). Else on the pane of its chat ([PaneModel.refusal], shown at the
     * composer), except a delete, which is not the composer's; else a toast. The node's message
     * is shown as it is.
     */
    fun refused(refusal: Refusal) {
        val intent = refusal.intent
        if (ui.refusalShownInPlace(intent.id)) return
        val pane = (intent as? ChatIntent)?.takeUnless { it is DeleteChat }?.let { ui.paneOf(it.chatId) } ?: -1
        if (pane >= 0) {
            ui.panes[pane].refusal = RefusalNote(intent.id, refusal.result.code, refusal.result.message)
        } else {
            ui.toast(ToastModel(env.newId(), refusal.result.message))
        }
    }

    private fun exists(chatId: String): Boolean = client.state.value.chats.any { it.id == chatId }

    private fun acknowledge(request: UiRequest) {
        client.perform(AcknowledgeRequest(env.newId(), request.id))
    }
}
